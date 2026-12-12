package com.mylife.ai.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LogEntry(val at: Long, val message: String)

/**
 * What Friday did recently (shown in SETUP), kept in memory only: it is gone when the app process ends or the
 * user erases data. Never written to the database, so no history of commands or AI answers stays on the phone.
 */
class SessionLog(private val capacity: Int = 100) {
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    /** Newest first. */
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun add(message: String, at: Long = System.currentTimeMillis()) =
        _entries.update { (listOf(LogEntry(at, message.take(300))) + it).take(capacity) }

    fun clear() { _entries.value = emptyList() }
}
