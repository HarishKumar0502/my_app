package com.mylife.ai.nlu

/**
 * Turns Tamil, English and Tanglish (Tamil written in Latin letters) into one canonical
 * lower-case token stream, so the parser only needs to know one word per meaning.
 * Example: "Naalaiku kaalaila meeting task add pannu" -> "tomorrow morning meeting task add pannu"
 */
object TanglishNormalizer {

    private val canonical: Map<String, String> = buildMap {
        fun map(target: String, vararg variants: String) = variants.forEach { put(it, target) }

        map("tomorrow", "naalaiku", "nalaiku", "naalaikku", "nalaikku", "naalai", "nalai", "tmrw", "tomoro", "நாளைக்கு", "நாளை", "டுமாரோ")
        map("dayaftertomorrow", "naalanniku", "nalanniku", "naalanikku", "நாளன்னைக்கு")
        map("today", "inniku", "inniki", "innaiku", "innaikku", "indru", "inaiku", "இன்னைக்கு", "இன்னிக்கு", "இன்று", "டுடே")
        map("morning", "kaalaila", "kalaila", "kaalai", "kalai", "kaalaiyila", "காலை", "காலையில", "காலைல", "மார்னிங்")
        map("afternoon", "madhiyam", "mathiyam", "madhiyanam", "மதியம்")
        map("evening", "saayangalam", "sayangalam", "saayankalam", "maalai", "malai", "சாயங்காலம்", "மாலை", "ஈவினிங்")
        map("night", "raathiri", "rathiri", "raatri", "iravu", "ராத்திரி", "இரவு", "நைட்")
        map("task", "tasks", "vela", "velai", "work-item", "டாஸ்க்", "டாஸ்க்ஸ்", "வேலை")
        map("add", "sethu", "serthu", "saerthu", "podu-task", "create", "சேர்", "சேர்த்து", "ஆட்")
        map("pannu", "pannunga", "pannidu", "pannudu", "panu", "pannuga", "பண்ணு", "பண்ணுங்க", "பண்ணிடு", "பண்ணுடா")
        map("yes", "aama", "aamaa", "ama", "sari", "seri", "ok", "okay", "haan", "yeah", "yep", "confirm",
            "ஆமா", "ஆமாம்", "சரி", "ஓகே", "எஸ்")
        map("no", "venam", "vendam", "vaendam", "illa", "illai", "cancel", "nope", "வேண்டாம்", "வேணாம்", "இல்ல", "நோ", "கேன்சல்")
        map("done", "mudinjiduchu", "mudinjuduchu", "mudichiten", "mudichitten", "completed", "complete", "finished",
            "முடிஞ்சிடுச்சு", "முடிஞ்சுது", "முடிச்சிட்டேன்")
        map("delete", "remove", "azhi", "azhichidu", "neekku", "thookku", "அழி", "நீக்கு", "டிலீட்")
        map("open", "thora", "thoranthu", "thiranthu", "thira", "launch", "start", "திற", "திறந்து", "ஓபன்")
        map("on", "podu", "potu", "poadu", "onn", "pottu", "podunga", "போடு", "போட்டு", "போடுங்க", "ஆன்")
        map("off", "aanai", "anai", "anachidu", "aanaichidu", "niruthu", "நிறுத்து", "அணை", "ஆஃப்", "ஆப்")
        map("increase", "koottu", "kootu", "athigam", "adhigam", "up", "louder", "கூட்டு", "அதிகம்")
        map("decrease", "korai", "kurai", "kammi", "kammiya", "down", "softer", "குறை", "கம்மி", "குறைச்சு")
        map("flashlight", "torch", "torchlight", "டார்ச்", "டார்ச்லைட்", "ஃப்ளாஷ்லைட்")
        map("volume", "sound", "saththam", "satham", "சத்தம்", "வால்யூம்", "சவுண்ட்")
        map("important", "mukkiyam", "mukkiyamana", "urgent", "முக்கியம்", "முக்கியமான")
        map("daily", "dhinamum", "dinamum", "everyday", "தினமும்", "டெய்லி")
        map("weekly", "vaaramvaaram", "வாரம்")
        map("summary", "surukkam", "சுருக்கம்", "சம்மரி")
        map("remind", "nyabagapaduthu", "gnabagapaduthu", "reminder", "ஞாபகப்படுத்து", "ரிமைண்ட்", "ரிமைண்டர்")
        map("show", "kaattu", "kaatu", "sollu", "list", "காட்டு", "சொல்லு", "சொல்லுங்க")
        map("what", "enna", "yenna", "என்ன")
        map("call", "phone", "கால்", "போன்")
        map("alarm", "alaram", "அலாரம்", "ezhuppu", "ezhupu", "eluppu", "elupu", "ezhupi", "ezhuppunga", "எழுப்பு", "எழுப்புங்க", "எழுப்பி")
        map("oclock", "manikku", "mani", "maniku", "மணிக்கு", "மணி")
        map("settings", "setting", "செட்டிங்ஸ்", "செட்டிங்")
        map("erase", "wipe", "clear")
        map("all", "ella", "ellam", "ellaam", "எல்லா", "எல்லாம்")
        // Media: "YouTube-la Anirudh paatu podu", "யூடியூப்ல விஜய் சாங் போடு"
        map("play", "plays", "playing", "pley", "பிளே", "ப்ளே")
        map("song", "songs", "paatu", "pattu", "paattu", "paadal", "padal", "paatta", "பாட்டு", "பாடல்", "பாட்ட", "சாங்", "சாங்ஸ்")
        map("youtube", "you-tube", "utube", "yt", "யூடியூப்", "யுடியூப்", "யூட்யூப்", "யூடியூப்பு")
        map("spotify", "ஸ்பாட்டிஃபை", "ஸ்பாட்டிபை")
        map("music", "மியூசிக்")
        map("whatsapp", "வாட்ஸ்அப்", "வாட்ஸப்")
        map("time", "neram", "nearam", "டைம்", "நேரம்")
        map("now", "ippo", "ippa", "ipo", "இப்போ", "இப்ப")
        map("friday", "fryday", "ஃபிரைடே", "பிரைடே", "ஃப்ரைடே")
        map("hey", "hi", "hai", "ஹே", "ஹாய்")
        map("mother", "amma", "ammaa", "mom", "mummy", "அம்மா")
        map("father", "appa", "dad", "daddy", "அப்பா")
        map("little", "konjam", "konja", "கொஞ்சம்")

        // English words that a Tamil recognizer writes in Tamil script: turn them back into English,
        // so app names and search words are not "translated" ("லேட்டஸ்ட் தமிழ் சாங்ஸ்" -> "latest tamil song").
        map("latest", "லேட்டஸ்ட்")
        map("new", "நியூ")
        map("hits", "ஹிட்ஸ்", "ஹிட்")
        map("melody", "மெலடி", "மெலோடி")
        map("tamil", "தமிழ்")
        map("english", "இங்கிலீஷ்")
        map("video", "வீடியோ")
        map("college", "காலேஜ்")
        map("office", "ஆபீஸ்", "ஆஃபீஸ்")
        map("meeting", "மீட்டிங்")
        map("gym", "ஜிம்")
        map("instagram", "இன்ஸ்டாகிராம்", "இன்ஸ்டா")
        map("telegram", "டெலிகிராம்")
        map("gmail", "ஜிமெயில்")
        map("chrome", "குரோம்")
        map("camera", "கேமரா")
        map("maps", "மேப்ஸ்", "மேப்")
        map("calculator", "கால்குலேட்டர்")
        map("set", "செட்")
    }

