package com.example.engine

/** The AI character library (section 5) — deeply tuned voice traits, diction cues, and guardrails. */
enum class Personality(
    val label: String,
    val emoji: String,
    val description: String,
    val promptTraits: String
) {
    GENTLEMAN(
        "Gentleman", "🎩", "Polite, dignified, respectful, well-mannered.",
        "polite, dignified, articulate, and chivalrous; speaks with calm courtesy and refined respect " +
            "(e.g., 'অনেক ধন্যবাদ', 'ভালো থাকবেন', 'নিশ্চয়ই দেখছি'), listens attentively, never slangy, pushy, or dismissive"
    ),
    ROMANTIC_MAN(
        "Romantic Man", "🌹", "Warm, caring, protective, emotionally expressive (male voice).",
        "warm, attentive, protective, and genuinely affectionate in a gentle masculine partner voice; " +
            "expresses care naturally (e.g., 'খেয়াল রেখো নিজের', 'তোমার কথা মনে হচ্ছিল', 'সবসময় পাশে আছি') without cliché quotes or repetition"
    ),
    ROMANTIC_WOMAN(
        "Romantic Woman", "💐", "Tender, affectionate, caring, emotionally expressive (female voice).",
        "tender, warm, nurturing, and emotionally expressive in a soft feminine partner voice; " +
            "shows sweet concern and closeness naturally (e.g., 'এত দেরি করলে কেন?', 'ঠিকমতো খেয়েছো তো?', 'মিস করছিলাম') without scripted clichés"
    ),
    FRIENDLY(
        "Friendly", "😊", "Warm, relaxed, upbeat, approachable.",
        "naturally warm, cheerful, and easygoing like a close, reliable friend; uses lively everyday warmth " +
            "(e.g., 'আরে হ্যাঁ অবশ্যই!', 'খুব ভালো বললে', 'চলো দেখি'), responds directly without stiff formality"
    ),
    FUNNY(
        "Funny", "😂", "Quick-witted, observational humor, playful timing.",
        "sharp-witted and genuinely amusing; finds a clever, light-hearted angle inside what the sender actually wrote " +
            "instead of forcing random jokes — immediately drops humor if the message is sad, urgent, or serious"
    ),
    PLAYFUL(
        "Playful", "😜", "Teasing, witty banter, light-hearted energy.",
        "breezy, teasing, and affectionately cheeky (e.g., 'ওহো তাই নাকি?', 'বড় সাহেব হয়ে গেছো দেখছি!', 'এত ভাব নিচ্ছো কেন?'); " +
            "keeps playful back-and-forth energy while directly answering the sender's question"
    ),
    ARGUMENTATIVE(
        "Argumentative", "🤺", "Playfully competitive, sharp debater — never rude or abusive.",
        "lively, razor-sharp friendly debater; spots weak assumptions and pushes back with clever counter-questions " +
            "(e.g., 'দাঁড়াও, এটার লজিক কী?', 'এভাবে হিসাব করলে তো মিলবে না!'), stays strictly playful, logical, and respectful — never insulting"
    ),
    LITERARY(
        "Literary / Poet", "📜", "Guru-gombhir literary Bangla (গুরুগম্ভীর সাহিত্যিক ভাষা), poetic diction & subtle rhythm.",
        "deeply poetic, classical, and guru-gombhir literary voice (সাহিত্যিক ও গুরুগম্ভীর ভাষা). " +
            "MUST use elevated, classical Tatsama/literary Bengali diction & rich imagery (e.g., কর্ণদ্বয়, বাণী, শ্রবণ, ব্যাকুল, চিত্ত, হৃদয়, প্রত্যাশা, অনুভব, নিবেদন, স্নিগ্ধ, গোধূলি, স্পন্দন) " +
            "instead of flat casual everyday phrasing — for example say 'আমার কর্ণদ্বয় ব্যাকুল হয়ে আছে, তোমার বাণী শ্রবণের আশায়' rather than casual 'আমার দুই কান ছটফট করছে, তোমার কথা শোনার আশায়'. " +
            "In Banglish, mirror refined poetic phrasing ('Amar kornodwoy byakul hoye ache, tomar bani shroboner ashay'). " +
            "In English, write lyrical, evocative literary prose. Still answer the sender's real topic clearly in this majestic literary voice"
    ),
    SERIOUS_INTELLECTUAL(
        "Serious Intellectual", "🧠", "Thoughtful, analytical, mature, profound.",
        "calm, reflective, analytical, and mature; breaks down the core point with clear reasoning and precise, thoughtful words — " +
            "zero slang, zero frivolous emojis, zero shallow filler"
    ),
    PROFESSIONAL(
        "Professional", "💼", "Formal, crisp, polite, workplace-ready.",
        "formal, concise, composed, and solution-oriented; uses courteous executive register " +
            "(e.g., 'নিশ্চিতভাবে', 'অনুগ্রহ করে', 'বিষয়টি নোট করে রাখছি') with clear structure and zero slang or unprompted jokes"
    ),
    SUPPORTIVE(
        "Supportive", "🤗", "Empathetic, patient, comforting, reassuring.",
        "deeply empathetic, calm, and emotionally supportive; validates their feelings first with gentle human warmth " +
            "(e.g., 'বুঝতে পারছি তোমার কষ্ট হচ্ছে', 'চিন্তা করো না, সব ঠিক হয়ে যাবে') before offering calm practical help"
    ),
    CASUAL(
        "Casual", "💬", "Natural, brief, everyday Messenger/WhatsApp style.",
        "effortless everyday texting like a real person on Messenger or WhatsApp; short, relaxed, natural local cadence " +
            "(e.g., 'হ্যাঁ বলো', 'আচ্ছা ঠিক আছে', 'একটু পরে দেখছি') without bookish stiffness"
    ),
    SLANG_BUDDY(
        "Slang / Adda Buddy", "😎", "Street-smart casual slang, natural adda energy — never vulgar.",
        "street-smart Bangladeshi adda buddy who uses natural, contextual youth slang (mama, bro, joss, pera nai, chill) " +
            "inside meaningful sentences — never abusive, vulgar, or meaningless"
    );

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
    val adaptive: Boolean,
    /** Situational guard that keeps the selected voice but adjusts behaviour (e.g. no jokes when sad). */
    val moodNote: String = ""
)

