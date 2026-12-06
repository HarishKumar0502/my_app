package com.mylife.ai.nlu

/**
 * Turns Tamil, English and Tanglish (Tamil written in Latin letters) into one canonical
 * lower-case token stream, so the parser only needs to know one word per meaning.
 * Example: "Naalaiku kaalaila meeting task add pannu" -> "tomorrow morning meeting task add pannu"
 */
object TanglishNormalizer {

    private val canonical: Map<String, String> = buildMap {
        fun map(target: String, vararg variants: String) = variants.forEach { put(it, target) }

        map("tomorrow", "naalaiku", "nalaiku", "naalaikku", "nalaikku", "naalai", "nalai", "tmrw", "tomoro", "நாளைக்கு", "நாளை")
        map("dayaftertomorrow", "naalanniku", "nalanniku", "naalanikku", "நாளன்னைக்கு")
        map("today", "inniku", "inniki", "innaiku", "innaikku", "indru", "inaiku", "இன்னைக்கு", "இன்று")
        map("morning", "kaalaila", "kalaila", "kaalai", "kalai", "kaalaiyila", "காலை", "காலையில")
        map("afternoon", "madhiyam", "mathiyam", "madhiyanam", "மதியம்")
        map("evening", "saayangalam", "sayangalam", "saayankalam", "maalai", "malai", "சாயங்காலம்", "மாலை")
        map("night", "raathiri", "rathiri", "raatri", "iravu", "ராத்திரி", "இரவு")
        map("task", "tasks", "vela", "velai", "work-item", "டாஸ்க்", "வேலை")
        map("add", "sethu", "serthu", "saerthu", "podu-task", "create", "சேர்", "சேர்த்து", "ஆட்")
        map("pannu", "pannunga", "pannidu", "pannudu", "panu", "pannuga", "பண்ணு", "பண்ணுங்க")
        map("yes", "aama", "aamaa", "ama", "sari", "seri", "ok", "okay", "haan", "yeah", "yep", "confirm", "ஆமா", "சரி")
        map("no", "venam", "vendam", "vaendam", "illa", "illai", "cancel", "nope", "வேண்டாம்", "இல்ல")
        map("done", "mudinjiduchu", "mudinjuduchu", "mudichiten", "mudichitten", "completed", "complete", "finished", "முடிஞ்சிடுச்சு")
        map("delete", "remove", "azhi", "azhichidu", "neekku", "thookku", "அழி", "நீக்கு")
        map("open", "thora", "thoranthu", "thiranthu", "thira", "launch", "start", "திற")
        map("on", "podu", "potu", "poadu", "onn", "pottu", "போடு")
        map("off", "aanai", "anai", "anachidu", "aanaichidu", "niruthu", "நிறுத்து")
        map("increase", "koottu", "kootu", "athigam", "adhigam", "up", "louder", "கூட்டு")
        map("decrease", "korai", "kurai", "kammi", "kammiya", "down", "softer", "குறை")
        map("flashlight", "torch", "torchlight", "டார்ச்")
        map("volume", "sound", "saththam", "satham", "சத்தம்")
        map("important", "mukkiyam", "mukkiyamana", "urgent", "முக்கியம்")
        map("daily", "dhinamum", "dinamum", "everyday", "தினமும்")
        map("weekly", "vaaramvaaram", "வாரம்")
        map("summary", "surukkam", "சுருக்கம்")
        map("remind", "nyabagapaduthu", "gnabagapaduthu", "reminder", "ஞாபகப்படுத்து")
        map("show", "kaattu", "kaatu", "sollu", "list", "காட்டு")
        map("what", "enna", "என்ன")
        map("call", "phone", "கால்")
        map("alarm", "alaram", "அலாரம்")
        map("oclock", "manikku", "mani", "maniku", "மணிக்கு")
        map("settings", "setting", "செட்டிங்ஸ்")
        map("erase", "wipe", "clear")
        map("all", "ella", "ellam", "ellaam", "எல்லா")
    }

    fun normalize(input: String): String {
        val cleaned = input.lowercase()
            .replace(Regex("""[!?.,;"“”'’]"""), " ")
            .replace(Regex("""(\d)\s*:\s*(\d)"""), "$1:$2")
            .replace(Regex("""(\d)(am|pm|manikku|mani)\b"""), "$1 $2")
        return cleaned.split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .map { stripTamilSuffix(it) }
            .joinToString(" ") { canonical[it] ?: it }
    }

    /** Tanglish often glues "-ku"/"-la" to a word ("officeku", "phonela"); keep the stem when the stem is known. */
    private fun stripTamilSuffix(token: String): String {
        if (canonical.containsKey(token)) return token
        for (suffix in listOf("ukku", "kku", "ku", "la", "le")) {
            if (token.length > suffix.length + 2 && token.endsWith(suffix)) {
                val stem = token.removeSuffix(suffix)
                if (canonical.containsKey(stem)) return stem
            }
        }
        return token
    }
}
