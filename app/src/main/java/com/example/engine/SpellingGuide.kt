package com.example.engine

/**
 * Bangla Unicode & Banglish spelling training prompt rules plus deterministic post-generation
 * auto-corrections for common LLM spelling mistakes, preserving authentic casual dialect.
 */
object SpellingGuide {

    const val PROMPT_RULES =
        "SPELLING PRECISION (BANGLA, BANGLISH & ENGLISH): " +
            "In Bangla Unicode, spell common words accurately — e.g., তুমি (NOT তূমি), তোমার (NOT তুমার), " +
            "করছি/করছে/হয়েছে/বলছে/যাচ্ছে/আসছে (NEVER করসে/করচে/হয়েচে/হয়েসে/বলচে/যাচ্চে), " +
            "ভালোবাসি (NOT ভালোবাশি), ধন্যবাদ (NOT ধন্যবাধ), নিশ্চয়ই (NOT নিশ্চই), ভুল (NOT ভূল), শুরু (NOT সুরু), " +
            "খুশি (NOT খুশী), জিজ্ঞাসা (NOT জিগ্গাসা), দেরি (NOT দেরী), শরীর (NOT সরীর); put one space after '।' danda. " +
            "In Banglish, use clean consistent spelling: kemon, acho, ekhon, accha, thik ache/thik ase, bhalo/valo, " +
            "dhonnobad, sundor, kotha, korbo, bolbo, mon kharap, apnar (NOT apner), tomar (NOT tumer), Hello (NEVER Hellow). " +
            "Only mirror ultra-short SMS spellings (like 'kmn', 'vlo') if the sender actively writes that way."

    private data class RegexFix(val pattern: Regex, val replacement: String)

    // Bangla word-boundary lookarounds prevent replacing inside larger valid compound words.
    private const val BN_PRE = "(?<![\\u0980-\\u09FF])"
    private const val BN_POST = "(?![\\u0980-\\u09FF])"
    private const val EN_PRE = "(?<![A-Za-z])"
    private const val EN_POST = "(?![A-Za-z])"

