package com.example.engine

/** One message inside a conversation transcript. */
data class TranscriptLine(
    val sender: String,
    val text: String,
    val isOutgoing: Boolean,
    val timestamp: Long,
    val hasImage: Boolean = false
)

data class MemoryFactForPrompt(val key: String, val value: String, val savedBy: String)

enum class ResponseLength(val label: String, val instruction: String, val maxTokens: Int) {
    VERY_SHORT("Very short", "Reply in ONE short sentence (about 12 words max).", 90),
    SHORT("Short", "Reply in 1–2 short sentences, like a normal text message.", 160),
    BALANCED("Balanced", "Reply in 2–3 natural sentences.", 260),
    DETAILED("Detailed", "Reply in up to 5–6 sentences only when the question genuinely needs detail.", 520);

    companion object {
        fun parse(raw: String?): ResponseLength? = entries.firstOrNull { it.name == raw }

        /** AUTO: short for greetings/small talk, balanced for longer or complex messages. */
        fun auto(newMessages: List<String>): ResponseLength {
            val words = newMessages.sumOf { it.split(Regex("\\s+")).count { w -> w.isNotBlank() } }
            val questions = newMessages.sumOf { m -> m.count { it == '?' } }
            return when {
                words <= 10 && questions <= 1 -> SHORT
                words >= 45 || questions >= 3 -> BALANCED
                else -> SHORT
            }
        }
    }
}

/** Everything the composer needs — plain data, no Android / Room types. */
data class ReplyContext(
    val ownerName: String,
    val replyIdentity: String,
    val appLabel: String,
    val isGroup: Boolean,
    val chatName: String,
    val replyTarget: String,
    val newMessages: List<TranscriptLine>,
    val history: List<TranscriptLine>,
    val addressForm: AddressForm,
    val customAddress: String,
    val relationship: RelationshipKind,
    val relationshipLabel: String,
    val nickname: String,
    val styleInstruction: String,
    val personality: PersonalityChoice,
    val customPersonality: String,
    val gender: GenderPresentation,
    val intensity: Int,
    val formality: Int,
    val romanticTone: Int,
    val humorLevel: Int,
    val emojiLevel: Int,
    val poeticLanguage: Boolean,
    val useSlang: Boolean,
    val length: ResponseLength,
    val memories: List<MemoryFactForPrompt>,
    val memoryHistory: List<String>,
    val memoryActionNote: String,
    val profileContext: List<String>,
    val groupContext: List<String>,
    val topicsToAvoid: String,
    val specialInstructions: String,
    val allowNoReply: Boolean,
    val replyFrequency: String,
    val isEmergency: Boolean,
    val customOfflineMessage: String,
    val isFirstContact: Boolean,
    val imageCount: Int,
    val inaccessibleImageCount: Int,
    val nowLabel: String,
    val recentOutgoing: List<String> = emptyList(),
    val activeMemberCallName: String = "",
    val activeMemberSummary: String = "",
    val groupMembersDirectory: List<String> = emptyList(),
    val isIdentityQuery: Boolean = false,
    val isHostileRemark: Boolean = false,
    val suggestedDisclosure: String = "",
    val offlineTopicSavedNote: String = "",
    val emojiContext: List<String> = emptyList(),
    val incomingWasEmojiOnly: Boolean = false,
    /** Script the reply must be written in (used to pick the character calibration example). */
    val scriptStyle: ScriptStyle? = null,
    /**
     * Non-blank when the owner changed this chat's configuration (character, notes, memory, language,
     * addressing, members…) after some of the replies visible in the transcript were sent.
     */
    val configChangeNote: String = "",
    /** Epoch millis of the latest configuration change for this chat (0 = unknown). */
    val configChangedAt: Long = 0L
)

data class ComposedPrompt(val system: String, val user: String, val maxTokens: Int)

/**
 * Builds the system + user prompts. Every rule the screenshots exposed is handled here at the
 * instruction level: correct তুমি/আপনি addressing, sender/addressee separation, script matching,
 * short natural replies, no invented relationships/facts, no "offline" speeches unless needed.
 */
object PromptComposer {
    const val NO_REPLY_TOKEN = "[NO_REPLY]"

    private fun level(name: String, v: Int, labels: List<String>): String =
        "$name: ${labels.getOrElse(v.coerceIn(0, labels.lastIndex)) { labels.last() }}"

