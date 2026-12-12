package com.mylife.ai.data

import com.mylife.ai.nlu.Fuzzy
import com.mylife.ai.nlu.TanglishNormalizer

/**
 * Offline note search for "milk pathi note thedu": every query word that appears in a note (exactly, or one
 * letter off for longer words) scores a point; the best-scoring, newest notes come first.
 */
object NoteSearch {
    fun <T> rank(items: List<T>, text: (T) -> String, query: String, limit: Int = 5): List<T> {
        val wanted = TanglishNormalizer.normalize(query).split(" ").filter { it.length >= 2 }.distinct()
        if (wanted.isEmpty()) return emptyList()
        return items.asSequence()
            .mapIndexed { index, item ->
                val words = TanglishNormalizer.normalize(text(item)).split(" ").filter { it.isNotBlank() }
                val score = wanted.count { w -> words.any { it == w || it.startsWith(w) || (it.length >= 4 && w.startsWith(it)) || matchesFuzzily(w, it) } }
                Triple(item, score, index)
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<T, Int, Int>> { it.second }.thenBy { it.third })
            .take(limit)
            .map { it.first }
            .toList()
    }

    private fun matchesFuzzily(a: String, b: String): Boolean {
        val edits = Fuzzy.allowedEdits(minOf(a.length, b.length))
        return edits > 0 && Fuzzy.distance(a, b, edits) <= edits
    }
}
