package com.example.engine

data class GroupGatekeeperDecision(
    val shouldReply: Boolean,
    val ownerMentioned: Boolean,
    val reason: String
)

/**
 * Two-stage pre-LLM gatekeeper for group conversations (`SMART`, `ALWAYS`, `MENTIONS_ONLY`).
 * Prevents the AI from spamming replies to random banter, reactions, or conversations between
 * other group members while reliably letting through direct mentions, questions, topics, and urgent alerts.
 */
object GroupReplyGatekeeper {

    private val ASSISTANT_ALIAS_TOKENS = listOf("ai", "assistant", "bot", "এআই", "অ্যাসিস্ট্যান্ট", "বট")

    private val TRIVIAL_NOISE = setOf(
        "ok", "okay", "k", "kk", "accha", "acha", "hmm", "hm", "hmmm", "hmmmm",
        "haha", "hahaha", "hahahaha", "hehe", "hehehe", "lol", "lmao", "rofl",
        "nice", "wow", "omg", "oh", "ooh", "cool", "great", "good", "fine",
        "thx", "thanks", "thank you", "ty", "welcome", "wc", "np", "same", "true", "right",
        "haan", "ha", "haa", "na", "nah", "nope", "yep", "yes", "no",
        "bye", "tata", "gn", "gm", "good night", "good morning", "good evening",
        "hi", "hii", "hiii", "hello", "hey", "heyy", "yo", "sup",
        "thik ase", "thik ache", "thik hobe", "kisu na", "kichu na", "nothing",
        "বাই", "ওকে", "আচ্ছা", "হুম", "হাহা", "ঠিক আছে", "ধন্যবাদ", "কিছু না", "হ্যালো", "কেমন আছো"
    )

    private val QUESTION_MARKERS = listOf(
        "kobe", "kothay", "kothai", "koi", "keno", "kemon", "kmn", "koto", "kotojon",
        "kon", "keu", "karo", "parba", "parben", "ashba", "ashben", "jaba", "jaben",
        "korba", "korben", "bolte", "janen", "jano", "hobey", "hobe naki", "ki obostha",
        "ki khobor", "ki holo", "ki hoise", "anyone", "anybody", "someone", "help", "please", "pls",
        "dorkar", "lagbe", "কবে", "কোথায়", "কোথায়", "কই", "কেন", "কেমন", "কত", "কোন", "কেউ",
        "পারবে", "আসবে", "যাবে", "দরকার", "লাগবে", "জানো"
    )

    private val GROUP_TOPIC_MARKERS = listOf(
        "meeting", "class", "exam", "quiz", "assignment", "project", "presentation", "deadline",
        "schedule", "routine", "syllabus", "notes", "note", "pdf", "file", "link", "notice",
        "update", "plan", "trip", "tour", "party", "dinner", "iftar", "tomorrow", "today", "tonight",
        "kal", "kalke", "ajke", "sokal", "bikal", "rat", "time", "sir", "madam", "teacher",
        "taka", "bkash", "nagad", "fee", "registration", "form", "room", "seat", "cancel", "off",
        "মিটিং", "ক্লাস", "পরীক্ষা", "অ্যাসাইনমেন্ট", "প্রজেক্ট", "রুটিন", "সিলেবাস", "নোট", "ফাইল",
        "লিংক", "নোটিশ", "আপডেট", "সময়", "কালকে", "আজকে", "টাকা", "বিকাশ", "নগদ", "স্যার", "ম্যাডাম"
    )