    private val SAFE_REPLACEMENTS = listOf(
        // English & Banglish guaranteed typos (keeps valid casual dialect like "tumar", "kmn", "vlo", "ekhn")
        RegexFix(Regex("${EN_PRE}Hellow$EN_POST"), "Hello"),
        RegexFix(Regex("${EN_PRE}hellow$EN_POST"), "hello"),
        RegexFix(Regex("${EN_PRE}offfline$EN_POST"), "offline"),
        RegexFix(Regex("${EN_PRE}Tumer$EN_POST"), "Tomar"),
        RegexFix(Regex("${EN_PRE}tumer$EN_POST"), "tomar"),
        RegexFix(Regex("${EN_PRE}Tume$EN_POST"), "Tumi"),
        RegexFix(Regex("${EN_PRE}tume$EN_POST"), "tumi"),
        RegexFix(Regex("${EN_PRE}Apner$EN_POST"), "Apnar"),
        RegexFix(Regex("${EN_PRE}apner$EN_POST"), "apnar"),
        RegexFix(Regex("${EN_PRE}Dhonnovad$EN_POST"), "Dhonnobad"),
        RegexFix(Regex("${EN_PRE}dhonnovad$EN_POST"), "dhonnobad"),
        RegexFix(Regex("${EN_PRE}Dhonnobadh$EN_POST"), "Dhonnobad"),
        RegexFix(Regex("${EN_PRE}dhonnobadh$EN_POST"), "dhonnobad"),
        RegexFix(Regex("${EN_PRE}Sundhor$EN_POST"), "Sundor"),
        RegexFix(Regex("${EN_PRE}sundhor$EN_POST"), "sundor"),
        RegexFix(Regex("${EN_PRE}Kermon$EN_POST"), "Kemon"),
        RegexFix(Regex("${EN_PRE}kermon$EN_POST"), "kemon"),

        // Common Bangla Unicode spelling errors produced by LLMs
        RegexFix(Regex("${BN_PRE}তূমি$BN_POST"), "তুমি"),
        RegexFix(Regex("${BN_PRE}তুমার$BN_POST"), "তোমার"),
        RegexFix(Regex("${BN_PRE}তুমাকে$BN_POST"), "তোমাকে"),
        RegexFix(Regex("${BN_PRE}তুমাদের$BN_POST"), "তোমাদের"),
        RegexFix(Regex("${BN_PRE}করচে$BN_POST"), "করছে"),
        RegexFix(Regex("${BN_PRE}করসে$BN_POST"), "করছে"),
        RegexFix(Regex("${BN_PRE}করচো$BN_POST"), "করছো"),
        RegexFix(Regex("${BN_PRE}করসো$BN_POST"), "করছো"),
        RegexFix(Regex("${BN_PRE}করচি$BN_POST"), "করছি"),
        RegexFix(Regex("${BN_PRE}করসি$BN_POST"), "করছি"),
        RegexFix(Regex("${BN_PRE}হয়েচে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}হয়েসে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}হয়েচে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}হয়েসে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}হইসে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}হইচে$BN_POST"), "হয়েছে"),
        RegexFix(Regex("${BN_PRE}বলচে$BN_POST"), "বলছে"),
        RegexFix(Regex("${BN_PRE}বলসে$BN_POST"), "বলছে"),
        RegexFix(Regex("${BN_PRE}বলচো$BN_POST"), "বলছো"),
        RegexFix(Regex("${BN_PRE}বলসো$BN_POST"), "বলছো"),
        RegexFix(Regex("${BN_PRE}যাচ্চে$BN_POST"), "যাচ্ছে"),
        RegexFix(Regex("${BN_PRE}যাচছে$BN_POST"), "যাচ্ছে"),
        RegexFix(Regex("${BN_PRE}আসচে$BN_POST"), "আসছে"),
        RegexFix(Regex("${BN_PRE}আসসে$BN_POST"), "আসছে"),
        RegexFix(Regex("${BN_PRE}ভালোবাশি$BN_POST"), "ভালোবাসি"),
        RegexFix(Regex("${BN_PRE}ভালোবাশা$BN_POST"), "ভালোবাসা"),
        RegexFix(Regex("${BN_PRE}ধন্যবাধ$BN_POST"), "ধন্যবাদ"),
        RegexFix(Regex("${BN_PRE}ধন্নবাদ$BN_POST"), "ধন্যবাদ"),
        RegexFix(Regex("${BN_PRE}নিশ্চই$BN_POST"), "নিশ্চয়ই"),
        RegexFix(Regex("${BN_PRE}ভূল$BN_POST"), "ভুল"),
        RegexFix(Regex("${BN_PRE}সুরু$BN_POST"), "শুরু"),
        RegexFix(Regex("${BN_PRE}খুশী$BN_POST"), "খুশি"),
        RegexFix(Regex("${BN_PRE}জিগাসা$BN_POST"), "জিজ্ঞাসা"),
        RegexFix(Regex("${BN_PRE}জিগ্গাসা$BN_POST"), "জিজ্ঞাসা"),
        RegexFix(Regex("${BN_PRE}সরীর$BN_POST"), "শরীর"),
        RegexFix(Regex("${BN_PRE}দেরী$BN_POST"), "দেরি"),
        RegexFix(Regex("${BN_PRE}কর্নদ্বয়$BN_POST"), "কর্ণদ্বয়"),
        RegexFix(Regex("${BN_PRE}বেকুল$BN_POST"), "ব্যাকুল"),
        RegexFix(Regex("${BN_PRE}শ্রবন$BN_POST"), "শ্রবণ")
    )

    private val DANDA_TIGHT_SPACE = Regex("।([\\u0980-\\u09FFA-Za-z0-9])")

    fun fixSpelling(text: String): String {
        var out = text
        for (rule in SAFE_REPLACEMENTS) {
            out = rule.pattern.replace(out, rule.replacement)
        }
        out = DANDA_TIGHT_SPACE.replace(out, "। $1")
        return out
    }
}
