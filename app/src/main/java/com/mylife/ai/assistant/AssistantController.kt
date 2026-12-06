package com.mylife.ai.assistant

import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.IntentValidator
import com.mylife.ai.nlu.RuleBasedIntentParser
import com.mylife.ai.nlu.ValidationResult

/** Performs an already-validated, already-confirmed intent and returns what to say back. */
interface ActionExecutor {
    suspend fun execute(intent: AssistantIntent): String
}

/** Optional second-stage understanding (local LLM). Must return raw JSON text; it is validated before use. */
fun interface FallbackUnderstanding {
    suspend fun toIntentJson(utterance: String): String?
}

/**
 * Conversation brain: parse -> validate -> (confirm if sensitive) -> execute -> log.
 * Holds at most one pending action waiting for a spoken "yes"/"no".
 */
class AssistantController(
    private val parser: RuleBasedIntentParser,
    private val executor: ActionExecutor,
    private val log: suspend (String) -> Unit = {},
    private val fallback: FallbackUnderstanding? = null,
) {
    var pending: AssistantIntent? = null
        private set

    fun greeting(): String = "Sollunga, enna help venum?"

    suspend fun handle(utterance: String): String {
        val parsed = parser.parse(utterance)

        pending?.let { waiting ->
            return when (parsed.type) {
                IntentType.CONFIRM_YES -> {
                    pending = null
                    run(waiting)
                }
                IntentType.CONFIRM_NO -> {
                    pending = null
                    log("cancelled ${waiting.type.wireName}")
                    "Sari, cancel pannitten."
                }
                else -> "${describe(waiting)} — yes or no sollunga."
            }
        }

        var intent = parsed
        val llm = fallback
        if (intent.type == IntentType.UNKNOWN && llm != null) {
            val raw = runCatching { llm.toIntentJson(utterance) }.getOrNull()
            if (raw != null) {
                when (val r = IntentValidator.parseJson(raw)) {
                    is ValidationResult.Valid -> intent = r.intent
                    is ValidationResult.Invalid -> log("rejected model output: ${r.reason}")
                }
            }
        }

        return when (intent.type) {
            IntentType.UNKNOWN -> "Mannikkavum, puriyala. Konjam vera maadhiri sollunga."
            IntentType.CONFIRM_YES, IntentType.CONFIRM_NO -> "Confirm panna edhuvum illa."
            else -> when (val v = IntentValidator.validate(intent)) {
                is ValidationResult.Invalid -> {
                    log("rejected ${intent.type.wireName}: ${v.reason}")
                    "Idha safe-aa panna mudiyala (${v.reason})."
                }
                is ValidationResult.Valid -> if (intent.type.needsConfirmation) {
                    pending = intent
                    describe(intent)
                } else run(intent)
            }
        }
    }

    private suspend fun run(intent: AssistantIntent): String {
        val reply = runCatching { executor.execute(intent) }
            .getOrElse { "Error vandhuchu: ${it.message ?: "unknown"}" }
        log("${IntentValidator.toJson(intent)} -> $reply")
        return reply
    }

    /** Spoken confirmation question, e.g. "Tomorrow morning meeting task add pannava?" */
    fun describe(intent: AssistantIntent): String = when (intent.type) {
        IntentType.ADD_TASK -> listOfNotNull(intent["when_text"], intent["title"]).joinToString(" ") + " task add pannava?"
        IntentType.DELETE_TASK -> "\"${intent["query"]}\" task-a delete pannava?"
        IntentType.SET_ALARM -> "%02d:%02d-ku alarm vekkava?".format(intent["hour"]!!.toInt(), (intent["minute"] ?: "0").toInt())
        IntentType.DIAL -> "${intent["number"]} number-a dialer-la open pannava?"
        IntentType.ERASE_ALL_DATA -> "Ella local data-vum azhichidava? Idha thirumba edukka mudiyadhu."
        else -> "${intent.type.wireName} pannava?"
    }
}
