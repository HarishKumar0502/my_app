package com.mylife.ai.ui

import android.app.Application
import android.net.Uri
import android.speech.tts.Voice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mylife.ai.ChatLine
import com.mylife.ai.MyLifeApp
import com.mylife.ai.data.NoteEntity
import com.mylife.ai.data.TaskEntity
import com.mylife.ai.models.ModelKind
import com.mylife.ai.voice.VoiceSession
import com.mylife.ai.wake.FridayService
import com.mylife.ai.wake.WakeWordEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class EnrollState {
    data object Idle : EnrollState()
    data class Recording(val done: Int, val total: Int) : EnrollState()
    data object Saved : EnrollState()
    data class Failed(val message: String) : EnrollState()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyLifeApp
    private val repo = app.repository
    val brain = app.brain
    val settings = app.settings
    val models = app.models

    val session = VoiceSession(application, brain, viewModelScope).apply {
        onTurnFinished = { _, awaiting -> if (awaiting) listen() else FridayService.resume(app) }
    }

    val chat: StateFlow<List<ChatLine>> = brain.chat
    val tasks: StateFlow<List<TaskEntity>> = repo.tasks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val notes: StateFlow<List<NoteEntity>> = repo.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val actionLog = repo.actionLog

    val wakeStatus = FridayService.status
    val lastVoiceScore = FridayService.lastScore

    private val _voices = MutableStateFlow<List<Voice>>(emptyList())
    val voices: StateFlow<List<Voice>> = _voices.asStateFlow()

    private val _enroll = MutableStateFlow<EnrollState>(EnrollState.Idle)
    val enroll: StateFlow<EnrollState> = _enroll.asStateFlow()
    private var enrollJob: Job? = null
    private var enrollEngine: WakeWordEngine? = null

    val voiceEnrolled get() = app.voiceprint.isEnrolled
    val localAiReady get() = brain.llm.isReady()
    val activeModelName get() = models.activeLlm()?.name

    fun startListening() {
        FridayService.pause(app) // free the microphone from the wake-word listener
        session.listen()
    }

    fun submit(text: String) {
        if (text.isBlank()) return
        session.submit(text.trim())
    }

    fun stopVoice() {
        session.stop()
        FridayService.resume(app)
    }

    fun refreshVoices() { _voices.value = brain.speaker.voices() }

    fun testVoice() = brain.speak("Vanakkam! Naan Friday. Ungaluku enna help venum?")

    fun download(kind: ModelKind) = viewModelScope.launch { models.download(kind) }
    fun removeModel(kind: ModelKind) = models.remove(kind)
    fun importModel(uri: Uri) = viewModelScope.launch {
        brain.note(if (models.importLlm(uri)) "Local AI model import aachu." else "Model import fail aachu.")
    }
    fun removeImported() = models.removeImported()

    /** Turn "Hey Friday" on/off. Must be called while the app is on screen. */
    fun setWake(on: Boolean) {
        settings.setWakeEnabled(on)
        if (on) FridayService.start(app) else FridayService.stop(app)
    }

    /** Records the owner's voice: say "Hey Friday" three times. */
    fun enrollVoice() {
        if (enrollJob?.isActive == true) return
        if (!models.isInstalled(ModelKind.WAKE_WORD) || !models.isInstalled(ModelKind.VOICEPRINT)) {
            _enroll.value = EnrollState.Failed("Mudhalla wake word + voice lock models download pannunga.")
            return
        }
        FridayService.pause(app)
        val samples = mutableListOf<FloatArray>()
        val total = 3
        _enroll.value = EnrollState.Recording(0, total)
        enrollJob = viewModelScope.launch {
            val engine = WakeWordEngine(models)
            enrollEngine = engine
            try {
                delay(400) // let the background listener release the microphone
                engine.load()
                engine.start(
                    onHit = { hit ->
                        val v = hit.voice
                        if (v != null && samples.size < total) {
                            samples += v
                            _enroll.value = EnrollState.Recording(samples.size, total)
                            if (samples.size == total) {
                                app.voiceprint.save(samples)
                                _enroll.value = EnrollState.Saved
                                finishEnroll()
                            }
                        }
                    },
                    onError = { _enroll.value = EnrollState.Failed(it); finishEnroll() },
                )
                delay(60_000)
                if (_enroll.value is EnrollState.Recording) {
                    _enroll.value = EnrollState.Failed("Time out. \"Hey Friday\" nu theliva 3 thadava sollunga.")
                    finishEnroll()
                }
            } catch (e: Exception) {
                _enroll.value = EnrollState.Failed(e.message ?: "voice training failed")
                finishEnroll()
            }
        }
    }

    private fun finishEnroll() {
        enrollEngine?.release()
        enrollEngine = null
        enrollJob?.cancel()
        FridayService.resume(app)
    }

    fun clearVoice() {
        app.voiceprint.clear()
        _enroll.value = EnrollState.Idle
    }

    fun toggleDone(task: TaskEntity) = viewModelScope.launch { repo.setCompleted(task, !task.completed) }
    fun delete(task: TaskEntity) = viewModelScope.launch { repo.delete(task); repo.log("deleted a task from the Tasks screen") }
    fun deleteNote(note: NoteEntity) = viewModelScope.launch { repo.deleteNote(note) }
    fun eraseAll() = viewModelScope.launch {
        repo.eraseEverything()
        java.io.File(app.filesDir, "asr_test").deleteRecursively() // speech-test recordings, if any
        brain.reset("Ella local data-vum azhichitten.")
    }

    override fun onCleared() {
        session.destroy()
        enrollEngine?.release()
    }
}