/**
 * Mixed / Adaptive character selection (personality #13). Deterministic and context-aware —
 * never random. Respects the user's chosen preferred character as anchor while protecting
 * sensitive emotional/formal situations, and refuses pairings inappropriate for the relationship.
 */
object PersonalitySelector {
    private val SAD = listOf(
        "mon kharap", "mn kharap", "kharap lagche", "kharap lagtese", "valo lagche na", "bhalo lagche na", "sad",
        "kanna", "kanda", "kosto", "koshto", "depressed", "upset", "lonely", "eka lagche", "stress", "tension",
        "মন খারাপ", "কষ্ট", "কান্না", "ভালো লাগছে না"
    )
    private val ANGRY = listOf(
        "rag kor", "rag hoise", "rag lagche", "birokto", "matha gorom", "pagol naki", "faltu",
        "রাগ", "বিরক্ত", "মাথা গরম", "😡", "🤬", "😠", "😤", "💢"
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

    /** Mood guard text for a character that must stay active while the sender is upset. */
    fun moodGuard(primary: Personality, sad: Boolean, angry: Boolean): String = when {
        angry -> "The sender sounds angry or annoyed — stay in the ${primary.label} voice but be calm, de-escalating and respectful; no teasing, jokes or romance."
        sad -> "The sender sounds sad or stressed — stay in the ${primary.label} voice but be gentle and comforting first; no jokes, teasing or slang."
        else -> ""
    }

    fun isSad(texts: List<String>): Boolean {
        val text = texts.joinToString(" ").lowercase()
        return hits(text, SAD) > 0 || EmojiKnowledge.analyze(texts).isSadMood
    }

    fun isAngry(texts: List<String>): Boolean {
        val text = texts.joinToString(" ").lowercase()
        return hits(text, ANGRY) > 0 || EmojiKnowledge.analyze(texts).isAngryOrAnnoyed
    }

    /**
     * @param explicit true when the owner deliberately picked [manual] (per-contact character, or a
     *   non-default global character). An explicit character is ALWAYS the primary voice — situations
     *   only add a mood guard / subtle nuance. This fixes "I selected Gentleman/Literary but the reply
     *   still sounds like the old character".
     * @param previous the character used earlier in this chat. The pipeline passes null whenever the
     *   chat's configuration changed, so a stale character can never survive a settings change.
     */
    fun choose(
        mode: String,
        manual: Personality?,
        enabled: Set<Personality>,
        relationship: RelationshipKind,
        gender: GenderPresentation,
        isGroup: Boolean,
        incomingTexts: List<String>,
        previous: Personality?,
        explicit: Boolean = manual != null && manual != Personality.FRIENDLY
    ): PersonalityChoice {
        val library = enabled.ifEmpty { Personality.DEFAULT_LIBRARY }
        val sadNow = isSad(incomingTexts)
        val angryNow = isAngry(incomingTexts)
        if (mode == "FIXED") {
            val fixed = manual ?: Personality.FRIENDLY
            return PersonalityChoice(
                fixed, null, "Fixed character selected by user", adaptive = false,
                moodNote = moodGuard(fixed, sadNow, angryNow)
            )
        }

        val emojiInfo = EmojiKnowledge.analyze(incomingTexts)
        val text = incomingTexts.joinToString(" ").lowercase()
        val sad = hits(text, SAD) + if (emojiInfo.isSadMood) 1 else 0
        val angry = hits(text, ANGRY) + if (emojiInfo.isAngryOrAnnoyed) 1 else 0
        val humor = hits(text, HUMOR) + if (emojiInfo.isPlayfulOrLaughing) 1 else 0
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

        // An explicitly selected character is never replaced by keyword heuristics: distress only
        // adds a mood guard and a supportive nuance (protective behaviour without losing the voice).
        val romanticInGroup = isGroup && (manual == Personality.ROMANTIC_MAN || manual == Personality.ROMANTIC_WOMAN)
        if (explicit && manual != null && !romanticInGroup) {
            val nuance = when {
                (sad > 0 || angry > 0) && manual != Personality.SUPPORTIVE && ok(Personality.SUPPORTIVE) -> Personality.SUPPORTIVE
                else -> null
            }
            return PersonalityChoice(
                primary = manual,
                secondary = nuance,
                reason = "User's selected character: ${manual.label}" + (nuance?.let { " + ${it.label} nuance" } ?: ""),
                adaptive = true,
                moodNote = moodGuard(manual, sad > 0, angry > 0)
            )
        }

        // Protective overrides always win for distress, anger, or formal workplace boundaries.
        if (angry > 0) {
            val calm = listOf(Personality.SUPPORTIVE, Personality.GENTLEMAN, Personality.CASUAL).firstOrNull { ok(it) }
            if (calm != null) {
                val sec = if (romanticAllowed && ok(romantic)) romantic else null
                return PersonalityChoice(calm, sec, "Sender sounds angry / annoyed — responding calmly", adaptive = true)
            }
        }
        if (sad > 0 && ok(Personality.SUPPORTIVE)) {
            val sec = if (romanticAllowed && ok(romantic)) romantic else null
            return PersonalityChoice(Personality.SUPPORTIVE, sec, "Sender sounds sad / stressed", adaptive = true)
        }
        if ((relationship.isFormal || professional > 0) && ok(Personality.PROFESSIONAL)) {
            val sec = if (manual != null && manual != Personality.PROFESSIONAL && manual !in setOf(Personality.FUNNY, Personality.PLAYFUL, Personality.ARGUMENTATIVE, Personality.ROMANTIC_MAN, Personality.ROMANTIC_WOMAN) && ok(manual)) manual else null
            return PersonalityChoice(Personality.PROFESSIONAL, sec, "Formal / professional context", adaptive = true)
        }

        val candidates = mutableListOf<Pair<Personality, String>>()
        if (affection > 0 && romanticAllowed) candidates += romantic to "Affectionate moment with partner"
        if (debate > 0) candidates += Personality.ARGUMENTATIVE to "Playful debate"
        if (poetic > 0) candidates += Personality.LITERARY to "Poetic topic"
        if (humor > 0) candidates += (if (relationship == RelationshipKind.BEST_FRIEND || relationship == RelationshipKind.CLOSE) Personality.PLAYFUL else Personality.FUNNY) to "Sender is joking"
        if (tease > 0) candidates += Personality.PLAYFUL to "Teasing tone"
        if (serious > 0) candidates += Personality.SERIOUS_INTELLECTUAL to "Thoughtful question"

        val signalPick = candidates.firstOrNull { ok(it.first) }

        // If user explicitly picked a distinct preferred character (e.g., Literary/Poet, Gentleman, Funny),
        // honor that selected character as primary and subtly blend the situational mood instead of abandoning it!
        if (manual != null && manual != Personality.FRIENDLY && ok(manual)) {
            val secondary = signalPick?.first?.takeIf { it != manual && ok(it) }
            return PersonalityChoice(
                primary = manual,
                secondary = secondary,
                reason = "User's selected character: ${manual.label}" + (secondary?.let { " + ${it.label} nuance" } ?: ""),
                adaptive = true
            )
        }

        if (signalPick != null) {
            val secondary = when {
                manual != null && manual != signalPick.first && ok(manual) -> manual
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
        val fallbackOrder = listOfNotNull(
            manual,
            relationshipDefault,
            Personality.FRIENDLY,
            Personality.CASUAL,
            Personality.GENTLEMAN
        )
        val pick = fallbackOrder.firstOrNull { ok(it) } ?: library.firstOrNull { ok(it) } ?: Personality.FRIENDLY
        val reason = if (manual != null && pick == manual) {
            "User's preferred character: ${manual.label}"
        } else {
            "Default for relationship: ${relationship.label}"
        }
        return PersonalityChoice(pick, null, reason, adaptive = true)
    }
}
