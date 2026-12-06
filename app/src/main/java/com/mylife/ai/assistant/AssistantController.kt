package com.mylife.ai.assistant

import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.IntentValidator
import com.mylife.ai.nlu.RuleBasedIntentParser
import com.mylife.ai.nlu.TanglishNormalizer
import com.mylife.ai.nlu.ValidationResult

/** Performs an already-validated, already-confirmed intent and returns what to say back. */
interface ActionExecutor {
    suspend fun execute(intent: AssistantIntent): String
}

/**
 * Optional second-stage understanding (local LLM). Returns either intent JSON, which is validated before use,
 * or a plain-text answer, which is only spoken and never executed.
 */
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

    /** True while Friday waits for a spoken yes/no, so the voice screen keeps listening. */
    val awaitingAnswer: Boolean get() = pending != null

    private val wakeOnly = setOf("hey", "friday")

    fun greeting(): String = "Vanakkam! Naan Friday. Enna pannanum?"

    suspend fun handle(utterance: String): String {
        val normalized = TanglishNormalizer.normalize(utterance).split(" ").filter { it.isNotBlank() }
        if (pending == null && normalized.isNotEmpty() && normalized.all { it in wakeOnly }) return "Yes boss, sollunga."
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
            val raw = runCatching { llm.toIntentJson(utterance) }.getOrNull()?.trim()
            if (!raw.isNullOrBlank()) {
                val jsonText = extractJson(raw)
                if (jsonText != null) {
                    when (val r = IntentValidator.parseJson(jsonText)) {
                        is ValidationResult.Valid -> intent = r.intent
                        is ValidationResult.Invalid -> log("rejected model output: ${r.reason}")
                    }
                } else {
                    // Plain words from the local AI: speak them, never execute them.
                    log("local AI answered: ${raw.take(120)}")
                    return raw.take(600)
                }
            }
        }

        return when (intent.type) {
            IntentType.UNKNOWN -> "Mannikkavum, puriyala. Konjam vera maadhiri sollunga."
            IntentType.CHAT -> intent["reply"].orEmpty()
            IntentType.CLARIFY -> intent["question"].orEmpty()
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

    /** The JSON object inside a model answer (models sometimes wrap it in ```json fences), or null for plain text. */
    private fun extractJson(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val before = raw.substring(0, start).replace("```json", "").replace("```", "").trim()
        return if (before.isEmpty()) raw.substring(start, end + 1) else null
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
