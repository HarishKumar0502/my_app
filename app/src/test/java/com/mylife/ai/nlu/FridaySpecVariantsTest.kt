package com.mylife.ai.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** Command variants from the Friday spec: different word order, wake word or not, Tanglish verb endings, misheard words. */
class FridaySpecVariantsTest {
    private val parser = RuleBasedIntentParser { LocalDateTime.of(2026, 12, 6, 18, 0) }

    private fun check(text: String, type: IntentType, vararg params: Pair<String, String>) {
        val i = parser.parse(text)
        assertEquals(text, type, i.type)
        params.forEach { (k, v) -> assertEquals("$text [$k]", v, i[k]) }
    }

    @Test fun openYoutubeAllForms() {
        listOf("Open YouTube.", "Friday, open YouTube.", "YouTube open pannunga.", "Friday YouTube open pannu", "hey friday youtube thora")
            .forEach { check(it, IntentType.OPEN_APP, "app" to "youtube") }
    }

    @Test fun misheardCommandWordsAreCorrected() {
        check("yutube la anirudh song podu", IntentType.PLAY_MEDIA, "app" to "youtube", "query" to "anirudh song")
        check("flashlite on pannu", IntentType.FLASHLIGHT, "state" to "on")
        check("volum kammi pannu", IntentType.VOLUME, "direction" to "down")
        check("tommorow morning meeting task add pannu", IntentType.ADD_TASK, "title" to "meeting", "due" to "2026-12-07T09:00")
    }

    @Test fun fuzzyDoesNotRewriteOrdinaryWords() {
        // Short words and names are left alone.
        assertEquals("anirudh song", TanglishNormalizer.normalize("anirudh paatu"))
        assertEquals("hair cut", TanglishNormalizer.normalize("hair cut"))
        assertEquals("song rewind pannu", TanglishNormalizer.normalize("song rewind pannu"))
        assertEquals("remainder", TanglishNormalizer.normalize("remainder"))
        assertEquals(IntentType.PLAY_MEDIA, RuleBasedIntentParser().parse("song rewind pannu").type)
    }

    @Test fun answerAndDeclineCalls() {
        check("Friday call edu", IntentType.ANSWER_CALL)
        check("call attend pannu", IntentType.ANSWER_CALL)
        check("answer the call", IntentType.ANSWER_CALL)
        check("call cut pannu", IntentType.REJECT_CALL)
        check("reject the call", IntentType.REJECT_CALL)
        check("call 9876543210", IntentType.DIAL, "number" to "9876543210")
        check("naalaiku hair cut remind pannu", IntentType.ADD_TASK, "title" to "hair cut")
    }

    @Test fun timesWithColonsStillWork() {
        check("alarm 6:30 am vei", IntentType.SET_ALARM, "hour" to "6", "minute" to "30")
    }

    @Test fun appMatcherFindsInstalledApps() {
        val apps = listOf(
            "com.whatsapp" to "WhatsApp", "com.instagram.android" to "Instagram", "com.google.android.youtube" to "YouTube",
            "com.android.chrome" to "Chrome", "com.phonepe.app" to "PhonePe", "com.google.android.apps.maps" to "Maps",
        )
        assertEquals("com.whatsapp", AppMatcher.best("whats app", apps))
        assertEquals("com.whatsapp", AppMatcher.best("whatsap", apps))
        assertEquals("com.instagram.android", AppMatcher.best("insta", apps))
        assertEquals("com.google.android.youtube", AppMatcher.best("you tube", apps))
        assertEquals("com.phonepe.app", AppMatcher.best("phone pay", apps))
        assertEquals("com.android.chrome", AppMatcher.best("chrome app", apps))
        assertNull(AppMatcher.best("netflix", apps))
    }

    @Test fun fuzzyDistance() {
        assertEquals(1, Fuzzy.distance("yutube", "youtube"))
        assertEquals(0, Fuzzy.distance("alarm", "alarm"))
        assertNull(Fuzzy.closest("cat", listOf("car")))
    }
}
