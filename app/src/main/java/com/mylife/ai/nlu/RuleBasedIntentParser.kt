package com.mylife.ai.nlu

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Fast, deterministic, fully offline parser for the common commands.
 * It runs before (and independently of) the local LLM, so basic use works even with no model installed.
 */
class RuleBasedIntentParser(private val clock: () -> LocalDateTime = { LocalDateTime.now() }) {

    fun parse(utterance: String): AssistantIntent {
        val text = TanglishNormalizer.normalize(utterance)
        val tokens = text.split(" ").filter { it.isNotBlank() }
        val has = { word: String -> word in tokens }

        if (tokens.isEmpty()) return unknown(utterance)

        // Short yes/no replies ("aama", "sari pannu", "venam")
        if (tokens.size <= 3 && has("yes") && !has("no")) return AssistantIntent(IntentType.CONFIRM_YES)
        if (tokens.size <= 3 && has("no")) return AssistantIntent(IntentType.CONFIRM_NO)

        if (has("erase") && (has("all") || tokens.contains("data"))) return AssistantIntent(IntentType.ERASE_ALL_DATA)

        // Notes are saved only when the user says "note" (never from ordinary conversation). "remind" means a task.
        if (has("note") && !has("remind")) return parseNote(utterance, tokens)

        if (has("flashlight")) {
            val state = when {
                has("off") -> "off"
                else -> "on"
            }
            return AssistantIntent(IntentType.FLASHLIGHT, mapOf("state" to state))
        }

        if (has("volume")) {
            val dir = when {
                has("mute") -> "mute"
                has("decrease") -> "down"
                else -> "up"
            }
            return AssistantIntent(IntentType.VOLUME, mapOf("direction" to dir))
        }

        if (wantsMedia(tokens)) return buildPlayMedia(tokens)

        if (has("time") && !has("remind") && !has("task") && !has("alarm") &&
            (has("what") || has("now") || tokens.size <= 3)
        ) return AssistantIntent(IntentType.TELL_TIME)

        if (has("alarm")) {
            val time = extractTime(text)
            if (time != null) {
                return AssistantIntent(
                    IntentType.SET_ALARM,
                    mapOf("hour" to time.hour.toString(), "minute" to time.minute.toString(), "label" to "Friday alarm")
                )
            }
        }

        if (has("call")) {
            // "call edu", "call attend pannu", "answer the call" / "call cut pannu", "reject the call"
            val raw = TanglishNormalizer.words(utterance)
            if (raw.any { it in rejectWords }) return AssistantIntent(IntentType.REJECT_CALL)
            if (raw.any { it in answerWords }) return AssistantIntent(IntentType.ANSWER_CALL)
            val number = Regex("""\+?\d[\d ]{5,14}\d""").find(text)?.value?.replace(" ", "")
            if (number != null) return AssistantIntent(IntentType.DIAL, mapOf("number" to number))
            val who = tokens.filterNot { it in fillerWords || it == "call" || it == "my" }.joinToString(" ")
            return clarify(
                if (who.isNotBlank()) "Contacts-la irundhu \"$who\"-ku call panna innum mudiyadhu. Number-a sollunga, dialer-la open panren."
                else "Yaarukku call pannanum? Number-a sollunga."
            )
        }

        if (has("settings")) {
            val page = Allowed.settingsPages.firstOrNull { it != "main" && has(it) }
                ?: if (has("wi-fi") || has("internet")) "wifi" else "main"
            return AssistantIntent(IntentType.OPEN_SETTINGS, mapOf("page" to page))
        }

        if (has("summary") || (has("today") && (has("plan") || has("schedule")))) {
            return AssistantIntent(IntentType.DAILY_SUMMARY)
        }

        if (has("task") && (has("show") || has("what")) && !has("add")) {
            val scope = when {
                has("tomorrow") -> "tomorrow"
                has("today") -> "today"
                has("weekly") || has("week") -> "week"
                else -> "all"
            }
            return AssistantIntent(IntentType.LIST_TASKS, mapOf("scope" to scope))
        }

        if (has("done")) {
            val query = titleFrom(tokens)
            if (query.isNotBlank()) return AssistantIntent(IntentType.COMPLETE_TASK, mapOf("query" to query))
        }

        if (has("delete")) {
            val query = titleFrom(tokens)
            if (query.isNotBlank()) return AssistantIntent(IntentType.DELETE_TASK, mapOf("query" to query))
        }

        val wantsTask = has("remind") || (has("task") && (has("add") || has("on") || has("pannu")))
        if (wantsTask) return buildAddTask(text, tokens)
            ?: clarify("Edhukku reminder vekkanum, eppo? Udhaaranam: \"naalaiku 9 manikku college remind pannu\".")

        if (has("open")) {
            val app = tokens.filterNot { it in fillerWords || it == "open" }.joinToString(" ")
            if (app.isNotBlank()) return AssistantIntent(IntentType.OPEN_APP, mapOf("app" to app))
        }

        return unknown(utterance)
    }

