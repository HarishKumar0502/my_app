package com.mylife.ai

import android.app.Application
import com.mylife.ai.data.AppDatabase
import com.mylife.ai.data.TaskRepository
import com.mylife.ai.llm.LocalLlm
import com.mylife.ai.models.ModelStore
import com.mylife.ai.phone.PhoneActions
import com.mylife.ai.reminders.ReminderScheduler
import com.mylife.ai.settings.FridaySettings
import com.mylife.ai.voice.Listener
import com.mylife.ai.voice.Speaker
import com.mylife.ai.wake.FridayService
import com.mylife.ai.wake.Voiceprint

class MyLifeApp : Application() {
    val repository: TaskRepository by lazy {
        TaskRepository(AppDatabase.get(this), ReminderScheduler(this))
    }
    val settings by lazy { FridaySettings(this) }
    val models by lazy { ModelStore(this) }
    val voiceprint by lazy { Voiceprint(this) }
    val brain by lazy {
        FridayBrain(
            repo = repository,
            phone = PhoneActions(this),
            speaker = Speaker(this),
            listener = Listener(this),
            settings = settings,
            llm = LocalLlm(this, models) { settings.llmEnabled.value },
        )
    }

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.createChannel(this)
        FridayService.createChannels(this)
    }
}
