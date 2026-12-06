package com.mylife.ai.asr

import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.RuleBasedIntentParser
import com.mylife.ai.nlu.TanglishNormalizer

/** One spoken test command with what Friday must understand from it. */
data class TestCommand(
    val id: Int,
    val prompt: String,
    val expectedType: IntentType,
    /** Params that must match after normalization (lower case). */
    val expectedParams: Map<String, String> = emptyMap(),
    /** English words that must survive recognition (app names, technical terms). */
    val keepWords: List<String> = emptyList(),
)

/** The 10 commands from the voice-engine spec. */
object AsrTestSuite {
    val commands = listOf(
        TestCommand(1, "Friday, YouTube la Anirudh song podu.", IntentType.PLAY_MEDIA, mapOf("app" to "youtube"), listOf("youtube")),
        TestCommand(2, "Friday, Spotify open pannu.", IntentType.OPEN_APP, mapOf("app" to "spotify"), listOf("spotify")),
        TestCommand(3, "Friday, naalaikku morning 6 manikku ennai ezhuppu.", IntentType.SET_ALARM, mapOf("hour" to "6")),
        TestCommand(4, "Friday, inniku enna tasks irukku?", IntentType.LIST_TASKS, mapOf("scope" to "today")),
        TestCommand(5, "Friday, enakku oru reminder set pannu.", IntentType.CLARIFY),
        TestCommand(6, "Friday, flashlight on pannu.", IntentType.FLASHLIGHT, mapOf("state" to "on")),
        TestCommand(7, "Friday, call my mother.", IntentType.CLARIFY),
        TestCommand(8, "Friday, tomorrow college poganum nu remind pannu.", IntentType.ADD_TASK, emptyMap(), listOf("college")),
        TestCommand(9, "Friday, YouTube-la latest Tamil songs play pannu.", IntentType.PLAY_MEDIA, mapOf("app" to "youtube"), listOf("youtube")),
        TestCommand(10, "Friday, volume konjam kammi pannu.", IntentType.VOLUME, mapOf("direction" to "down")),
    )

    private val parser = RuleBasedIntentParser()

    /** Did Friday understand the transcript the way the command intended? */
    fun score(command: TestCommand, transcript: String): Score {
        val intent: AssistantIntent = parser.parse(transcript)
        val intentOk = intent.type == command.expectedType &&
            command.expectedParams.all { (k, v) -> intent[k]?.lowercase() == v }
        val normalized = TanglishNormalizer.normalize(transcript).split(" ").toSet()
        val keptAll = command.keepWords.all { it in normalized }
        return Score(intentOk, keptAll, intent.type.wireName + if (intent.params.isEmpty()) "" else " " + intent.params)
    }
}

data class Score(val intentCorrect: Boolean, val englishWordsKept: Boolean, val parsed: String)