    fun evaluate(
        frequency: String,
        incomingTexts: List<String>,
        ownerNames: List<String>,
        otherMemberNames: List<String>,
        topicFocus: String,
        isEmergency: Boolean,
        isIdentityQuery: Boolean,
        memoryCommandDetected: Boolean,
        hasImages: Boolean,
        lastOutgoingAtMs: Long?,
        nowMs: Long,
        lastMessageWasOutgoing: Boolean
    ): GroupGatekeeperDecision {
        val combined = incomingTexts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        val cleanOwnerNames = ownerNames
            .map { ChatIdentity.clean(it).trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }

        val ownerMentioned = mentionsAny(combined, cleanOwnerNames) ||
            mentionsAny(combined, ASSISTANT_ALIAS_TOKENS)

        if (isEmergency) {
            return GroupGatekeeperDecision(true, ownerMentioned, "Emergency message detected")
        }

        when (frequency.uppercase()) {
            "ALWAYS" -> {
                return GroupGatekeeperDecision(true, ownerMentioned, "Group set to reply to every batch")
            }

            "MENTIONS_ONLY" -> {
                return if (ownerMentioned || isIdentityQuery) {
                    GroupGatekeeperDecision(true, ownerMentioned, "Owner or assistant was mentioned")
                } else {
                    GroupGatekeeperDecision(false, false, "Mentions-only mode: you were not mentioned")
                }
            }

            else -> {
                // SMART mode
                if (ownerMentioned || isIdentityQuery || memoryCommandDetected) {
                    return GroupGatekeeperDecision(true, ownerMentioned, "Directly addressed or requested")
                }

                // If someone explicitly addresses another group member by name (without mentioning owner), skip!
                val filteredOtherNames = otherMemberNames
                    .map { ChatIdentity.clean(it).trim() }
                    .filter { name ->
                        name.length >= 3 && cleanOwnerNames.none { it.equals(name, ignoreCase = true) }
                    }
                    .distinctBy { it.lowercase() }
                val otherMentioned = mentionsAny(combined, filteredOtherNames)
                if (otherMentioned) {
                    return GroupGatekeeperDecision(false, false, "Smart filter: message directed at another group member")
                }

                // Pure noise, emojis only, or casual filler ("ok", "haha", "hmm", "accha")
                val stripped = combined.lowercase()
                    .replace(Regex("[^a-z0-9\\u0980-\\u09FF ]"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val hasQuestionMark = '?' in combined
                if (!hasImages && !hasQuestionMark && (stripped.isBlank() || stripped in TRIVIAL_NOISE)) {
                    return GroupGatekeeperDecision(false, false, "Smart filter: casual reaction / small talk")
                }

                val hasQuestionCue = hasQuestionMark || mentionsAny(combined, QUESTION_MARKERS)
                val topicKeywords = topicFocus
                    .lowercase()
                    .split(Regex("[^a-z0-9\\u0980-\\u09FF]+"))
                    .filter { it.length >= 3 }
                    .distinct()
                val hasTopicCue = (topicKeywords.isNotEmpty() && mentionsAny(combined, topicKeywords)) ||
                    mentionsAny(combined, GROUP_TOPIC_MARKERS)

                // Cooldown throttle against double-replying during rapid group chatter
                if (lastOutgoingAtMs != null && (nowMs - lastOutgoingAtMs) in 0L..19_999L && !hasQuestionCue) {
                    return GroupGatekeeperDecision(false, false, "Smart filter: cooldown active to avoid group spam")
                }

                val wordCount = stripped.split(" ").count { it.length >= 2 }
                val isThreadFollowUp = lastMessageWasOutgoing && wordCount >= 3

                return if (hasQuestionCue || hasTopicCue || hasImages || isThreadFollowUp) {
                    GroupGatekeeperDecision(true, false, "Smart filter: relevant question or group topic")
                } else {
                    GroupGatekeeperDecision(false, false, "Smart filter: off-topic chatter not needing a reply")
                }
            }
        }
    }

    fun mentionsAny(text: String, tokens: List<String>): Boolean {
        if (text.isBlank() || tokens.isEmpty()) return false
        return tokens.any { token ->
            val escaped = Regex.escape(token)
            val pattern = Regex("(?<![\\p{L}\\p{N}])@?$escaped(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            pattern.containsMatchIn(text)
        }
    }
}
