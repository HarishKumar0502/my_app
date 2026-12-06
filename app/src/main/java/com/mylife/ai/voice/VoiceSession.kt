package com.mylife.ai.voice

import android.content.Context
import com.mylife.ai.FridayBrain
import com.mylife.ai.ui.OrbState
import com.mylife.ai.ui.rmsToLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One voice conversation turn: listen -> pick the best transcript -> ask Friday -> speak the reply.
 * Shared by the main screen and the lock-screen voice screen. Use from the main thread.
 */
class VoiceSession(@Suppress("UNUSED_PARAMETER") context: Context, private val brain: FridayBrain, private val scope: CoroutineScope) {
    private val listener = brain.listener

    private val _state = MutableStateFlow(OrbState.IDLE)
    val state: StateFlow<OrbState> = _state.asStateFlow()
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()
    private val _heard = MutableStateFlow("")
    val heard: StateFlow<String> = _heard.asStateFlow()
    private val _reply = MutableStateFlow("")
    val reply: StateFlow<String> = _reply.asStateFlow()

    /** Called after Friday finished speaking. awaitingAnswer = Friday asked a yes/no question. */
    var onTurnFinished: ((heardSomething: Boolean, awaitingAnswer: Boolean) -> Unit)? = null

    val available: Boolean get() = listener.isAvailable()

    fun listen() {
        if (_state.value == OrbState.LISTENING) return
        brain.speaker.stop()
        _state.value = OrbState.LISTENING
        _heard.value = ""
        listener.listen(brain.settings.speechLanguage.value, brain.settings.speechEngine.value, object : ListenCallbacks {
            override fun onLevel(rmsDb: Float) { _level.value = rmsToLevel(rmsDb) }
            override fun onPartial(text: String) { _heard.value = text }
            override fun onNotice(text: String) = brain.note(text)
            override fun onResults(alternatives: List<String>) {
                val text = brain.pickBest(alternatives)
                _heard.value = text
                submit(text)
            }
            override fun onError(message: String) {
                _level.value = 0f
                brain.note(message)
                _reply.value = message
                _state.value = OrbState.SPEAKING
                brain.speak(message) {
                    _state.value = OrbState.IDLE
                    onTurnFinished?.invoke(false, false)
                }
            }
            override fun onEnd() { _level.value = 0f }
        })
    }

    fun submit(text: String) {
        if (text.isBlank()) return
        _state.value = OrbState.THINKING
        scope.launch {
            val answer = brain.ask(text)
            _reply.value = answer
            _state.value = OrbState.SPEAKING
            brain.speak(answer) {
                _state.value = OrbState.IDLE
                onTurnFinished?.invoke(true, brain.controller.awaitingAnswer)
            }
        }
    }

    fun stop() {
        listener.cancel()
        brain.speaker.stop()
        _level.value = 0f
        _state.value = OrbState.IDLE
    }

    fun destroy() {
        onTurnFinished = null
        if (_state.value == OrbState.LISTENING) listener.destroy()
    }
}