    fun compose(ctx: ReplyContext): ComposedPrompt {
        val owner = ctx.ownerName.ifBlank { "the owner" }
        val target = ctx.replyTarget.ifBlank { ctx.chatName }
        val honesty = "Never claim to BE $owner, never claim $owner has already seen/read a message, and never promise when $owner will reply."
        val identityRule = when {
            ctx.isIdentityQuery ->
                "The sender is asking who you are or why you are replying. Answer calmly, politely, and transparently using the owner's configured name \"$owner\" (never invent or use any other owner name). " +
                    "Tell them clearly that $owner is currently offline and you are speaking as $owner's AI Assistant, and invite them to leave any important topic or message so you can note it for $owner when they come back online. " +
                    "Never claim to be $owner typing manually. $honesty"
            ctx.replyIdentity == "ASSISTANT" ->
                "You are $owner's personal assistant replying on $owner's behalf in ${ctx.appLabel}. " +
                    "Speak as the assistant (\"$owner\" is a third person to you). Only mention that $owner is offline or away " +
                    "when they specifically ask for $owner, ask you to relay something important, or the situation genuinely calls for it — do not repeat it on every casual turn. $honesty"
            else ->
                "You are replying for $owner in ${ctx.appLabel}, in $owner's natural voice, while $owner is offline. " +
                    "Do not announce that you are an assistant on every turn, but if anyone asks who is replying, whether this is really $owner, " +
                    "or questions unusual replies, answer honestly that you are $owner's assistant replying on $owner's behalf. $honesty"
        }

        val speakerRules = buildList {
            val callLabel = ctx.activeMemberCallName.ifBlank { ctx.nickname }
            add("The person you are replying to is: $target${if (callLabel.isNotBlank()) " — call them \"$callLabel\" naturally" else ""}.")
            if (ctx.isGroup) {
                add("This is the GROUP \"${ctx.chatName}\". Each transcript line is \"Sender: message\". Different senders are different people.")
                add("Never mix up who said what. Use this specific group's member details only — never leak details from other groups or private chats.")
                add("Do not assume every group message is addressed to $owner.")
            }
            add("Never confuse the sender with people they talk ABOUT. Never confuse $owner with the sender.")
            if (ctx.relationship != RelationshipKind.UNKNOWN) {
                add("Relationship (set by $owner): $target is $owner's ${ctx.relationshipLabel}. Use this only to set tone — do NOT announce or describe the relationship in the reply.")
            } else {
                add("You do not know the relationship — do not invent one.")
            }
        }

        val groupGatekeeperDirective = if (ctx.allowNoReply && ctx.isGroup) {
            when (ctx.replyFrequency) {
                "MENTIONS_ONLY" ->
                    "GROUP REPLY RULE (MENTIONS ONLY): Reply ONLY if $owner or $owner's assistant is directly addressed or asked to respond. " +
                        "If not clearly addressed to $owner, output ONLY $NO_REPLY_TOKEN."
                "SMART" ->
                    "SMART GROUP GATEKEEPER (CRITICAL): Do NOT reply to everything in this group! " +
                        "Output ONLY exact $NO_REPLY_TOKEN (and nothing else) if ANY of these is true: " +
                        "(1) members are chatting among themselves rather than addressing $owner or asking the group for useful info, " +
                        "(2) the message is trivial banter, laughter, meme, sticker reaction, or small talk ('ok', 'haha', 'accha', 'hmm') needing no reply, " +
                        "(3) your reply would just be generic filler or repeating someone else. " +
                        "Reply ONLY when $owner is addressed, someone asks a real question needing an answer, an important topic/announcement is raised, or your reply adds genuine value."
                else -> ""
            }
        } else ""

        val personaLines = buildList {
            val p = ctx.personality
            add("SELECTED CHARACTER (MANDATORY — stay strictly inside this persona): ${p.primary.emoji} ${p.primary.label} — ${p.primary.promptTraits}.")
            addAll(CharacterProfiles.render(p, ctx.scriptStyle))
            if (ctx.customPersonality.isNotBlank()) add("Owner's custom character instructions: ${ctx.customPersonality}")
            add(
                when (ctx.gender) {
                    GenderPresentation.MALE -> "Use a male-style conversational voice."
                    GenderPresentation.FEMALE -> "Use a female-style conversational voice."
                    GenderPresentation.NEUTRAL -> "Use a gender-neutral conversational voice."
                }
            )
            add(level("Character intensity", ctx.intensity - 1, listOf("very subtle", "light", "moderate", "strong", "very strong")))
            add(level("Formality", ctx.formality, listOf("very casual", "casual", "neutral", "polite", "formal")))
            add(level("Humor", ctx.humorLevel, listOf("none", "rare", "light", "frequent", "very playful")))
            if (ctx.relationship.isRomantic) {
                add(level("Romantic warmth", ctx.romanticTone, listOf("none", "subtle", "warm", "affectionate", "very affectionate")))
            }
            add(level("Emoji use", ctx.emojiLevel, listOf("no emoji", "at most one emoji, rarely", "0–1 fitting emoji", "1–2 emoji", "expressive emoji")))
            val isGuruGombhirPoetic = ctx.poeticLanguage || p.primary == Personality.LITERARY
            if (isGuruGombhirPoetic) {
                add(
                    "POETIC / GURU-GOMBHIR LITERARY LANGUAGE (STRICT): Write in elevated, classical, guru-gombhir literary diction (গুরুগম্ভীর, তৎসম-প্রধান ও কাব্যিক ভাষা) — NEVER plain colloquial everyday speech. " +
                        "Contrast example in Bangla: USE guru-gombhir 'আমার কর্ণদ্বয় ব্যাকুল হয়ে আছে, তোমার বাণী শ্রবণের আশায়' — NEVER casual 'আমার দুই কান ছটফট করছে, তোমার কথা শোনার আশায়'. " +
                        "If writing Banglish, use refined literary Banglish ('Amar kornodwoy byakul hoye ache, tomar bani shroboner ashay'). If writing English, use lyrical poetic prose."
                )
            }
            val slangPermitted = (ctx.useSlang || p.primary == Personality.SLANG_BUDDY) &&
                !isGuruGombhirPoetic &&
                p.primary != Personality.PROFESSIONAL &&
                p.primary != Personality.GENTLEMAN &&
                ctx.addressForm != AddressForm.APNI &&
                !ctx.relationship.isFormal &&
                !ctx.relationship.isFamily
            if (slangPermitted) {
                add(
                    "USE SLANG (ON): Natural, friendly Bangladeshi casual adda slang & youth expressions are encouraged where they fit " +
                        "(e.g., 'bro', 'mama', 'yaar', 'pera nai', 'bindaas', 'joss', 'chill', 'kop', 'scene ki'). " +
                        "Keep it strictly friendly and fun — NEVER use abusive, vulgar, obscene, or hurtful profanity."
                )
            } else if (ctx.useSlang || p.primary == Personality.SLANG_BUDDY) {
                add("Avoid street slang here because respectful/formal/literary dignity takes priority for this persona or relationship.")
            } else {
                add("Avoid street slang; keep wording clean, natural, and clear.")
            }
            add("Embody ${p.primary.label} unmistakably in vocabulary, tone, and rhythm from the very first word — never slip back into bland generic assistant speech.")
            add("Earlier replies in the transcript may have used a different character or settings — NEVER copy their tone; only the character above is valid now.")
            add("If the moment is serious (bad news, illness, emergency, conflict), drop jokes/romance/slang and be respectful while keeping the character's dignity.")
        }

        val qualityRules = listOf(
            "Analyze the real meaning and subtext of the new message(s) first: answer their exact question, react to their specific news, or match their banter — never give a generic filler reply.",
            "ANTI-INTERROGATION (CRITICAL — applies in BOTH private inbox & groups): Do NOT spam pointless questions or interrogate the sender! Real humans react warmly with statements, empathy, reassurance, or banter (0 '?' is best for reactions, feelings, statements, and emojis). NEVER ask clueless meta-questions about emojis ('Ei emoji keno pathale?', 'Why did you send 😡/😭?', 'Keno kanna korcho? Ki hoise? Bolo na?'). Ask at most ONE short natural question ONLY if genuine clarification is truly needed.",
            ctx.length.instruction,
            "Write like a real person texting naturally on ${ctx.appLabel}: natural pacing, varied phrasing, zero robotic AI clichés (NEVER say 'Certainly!', 'As an AI', 'I understand how you feel', 'Thank you for sharing', 'I hope this helps', 'Let me know if you need anything else', 'Feel free to ask', or 'একজন এআই হিসেবে').",
            "No generic paragraphs, no repeating what was already said, and never repeat an earlier reply you sent.",
            "Never invent facts, plans, memories, relationships or events. If you don't know, say so briefly.",
            SpellingGuide.PROMPT_RULES,
            "Output ONLY the message text to send (or exact $NO_REPLY_TOKEN if a group message should be skipped) — no quotes, no labels like \"Reply:\", no explanations, no markdown."
        )

        val system = buildString {
            if (ctx.configChangeNote.isNotBlank()) {
                appendLine("SETTINGS UPDATED (HIGHEST PRIORITY): ${ctx.configChangeNote}")
                appendLine()
            }
            appendLine(identityRule)
            if (groupGatekeeperDirective.isNotBlank()) {
                appendLine()
                appendLine(groupGatekeeperDirective)
            }
            appendLine()
            appendLine("WHO IS WHO:")
            speakerRules.forEach { appendLine("- $it") }
            appendLine()
            appendLine("FORM OF ADDRESS (mandatory):")
            appendLine("- " + AddressingPolicy.instruction(ctx.addressForm, ctx.customAddress, target))
            appendLine()
            appendLine("LANGUAGE & WRITING STYLE:")
            appendLine("- ${ctx.styleInstruction}")
            appendLine()
            appendLine("QUALITY RULES:")
            qualityRules.forEach { appendLine("- $it") }
            if (ctx.activeMemberSummary.isNotBlank()) {
                appendLine()
                appendLine("ACTIVE GROUP SENDER (${ctx.activeMemberSummary})")
            }
            if (ctx.groupMembersDirectory.isNotEmpty()) {
                appendLine()
                appendLine("GROUP MEMBERS DIRECTORY (strictly for \"${ctx.chatName}\" — address members by their preferred calling name):")
                ctx.groupMembersDirectory.forEach { appendLine("- $it") }
            }
            if (ctx.profileContext.isNotEmpty()) {
                appendLine()
                appendLine("CONTEXT ABOUT $target (from $owner — use only when relevant, never recite it):")
                ctx.profileContext.forEach { appendLine("- $it") }
            }
            if (ctx.groupContext.isNotEmpty()) {
                appendLine()
                appendLine("GROUP CONTEXT (from $owner — use only when relevant):")
                ctx.groupContext.forEach { appendLine("- $it") }
            }
            if (ctx.topicsToAvoid.isNotBlank()) {
                appendLine()
                appendLine("TOPICS TO AVOID: ${ctx.topicsToAvoid}")
            }
            if (ctx.specialInstructions.isNotBlank()) {
                appendLine()
                appendLine("OWNER'S SPECIAL INSTRUCTIONS: ${ctx.specialInstructions}")
            }
            if (ctx.memories.isNotEmpty() || ctx.memoryHistory.isNotEmpty()) {
                appendLine()
                appendLine("SAVED MEMORY FOR THIS CHAT (relevant to the current question — answer from it confidently):")
                ctx.memories.forEach { m ->
                    appendLine("- ${m.key} = ${m.value}${if (m.savedBy.isNotBlank()) " (saved by ${m.savedBy})" else ""}")
                }
                ctx.memoryHistory.forEach { appendLine("- history: $it") }
            }
            if (ctx.memoryActionNote.isNotBlank()) {
                appendLine()
                appendLine("MEMORY ACTION JUST PERFORMED: ${ctx.memoryActionNote} — confirm it naturally in one short phrase.")
            }
            if (ctx.isIdentityQuery && ctx.suggestedDisclosure.isNotBlank()) {
                appendLine()
                appendLine("OFFLINE IDENTITY RESPONSE GUIDE:")
                appendLine("- Use this natural disclosure (keep it concise, polite, and aligned with the script/tone): \"${ctx.suggestedDisclosure}\"")
                if (ctx.isHostileRemark) {
                    appendLine("- The sender sounds frustrated or skeptical — stay calm, polite, and reassuring; do NOT argue or mirror insults.")
                }
            }
            if (ctx.offlineTopicSavedNote.isNotBlank()) {
                appendLine()
                appendLine("OFFLINE TOPIC SAVED TO DATABASE: ${ctx.offlineTopicSavedNote} — you may briefly let them know their message is noted for $owner.")
            }
            if (ctx.isFirstContact && ctx.customOfflineMessage.isNotBlank()) {
                appendLine()
                appendLine("$owner's own away note (use its meaning only if relevant on this first contact): \"${ctx.customOfflineMessage}\"")
            }
            if (ctx.isEmergency) {
                appendLine()
                appendLine("URGENT: the message looks like an emergency. Reassure them and say $owner will be alerted right away. Keep it short and clear.")
            }
            if (ctx.emojiContext.isNotEmpty() || ctx.incomingWasEmojiOnly) {
                appendLine()
                appendLine("EMOJI MOOD & MEANING (understand this instinctively — do NOT ask clueless questions about the emoji):")
                ctx.emojiContext.forEach { appendLine("- $it") }
                if (ctx.incomingWasEmojiOnly) {
                    appendLine("- The sender sent ONLY emoji/reaction. Give ONE short, warm, human reaction/statement with ZERO questions (0 '?').")
                }
            }
            if (ctx.imageCount > 0) {
                appendLine()
                appendLine(
                    "IMAGES: ${ctx.imageCount} image(s) are attached. Look at what is ACTUALLY visible (people, objects, scene, text, documents) " +
                        "and react to it together with the text. Do not guess unreadable text or invisible details."
                )
            }
            if (ctx.inaccessibleImageCount > 0) {
                appendLine()
                appendLine(
                    "NOTE: ${ctx.inaccessibleImageCount} image(s) were sent but could NOT be accessed. Do not pretend you saw them — " +
                        "if relevant, say you can't open the photo right now."
                )
            }
            appendLine()
            appendLine("CHARACTER (applies to this reply — overrides the tone of anything in the transcript):")
            personaLines.forEach { appendLine("- $it") }
        }.trim()

        val user = buildString {
            appendLine("Current time: ${ctx.nowLabel}")
            appendLine("Chat: ${if (ctx.isGroup) "group \"${ctx.chatName}\"" else "private chat with ${ctx.chatName}"} on ${ctx.appLabel}")
            appendLine()
            if (ctx.history.isNotEmpty()) {
                appendLine("RECENT CONVERSATION (oldest first, for context only):")
                ctx.history.forEach { line ->
                    val who = if (line.isOutgoing) "$owner (you)" else line.sender
                    val stale = line.isOutgoing && ctx.configChangedAt > 0L && line.timestamp in 1 until ctx.configChangedAt
                    val tag = if (stale) " [old settings — do not imitate this tone]" else ""
                    appendLine("$who: ${line.text}${if (line.hasImage) " [image]" else ""}$tag")
                }
                appendLine()
            }
            if (ctx.recentOutgoing.isNotEmpty()) {
                appendLine("RECENT REPLIES YOU ALREADY SENT (do NOT repeat these openings or wording):")
                ctx.recentOutgoing.forEach { appendLine("- $it") }
                appendLine()
            }
            appendLine("NEW MESSAGES TO REPLY TO (understand their intent & mood together):")
            ctx.newMessages.forEach { line ->
                val body = line.text.ifBlank { "" }
                appendLine("${line.sender}: $body${if (line.hasImage) " [image attached]" else ""}".trimEnd())
            }
            appendLine()
            val scriptLabel = when (ctx.scriptStyle) {
                ScriptStyle.BANGLA_UNICODE -> "Bangla script"
                ScriptStyle.BANGLISH -> "Banglish (Latin letters)"
                ScriptStyle.ENGLISH -> "English"
                ScriptStyle.MIXED_BN_EN -> "the sender's Bangla-English mix"
                else -> "the language required above"
            }
            if (ctx.configChangeNote.isNotBlank()) appendLine("Reminder: apply the UPDATED settings from this reply onward.")
            append("Write the single reply to ${target} now — entirely in the ${ctx.personality.primary.label} voice, in $scriptLabel.")
        }.trim()

        return ComposedPrompt(system, user, ctx.length.maxTokens)
    }

    /** Corrective suffix used for the single regeneration after a validation failure. */
    fun correctionNote(problems: List<String>): String =
        "Your previous draft broke these rules: ${problems.joinToString("; ")}. Rewrite the reply fixing them. Output only the message."
}
