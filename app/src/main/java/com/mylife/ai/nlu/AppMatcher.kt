package com.mylife.ai.nlu

/**
 * Picks the installed app the user meant: exact label, then label containing the words, then a close spelling
 * ("whats up" -> WhatsApp, "insta" -> Instagram, "yutube" -> YouTube). Returns the package name or null.
 */
object AppMatcher {
    /** Spoken names that differ from the app's label. */
    private val aliases = mapOf(
        "insta" to "instagram", "fb" to "facebook", "yt" to "youtube", "gpay" to "googlepay",
        "whatsup" to "whatsapp", "watsapp" to "whatsapp", "playstore" to "playstore", "maps" to "maps",
        "camera" to "camera", "calculator" to "calculator", "phonepay" to "phonepe", "settings" to "settings",
    )

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** [apps] = (packageName, label) pairs of launchable apps. */
    fun best(spoken: String, apps: List<Pair<String, String>>): String? {
        val raw = key(spoken).removeSuffix("app")
        if (raw.isEmpty()) return null
        val wanted = aliases[raw] ?: raw
        val keyed = apps.map { it.first to key(it.second) }.filter { it.second.isNotEmpty() }
        keyed.firstOrNull { it.second == wanted }?.let { return it.first }
        // Label starts with / contains what was said ("chrome" -> "Chrome Beta", "pay" is too short to guess).
        if (wanted.length >= 3) {
            keyed.filter { it.second.startsWith(wanted) }.minByOrNull { it.second.length }?.let { return it.first }
            keyed.filter { it.second.contains(wanted) }.minByOrNull { it.second.length }?.let { return it.first }
            keyed.filter { it.second.length >= 4 && wanted.contains(it.second) }.maxByOrNull { it.second.length }?.let { return it.first }
        }
        val close = Fuzzy.closest(wanted, keyed.map { it.second }.toSet()) ?: return null
        return keyed.first { it.second == close }.first
    }
}
