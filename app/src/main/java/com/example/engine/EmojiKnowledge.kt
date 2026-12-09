package com.example.engine

data class EmojiAnalysis(
    val detectedEmojis: List<String>,
    val summaryForPrompt: List<String>,
    val isSadMood: Boolean,
    val isAngryOrAnnoyed: Boolean,
    val isPlayfulOrLaughing: Boolean,
    val isEmojiOnlyMessage: Boolean
)

/**
 * Understands common messenger/WhatsApp emojis so the AI responds with genuine human intuition
 * rather than asking clueless meta-questions ("keno ei emoji dila?").
 * Used across BOTH group chats and private inbox / SMS conversations.
 */
object EmojiKnowledge {

    private data class EmojiRule(
        val emojis: Set<String>,
        val category: String,
        val guidance: String
    )

    private val CRYING_SAD = setOf("😭", "😢", "😿", "💔", "😔", "😞", "🥺", "😩", "😫", "😥", "😓", "🥀")
    private val ANGRY = setOf("😡", "🤬", "😠", "😤", "💢")
    private val ANNOYED = setOf("😒", "🙄", "😑", "😐")
    private val LAUGH = setOf("😂", "🤣", "😆", "😹", "💀", "🤡")
    private val LOVE = setOf("❤️", "♥️", "❤", "💕", "💖", "💗", "💓", "💞", "💘", "😘", "🥰", "😍", "🤗", "💋")
    private val APPROVAL_HYPE = setOf("👍", "👌", "👏", "🔥", "💯", "🎉", "🎊", "🥳", "🙌", "🙏", "🤝", "🫡", "✅")
    private val TIRED_SICK = setOf("😴", "🥱", "😪", "🤒", "🤕", "🤢", "😷")
    private val SHOCKED_SHY_TOUCHED = setOf("😱", "🤯", "😮", "😲", "😳", "🫣", "🥹", "🤔")
    private val FRIENDLY_SMILE = setOf("😊", "😁", "😄", "😃", "🙂", "😌", "😎", "😉", "😏", "😜", "😝", "😛")

    private val PLAYFUL_LAUGH_TEXT_CUES = listOf(
        "haha", "hahaha", "hehe", "lol", "lmao", "rofl", "moja", "joke", "funny",
        "হাহা", "মজা", "হাসি"
    )

    private val RULES = listOf(
        EmojiRule(
            ANGRY,
            "Angry / frustrated",
            "Sender is upset, angry, or frustrated. Stay calm, respectful, and de-escalate gently — NEVER joke, tease, or ask cluelessly 'why are you angry?'."
        ),
        EmojiRule(
            ANNOYED,
            "Annoyed / unimpressed / eye-roll",
            "Sender looks mildly irritated or skeptical. Acknowledge lightly or smoothly without arguing or interrogating."
        ),
        EmojiRule(
            LOVE,
            "Love / warmth / affection",
            "Sender is showing warmth, fondness, or affection. Respond with matching genuine warmth (appropriate to relationship) — zero interrogation."
        ),
        EmojiRule(
            APPROVAL_HYPE,
            "Approval / thanks / celebration / hype",
            "👍/👌/🙏/🔥/🎉/🫡 = agreement, thanks, respect, or excitement. Give a short, warm acknowledgment or matching vibe — NEVER ask 'what does 👍 mean?'."
        ),
        EmojiRule(
            TIRED_SICK,
            "Tired / sleepy / unwell",
            "Sender is sleepy, exhausted, or feeling unwell. Tell them warmly to rest or take care — avoid bombarding them with questions."
        ),
        EmojiRule(
            SHOCKED_SHY_TOUCHED,
            "Shocked / shy / touched / thinking",
            "🥹 = deeply touched/grateful; 🫣/😳 = shy/embarrassed; 😱/🤯 = amazed/shocked; 🤔 = thinking. React naturally to that exact vibe without over-questioning."
        ),
        EmojiRule(
            FRIENDLY_SMILE,
            "Friendly / chill / playful smile",
            "Warm, relaxed, or lightly teasing vibe (😏/😜 = playful tease, 😎 = confident/cool). Match the relaxed energy naturally."
        )
    )

    fun analyze(texts: List<String>): EmojiAnalysis {
        val combined = texts.joinToString(" ").trim()
        if (combined.isBlank()) {
            return EmojiAnalysis(emptyList(), emptyList(), isSadMood = false, isAngryOrAnnoyed = false, isPlayfulOrLaughing = false, isEmojiOnlyMessage = false)
        }
        val lower = combined.lowercase()
        val hasPlayfulCue = PLAYFUL_LAUGH_TEXT_CUES.any { it in lower } || LAUGH.any { it in combined }

        val allKnown = CRYING_SAD + ANGRY + ANNOYED + LAUGH + LOVE + APPROVAL_HYPE + TIRED_SICK + SHOCKED_SHY_TOUCHED + FRIENDLY_SMILE
        val detected = allKnown.filter { it in combined }

        val hasCryingOrSad = CRYING_SAD.any { it in combined }
        val isPlayfulCrying = "😭" in combined && hasPlayfulCue && !ANGRY.any { it in combined }
        val isGenuineSad = hasCryingOrSad && !isPlayfulCrying
        val isAngry = ANGRY.any { it in combined } || ANNOYED.any { it in combined }
        val isLaughing = LAUGH.any { it in combined } || isPlayfulCrying

        val summary = buildList {
            if (isPlayfulCrying) {
                add("😭 paired with laughter/joke -> playful 'dying laughing / overwhelmed in a funny way', NOT real sadness. Laugh along lightly; do NOT ask if they are okay.")
            } else if (isGenuineSad) {
                add("Crying / sad / heartbroken (${CRYING_SAD.filter { it in combined }.joinToString(" ")}) -> sender feels hurt, sad, or overwhelmed. Respond gently with warm comfort & reassurance as a human statement — do NOT interrogate ('Keno kanna korcho? Ki hoise?').")
            } else if (isLaughing) {
                add("Laughing / comedic (${LAUGH.filter { it in combined }.joinToString(" ")}) -> note: 💀 means 'dying laughing' and 🤡 means playful self-joke. Share the laugh briefly with zero questions.")
            }
            for (rule in RULES) {
                val hits = rule.emojis.filter { it in combined }
                if (hits.isNotEmpty()) {
                    add("${rule.category} (${hits.joinToString(" ")}) -> ${rule.guidance}")
                }
            }
        }

        // Check whether message has any actual words/digits left after removing emojis & punctuation.
        val strippedWords = stripEmojisAndPunctuation(combined)
        val hasAnyEmojiLikeSymbol = detected.isNotEmpty() || containsUnicodeEmoji(combined)
        val isEmojiOnly = hasAnyEmojiLikeSymbol && strippedWords.isBlank()

        return EmojiAnalysis(
            detectedEmojis = detected,
            summaryForPrompt = summary,
            isSadMood = isGenuineSad,
            isAngryOrAnnoyed = isAngry,
            isPlayfulOrLaughing = isLaughing,
            isEmojiOnlyMessage = isEmojiOnly
        )
    }

    private fun stripEmojisAndPunctuation(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val isLetterOrDigit = Character.isLetterOrDigit(cp)
            val isEmojiBlock = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0xFE00..0xFE0F || cp == 0x200D
            if (isLetterOrDigit && !isEmojiBlock) {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString().trim()
    }

    private fun containsUnicodeEmoji(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF) return true
            i += Character.charCount(cp)
        }
        return false
    }
}
