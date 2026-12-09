package com.example.engine

/** Which script / language the sender is writing in. */
enum class ScriptStyle(val label: String) {
    BANGLA_UNICODE("Bangla (বাংলা)"),
    BANGLISH("Banglish (Romanized Bangla)"),
    ENGLISH("English"),
    MIXED_BN_EN("Mixed Bangla + English"),
    OTHER("Other language"),
    UNKNOWN("Unknown")
}

/** How the sender addresses the person they are writing to. */
enum class AddressCue { TUMI, APNI, TUI, NONE }

data class StyleProfile(
    val script: ScriptStyle,
    val addressCue: AddressCue,
    val emojiCount: Int,
    val usesCasualSpelling: Boolean,
    val usesPunctuation: Boolean,
    val allLowercase: Boolean,
    val averageWords: Int,
    val exampleCasualTokens: List<String>
)

/**
 * Lightweight, offline language & writing-style detector (no network, no model call).
 * Used to tell the AI exactly which script to answer in so Romanized Bangla is never silently
 * "translated" into Bengali Unicode (or the other way round).
 */
object LanguageStyleDetector {
    private val BANGLISH_TOKENS = setOf(
        "ami", "amar", "amake", "amra", "tumi", "tomar", "tumar", "tomake", "tmi", "tmr", "apni", "apnar", "apnake",
        "tui", "tor", "toke", "kemon", "kmn", "kmon", "acho", "aso", "achen", "achis", "aci", "achi", "asi", "ase",
        "ache", "nai", "nei", "ki", "kii", "keno", "kno", "kothay", "kotha", "koi", "kobe", "koto", "kon", "valo",
        "bhalo", "vlo", "hobe", "hoise", "hoyeche", "hoyche", "korbo", "korcho", "korso", "korchi", "korsi",
        "korchen", "jabo", "jaba", "jabe", "jaben", "jacchi", "jaitesi", "khaiso", "khaicho", "khaisi", "kheyecho",
        "bolo", "bolso", "bolchi", "bolsi", "dekho", "dekhso", "eta", "eita", "oita", "ota", "ekhon", "ekhn",
        "kal", "kalke", "aj", "ajke", "accha", "acha", "achha", "thik", "thikase", "bhai", "vai", "dost", "kisu",
        "kichu", "onek", "ektu", "shob", "sob", "keu", "kar", "gelo", "gese", "geche", "jao", "jaw", "asbo",
        "ashbo", "disi", "dichi", "dila", "dise", "nam", "naam", "mone", "rakho", "rakhba", "sotti", "shotti",
        "hmm", "na", "haa", "ha", "hae", "jani", "janina", "parbo", "pari", "parba", "chai", "lagbe", "lagche",
        "khub", "onekdin", "bari", "basay", "kaj", "pora", "porashona", "ghum", "ghumao", "khawa", "khaba",
        "college", "vabi", "bhabi", "jabi", "korbi", "re", "toh", "naki", "tai", "keu", "bujhso", "bujhla"
    )

    private val ENGLISH_HINTS = setOf(
        "the", "is", "are", "you", "your", "how", "what", "where", "when", "why", "i", "am", "and", "it", "this",
        "that", "with", "for", "have", "has", "will", "can", "do", "did", "going", "good", "fine", "thanks", "please"
    )

    private val CASUAL_SPELLINGS = setOf(
        "kmn", "vlo", "tmi", "tmr", "ki", "kno", "ekhn", "k", "r", "n", "u", "ur", "pls", "plz", "thx", "tnx",
        "aso", "asi", "ase", "jaw", "hae", "hmm", "ok", "okk", "acci", "kisu", "thikase", "achhi", "oki"
    )

    private val TUMI_CUES = Regex("(?i)(?<![a-z])(tumi|tomar|tumar|tomake|tumake|tmi|tmr|acho|aso|korcho|korso|jaba|khaiso|khaicho|bolo|dekho)(?![a-z])")
    private val APNI_CUES = Regex("(?i)(?<![a-z])(apni|apnar|apnake|achen|korchen|jaben|khaisen|khaychen|bolen|dekhen)(?![a-z])")
    private val TUI_CUES = Regex("(?i)(?<![a-z])(tui|tor|toke|achis|asis|korchis|korsis|jabi|khaisis|khaichis)(?![a-z])")
    private val BN_TUMI = Regex("(?<![\\p{L}\\p{M}])(তুমি|তোমার|তোমাকে|আছো|করছো|যাবা|খেয়েছো)(?![\\p{L}\\p{M}])")
    private val BN_APNI = Regex("(?<![\\p{L}\\p{M}])(আপনি|আপনার|আপনাকে|আছেন|করছেন|যাবেন)(?![\\p{L}\\p{M}])")
    private val BN_TUI = Regex("(?<![\\p{L}\\p{M}])(তুই|তোর|তোকে|আছিস|করছিস|যাবি)(?![\\p{L}\\p{M}])")
    private val WORD = Regex("[\\p{L}\\p{M}']+")

    fun isBanglaChar(c: Char): Boolean = c in 'ঀ'..'৿'

    fun isEmojiCodePoint(cp: Int): Boolean =
        cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x1F000..0x1F2FF || cp == 0x2764

