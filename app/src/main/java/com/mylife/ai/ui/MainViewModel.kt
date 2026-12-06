package com.mylife.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mylife.ai.MyLifeApp
import com.mylife.ai.assistant.AppActionExecutor
import com.mylife.ai.assistant.AssistantController
import com.mylife.ai.data.TaskEntity
import com.mylife.ai.nlu.RuleBasedIntentParser
import com.mylife.ai.phone.PhoneActions
import com.mylife.ai.voice.Listener
import com.mylife.ai.voice.Speaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatLine(val fromUser: Boolean, val text: String)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as MyLifeApp).repository
    private val controller = AssistantController(
        parser = RuleBasedIntentParser(),
        executor = AppActionExecutor(repo, PhoneActions(app)),
        log = { repo.log(it) },
    )
    private val speaker = Speaker(app)
    private val listener = Listener(app)

    val tasks: StateFlow<List<TaskEntity>> = repo.tasks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val actionLog = repo.actionLog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _chat = MutableStateFlow(listOf(ChatLine(false, controller.greeting())))
    val chat: StateFlow<List<ChatLine>> = _chat.asStateFlow()

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    val speechMayUseNetwork get() = listener.mayUseNetwork
    val speechAvailable get() = listener.isAvailable()

    /** "en-IN" handles English/Tanglish best; "ta-IN" for pure Tamil, if the phone has the offline pack. */
    val speechLanguage = MutableStateFlow("en-IN")

    fun startListening() {
        if (_listening.value) return
        _listening.value = true
        listener.listen(
            speechLanguage.value,
            onResult = { submit(it) },
            onError = { say(it) },
            onEnd = { _listening.value = false },
        )
    }

    fun submit(text: String) {
        if (text.isBlank()) return
        _chat.update { it + ChatLine(true, text) }
        viewModelScope.launch { say(controller.handle(text)) }
    }

    fun toggleDone(task: TaskEntity) = viewModelScope.launch { repo.setCompleted(task, !task.completed) }
    fun delete(task: TaskEntity) = viewModelScope.launch { repo.delete(task); repo.log("deleted from UI: ${task.title}") }
    fun eraseAll() = viewModelScope.launch {
        repo.eraseEverything()
        _chat.value = listOf(ChatLine(false, "Ella local data-vum azhichitten."))
    }

    private fun say(text: String) {
        _chat.update { it + ChatLine(false, text) }
        speaker.speak(text)
    }

    override fun onCleared() {
        listener.destroy()
        speaker.shutdown()
    }
}
