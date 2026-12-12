package com.mylife.ai.nlu

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteParsingTest {
    private val parser = RuleBasedIntentParser()

    private fun check(text: String, type: IntentType, vararg params: Pair<String, String>) {
        val i = parser.parse(text)
        assertEquals(text, type, i.type)
        params.forEach { (k, v) -> assertEquals("$text [$k]", v, i[k]) }
    }

    @Test fun saveInTheUsersOwnWords() {
        check("Friday, note pannu: bike level 2-la park pannirukken", IntentType.SAVE_NOTE,
            "text" to "bike level 2-la park pannirukken", "source" to "voice")
        check("milk vaanganum nu note pannu", IntentType.SAVE_NOTE, "text" to "milk vaanganum")
        check("Take a note buy a pen for Ravi", IntentType.SAVE_NOTE, "text" to "buy a pen for ravi")
        check("idha note eduthuko wifi password router-la irukku", IntentType.SAVE_NOTE, "text" to "wifi password router la irukku")
        check("குறிப்பு எடுத்துக்கோ நாளைக்கு கரண்ட் பில்", IntentType.SAVE_NOTE, "text" to "நாளைக்கு கரண்ட் பில்")
    }

    @Test fun callNotes() {
        check("call note: customer wants 5 units by Monday", IntentType.SAVE_NOTE,
            "text" to "customer wants 5 units by Monday", "source" to "call")
        check("call note pannu Ravi will send the quote", IntentType.SAVE_NOTE, "text" to "ravi will send the quote", "source" to "call")
    }

    @Test fun readAndSearch() {
        check("en notes kaattu", IntentType.LIST_NOTES)
        check("enna note vechen", IntentType.LIST_NOTES)
        check("show my notes", IntentType.LIST_NOTES)
        check("milk pathi note thedu", IntentType.FIND_NOTES, "query" to "milk")
        check("find my note about wifi password", IntentType.FIND_NOTES, "query" to "wifi password")
    }

    @Test fun noteWithoutTextAsksWhat() {
        check("note pannu", IntentType.CLARIFY, "question" to RuleBasedIntentParser.NOTE_QUESTION)
        check("Friday take a note", IntentType.CLARIFY, "question" to RuleBasedIntentParser.NOTE_QUESTION)
    }

    @Test fun remindStaysATask() {
        check("naalaiku 9 manikku note book vaanga remind pannu", IntentType.ADD_TASK)
    }

    @Test fun noteValidation() {
        assertEquals(true, IntentValidator.parseJson("""{"intent":"save_note","params":{"text":"x","source":"call"}}""") is ValidationResult.Valid)
        assertEquals(true, IntentValidator.parseJson("""{"intent":"save_note","params":{"text":"x","source":"email"}}""") is ValidationResult.Invalid)
        assertEquals(true, IntentValidator.parseJson("""{"intent":"save_note","params":{}}""") is ValidationResult.Invalid)
    }
}