    /**
     * "idha note pannu: bike level 2-la park pannirukken" / "milk vaanganum nu note pannu" / "take a note buy a pen"
     * save a note in the user's own words. "en notes kaattu" lists them, "milk pathi note thedu" searches them.
     * "call note: ..." saves it as a call note.
     */
    private fun parseNote(utterance: String, tokens: List<String>): AssistantIntent {
        val has = { w: String -> w in tokens }
        val hasColon = Regex("""(?<!\d):|:(?!\d)""").containsMatchIn(utterance)
        if (!hasColon && (has("show") || has("what") || has("find"))) {
            val query = tokens.filterNot { it in noteReadFiller }.joinToString(" ")
            return if (query.isBlank()) AssistantIntent(IntentType.LIST_NOTES)
            else AssistantIntent(IntentType.FIND_NOTES, mapOf("query" to query.take(120)))
        }
        val noteAt = tokens.indexOf("note")
        val isCallNote = noteAt > 0 && tokens[noteAt - 1] == "call"
        val source = if (isCallNote) "call" else "voice"
        val text = if (hasColon) {
            utterance.substring(Regex("""(?<!\d):|:(?!\d)""").find(utterance)!!.range.last + 1).trim()
        } else {
            val words = TanglishNormalizer.words(utterance)
            val strip = { i: Int -> tokens[i] in noteCommandWords || (isCallNote && i == noteAt - 1) }
            var start = 0
            var end = tokens.size
            while (start < end && strip(start)) start++
            while (end > start && strip(end - 1)) end--
            if (words.size == tokens.size) words.subList(start, end).joinToString(" ")
            else tokens.subList(start, end).joinToString(" ")
        }
        if (text.isBlank()) return clarify(NOTE_QUESTION)
        return AssistantIntent(IntentType.SAVE_NOTE, mapOf("text" to text.take(600), "source" to source))
    }

    /** "youtube la anirudh song podu", "play arabic kuthu", "spotify la melody songs play pannu" */
    private fun wantsMedia(tokens: List<String>): Boolean {
        val has = { w: String -> w in tokens }
        val onlyOpening = has("open") && !has("play") && !has("song")
        if (onlyOpening) return false
        return has("play") ||
            (has("song") && (has("on") || has("youtube") || has("spotify") || has("pannu") || tokens.size <= 3)) ||
            ((has("youtube") || has("spotify")) && has("on"))
    }

    private fun buildPlayMedia(tokens: List<String>): AssistantIntent {
        val app = when {
            "spotify" in tokens -> "spotify"
            "youtube" in tokens && "music" in tokens -> "youtube_music"
            else -> "youtube"
        }
        val dropForApp = if (app == "youtube_music") setOf("music") else emptySet()
        var query = tokens
            .filterNot { it in mediaFiller || it in dropForApp }
            .joinToString(" ")
            .trim()
        if (query.isBlank() || query == "song") query = "tamil hit songs"
        return AssistantIntent(IntentType.PLAY_MEDIA, mapOf("query" to query.take(120), "app" to app))
    }

    private fun buildAddTask(text: String, tokens: List<String>): AssistantIntent? {
        val title = titleFrom(tokens)
        if (title.isBlank()) return null
        val now = clock()
        val date: LocalDate? = when {
            "dayaftertomorrow" in tokens -> now.toLocalDate().plusDays(2)
            "tomorrow" in tokens -> now.toLocalDate().plusDays(1)
            "today" in tokens -> now.toLocalDate()
            else -> null
        }
        val period = periods.firstOrNull { it in tokens }
        var time = extractTime(text)
        if (time == null && period != null) time = defaultTimeFor(period)
        val due: LocalDateTime? = when {
            date != null -> date.atTime(time ?: LocalTime.of(9, 0))
            time != null -> {
                val todayAt = now.toLocalDate().atTime(time)
                if (todayAt.isAfter(now)) todayAt else todayAt.plusDays(1)
            }
            else -> null
        }
        val whenText = listOfNotNull(
            when {
                "dayaftertomorrow" in tokens -> "Day after tomorrow"
                "tomorrow" in tokens -> "Tomorrow"
                "today" in tokens -> "Today"
                else -> null
            },
            period
        ).joinToString(" ")

        val params = mutableMapOf(
            "title" to title,
            "priority" to if ("important" in tokens) "high" else "normal",
            "category" to categoryFor(tokens),
            "repeat" to when {
                "daily" in tokens -> "daily"
                "weekly" in tokens -> "weekly"
                else -> "none"
            }
        )
        if (due != null) params["due"] = due.withSecond(0).withNano(0).toString()
        if (whenText.isNotBlank()) params["when_text"] = whenText
        return AssistantIntent(IntentType.ADD_TASK, params)
    }

