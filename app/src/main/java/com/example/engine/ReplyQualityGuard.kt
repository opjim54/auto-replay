package com.example.engine

data class ValidationResult(val cleaned: String, val problems: List<String>, val noReply: Boolean)

/**
 * Post-generation checks. Cleans formatting artefacts and detects rule violations so the
 * pipeline can regenerate ONCE with a corrective note (instruction-level fix first).
 */
object ReplyQualityGuard {
    private val LABEL_PREFIX = Regex("^(?i)(reply|answer|response|message|uttor|উত্তর)\\s*[:：-]\\s*")
    private val SAFE_TYPO_FIXES = listOf(
        Regex("(?<![A-Za-z])Hellow(?![A-Za-z])") to "Hello",
        Regex("(?<![A-Za-z])hellow(?![A-Za-z])") to "hello",
        Regex("(?<![A-Za-z])offfline(?![A-Za-z])") to "offline",
        Regex("(?<![A-Za-z])tumer(?![A-Za-z])") to "tomar",
        Regex("(?<![A-Za-z])apner(?![A-Za-z])") to "apnar"
    )

    fun clean(raw: String, ownerName: String): String {
        var out = raw.trim()
        out = out.removePrefix("```").removeSuffix("```").trim()
        out = out.replace("**", "").replace("__", "")
        repeat(2) {
            out = LABEL_PREFIX.replace(out, "")
            if (ownerName.isNotBlank()) {
                out = out.replace(Regex("^${Regex.escape(ownerName)}\\s*(\\(you\\))?\\s*:\\s*", RegexOption.IGNORE_CASE), "")
            }
            if (out.length >= 2 && ((out.startsWith('"') && out.endsWith('"')) || (out.startsWith('“') && out.endsWith('”')))) {
                out = out.substring(1, out.length - 1).trim()
            }
        }
        SAFE_TYPO_FIXES.forEach { (r, fix) -> out = r.replace(out, fix) }
        return out.replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    fun validate(
        raw: String,
        ownerName: String,
        form: AddressForm,
        isGroup: Boolean,
        expectedScript: ScriptStyle,
        languageMode: String,
        length: ResponseLength
    ): ValidationResult {
        val cleaned = clean(raw, ownerName)
        if (cleaned.contains(PromptComposer.NO_REPLY_TOKEN)) {
            return ValidationResult("", emptyList(), noReply = true)
        }
        val problems = mutableListOf<String>()
        if (cleaned.isBlank()) problems += "the reply was empty"
        val wrongForms = AddressingValidator.violations(cleaned, form, isGroup)
        if (wrongForms.isNotEmpty()) {
            problems += "used forbidden form of address (${wrongForms.joinToString(", ")}); required: ${form.label}"
        }
        if (languageMode != "PREFERRED") {
            val ratio = LanguageStyleDetector.banglaRatio(cleaned)
            if (expectedScript == ScriptStyle.BANGLISH && ratio > 0.3) {
                problems += "answered in Bengali script but the sender writes Banglish (Latin letters)"
            }
            if (expectedScript == ScriptStyle.BANGLA_UNICODE && ratio < 0.3 && cleaned.any { it.isLetter() }) {
                problems += "answered in Latin letters but the sender writes Bengali script"
            }
        }
        val words = cleaned.split(Regex("\\s+")).count { it.isNotBlank() }
        val limit = when (length) {
            ResponseLength.VERY_SHORT -> 22
            ResponseLength.SHORT -> 45
            ResponseLength.BALANCED -> 90
            ResponseLength.DETAILED -> 200
        }
        if (words > limit * 2) problems += "far too long ($words words) — keep it ${length.label.lowercase()}"
        return ValidationResult(cleaned, problems, noReply = false)
    }

    /** Hard cap used only if a regenerated reply is still far too long: cut at a sentence end. */
    fun trimToSentences(text: String, maxWords: Int): String {
        val words = text.split(Regex("\\s+"))
        if (words.size <= maxWords) return text
        val clipped = words.take(maxWords).joinToString(" ")
        val cut = clipped.lastIndexOfAny(charArrayOf('.', '!', '?', '।'))
        return if (cut > clipped.length / 2) clipped.substring(0, cut + 1) else "$clipped…"
    }
}

/** Picks an emoji reaction from the meaning of the messages (used only where a platform supports reactions). */
object ReactionPlanner {
    private val HAPPY = listOf("valo khobor", "good news", "passed", "pass korsi", "congrats", "alhamdulillah", "yay", "khushi", "খুশি", "🥳", "😊", "😁")
    private val FUNNY = listOf("haha", "lol", "lmao", "😂", "🤣", "moja", "হাহা")
    private val SAD = listOf("mon kharap", "sad", "kosto", "kanna", "অসুস্থ", "sick", "osustho", "😢", "😭", "🥺", "💔", "মন খারাপ")
    private val SURPRISE = listOf("ki bolo", "really", "sotti", "omg", "wow", "😮", "😱", "সত্যি")
    private val THANKS = listOf("thanks", "thank you", "thx", "dhonnobad", "ধন্যবাদ", "appreciate")
    private val LOVE = listOf("love", "valobashi", "bhalobashi", "miss you", "❤️", "😍", "🥰")

    fun choose(text: String, allowed: List<String>, frequency: String, seed: Int): String? {
        val t = text.lowercase()
        val candidate = when {
            SAD.any { it in t } -> listOf("🥺", "❤️")
            FUNNY.any { it in t } -> listOf("😂")
            LOVE.any { it in t } -> listOf("😍", "❤️")
            HAPPY.any { it in t } -> listOf("😊", "❤️", "😍")
            SURPRISE.any { it in t } -> listOf("😮")
            THANKS.any { it in t } -> listOf("❤️", "👍")
            else -> emptyList()
        }.filter { it in allowed }
        if (candidate.isEmpty()) return null
        // Frequency gate keeps reactions occasional (deterministic, not random).
        val gate = when (frequency) {
            "HIGH" -> 1
            "MEDIUM" -> 2
            else -> 3
        }
        if (seed.mod(gate) != 0) return null
        return candidate.first()
    }
}
