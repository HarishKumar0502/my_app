package com.mylife.ai.data

import com.mylife.ai.reminders.ReminderScheduler
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class TaskRepository(
    private val db: AppDatabase,
    private val reminders: ReminderScheduler,
) {
    private val dao = db.tasks()
    val tasks = dao.observeAll()
    private val noteDao = db.notes()
    val notes = noteDao.observeAll()

    /** In-memory only (see [SessionLog]). */
    val sessionLog = SessionLog()
    val actionLog = sessionLog.entries

    fun log(message: String) = sessionLog.add(message)

    /** Saves a note and reads it back, so Friday only says "saved" when it really is. Null = not saved. */
    suspend fun addNote(text: String, source: String): NoteEntity? {
        val id = noteDao.insert(NoteEntity(text = text.trim(), source = source))
        return noteDao.byId(id)
    }

    suspend fun recentNotes(limit: Int = 5): List<NoteEntity> = noteDao.recent(limit)

    suspend fun findNotes(query: String, limit: Int = 5): List<NoteEntity> =
        NoteSearch.rank(noteDao.recent(500), { it.text }, query, limit)

    suspend fun deleteNote(note: NoteEntity) = noteDao.delete(note)

    /** Reads a task back after saving it. */
    suspend fun taskById(id: Long): TaskEntity? = dao.byId(id)

    suspend fun add(task: TaskEntity): Long = addWithReminder(task).first

    /** Saves the task and arms its reminder; also returns how the reminder was armed (null = no due time). */
    suspend fun addWithReminder(task: TaskEntity): Pair<Long, ReminderScheduler.Armed?> {
        val id = dao.insert(task)
        val armed = task.dueAt?.let { reminders.schedule(id, task.title, it) }
        return id to armed
    }

    suspend fun setCompleted(task: TaskEntity, done: Boolean) {
        val now = System.currentTimeMillis()
        dao.update(task.copy(completed = done, completedAt = if (done) now else null))
        reminders.cancel(task.id)
        // Repeating tasks: completing one creates the next occurrence.
        if (done && task.repeat != "none" && task.dueAt != null) {
            val step = if (task.repeat == "daily") 1L else 7L
            var next: Long = task.dueAt
            while (next <= now) next += TimeUnitDays * step
            add(task.copy(id = 0, dueAt = next, completed = false, completedAt = null, createdAt = now))
        }
    }

    suspend fun delete(task: TaskEntity) {
        reminders.cancel(task.id)
        dao.delete(task)
    }

    suspend fun findOpen(query: String): TaskEntity? = dao.searchOpen(query.trim()).firstOrNull()

    suspend fun openTasksFor(scope: String, zone: ZoneId = ZoneId.systemDefault()): List<TaskEntity> {
        val today = LocalDate.now(zone)
        fun range(from: LocalDate, days: Long) =
            from.atStartOfDay(zone).toInstant().toEpochMilli() to
                from.plus(days, ChronoUnit.DAYS).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return when (scope) {
            "today" -> range(today, 1).let { dao.openDueBetween(it.first, it.second) }
            "tomorrow" -> range(today.plusDays(1), 1).let { dao.openDueBetween(it.first, it.second) }
            "week" -> range(today, 7).let { dao.openDueBetween(it.first, it.second) }
            else -> dao.openTasks()
        }
    }

    /** Re-arm alarms after reboot or app update. */
    suspend fun rescheduleAll() {
        dao.upcoming(System.currentTimeMillis()).forEach { t -> t.dueAt?.let { reminders.schedule(t.id, t.title, it) } }
    }

    suspend fun eraseEverything() {
        dao.openTasks().forEach { reminders.cancel(it.id) }
        dao.deleteAll()
        noteDao.deleteAll()
        sessionLog.clear()
    }

    private companion object {
        const val TimeUnitDays = 24L * 60 * 60 * 1000
    }
}
