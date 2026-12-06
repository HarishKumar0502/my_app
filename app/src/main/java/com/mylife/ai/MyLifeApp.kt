package com.mylife.ai

import android.app.Application
import com.mylife.ai.data.AppDatabase
import com.mylife.ai.data.TaskRepository
import com.mylife.ai.reminders.ReminderScheduler

class MyLifeApp : Application() {
    val repository: TaskRepository by lazy {
        TaskRepository(AppDatabase.get(this), ReminderScheduler(this))
    }

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.createChannel(this)
    }
}
