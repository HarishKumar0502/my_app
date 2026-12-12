package com.mylife.ai.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteSearchTest {
    private val notes = listOf( // newest first, as the database returns them
        "wifi password is on the router sticker",
        "milk vaanganum",
        "bike level 2-la park pannirukken",
        "old wifi password was changed",
    )

    @Test fun findsByWordsBestFirst() {
        assertEquals(listOf("wifi password is on the router sticker", "old wifi password was changed"),
            NoteSearch.rank(notes, { it }, "wifi password"))
        assertEquals(listOf("milk vaanganum"), NoteSearch.rank(notes, { it }, "milk"))
    }

    @Test fun toleratesSmallSpellingDifferences() {
        assertEquals(listOf("bike level 2-la park pannirukken"), NoteSearch.rank(notes, { it }, "parking"))
        assertEquals("wifi password is on the router sticker", NoteSearch.rank(notes, { it }, "pasword").first())
    }

    @Test fun nothingMatches() {
        assertEquals(emptyList<String>(), NoteSearch.rank(notes, { it }, "doctor"))
    }
}
