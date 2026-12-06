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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ChatLine(val fromUser: Boolean, val text: String)

/**
 * One assistant for the whole app: the main screen and the lock-screen voice screen share it,
 * so a question asked in one ("delete pannava?") can be answered in the other, and the chat log is shared.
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

    suspend fun ask(text: String): String {
        _chat.update { it + ChatLine(true, text) }
        _thinking.value = true
        val reply = try { controller.handle(text) } finally { _thinking.value = false }
        _chat.update { (it + ChatLine(false, reply)).takeLast(200) }
        return reply
    }

    fun note(text: String) = _chat.update { (it + ChatLine(false, text)).takeLast(200) }

    fun reset(text: String) { _chat.value = listOf(ChatLine(false, text)) }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        speaker.preferredVoice = settings.ttsVoice.value
        speaker.rate = settings.ttsRate.value
        speaker.pitch = settings.ttsPitch.value
        speaker.speak(text, onDone)
    }
}
