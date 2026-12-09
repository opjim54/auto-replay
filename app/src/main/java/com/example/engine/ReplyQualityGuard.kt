package com.example.engine

data class ValidationResult(val cleaned: String, val problems: List<String>, val noReply: Boolean)

/**
 * Post-generation checks. Cleans formatting artefacts and detects rule violations so the
 * pipeline can regenerate ONCE with a corrective note (instruction-level fix first).
 */
object ReplyQualityGuard {
    private val LABEL_PREFIX = Regex("^(?i)(reply|answer|response|message|uttor|উত্তর)\\s*[:：-]\\s*")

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
        out = SpellingGuide.fixSpelling(out)
        // Spacing hygiene only (never rewrites words, slang or dialect).
        if (!Regex("(?i)(https?://|www\\.|\\S+@\\S+)").containsMatchIn(out)) {
            out = out.replace(Regex("[ \\t]+([,.!?।])"), "$1")
                .replace(Regex("([,!?।])(?=[\\p{L}])"), "$1 ")
                .replace(Regex("[ \\t]{2,}"), " ")
        }
        return out.replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private val ROBOTIC_PHRASES = listOf(
        "as an ai",
        "as a language model",
        "i understand how you feel",
        "thank you for sharing",
        "i hope this helps",
        "let me know if you need anything else",
        "feel free to ask",
        "how may i assist",
        "how can i assist you",
        "একজন এআই হিসেবে",
        "কৃত্রিম বুদ্ধিমত্তা হিসেবে",
        "আশা করি এটি সাহায্য করবে",
        "আর কোনো সাহায্য লাগলে বলবেন"
    )

    private val META_EMOJI_QUESTION_CUES = listOf(
        "keno emoji", "emoji keno", "ei emoji", "why did you send", "what does that emoji",
        "what does this emoji", "why that emoji", "ইমোজি কেন", "কেন এই ইমোজি", "ইমোজি দিলে কেন"
    )

    fun validate(
        raw: String,
        ownerName: String,
        form: AddressForm,
        isGroup: Boolean,
        expectedScript: ScriptStyle,
        languageMode: String,
        length: ResponseLength,
        recentOutgoing: List<String> = emptyList(),
        isIdentityQuery: Boolean = false,
        incomingWasEmojiOnly: Boolean = false,
        character: Personality? = null,
        senderUpset: Boolean = false
    ): ValidationResult {
        val cleaned = clean(raw, ownerName)
        if (cleaned.contains(PromptComposer.NO_REPLY_TOKEN)) {
            return ValidationResult("", emptyList(), noReply = true)
        }
        val problems = mutableListOf<String>()
        if (cleaned.isBlank()) problems += "the reply was empty"
        val lower = cleaned.lowercase()
        val roboticHit = ROBOTIC_PHRASES.firstOrNull { it in lower }
        if (roboticHit != null || lower.startsWith("certainly!") || lower.startsWith("certainly,")) {
            problems += "sounded robotic/AI-like — write naturally like a real human texting"
        }
        val questionCount = cleaned.count { it == '?' }
        if (META_EMOJI_QUESTION_CUES.any { it in lower }) {
            problems += "asked a clueless meta-question about the emoji — respond naturally to the emotion instead"
        } else if (incomingWasEmojiOnly && questionCount >= 1) {
            problems += "asked a question in response to an emoji-only reaction — react naturally with warmth, comfort, or humor without asking questions"
        } else if ((length == ResponseLength.VERY_SHORT || length == ResponseLength.SHORT) && questionCount >= 2) {
            problems += "stacked $questionCount questions in a short chat reply — ask at most ONE question or respond with a natural statement"
        } else if (questionCount >= 3) {
            problems += "asked too many questions ($questionCount) — avoid interrogating the sender"
        }
        if (isIdentityQuery && ownerName.isNotBlank() && !ownerName.equals("Jim", ignoreCase = true) &&
            Regex("\\bjim\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)
        ) {
            problems += "used the wrong owner name — use the configured owner name \"$ownerName\""
        }
        if (recentOutgoing.isNotEmpty()) {
            val tokens = lower.split(Regex("[\\s.,!?]+")).filter { it.length >= 2 }
            val repeated = recentOutgoing.any { prev ->
                val prevClean = prev.trim().lowercase()
                if (prevClean == lower) {
                    true
                } else if (tokens.size >= 5) {
                    val prevTokens = prevClean.split(Regex("[\\s.,!?]+")).filter { it.length >= 2 }.toSet()
                    val overlap = tokens.count { it in prevTokens }.toFloat() / tokens.size.toFloat()
                    overlap >= 0.85f
                } else {
                    false
                }
            }
            if (repeated) {
                problems += "repeated an earlier reply almost word-for-word — respond freshly to the new message"
            }
        }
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
        if (OfflineAssistantPolicy.claimsOwnerRead(cleaned, ownerName)) {
            problems += "claimed $ownerName already saw/read the message — never claim that; say it is noted for $ownerName instead"
        }
        if (character != null && cleaned.isNotBlank()) {
            problems += CharacterProfiles.violations(character, cleaned, expectedScript, senderUpset)
        }
        if (Regex("(?i)\\b(\\p{L}{3,})\\s+\\1\\s+\\1\\b").containsMatchIn(cleaned)) {
            problems += "repeated the same word three times in a row — write a clean natural sentence"
        }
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
