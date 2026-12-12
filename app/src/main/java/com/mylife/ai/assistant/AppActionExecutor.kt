package com.mylife.ai.assistant

import com.mylife.ai.data.TaskEntity
import com.mylife.ai.data.TaskRepository
import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.phone.PhoneActions
import com.mylife.ai.reminders.ReminderScheduler
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Real executor: talks to Room and Android APIs. Only receives validated intents. */
class AppActionExecutor(
    private val repo: TaskRepository,
    private val phone: PhoneActions,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ActionExecutor {

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")
    private val dayTimeFmt = DateTimeFormatter.ofPattern("d MMM h:mm a")

    @Volatile private var lastTask: String? = null

    override fun lastTaskTitle(): String? = lastTask

    override suspend fun execute(intent: AssistantIntent): String = when (intent.type) {
        IntentType.ADD_TASK -> {
            val due = intent["due"]?.let { LocalDateTime.parse(it).atZone(zone()).toInstant().toEpochMilli() }
            val (id, armed) = repo.addWithReminder(
                TaskEntity(
                    title = intent["title"]!!,
                    category = intent["category"] ?: "personal",
                    priority = intent["priority"] ?: "normal",
                    repeat = intent["repeat"] ?: "none",
                    dueAt = due,
                )
            )
            // Verify: read the task back before saying it is saved.
            val saved = repo.taskById(id)
            if (saved == null) "Task save aagala. Thirumba try pannunga."
            else {
                lastTask = saved.title
                val at = saved.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone()).format(dayTimeFmt) }
                "\"${saved.title}\" task save pannitten" + when (armed) {
                    ReminderScheduler.Armed.EXACT -> ", $at-ku remind panren."
                    ReminderScheduler.Armed.APPROXIMATE -> ", $at-ku remind panren (konjam late aagalaam: SETUP-la exact alarms allow pannunga)."
                    ReminderScheduler.Armed.IN_THE_PAST -> ". $at already pochu, adhanaala reminder vekkala."
                    null -> "."
                }
            }
        }
        IntentType.SAVE_NOTE -> repo.addNote(intent["text"]!!, intent["source"] ?: "voice")
            ?.let { "Note save pannitten: \"${it.text.take(80)}\"." }
            ?: "Note save aagala. Thirumba try pannunga."
        IntentType.LIST_NOTES -> repo.recentNotes(5).let { notes ->
            if (notes.isEmpty()) "Saved notes edhuvum illa."
            else "Kadaisi ${notes.size} notes: " + notes.mapIndexed { i, n -> "${i + 1}. ${n.text.take(120)}" }.joinToString(". ")
        }
        IntentType.FIND_NOTES -> repo.findNotes(intent["query"]!!, 3).let { notes ->
            if (notes.isEmpty()) "\"${intent["query"]}\" pathi note edhuvum kidaikkala."
            else notes.joinToString(". ") { it.text.take(160) }
        }
        IntentType.LIST_TASKS -> repo.openTasksFor(intent["scope"] ?: "all").let { tasks ->
            tasks.singleOrNull()?.let { lastTask = it.title }
            speakList(tasks, intent["scope"] ?: "all")
        }
        IntentType.DAILY_SUMMARY -> {
            val today = repo.openTasksFor("today")
            today.singleOrNull()?.let { lastTask = it.title }
            if (today.isEmpty()) "Inniki due aagura task edhuvum illa."
            else "Inniki ${today.size} task irukku. " + today.joinToString(". ") { describe(it) }
        }
        IntentType.COMPLETE_TASK -> repo.findOpen(intent["query"]!!)?.let {
            repo.setCompleted(it, true)
            lastTask = it.title
            if (repo.taskById(it.id)?.completed == true) "\"${it.title}\" mudinjiduchu nu mark pannitten."
            else "\"${it.title}\" mark panna mudiyala."
        } ?: "\"${intent["query"]}\" nu oru open task kidaikkala."
        IntentType.DELETE_TASK -> repo.findOpen(intent["query"]!!)?.let {
            repo.delete(it)
            lastTask = null
            if (repo.taskById(it.id) == null) "\"${it.title}\" delete pannitten." else "\"${it.title}\" delete aagala."
        } ?: "\"${intent["query"]}\" nu oru open task kidaikkala."
        IntentType.SET_ALARM -> phone.setAlarm(intent["hour"]!!.toInt(), (intent["minute"] ?: "0").toInt(), intent["label"] ?: "MyLife")
        IntentType.FLASHLIGHT -> phone.setFlashlight(intent["state"] == "on")
        IntentType.VOLUME -> phone.adjustVolume(intent["direction"]!!)
        IntentType.OPEN_APP -> phone.openApp(intent["app"]!!)
        IntentType.OPEN_SETTINGS -> phone.openSettings(intent["page"]!!)
        IntentType.DIAL -> phone.openDialer(intent["number"]!!)
        IntentType.PLAY_MEDIA -> phone.playMedia(intent["query"]!!, intent["app"] ?: "youtube")
        IntentType.ANSWER_CALL -> phone.answerCall()
        IntentType.REJECT_CALL -> phone.rejectCall()
        IntentType.TELL_TIME -> "Ippo time " + LocalDateTime.now(zone()).format(timeFmt) + "."
        IntentType.ERASE_ALL_DATA -> { repo.eraseEverything(); "Ella local data-vum azhichitten." }
        IntentType.CHAT -> intent["reply"].orEmpty()
        IntentType.CLARIFY -> intent["question"].orEmpty()
        IntentType.CONFIRM_YES, IntentType.CONFIRM_NO, IntentType.UNKNOWN -> "Mannikkavum, puriyala."
    }

    private fun speakList(tasks: List<TaskEntity>, scope: String): String {
        if (tasks.isEmpty()) return "Task edhuvum illa."
        val head = when (scope) {
            "today" -> "Inniki"
            "tomorrow" -> "Naalaiku"
            "week" -> "Indha vaaram"
            else -> "Motham"
        }
        return "$head ${tasks.size} task: " + tasks.take(10).joinToString(". ") { describe(it) }
    }

    private fun describe(t: TaskEntity): String =
        t.title + (t.dueAt?.let { " at " + Instant.ofEpochMilli(it).atZone(zone()).format(timeFmt) } ?: "")
}
