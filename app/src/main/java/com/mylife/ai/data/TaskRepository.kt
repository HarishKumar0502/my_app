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
    val actionLog = db.actionLog().observeRecent()

    suspend fun log(message: String) = db.actionLog().insert(ActionLogEntity(message = message.take(500)))

    suspend fun add(task: TaskEntity): Long {
        val id = dao.insert(task)
        task.dueAt?.let { reminders.schedule(id, task.title, it) }
        return id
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
        db.actionLog().deleteAll()
    }

    private companion object {
        const val TimeUnitDays = 24L * 60 * 60 * 1000
    }
}
