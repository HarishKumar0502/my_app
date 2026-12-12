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

    /** Title of the task the last action talked about, so "adha delete pannu" knows what "adha" is. */
    fun lastTaskTitle(): String? = null
}

/** One exchange of the current session. Kept in memory only, never written to storage. */
data class Turn(val user: String, val friday: String)

/**
 * Optional second-stage understanding (local LLM). Returns either intent JSON, which is validated before use,
 * or a plain-text answer, which is only spoken and never executed.
 */
fun interface FallbackUnderstanding {
    suspend fun toIntentJson(utterance: String): String?

    /** Same, with the last few exchanges of this session for follow-up questions. */
    suspend fun toIntentJson(utterance: String, recent: List<Turn>): String? = toIntentJson(utterance)
}

/**
 * Conversation brain: parse -> resolve follow-ups -> validate -> (confirm if sensitive) -> execute -> log.
 *
 * Session memory (pending yes/no question, the last task and action, the last few exchanges) lives only in this
 * object and is cleared by [resetSession]. Nothing here is written to disk.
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
    val awaitingAnswer: Boolean get() = pending != null || awaitingNote

    /** Friday asked "Enna note pannanum?": the next sentence is the note. */
    var awaitingNote: Boolean = false
        private set

    /** The task the conversation is about ("adhu", "it"). */
    var lastTask: String? = null
        private set

    /** The last action Friday performed, for "thirumba pannu" (again) and short follow-ups. */
    var lastIntent: AssistantIntent? = null
        private set

    private val recent = ArrayDeque<Turn>()

    private val wakeOnly = setOf("hey", "friday")

    fun greeting(): String = "Vanakkam! Naan Friday. Enna pannanum?"

    /** Forget everything about the current conversation (end of interaction or assistant reset). */
    fun resetSession() {
        pending = null
        awaitingNote = false
        lastTask = null
        lastIntent = null
        recent.clear()
    }

    /** The exchanges of the current session (newest last), at most [MAX_TURNS]. */
    fun recentTurns(): List<Turn> = recent.toList()

    suspend fun handle(utterance: String): String {
        val reply = respond(utterance)
        recent.addLast(Turn(utterance.take(300), reply.take(300)))
        while (recent.size > MAX_TURNS) recent.removeFirst()
        return reply
    }

    private suspend fun respond(utterance: String): String {
        val tokens = TanglishNormalizer.normalize(utterance).split(" ").filter { it.isNotBlank() }
        if (pending == null && !awaitingNote && tokens.isNotEmpty() && tokens.all { it in wakeOnly }) return "Yes boss, sollunga."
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

        if (awaitingNote) {
            awaitingNote = false
            if (parsed.type == IntentType.CONFIRM_NO) return "Sari, note venam."
            val text = utterance.trim()
            if (text.isNotEmpty()) return decide(AssistantIntent(IntentType.SAVE_NOTE, mapOf("text" to text.take(600), "source" to "voice")))
        }

        var intent = followUp(parsed, tokens) ?: parsed
        var fromModel = false
        val llm = fallback
        if (intent.type == IntentType.UNKNOWN && llm != null) {
            val raw = runCatching { llm.toIntentJson(utterance, recentTurns()) }.getOrNull()?.trim()
            if (!raw.isNullOrBlank()) {
                val jsonText = extractJson(raw)
                if (jsonText != null) {
                    when (val r = IntentValidator.parseJson(jsonText)) {
                        is ValidationResult.Valid -> if (r.intent.type in neverFromModel) {
                            log("rejected model output: ${r.intent.type.wireName} needs a spoken command")
                        } else {
                            intent = r.intent
                            fromModel = true
                        }
                        is ValidationResult.Invalid -> log("rejected model output: ${r.reason}")
                    }
                } else {
                    // Plain words from the local AI: speak them, never execute them. The answer itself is not logged.
                    log("local AI answered in words (${raw.length} chars)")
                    return raw.take(600)
                }
            }
        }
        return decide(intent, fromModel)
    }

    /**
     * [fromModel]: the intent was guessed by the local AI. A note guessed by the model is confirmed first,
     * so nothing the user did not clearly ask for is ever stored.
     */
    private suspend fun decide(input: AssistantIntent, fromModel: Boolean = false): String {
        val intent = resolvePronoun(input) ?: return "Endha task-nu sollunga."
        return when (intent.type) {
            IntentType.UNKNOWN -> "Mannikkavum, puriyala. Konjam vera maadhiri sollunga."
            IntentType.CHAT -> intent["reply"].orEmpty()
            IntentType.CLARIFY -> {
                if (intent["question"] == RuleBasedIntentParser.NOTE_QUESTION) awaitingNote = true
                intent["question"].orEmpty()
            }
            IntentType.CONFIRM_YES, IntentType.CONFIRM_NO -> "Confirm panna edhuvum illa."
            else -> when (val v = IntentValidator.validate(intent)) {
                is ValidationResult.Invalid -> {
                    log("rejected ${intent.type.wireName}: ${v.reason}")
                    "Idha safe-aa panna mudiyala (${v.reason})."
                }
                is ValidationResult.Valid -> if (intent.type.needsConfirmation || (fromModel && intent.type == IntentType.SAVE_NOTE)) {
                    pending = intent
                    describe(intent)
                } else run(intent)
            }
        }
    }

    /**
     * Short follow-ups that only make sense after the previous command:
     * "thirumba pannu" (do it again) and "naalaiku?" after "inniku enna task".
     */
    private fun followUp(parsed: AssistantIntent, tokens: List<String>): AssistantIntent? {
        if (parsed.type != IntentType.UNKNOWN) return null
        val words = tokens.filterNot { it in followUpFiller }
        val last = lastIntent ?: return null
        if (words == listOf("again")) return last
        if (last.type == IntentType.LIST_TASKS || last.type == IntentType.DAILY_SUMMARY) {
            val scope = when (words.singleOrNull()) {
                "today" -> "today"
                "tomorrow" -> "tomorrow"
                "week", "weekly" -> "week"
                "all" -> "all"
                else -> null
            }
            if (scope != null) return AssistantIntent(IntentType.LIST_TASKS, mapOf("scope" to scope))
        }
        return null
    }

    /** "adha delete pannu" -> the task we were just talking about. Null = we do not know which task. */
    private fun resolvePronoun(intent: AssistantIntent): AssistantIntent? {
        if (intent.type != IntentType.DELETE_TASK && intent.type != IntentType.COMPLETE_TASK) return intent
        val query = intent["query"]?.trim().orEmpty()
        if (query.split(" ").any { it != "it" }) return intent
        val task = lastTask ?: return null
        return intent.copy(params = intent.params + ("query" to task))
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
        if (intent.type != IntentType.ERASE_ALL_DATA) lastIntent = intent
        when (intent.type) {
            IntentType.ADD_TASK -> lastTask = intent["title"]
            IntentType.COMPLETE_TASK, IntentType.DELETE_TASK, IntentType.LIST_TASKS, IntentType.DAILY_SUMMARY ->
                executor.lastTaskTitle()?.let { lastTask = it }
            IntentType.ERASE_ALL_DATA -> resetSession()
            else -> Unit
        }
        log("${intent.type.wireName} -> ${reply.take(80)}")
        return reply
    }

    /** Spoken confirmation question, e.g. "Tomorrow morning meeting task add pannava?" */
    fun describe(intent: AssistantIntent): String = when (intent.type) {
        IntentType.ADD_TASK -> listOfNotNull(intent["when_text"], intent["title"]).joinToString(" ") + " task add pannava?"
        IntentType.DELETE_TASK -> "\"${intent["query"]}\" task-a delete pannava?"
        IntentType.SET_ALARM -> "%02d:%02d-ku alarm vekkava?".format(intent["hour"]!!.toInt(), (intent["minute"] ?: "0").toInt())
        IntentType.DIAL -> "${intent["number"]} number-a dialer-la open pannava?"
        IntentType.SAVE_NOTE -> "\"${intent["text"].orEmpty().take(80)}\" nu note save pannava?"
        IntentType.ERASE_ALL_DATA -> "Ella local data-vum azhichidava? Idha thirumba edukka mudiyadhu."
        else -> "${intent.type.wireName} pannava?"
    }

    private companion object {
        const val MAX_TURNS = 3
        /** Actions only the user's own words may trigger, never a guess by the local AI. */
        val neverFromModel = setOf(IntentType.ANSWER_CALL, IntentType.REJECT_CALL, IntentType.ERASE_ALL_DATA)
        val followUpFiller = setOf(
            "hey", "friday", "pannu", "please", "pls", "and", "what", "about", "show", "task", "irukku", "iruku",
            "da", "ji", "then", "apram", "appo", "it", "do", "one", "more",
        )
    }
}
