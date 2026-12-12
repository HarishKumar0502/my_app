package com.mylife.ai.nlu

/**
 * Small, dependency-free fuzzy matching for misheard words ("yutube", "flashlite", "whatsap").
 * Used by the normalizer for a fixed list of command words and by app launching for installed app names.
 */
object Fuzzy {

    /** Levenshtein edit distance, stopping early once it exceeds [limit]. */
    fun distance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return limit + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** How many edits a word of this length may have and still count as the same word. */
    fun allowedEdits(length: Int): Int = when {
        length < 5 -> 0
        length < 8 -> 1
        else -> 2
    }

    /**
     * The single closest candidate within the allowed edits, or null when there is none or when two
     * candidates are equally close (ambiguous: better to ask than to guess).
     */
    fun closest(word: String, candidates: Collection<String>): String? {
        val limit = allowedEdits(word.length)
        if (limit == 0) return null
        var best: String? = null
        var bestD = limit + 1
        var tie = false
        for (c in candidates) {
            val d = distance(word, c, limit)
            if (d < bestD) { best = c; bestD = d; tie = false } else if (d == bestD && d <= limit) tie = true
        }
        return if (bestD <= limit && !tie) best else null
    }
}
