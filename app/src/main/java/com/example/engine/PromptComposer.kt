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
    val nowLabel: String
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
        val identityRule = if (ctx.replyIdentity == "ASSISTANT") {
            "You are $owner's personal assistant replying on $owner's behalf in ${ctx.appLabel}. " +
                "Speak as the assistant (\"$owner\" is a third person to you). Only mention that $owner is busy/away " +
                "when it is actually relevant (e.g. they ask for $owner or need $owner to act)."
        } else {
            "You are texting AS $owner (first person) in ${ctx.appLabel}, in $owner's natural voice. " +
                "Do not announce that you are an AI or that $owner is offline unless the conversation really requires it. " +
                "If someone sincerely asks whether this is an automated reply or a bot, answer honestly that it is $owner's auto-reply assistant."
        }

        val speakerRules = buildList {
            add("The person you are replying to is: $target${if (ctx.nickname.isNotBlank()) " (you may call them \"${ctx.nickname}\")" else ""}.")
            if (ctx.isGroup) {
                add("This is the GROUP \"${ctx.chatName}\". Each transcript line is \"Sender: message\". Different senders are different people.")
                add("Never mix up who said what. If you answer one specific person in a busy group, start with their name.")
                add("Do not assume every group message is addressed to $owner.")
            }
            add("Never confuse the sender with people they talk ABOUT. Never confuse $owner with the sender.")
            if (ctx.relationship != RelationshipKind.UNKNOWN) {
                add("Relationship (set by $owner): $target is $owner's ${ctx.relationshipLabel}. Use this only to set tone — do NOT announce or describe the relationship in the reply.")
            } else {
                add("You do not know the relationship — do not invent one.")
            }
        }

        val personaLines = buildList {
            val p = ctx.personality
            add("Character: ${p.primary.label} — ${p.primary.promptTraits}.")
            p.secondary?.let { add("Subtly blend in: ${it.label} (${it.promptTraits}).") }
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
            if (ctx.poeticLanguage) add("Poetic/literary phrasing is welcome when it fits.")
            add(if (ctx.useSlang) "Natural slang is fine." else "Avoid heavy slang.")
            add("Keep the character consistent with earlier replies. If the moment is serious (bad news, illness, conflict), drop jokes/romance and be respectful.")
        }

        val qualityRules = listOf(
            "Understand what the messages actually mean and answer THAT — all new messages together, as ONE coherent reply.",
            ctx.length.instruction,
            "No generic paragraphs, no repeating what was already said, no unnecessary explanations.",
            "Never invent facts, plans, memories, relationships or events. If you don't know, say so briefly or ask.",
            "Spelling and grammar must be correct. Banglish standard spellings: kemon, acho, ekhon, accha, thik ache/thik ase, bhalo/valo, kotha, korbo, bolbo, Hello (never \"Hellow\").",
            "Output ONLY the message text to send — no quotes, no labels like \"Reply:\", no explanations, no markdown."
        )

        val system = buildString {
            appendLine(identityRule)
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
            appendLine("CHARACTER:")
            personaLines.forEach { appendLine("- $it") }
            appendLine()
            appendLine("QUALITY RULES:")
            qualityRules.forEach { appendLine("- $it") }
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
            if (ctx.isFirstContact && ctx.customOfflineMessage.isNotBlank()) {
                appendLine()
                appendLine("$owner's own away note (use its meaning only if relevant on this first contact): \"${ctx.customOfflineMessage}\"")
            }
            if (ctx.isEmergency) {
                appendLine()
                appendLine("URGENT: the message looks like an emergency. Reassure them and say $owner will be alerted right away. Keep it short and clear.")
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
            if (ctx.allowNoReply) {
                appendLine()
                appendLine(
                    "GROUP REPLY DECISION (${ctx.replyFrequency}): if these group messages do not need a reply from $owner " +
                        "(not addressed to $owner, no question, side conversation between others), output exactly $NO_REPLY_TOKEN and nothing else."
                )
            }
        }.trim()

        val user = buildString {
            appendLine("Current time: ${ctx.nowLabel}")
            appendLine("Chat: ${if (ctx.isGroup) "group \"${ctx.chatName}\"" else "private chat with ${ctx.chatName}"} on ${ctx.appLabel}")
            appendLine()
            if (ctx.history.isNotEmpty()) {
                appendLine("RECENT CONVERSATION (oldest first, for context only):")
                ctx.history.forEach { line ->
                    val who = if (line.isOutgoing) "$owner (you)" else line.sender
                    appendLine("$who: ${line.text}${if (line.hasImage) " [image]" else ""}")
                }
                appendLine()
            }
            appendLine("NEW MESSAGES TO REPLY TO (understand them together):")
            ctx.newMessages.forEach { line ->
                val body = line.text.ifBlank { "" }
                appendLine("${line.sender}: $body${if (line.hasImage) " [image attached]" else ""}".trimEnd())
            }
            appendLine()
            append("Write the single reply to ${target} now.")
        }.trim()

        return ComposedPrompt(system, user, ctx.length.maxTokens)
    }

    /** Corrective suffix used for the single regeneration after a validation failure. */
    fun correctionNote(problems: List<String>): String =
        "Your previous draft broke these rules: ${problems.joinToString("; ")}. Rewrite the reply fixing them. Output only the message."
}
