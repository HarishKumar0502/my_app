package com.mylife.ai.assistant

import com.mylife.ai.data.TaskEntity
import com.mylife.ai.data.TaskRepository
import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.phone.PhoneActions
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

    override suspend fun execute(intent: AssistantIntent): String = when (intent.type) {
        IntentType.ADD_TASK -> {
            val due = intent["due"]?.let { LocalDateTime.parse(it).atZone(zone()).toInstant().toEpochMilli() }
            repo.add(
                TaskEntity(
                    title = intent["title"]!!,
                    category = intent["category"] ?: "personal",
                    priority = intent["priority"] ?: "normal",
                    repeat = intent["repeat"] ?: "none",
                    dueAt = due,
                )
            )
            "Task saved."
        }
        IntentType.LIST_TASKS -> speakList(repo.openTasksFor(intent["scope"] ?: "all"), intent["scope"] ?: "all")
        IntentType.DAILY_SUMMARY -> {
            val today = repo.openTasksFor("today")
            if (today.isEmpty()) "Inniki due aagura task edhuvum illa."
            else "Inniki ${today.size} task irukku. " + today.joinToString(". ") { describe(it) }
        }
        IntentType.COMPLETE_TASK -> repo.findOpen(intent["query"]!!)?.let {
            repo.setCompleted(it, true); "\"${it.title}\" mudinjiduchu nu mark pannitten."
        } ?: "\"${intent["query"]}\" nu oru open task kidaikkala."
        IntentType.DELETE_TASK -> repo.findOpen(intent["query"]!!)?.let {
            repo.delete(it); "\"${it.title}\" delete pannitten."
        } ?: "\"${intent["query"]}\" nu oru open task kidaikkala."
        IntentType.SET_ALARM -> phone.setAlarm(intent["hour"]!!.toInt(), (intent["minute"] ?: "0").toInt(), intent["label"] ?: "MyLife")
        IntentType.FLASHLIGHT -> phone.setFlashlight(intent["state"] == "on")
        IntentType.VOLUME -> phone.adjustVolume(intent["direction"]!!)
        IntentType.OPEN_APP -> phone.openApp(intent["app"]!!)
        IntentType.OPEN_SETTINGS -> phone.openSettings(intent["page"]!!)
        IntentType.DIAL -> phone.openDialer(intent["number"]!!)
        IntentType.PLAY_MEDIA -> phone.playMedia(intent["query"]!!, intent["app"] ?: "youtube")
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
