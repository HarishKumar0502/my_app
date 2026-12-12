package com.mylife.ai

import com.mylife.ai.assistant.AppActionExecutor
import com.mylife.ai.assistant.AssistantController
import com.mylife.ai.data.TaskRepository
import com.mylife.ai.llm.LocalLlm
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.RuleBasedIntentParser
import com.mylife.ai.phone.PhoneActions
import com.mylife.ai.settings.FridaySettings
import com.mylife.ai.voice.Listener
import com.mylife.ai.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatLine(val fromUser: Boolean, val text: String)

/**
 * One assistant for the whole app: the main screen and the lock-screen voice screen share it,
 * so a question asked in one ("delete pannava?") can be answered in the other, and the chat is shared.
 * The chat is never saved: it lives in memory and is cleared when the conversation ends ([endSession]).
 */
class FridayBrain(
    repo: TaskRepository,
    val phone: PhoneActions,
    val speaker: Speaker,
    /** The only speech recognizer in the app: a new turn always replaces the old one (never two at once). */
    val listener: Listener,
    val settings: FridaySettings,
    val llm: LocalLlm,
) {
    private val parser = RuleBasedIntentParser()
    val controller = AssistantController(
        parser = parser,
        executor = AppActionExecutor(repo, phone),
        log = { repo.log(it) },
        fallback = llm,
    )

    private val _chat = MutableStateFlow(listOf(ChatLine(false, controller.greeting())))
    val chat: StateFlow<List<ChatLine>> = _chat.asStateFlow()

    private val _thinking = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = _thinking.asStateFlow()

    /** From several speech alternatives, prefer the first one the rules understand. */
    fun pickBest(alternatives: List<String>): String =
        alternatives.firstOrNull { parser.parse(it).type != IntentType.UNKNOWN } ?: alternatives.first()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var idleJob: Job? = null

    suspend fun ask(text: String): String {
        idleJob?.cancel()
        _chat.update { it + ChatLine(true, text) }
        _thinking.value = true
        val reply = try { controller.handle(text) } finally { _thinking.value = false }
        _chat.update { (it + ChatLine(false, reply)).takeLast(MAX_CHAT_LINES) }
        scheduleSessionEnd()
        return reply
    }

    fun note(text: String) = _chat.update { (it + ChatLine(false, text)).takeLast(MAX_CHAT_LINES) }

    fun reset(text: String) {
        controller.resetSession()
        _chat.value = listOf(ChatLine(false, text))
    }

    /**
     * The conversation is over: forget the chat, the pending yes/no question and the follow-up context.
     * Conversations are only ever held in memory; this is what clears them.
     */
    fun endSession() {
        idleJob?.cancel()
        controller.resetSession()
        _chat.value = listOf(ChatLine(false, controller.greeting()))
    }

    /** A conversation ends after [SESSION_IDLE_MS] without a new request. */
    private fun scheduleSessionEnd() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(SESSION_IDLE_MS)
            if (!_thinking.value) endSession()
        }
    }

    private companion object {
        const val SESSION_IDLE_MS = 3 * 60_000L
        const val MAX_CHAT_LINES = 40
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        speaker.preferredVoice = settings.ttsVoice.value
        speaker.rate = settings.ttsRate.value
        speaker.pitch = settings.ttsPitch.value
        speaker.speak(text, onDone)
    }
}
