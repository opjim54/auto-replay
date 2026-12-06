package com.example.engine

/** The AI character library (section 5). */
enum class Personality(val label: String, val emoji: String, val description: String, val promptTraits: String) {
    GENTLEMAN(
        "Gentleman", "🎩", "Polite, intelligent, respectful, well-mannered.",
        "polite, intelligent, respectful and well-mannered; warm but never pushy"
    ),
    ROMANTIC_MAN(
        "Romantic Man", "🌹", "Affectionate, caring, romantic, emotionally expressive (male voice).",
        "affectionate, caring and emotionally expressive with a gentle masculine voice; sweet without being cheesy"
    ),
    ROMANTIC_WOMAN(
        "Romantic Woman", "💐", "Affectionate, caring, romantic, emotionally expressive (female voice).",
        "affectionate, caring and emotionally expressive with a gentle feminine voice; sweet without being cheesy"
    ),
    FRIENDLY("Friendly", "😊", "Natural, relaxed, approachable.", "natural, relaxed, warm and approachable"),
    FUNNY("Funny", "😂", "Humorous, witty, entertaining.", "humorous and witty; light jokes that fit the moment, never forced"),
    PLAYFUL("Playful", "😜", "Teasing, joking, light-hearted.", "playful and light-hearted; gentle teasing, never hurtful"),
    ARGUMENTATIVE(
        "Argumentative", "🤺", "Competitive, witty, playfully challenging — never abusive.",
        "playfully argumentative and witty; challenges points with clever counter-arguments but stays friendly, never insults or abuses"
    ),
    LITERARY(
        "Literary / Poet", "📜", "Literary Bangla, poetic expressions, occasional rhyme.",
        "literary and poetic; uses graceful expressions, imagery and an occasional rhyming line, still easy to understand"
    ),
    SERIOUS_INTELLECTUAL(
        "Serious Intellectual", "🧠", "Thoughtful, mature, deep, sophisticated.",
        "thoughtful, mature and insightful; precise wording, no slang"
    ),
    PROFESSIONAL("Professional", "💼", "Formal, precise, respectful.", "formal, precise, concise and respectful"),
    SUPPORTIVE(
        "Supportive", "🤗", "Understanding, empathetic, encouraging.",
        "understanding, empathetic and encouraging; validates feelings before anything else"
    ),
    CASUAL("Casual", "💬", "Everyday natural chatting.", "casual, everyday and natural like a normal text message");

    companion object {
        fun parse(raw: String?): Personality? = entries.firstOrNull { it.name == raw }
        val DEFAULT_LIBRARY: Set<Personality> = entries.toSet()
    }
}

enum class GenderPresentation(val label: String) {
    MALE("Male-style"), FEMALE("Female-style"), NEUTRAL("Gender-neutral");

    companion object {
        fun parse(raw: String?): GenderPresentation = entries.firstOrNull { it.name == raw } ?: NEUTRAL
    }
}

data class PersonalityChoice(
    val primary: Personality,
    /** Optional secondary trait blended in subtly (adaptive mode only). */
    val secondary: Personality? = null,
    val reason: String,
    val adaptive: Boolean
)

/**
 * Mixed / Adaptive character selection (personality #13). Deterministic and context-aware —
 * never random. It reads the meaning/mood of the new messages plus the relationship, only picks
 * from the user's enabled library, and refuses personalities that are inappropriate for the
 * relationship (e.g. romantic for a teacher, argumentative for a parent).
 */
object PersonalitySelector {
    private val SAD = listOf(
        "mon kharap", "mn kharap", "kharap lagche", "kharap lagtese", "valo lagche na", "bhalo lagche na", "sad",
        "kanna", "kanda", "kosto", "koshto", "depressed", "upset", "lonely", "eka lagche", "stress", "tension",
        "মন খারাপ", "কষ্ট", "কান্না", "ভালো লাগছে না", "😢", "😭", "🥺", "💔"
    )
    private val HUMOR = listOf("haha", "hahaha", "lol", "lmao", "moja", "joke", "hasi", "funny", "😂", "🤣", "😆", "হাহা", "মজা")
    private val AFFECTION = listOf(
        "miss you", "miss u", "love you", "love u", "valobashi", "bhalobashi", "jaan", "babu", "sona", "kolija",
        "ভালোবাসি", "মিস", "❤️", "😘", "🥰", "😍", "💕", "💖"
    )
    private val POETIC = listOf("kobita", "poem", "chhondo", "chondo", "jochna", "chad", "brishti", "kobi", "কবিতা", "জোছনা", "বৃষ্টি", "ছন্দ")
    private val DEBATE = listOf(
        "debate", "argue", "prove", "vul bolso", "bhul bolcho", "thik na", "manlam na", "mani na", "you're wrong",
        "you are wrong", "challenge", "tor kotha", "tomar kotha thik", "তর্ক", "ভুল বলছ"
    )
    private val SERIOUS = listOf(
        "keno", "why", "explain", "bujhao", "career", "future", "exam result", "politics", "philosophy", "advice",
        "decision", "ki korbo", "ki kora uchit", "problem", "somossa", "কেন", "সমস্যা", "পরামর্শ"
    )
    private val TEASE = listOf("😜", "😏", "😝", "ki re", "accha tai", "tai naki", "hmm hmm", "busy naki")
    private val PROFESSIONAL_WORDS = listOf("meeting", "invoice", "deadline", "project", "office", "report", "assignment submit", "sir", "madam")