    fun countEmoji(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isEmojiCodePoint(cp)) count++
            i += Character.charCount(cp)
        }
        return count
    }

    fun detect(messages: List<String>): StyleProfile {
        val text = messages.joinToString(" \n").trim()
        if (text.isBlank()) {
            return StyleProfile(ScriptStyle.UNKNOWN, AddressCue.NONE, 0, false, false, false, 0, emptyList())
        }
        var bangla = 0
        var latin = 0
        var otherLetters = 0
        for (c in text) {
            when {
                isBanglaChar(c) -> bangla++
                c in 'a'..'z' || c in 'A'..'Z' -> latin++
                c.isLetter() -> otherLetters++
            }
        }
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        val latinWords = words.filter { w -> w.all { it in 'a'..'z' || it == '\'' } }
        val banglishHits = latinWords.filter { it in BANGLISH_TOKENS }
        val englishHits = latinWords.filter { it in ENGLISH_HINTS }
        val letters = (bangla + latin + otherLetters).coerceAtLeast(1)

        val script = when {
            otherLetters > letters * 0.5 -> ScriptStyle.OTHER
            bangla >= letters * 0.85 -> ScriptStyle.BANGLA_UNICODE
            bangla > letters * 0.15 && latin > letters * 0.15 -> ScriptStyle.MIXED_BN_EN
            bangla > latin -> ScriptStyle.BANGLA_UNICODE
            latin == 0 -> ScriptStyle.UNKNOWN
            banglishHits.size >= 2 || (banglishHits.isNotEmpty() && banglishHits.size * 3 >= latinWords.size) ||
                (banglishHits.isNotEmpty() && englishHits.isEmpty()) -> ScriptStyle.BANGLISH
            else -> ScriptStyle.ENGLISH
        }

        val cue = when {
            TUI_CUES.containsMatchIn(text) || BN_TUI.containsMatchIn(text) -> AddressCue.TUI
            APNI_CUES.containsMatchIn(text) || BN_APNI.containsMatchIn(text) -> AddressCue.APNI
            TUMI_CUES.containsMatchIn(text) || BN_TUMI.containsMatchIn(text) -> AddressCue.TUMI
            else -> AddressCue.NONE
        }

        val casual = latinWords.filter { it in CASUAL_SPELLINGS }.distinct()
        val sentences = messages.filter { it.isNotBlank() }
        val avgWords = if (sentences.isEmpty()) 0 else sentences.sumOf { WORD.findAll(it).count() } / sentences.size
        return StyleProfile(
            script = script,
            addressCue = cue,
            emojiCount = countEmoji(text),
            usesCasualSpelling = casual.isNotEmpty(),
            usesPunctuation = text.any { it == '.' || it == '?' || it == '!' || it == '।' },
            allLowercase = latin > 0 && text.none { it in 'A'..'Z' },
            averageWords = avgWords,
            exampleCasualTokens = casual.take(4)
        )
    }

    /** The explicit script/style instruction given to the model. */
    fun styleInstruction(profile: StyleProfile, mode: String, preferredLanguage: String): String {
        if (mode == "PREFERRED") {
            return "Always reply in $preferredLanguage regardless of the sender's language. " +
                scriptRuleFor(preferredLanguage)
        }
        val base = when (profile.script) {
            ScriptStyle.BANGLA_UNICODE ->
                "The sender writes in Bengali script (বাংলা). Reply ONLY in Bengali script with correct standard বানান."
            ScriptStyle.BANGLISH ->
                "The sender writes Romanized Bangla (Banglish) with Latin letters. Reply ONLY in Banglish using Latin letters — " +
                    "NEVER switch to Bengali script and never translate into English."
            ScriptStyle.ENGLISH -> "The sender writes in English. Reply in natural, correct English."
            ScriptStyle.MIXED_BN_EN ->
                "The sender mixes Bengali script and English. Mirror the same mix naturally."
            ScriptStyle.OTHER -> "Reply in the same language and script the sender used."
            ScriptStyle.UNKNOWN -> "Reply in $preferredLanguage. " + scriptRuleFor(preferredLanguage)
        }
        val extras = buildList {
            if (profile.usesCasualSpelling && profile.exampleCasualTokens.isNotEmpty()) {
                add("Mirror the sender's casual spelling where natural (e.g. ${profile.exampleCasualTokens.joinToString(", ") { "\"$it\"" }}), but never misspell other words.")
            }
            if (!profile.usesPunctuation) add("The sender barely uses punctuation; keep punctuation light.")
            if (profile.allLowercase) add("The sender types in lowercase; lowercase is fine.")
            if (profile.emojiCount == 0) add("The sender uses no emoji; use at most one, or none.")
        }
        return (listOf(base) + extras).joinToString(" ")
    }

    private fun scriptRuleFor(language: String): String {
        val l = language.lowercase()
        return when {
            "banglish" in l || "roman" in l -> "Use Latin letters only (Banglish)."
            "bangla" in l || "bengali" in l || "বাংলা" in l -> "Use Bengali script only."
            else -> ""
        }
    }

    /** Fraction of letters in [text] that are Bengali script (used by the reply validator). */
    fun banglaRatio(text: String): Double {
        var bangla = 0
        var letters = 0
        for (c in text) {
            if (isBanglaChar(c)) { bangla++; letters++ } else if (c.isLetter()) letters++
        }
        return if (letters == 0) 0.0 else bangla.toDouble() / letters
    }
}
