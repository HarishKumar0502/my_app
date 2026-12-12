package com.mylife.ai.nlu

/**
 * The only actions Friday can ever perform. Anything a parser or a local LLM produces
 * must map onto one of these types and pass [IntentValidator]; nothing else is executed.
 */
enum class IntentType(val wireName: String, val allowedParams: Set<String>, val needsConfirmation: Boolean) {
    ADD_TASK("add_task", setOf("title", "due", "priority", "category", "repeat", "when_text"), true),
    LIST_TASKS("list_tasks", setOf("scope"), false),
    COMPLETE_TASK("complete_task", setOf("query"), false),
    DELETE_TASK("delete_task", setOf("query"), true),
    DAILY_SUMMARY("daily_summary", emptySet(), false),
    SET_ALARM("set_alarm", setOf("hour", "minute", "label"), true),
    FLASHLIGHT("flashlight", setOf("state"), false),
    VOLUME("volume", setOf("direction"), false),
    OPEN_APP("open_app", setOf("app"), false),
    OPEN_SETTINGS("open_settings", setOf("page"), false),
    DIAL("dial", setOf("number"), true),
    PLAY_MEDIA("play_media", setOf("query", "app"), false),
    TELL_TIME("tell_time", emptySet(), false),
    /** Answer / decline the ringing call (Android permission ANSWER_PHONE_CALLS). Never places calls. */
    ANSWER_CALL("answer_call", emptySet(), false),
    REJECT_CALL("reject_call", emptySet(), false),
    /** Saves a note only because the user explicitly asked ("idha note pannu: ..."). source = voice | call. */
    SAVE_NOTE("save_note", setOf("text", "source"), false),
    /** Reads back saved notes that contain the query words. */
    FIND_NOTES("find_notes", setOf("query"), false),
    /** Reads back the most recent saved notes. */
    LIST_NOTES("list_notes", emptySet(), false),
    /** Spoken-only answer from the local AI. Never executes anything. */
    CHAT("chat", setOf("reply"), false),
    /** Friday did not get enough detail and asks a question instead of guessing. Never executes anything. */
    CLARIFY("clarify", setOf("question"), false),
    ERASE_ALL_DATA("erase_all_data", emptySet(), true),
    CONFIRM_YES("confirm_yes", emptySet(), false),
    CONFIRM_NO("confirm_no", emptySet(), false),
    UNKNOWN("unknown", setOf("text"), false);

    companion object {
        fun fromWire(name: String): IntentType? = entries.firstOrNull { it.wireName == name }
    }
}

data class AssistantIntent(val type: IntentType, val params: Map<String, String> = emptyMap()) {
    operator fun get(key: String): String? = params[key]
}

object Allowed {
    val settingsPages = setOf("main", "wifi", "bluetooth", "display", "sound", "battery", "location", "notifications", "apps")
    val volumeDirections = setOf("up", "down", "mute")
    val flashlightStates = setOf("on", "off")
    val priorities = setOf("low", "normal", "high")
    val categories = setOf("personal", "work", "health", "finance", "shopping")
    val repeats = setOf("none", "daily", "weekly")
    val listScopes = setOf("today", "tomorrow", "all", "week")
    val mediaApps = setOf("youtube", "youtube_music", "spotify")
    val noteSources = setOf("voice", "call")
}
