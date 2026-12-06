package com.mylife.ai.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * The 10 sample commands from the voice-engine spec, as text. This checks the understanding half of the
 * pipeline (normalizer + intent parser) in two forms a recognizer can produce:
 * Latin Tanglish (English-India recognizer) and Tamil script (Tamil recognizer).
 * It does NOT measure speech recognition accuracy: that needs real recordings (in-app Recognition Test).
 */
class SpecCommandsTest {
    private val parser = RuleBasedIntentParser { LocalDateTime.of(2026, 12, 6, 18, 0) }

    private fun check(text: String, type: IntentType, vararg params: Pair<String, String>) {
        val i = parser.parse(text)
        assertEquals(text, type, i.type)
        params.forEach { (k, v) -> assertEquals("$text [$k]", v, i[k]) }
    }

    @Test fun c1_youtubeAnirudh() {
        check("Friday, YouTube la Anirudh song podu.", IntentType.PLAY_MEDIA, "app" to "youtube", "query" to "anirudh song")
        check("ஃபிரைடே, யூடியூப்ல அனிருத் சாங் போடு", IntentType.PLAY_MEDIA, "app" to "youtube", "query" to "அனிருத் song")
    }

    @Test fun c2_spotifyOpen() {
        check("Friday, Spotify open pannu.", IntentType.OPEN_APP, "app" to "spotify")
        check("ஃபிரைடே ஸ்பாட்டிஃபை ஓபன் பண்ணு", IntentType.OPEN_APP, "app" to "spotify")
    }

    @Test fun c3_wakeMeUpTomorrowSix() {
        check("Friday, naalaikku morning 6 manikku ennai ezhuppu.", IntentType.SET_ALARM, "hour" to "6", "minute" to "0")
        check("ஃபிரைடே நாளைக்கு மார்னிங் 6 மணிக்கு என்னை எழுப்பு", IntentType.SET_ALARM, "hour" to "6")
    }

    @Test fun c4_todaysTasks() {
        check("Friday, inniku enna tasks irukku?", IntentType.LIST_TASKS, "scope" to "today")
        check("ஃபிரைடே இன்னிக்கு என்ன டாஸ்க்ஸ் இருக்கு", IntentType.LIST_TASKS, "scope" to "today")
    }

    @Test fun c5_reminderWithoutDetailsAsksBack() {
        val i = parser.parse("Friday, enakku oru reminder set pannu.")
        assertEquals(IntentType.CLARIFY, i.type)
        assertTrue(i["question"]!!.contains("reminder"))
    }

    @Test fun c6_flashlightOn() {
        check("Friday, flashlight on pannu.", IntentType.FLASHLIGHT, "state" to "on")
        check("ஃபிரைடே ஃப்ளாஷ்லைட் ஆன் பண்ணு", IntentType.FLASHLIGHT, "state" to "on")
    }

    @Test fun c7_callMyMotherIsHonestAboutContacts() {
        val i = parser.parse("Friday, call my mother.")
        assertEquals(IntentType.CLARIFY, i.type)
        assertTrue(i["question"]!!.contains("mother"))
    }

    @Test fun c8_rememberCollegeTomorrow() {
        check(
            "Friday, tomorrow college poganum nu remind pannu.", IntentType.ADD_TASK,
            "title" to "college poganum", "due" to "2026-12-07T09:00",
        )
    }

    @Test fun c9_latestTamilSongs() {
        check("Friday, YouTube-la latest Tamil songs play pannu.", IntentType.PLAY_MEDIA, "app" to "youtube", "query" to "latest tamil song")
        check("யூடியூப்ல லேட்டஸ்ட் தமிழ் சாங்ஸ் ப்ளே பண்ணு", IntentType.PLAY_MEDIA, "query" to "latest tamil song")
    }

    @Test fun c10_volumeLittleDown() {
        check("Friday, volume konjam kammi pannu.", IntentType.VOLUME, "direction" to "down")
        check("ஃபிரைடே வால்யூம் கொஞ்சம் கம்மி பண்ணு", IntentType.VOLUME, "direction" to "down")
    }

    @Test fun englishAppNamesAreNeverTranslated() {
        assertEquals("youtube spotify whatsapp instagram", TanglishNormalizer.normalize("யூடியூப் ஸ்பாட்டிஃபை வாட்ஸ்அப் இன்ஸ்டாகிராம்"))
    }
}
