package com.mylife.ai.nlu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDateTime

sealed class ValidationResult {
    data class Valid(val intent: AssistantIntent) : ValidationResult()
    data class Invalid(val reason: String) : ValidationResult()
}

/**
 * Strict gatekeeper between "text that claims to be an intent" (from the rule parser or a local LLM)
 * and the executor. Expected shape: {"intent":"add_task","params":{"title":"meeting"}}
 * Unknown intents, unknown keys, non-string values, oversized values and out-of-range values are rejected.
 */
object IntentValidator {
    private const val MAX_VALUE_LENGTH = 200
    private const val MAX_REPLY_LENGTH = 600
    private val json = Json { isLenient = false }

    fun toJson(intent: AssistantIntent): String = buildJsonObject {
        put("intent", intent.type.wireName)
        put("params", buildJsonObject { intent.params.toSortedMap().forEach { (k, v) -> put(k, v) } })
    }.toString()

    fun parseJson(raw: String): ValidationResult {
        val element: JsonElement = try {
            json.parseToJsonElement(raw.trim())
        } catch (e: Exception) {
            return ValidationResult.Invalid("not valid JSON")
        }
        val obj = element as? JsonObject ?: return ValidationResult.Invalid("top level must be an object")
        if (obj.keys - setOf("intent", "params") != emptySet<String>()) return ValidationResult.Invalid("unexpected top-level keys")
        val name = (obj["intent"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return ValidationResult.Invalid("intent must be a string")
        val type = IntentType.fromWire(name) ?: return ValidationResult.Invalid("intent '$name' is not allowed")
        val paramsObj = when (val p = obj["params"]) {
            null -> JsonObject(emptyMap())
            is JsonObject -> p
            else -> return ValidationResult.Invalid("params must be an object")
        }
        val params = mutableMapOf<String, String>()
        for ((key, value) in paramsObj) {
            val prim = value as? JsonPrimitive
            if (prim == null || !prim.isString) return ValidationResult.Invalid("param '$key' must be a string")
            params[key] = prim.content
        }
        return validate(AssistantIntent(type, params))
    }

    fun validate(intent: AssistantIntent): ValidationResult {
        val extra = intent.params.keys - intent.type.allowedParams
        if (extra.isNotEmpty()) return ValidationResult.Invalid("params not allowed for ${intent.type.wireName}: $extra")
        if (intent.params.any { (k, v) -> v.length > (if (k == "reply" || k == "text") MAX_REPLY_LENGTH else MAX_VALUE_LENGTH) }) {
            return ValidationResult.Invalid("value too long")
        }
        val p = intent.params
        val problem: String? = when (intent.type) {
            IntentType.ADD_TASK -> when {
                p["title"].isNullOrBlank() -> "title required"
                p["priority"] != null && p["priority"] !in Allowed.priorities -> "bad priority"
                p["category"] != null && p["category"] !in Allowed.categories -> "bad category"
                p["repeat"] != null && p["repeat"] !in Allowed.repeats -> "bad repeat"
                p["due"] != null && runCatching { LocalDateTime.parse(p["due"]) }.isFailure -> "bad due date"
                else -> null
            }
            IntentType.LIST_TASKS -> if (p["scope"] != null && p["scope"] !in Allowed.listScopes) "bad scope" else null
            IntentType.COMPLETE_TASK, IntentType.DELETE_TASK -> if (p["query"].isNullOrBlank()) "query required" else null
            IntentType.SET_ALARM -> {
                val h = p["hour"]?.toIntOrNull()
                val m = p["minute"]?.toIntOrNull() ?: 0
                if (h == null || h !in 0..23 || m !in 0..59) "bad alarm time" else null
            }
            IntentType.FLASHLIGHT -> if (p["state"] !in Allowed.flashlightStates) "bad flashlight state" else null
            IntentType.VOLUME -> if (p["direction"] !in Allowed.volumeDirections) "bad volume direction" else null
            IntentType.OPEN_APP -> if (p["app"].isNullOrBlank()) "app required" else null
            IntentType.OPEN_SETTINGS -> if (p["page"] !in Allowed.settingsPages) "settings page not allowed" else null
            IntentType.PLAY_MEDIA -> when {
                p["query"].isNullOrBlank() -> "query required"
                p["app"] != null && p["app"] !in Allowed.mediaApps -> "media app not allowed"
                else -> null
            }
            IntentType.SAVE_NOTE -> when {
                p["text"].isNullOrBlank() -> "note text required"
                p["source"] != null && p["source"] !in Allowed.noteSources -> "bad note source"
                else -> null
            }
            IntentType.FIND_NOTES -> if (p["query"].isNullOrBlank()) "query required" else null
            IntentType.CLARIFY -> if (p["question"].isNullOrBlank()) "question required" else null
            IntentType.CHAT -> if (p["reply"].isNullOrBlank()) "reply required" else null
            IntentType.DIAL -> if (p["number"]?.matches(Regex("""\+?\d{6,15}""")) != true) "bad phone number" else null
            else -> null
        }
        return if (problem == null) ValidationResult.Valid(intent) else ValidationResult.Invalid(problem)
    }
}