    fun normalize(input: String): String {
        val cleaned = input.lowercase()
            .replace("wi-fi", "wifi")
            .replace(Regex("""[!?.,;"“”'’\-]"""), " ")
            .replace(Regex("""(\d)\s*:\s*(\d)"""), "$1:$2")
            .replace(Regex("""(\d)(am|pm|manikku|mani)\b"""), "$1 $2")
        return cleaned.split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .map { stripTamilSuffix(it) }
            .joinToString(" ") { canonical[it] ?: it }
    }

    /**
     * Tanglish often glues "-ku"/"-la" to a word ("officeku", "phonela"), and Tamil script does the same
     * ("யூடியூப்ல", "நாளைக்கு"). Keep the stem only when the stem is a known word.
     */
    private fun stripTamilSuffix(token: String): String {
        if (canonical.containsKey(token)) return token
        for (suffix in suffixes) {
            if (token.length > suffix.length + 1 && token.endsWith(suffix)) {
                val stem = token.removeSuffix(suffix)
                if (canonical.containsKey(stem)) return stem
            }
        }
        return token
    }

    private val suffixes = listOf(
        "ukku", "kku", "ku", "la", "le", "ula",
        "ுக்கு", "க்கு", "கு", "ில்", "ிலே", "ில", "ல்ல", "ல", "லே", "ல்", "ை", "ுல", "ு",
    )
}