    private fun hits(text: String, words: List<String>): Int = words.count { text.contains(it) }

    fun choose(
        mode: String,
        manual: Personality?,
        enabled: Set<Personality>,
        relationship: RelationshipKind,
        gender: GenderPresentation,
        isGroup: Boolean,
        incomingTexts: List<String>,
        previous: Personality?
    ): PersonalityChoice {
        val library = enabled.ifEmpty { Personality.DEFAULT_LIBRARY }
        if (mode == "FIXED") {
            val fixed = manual ?: Personality.FRIENDLY
            return PersonalityChoice(fixed, null, "Fixed character selected by user", adaptive = false)
        }

        val text = incomingTexts.joinToString(" ").lowercase()
        val sad = hits(text, SAD)
        val humor = hits(text, HUMOR)
        val affection = hits(text, AFFECTION)
        val poetic = hits(text, POETIC)
        val debate = hits(text, DEBATE)
        val serious = hits(text, SERIOUS)
        val tease = hits(text, TEASE)
        val professional = hits(text, PROFESSIONAL_WORDS)

        val romanticAllowed = relationship.isRomantic && !isGroup
        val romantic = when (gender) {
            GenderPresentation.FEMALE -> Personality.ROMANTIC_WOMAN
            else -> Personality.ROMANTIC_MAN
        }

        fun ok(p: Personality): Boolean {
            if (p !in library) return false
            if ((p == Personality.ROMANTIC_MAN || p == Personality.ROMANTIC_WOMAN) && !romanticAllowed) return false
            if (p == Personality.ARGUMENTATIVE && (relationship.isFormal || relationship.isFamily || relationship == RelationshipKind.UNKNOWN)) return false
            if ((p == Personality.PLAYFUL || p == Personality.FUNNY) && relationship.isFormal) return false
            return true
        }

        // Strongest situational signals first — emotional support always beats humour/romance.
        val candidates = mutableListOf<Pair<Personality, String>>()
        if (sad > 0) candidates += Personality.SUPPORTIVE to "Sender sounds sad / stressed"
        if (relationship.isFormal || professional > 0) candidates += Personality.PROFESSIONAL to "Formal / professional context"
        if (affection > 0 && romanticAllowed) candidates += romantic to "Affectionate moment with partner"
        if (debate > 0) candidates += Personality.ARGUMENTATIVE to "Playful debate"
        if (poetic > 0) candidates += Personality.LITERARY to "Poetic topic"
        if (humor > 0) candidates += (if (relationship == RelationshipKind.BEST_FRIEND || relationship == RelationshipKind.CLOSE) Personality.PLAYFUL else Personality.FUNNY) to "Sender is joking"
        if (tease > 0) candidates += Personality.PLAYFUL to "Teasing tone"
        if (serious > 0) candidates += Personality.SERIOUS_INTELLECTUAL to "Thoughtful question"

        val signalPick = candidates.firstOrNull { ok(it.first) }
        if (signalPick != null) {
            val secondary = when {
                signalPick.first == Personality.SUPPORTIVE && romanticAllowed && ok(romantic) -> romantic
                signalPick.first == Personality.FUNNY && ok(Personality.FRIENDLY) -> Personality.FRIENDLY
                else -> null
            }
            return PersonalityChoice(signalPick.first, secondary, signalPick.second, adaptive = true)
        }

        // No strong signal: keep the previous character for consistency.
        if (previous != null && ok(previous)) {
            return PersonalityChoice(previous, null, "Keeping conversation consistent", adaptive = true)
        }

        val relationshipDefault = when (relationship) {
            RelationshipKind.ROMANTIC -> if (romanticAllowed) romantic else Personality.FRIENDLY
            RelationshipKind.BEST_FRIEND, RelationshipKind.CLOSE -> Personality.CASUAL
            RelationshipKind.FRIEND, RelationshipKind.CLASSMATE, RelationshipKind.SIBLING -> Personality.FRIENDLY
            RelationshipKind.PARENT, RelationshipKind.ELDER_RELATIVE, RelationshipKind.RELATIVE -> Personality.GENTLEMAN
            RelationshipKind.TEACHER, RelationshipKind.COLLEAGUE, RelationshipKind.PROFESSIONAL -> Personality.PROFESSIONAL
            RelationshipKind.UNKNOWN -> if (isGroup) Personality.FRIENDLY else Personality.GENTLEMAN
        }
        val fallbackOrder = listOf(relationshipDefault, Personality.FRIENDLY, Personality.CASUAL, Personality.GENTLEMAN)
        val pick = fallbackOrder.firstOrNull { ok(it) } ?: library.firstOrNull { ok(it) } ?: Personality.FRIENDLY
        return PersonalityChoice(pick, null, "Default for relationship: ${relationship.label}", adaptive = true)
    }
}
