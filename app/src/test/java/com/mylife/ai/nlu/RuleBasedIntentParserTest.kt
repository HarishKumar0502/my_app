package com.mylife.ai.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class RuleBasedIntentParserTest {
    // Fixed "now": Sunday 6 Dec 2026, 18:00
    private val parser = RuleBasedIntentParser { LocalDateTime.of(2026, 12, 6, 18, 0) }

    @Test fun normalizerMapsTanglishAndTamil() {
        assertEquals("tomorrow morning meeting task add pannu", TanglishNormalizer.normalize("Naalaiku morning meeting task add pannu"))
        assertEquals("tomorrow morning", TanglishNormalizer.normalize("நாளைக்கு காலை"))
    }

    @Test fun specExampleAddsTomorrowMorningMeeting() {
        val i = parser.parse("Naalaiku morning meeting task add pannu")
        assertEquals(IntentType.ADD_TASK, i.type)
        assertEquals("meeting", i["title"])
        assertEquals("2026-12-07T09:00", i["due"])
        assertEquals("Tomorrow morning", i["when_text"])
        assertEquals("work", i["category"])
    }

    @Test fun englishTaskWithExplicitTime() {
        val i = parser.parse("Add task pay electricity bill tomorrow at 7 pm")
        assertEquals(IntentType.ADD_TASK, i.type)
        assertEquals("pay electricity bill", i["title"])
        assertEquals("2026-12-07T19:00", i["due"])
        assertEquals("finance", i["category"])
    }

    @Test fun tanglishEveningManikku() {
        val i = parser.parse("inniki saayangalam 6 manikku medicine remind pannu")
        assertEquals(IntentType.ADD_TASK, i.type)
        assertEquals("medicine", i["title"])
        assertEquals("2026-12-06T18:00", i["due"])
        assertEquals("health", i["category"])
    }

    @Test fun dailyImportantTask() {
        val i = parser.parse("dhinamum walk task add pannu mukkiyam")
        assertEquals("walk", i["title"])
        assertEquals("daily", i["repeat"])
        assertEquals("high", i["priority"])
        assertNull(i["due"])
    }

    @Test fun yesNoVariants() {
        listOf("yes", "Aama", "sari", "ok pannu").forEach { assertEquals(it, IntentType.CONFIRM_YES, parser.parse(it).type) }
        listOf("no", "venam", "cancel").forEach { assertEquals(it, IntentType.CONFIRM_NO, parser.parse(it).type) }
    }

    @Test fun phoneControls() {
        assertEquals(mapOf("state" to "on"), parser.parse("torch podu").params)
        assertEquals(mapOf("state" to "off"), parser.parse("flashlight off pannu").params)
        assertEquals(mapOf("direction" to "down"), parser.parse("volume kammi pannu").params)
        assertEquals(mapOf("direction" to "up"), parser.parse("sound koottu").params)
        assertEquals(IntentType.OPEN_APP, parser.parse("WhatsApp open pannu").type)
        assertEquals("whatsapp", parser.parse("WhatsApp open pannu")["app"])
        assertEquals("bluetooth", parser.parse("bluetooth settings open pannu")["page"])
    }

    @Test fun alarmAndDial() {
        val a = parser.parse("kaalaila 6 manikku alarm vei")
        assertEquals(IntentType.SET_ALARM, a.type)
        assertEquals("6", a["hour"])
        assertEquals(IntentType.DIAL, parser.parse("call 98765 43210").type)
        assertEquals(IntentType.CLARIFY, parser.parse("call amma").type) // contacts not supported yet: Friday asks for the number
    }

    @Test fun listCompleteDeleteSummary() {
        assertEquals("tomorrow", parser.parse("naalaiku enna task irukku")["scope"])
        assertEquals("meeting", parser.parse("meeting mudinjiduchu")["query"])
        assertEquals(IntentType.DELETE_TASK, parser.parse("meeting task delete pannu").type)
        assertEquals(IntentType.DAILY_SUMMARY, parser.parse("inniki summary sollu").type)
        assertEquals(IntentType.ERASE_ALL_DATA, parser.parse("erase all data").type)
    }

    @Test fun gibberishIsUnknown() {
        assertEquals(IntentType.UNKNOWN, parser.parse("blah blah").type)
    }

    @Test fun youtubeSongTanglish() {
        val i = parser.parse("Hey Friday YouTube la Anirudh song podu")
        assertEquals(IntentType.PLAY_MEDIA, i.type)
        assertEquals("anirudh song", i["query"])
        assertEquals("youtube", i["app"])
    }

    @Test fun youtubeSongTamilScript() {
        val i = parser.parse("யூடியூப்ல விஜய் பாட்டு போடு")
        assertEquals(IntentType.PLAY_MEDIA, i.type)
        assertEquals("விஜய் song", i["query"])
    }

    @Test fun playEnglishAndSpotify() {
        assertEquals("arabic kuthu", parser.parse("play arabic kuthu")["query"])
        val s = parser.parse("spotify la melody songs play pannu")
        assertEquals("spotify", s["app"])
        assertEquals("melody song", s["query"])
        assertEquals("tamil hit songs", parser.parse("paatu podu")["query"])
    }

    @Test fun openYoutubeIsStillOpenApp() {
        val i = parser.parse("youtube open pannu")
        assertEquals(IntentType.OPEN_APP, i.type)
        assertEquals("youtube", i["app"])
    }

    @Test fun tellTime() {
        assertEquals(IntentType.TELL_TIME, parser.parse("time enna").type)
        assertEquals(IntentType.TELL_TIME, parser.parse("ippo neram enna").type)
        assertEquals(IntentType.TELL_TIME, parser.parse("இப்போ டைம் என்ன").type)
    }

    @Test fun tamilScriptPhoneControls() {
        assertEquals(mapOf("state" to "on"), parser.parse("டார்ச் போடு").params)
        assertEquals(IntentType.CONFIRM_YES, parser.parse("ஆமாம்").type)
        assertEquals(IntentType.CONFIRM_NO, parser.parse("வேண்டாம்").type)
    }
}