    /** "5 oclock", "at 5:30", "7 pm", "6 manikku evening" -> LocalTime. Bare numbers are ignored. */
    fun extractTime(normalized: String): LocalTime? {
        val m = Regex("""(?:\bat\s+)?\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|oclock)?\b""").findAll(normalized)
            .firstOrNull { it.groupValues[3].isNotEmpty() || normalized.contains("at ${it.groupValues[1]}") || it.groupValues[2].isNotEmpty() }
            ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        if (hour > 23 || minute > 59) return null
        val suffix = m.groupValues[3]
        val tokens = normalized.split(" ")
        when {
            suffix == "pm" && hour < 12 -> hour += 12
            suffix == "am" && hour == 12 -> hour = 0
            suffix != "am" && hour in 1..11 && ("evening" in tokens || "night" in tokens || "afternoon" in tokens) -> hour += 12
        }
        return LocalTime.of(hour, minute)
    }

    private fun defaultTimeFor(period: String): LocalTime = when (period) {
        "morning" -> LocalTime.of(9, 0)
        "afternoon" -> LocalTime.of(14, 0)
        "evening" -> LocalTime.of(18, 0)
        else -> LocalTime.of(20, 0)
    }

    private fun titleFrom(tokens: List<String>): String =
        tokens.filterNot { it in fillerWords || it in periods || it.matches(Regex("""\d{1,2}(:\d{2})?""")) }
            .joinToString(" ")
            .trim()

    private fun categoryFor(tokens: List<String>): String = when {
        tokens.any { it in setOf("meeting", "office", "client", "project", "report") } -> "work"
        tokens.any { it in setOf("medicine", "marunthu", "doctor", "hospital", "gym", "walk") } -> "health"
        tokens.any { it in setOf("bill", "pay", "emi", "rent", "bank") } -> "finance"
        tokens.any { it in setOf("buy", "vaangu", "shopping", "groceries", "market") } -> "shopping"
        else -> "personal"
    }

    private fun unknown(text: String) = AssistantIntent(IntentType.UNKNOWN, mapOf("text" to text.take(200)))

    private fun clarify(question: String) = AssistantIntent(IntentType.CLARIFY, mapOf("question" to question.take(200)))

    companion object {
        /** Asked when the user wants a note but did not say what. The controller saves the next sentence. */
        const val NOTE_QUESTION = "Enna note pannanum? Sollunga."

        private val answerWords = setOf(
            "edu", "eduu", "edunga", "eduda", "attend", "answer", "pick", "pickup", "lift", "எடு", "எடுங்க", "அட்டெண்ட்",
        )
        private val rejectWords = setOf(
            "cut", "reject", "decline", "disconnect", "kat", "கட்", "ரிஜெக்ட்",
        )
        private val noteCommandWords = setOf(
            "hey", "friday", "note", "save", "pannu", "take", "a", "this", "down", "write", "make", "new", "nu", "nnu",
            "endru", "please", "pls", "oru", "idha", "itha", "ithai", "idhai", "ithu", "idhu", "add", "on", "ah",
            "va", "da", "ji", "that", "it", "as", "in", "panni", "vei", "vai",
        )
        private val noteReadFiller = setOf(
            "note", "show", "what", "find", "about", "my", "all", "hey", "friday", "irukku", "iruku", "vechen",
            "vechirukken", "vechiruken", "pannu", "on", "la", "ku", "the", "a", "me", "for", "in", "save", "i", "did",
            "is", "are", "any", "en", "ennoda", "enoda", "naan", "please", "pls", "do", "have", "da", "ji", "that",
            "it", "saved", "edhavadhu", "ethavathu", "something", "of", "to", "call", "from", "le",
        )
        private val mediaFiller = setOf(
            "play", "on", "pannu", "youtube", "spotify", "open", "la", "le", "ku", "please", "pls", "hey", "friday",
            "oru", "a", "the", "me", "for", "da", "ji", "app", "search", "now", "that", "this", "andha", "intha",
            "venum", "vendum", "can", "you", "panna", "is", "in", "and", "find",
        )
        private val periods = listOf("morning", "afternoon", "evening", "night")
        private val fillerWords = setOf(
            "task", "add", "pannu", "do", "on", "please", "pls", "oru", "new", "a", "an", "the", "to", "for", "me",
            "remind", "at", "oclock", "am", "pm", "today", "tomorrow", "dayaftertomorrow", "important", "daily",
            "weekly", "done", "delete", "open", "app", "ah", "va", "da", "ji", "hey", "mylife", "friday", "my", "life",
            "venum", "vendum", "ku", "la", "that", "this", "andha", "intha", "anda", "inda", "set", "panna", "is",
            "enakku", "enaku", "ennai", "enna", "naan", "nu", "nnu", "endru", "little", "irukku", "iruku", "le"
        )
    }
}
