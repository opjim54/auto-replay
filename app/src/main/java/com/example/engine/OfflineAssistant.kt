package com.example.engine

import com.example.data.local.GroupMemberEntity

/**
 * Resolves group members strictly inside a single group profile, formats member directory hints,
 * and migrates legacy text-based member lists into structured [GroupMemberEntity] rows.
 */
object GroupMemberMatcher {

    /**
     * Returns the member who sent the message, or null when unknown OR ambiguous. Two members
     * scoring the same (e.g. two "Rafi"s, or a nickname shared by two people) are never guessed —
     * the AI then simply uses the sender's displayed name, so one member is never confused with another.
     */
    fun matchMember(senderName: String, members: List<GroupMemberEntity>): GroupMemberEntity? {
        val cleanSender = ChatIdentity.clean(senderName)
        if (cleanSender.isBlank() || members.isEmpty()) return null
        val scored = members
            .mapNotNull { member ->
                val score = maxOf(
                    ChatIdentity.matchScore(member.actualName, cleanSender),
                    if (member.nickname.isNotBlank()) ChatIdentity.matchScore(member.nickname, cleanSender) else 0,
                    if (member.preferredCallingName.isNotBlank()) {
                        ChatIdentity.matchScore(member.preferredCallingName, cleanSender)
                    } else {
                        0
                    }
                )
                if (score >= 2) member to score else null
            }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return null
        if (scored.size > 1 && scored[0].second == scored[1].second && scored[0].first.id != scored[1].first.id) return null
        return scored[0].first
    }

    fun formatMemberContext(member: GroupMemberEntity): String {
        val callAs = member.effectiveCallingName()
        return buildList {
            add("Actual name=${member.actualName}, CALL THEM \"$callAs\"")
            if (member.nickname.isNotBlank()) add("nickname=${member.nickname}")
            if (member.relationship.isNotBlank()) add("relationship=${member.relationship}")
            if (member.pronouns.isNotBlank()) add("pronouns=${member.pronouns}")
            genderLabel(member.genderPresentation)?.let { add("gender presentation=$it") }
            if (member.communicationStyle.isNotBlank()) add("talk to them: ${member.communicationStyle}")
            if (member.groupRole.isNotBlank()) add("role=${member.groupRole}")
            if (member.personalDetails.isNotBlank()) add("details=${member.personalDetails}")
            if (member.specialInstructions.isNotBlank()) add("instructions=${member.specialInstructions}")
            if (member.notes.isNotBlank()) add("notes=${member.notes}")
        }.joinToString(" | ")
    }

    fun formatDirectory(members: List<GroupMemberEntity>, maxItems: Int = 12): List<String> =
        members.take(maxItems).map { m ->
            val callAs = m.effectiveCallingName()
            buildString {
                append(m.actualName)
                if (callAs.isNotBlank() && !callAs.equals(m.actualName, ignoreCase = true)) {
                    append(" -> call \"$callAs\"")
                }
                if (m.relationship.isNotBlank()) append(" (${m.relationship})")
                if (m.pronouns.isNotBlank()) append(" {${m.pronouns}}")
                if (m.groupRole.isNotBlank()) append(" [${m.groupRole}]")
                if (m.personalDetails.isNotBlank()) append(": ${m.personalDetails.take(90)}")
            }
        }

    fun genderLabel(raw: String): String? = when (raw.uppercase()) {
        "MALE" -> "male"
        "FEMALE" -> "female"
        "NEUTRAL", "NON_BINARY" -> "gender-neutral"
        else -> null
    }

    fun parseLegacyMembersText(groupProfileId: Long, rawMembers: String): List<GroupMemberEntity> {
        val raw = rawMembers.trim()
        if (raw.isBlank()) return emptyList()
        return raw.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { entry ->
                val parts = entry.split(Regex("\\s*[-–—|:]\\s*"))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                val actual = parts.firstOrNull().orEmpty()
                if (actual.isBlank()) return@mapNotNull null
                val relationship = parts.getOrNull(1).orEmpty()
                val preferred = parts.getOrNull(2).orEmpty()
                GroupMemberEntity(
                    groupProfileId = groupProfileId,
                    actualName = actual,
                    nickname = preferred,
                    preferredCallingName = preferred.ifBlank { actual },
                    relationship = relationship
                )
            }
    }
}

/**
 * Handles configured owner identity disclosure when the sender asks who is replying or challenges
 * the assistant ("Who are you?", "Tumi ki pagol hoyecho?"). Never hardcodes a fake name.
 */
object OfflineAssistantPolicy {

    private val IDENTITY_PATTERNS = listOf(
        "who are you",
        "who r u",
        "who is this",
        "who is replying",
        "are you ai",
        "are you a bot",
        "are you robot",
        "are you real",
        "is this really",
        "why are you replying",
        "tumi ke",
        "apni ke",
        "ke bolchen",
        "ke bolteso",
        "ke kotha bolche",
        "tui ke",
        "tumi ki bot",
        "tumi ki ai",
        "tumi ki pagol",
        "tui ki pagol",
        "pagol hoyecho",
        "pagol hoiso",
        "asholei ki",
        "তুমি কে",
        "আপনি কে",
        "কে বলছেন",
        "তুমি কি পাগল",
        "পাগল হয়েছো",
        "পাগল হইছো",
        "তুমি কি রোবট",
        "তুমি কি বট",
        "তুমি কি এআই",
        // Questioning unusual / unexpected replies
        "what are you saying", "what is wrong with you", "that makes no sense", "is this a bot",
        "is this auto reply", "auto reply naki", "bot naki", "ai naki", "robot naki",
        "ki sob bolteso", "ki shob bolteso", "ki sob bolcho", "ki shob bolcho", "ki bolteso egula", "ki bolcho egula",
        "matha thik ache", "matha kharap hoise", "matha kharap hoyeche", "eta ki reply", "eta kemon reply",
        "reply ke dicche", "uttor ke dicche", "ke reply dicche", "tumi ki asholei",
        "এসব কী বলছ", "এসব কি বলছ", "কী সব বলছ", "কি সব বলছ", "মাথা ঠিক আছে", "রিপ্লাই কে দিচ্ছে", "কে রিপ্লাই দিচ্ছে"
    )

    private val HOSTILITY_PATTERNS = listOf(
        "pagol", "crazy", "mad", "stupid", "idiot", "dumb", "nonsense",
        "পাগল", "বোকা", "বাজে", "ফালতু"
    )

    fun isIdentityOrConfusionQuery(text: String, ownerName: String = ""): Boolean {
        val low = text.trim().lowercase()
        if (low.isBlank()) return false
        if (IDENTITY_PATTERNS.any { low.contains(it) }) return true
        val owner = ownerName.trim().lowercase()
        if (owner.length >= 2) {
            val ownerCues = listOf("is this $owner", "are you $owner", "tumi ki $owner", "apni ki $owner", "$owner naki", "eta ki $owner", "$owner bolcho", "$owner bolchen")
            if (ownerCues.any { low.contains(it) }) return true
        }
        return false
    }

    /** Detects replies that falsely say the owner already read/saw the message. */
    fun claimsOwnerRead(reply: String, ownerName: String): Boolean {
        val owner = ownerName.trim()
        if (owner.length < 2) return false
        val o = Regex.escape(owner.lowercase())
        val low = reply.lowercase()
        val patterns = listOf(
            Regex("$o\\s+(has\\s+)?(already\\s+)?(seen|read)\\b"),
            Regex("$o\\s+(already\\s+)?(dekhe(che|se|ise|chen|sen)|dekhsi|dekhse|porech(e|en)|porse)\\b"),
            Regex("$o\\s*(এর)?\\s*(ইতিমধ্যে\\s+)?(দেখেছে|দেখেছেন|পড়েছে|পড়েছেন)")
        )
        return patterns.any { it.containsMatchIn(low) }
    }

    fun isHostileOrSkeptical(text: String): Boolean {
        val low = text.trim().lowercase()
        if (low.isBlank()) return false
        return HOSTILITY_PATTERNS.any { low.contains(it) }
    }

    fun bengaliDisclosure(ownerDisplayName: String): String {
        val cleanOwner = ownerDisplayName.trim().ifBlank { "Owner" }
        return "$cleanOwner এখন অফলাইন। আমি তার অ্যাসিস্ট্যান্ট, তার হয়ে রিপ্লাই দিচ্ছি। দরকারি কিছু থাকলে বলতে পারেন, আমি বিষয়টা নোট করে রাখব। $cleanOwner অনলাইন হলে আপনার মেসেজ দেখে নেবে।"
    }

    fun banglishDisclosure(ownerDisplayName: String): String {
        val cleanOwner = ownerDisplayName.trim().ifBlank { "Owner" }
        return "$cleanOwner ekhon offline. Ami tar assistant, tar hoye reply dicchi. Dorkari kichu thakle bolte paren, ami bishoyta note kore rakhbo. $cleanOwner online hole apnar message dekhe nibe."
    }

    fun englishDisclosure(ownerDisplayName: String): String {
        val cleanOwner = ownerDisplayName.trim().ifBlank { "Owner" }
        return "$cleanOwner is offline right now. I'm $cleanOwner's assistant, replying on their behalf. If it's anything important, tell me and I'll note it down — $cleanOwner will see your message once back online."
    }

    fun disclosureForScript(script: ScriptStyle, ownerDisplayName: String): String = when (script) {
        ScriptStyle.BANGLA_UNICODE -> bengaliDisclosure(ownerDisplayName)
        ScriptStyle.BANGLISH -> banglishDisclosure(ownerDisplayName)
        else -> englishDisclosure(ownerDisplayName)
    }
}

data class ExtractedOfflineTopic(
    val topic: String,
    val summary: String,
    val isUrgent: Boolean
)

/**
 * Extracts meaningful topics sent while the owner is offline so they can be stored in `offline_topics`
 * and surfaced for review once the owner returns. Casual greetings alone are intentionally ignored.
 */
object OfflineTopicExtractor {

    private val CASUAL_ONLY = setOf(
        "hi", "hii", "hello", "hey", "heyy", "yo", "salam", "assalamualaikum", "walaikum assalam",
        "kemon acho", "kemon aso", "ki obostha", "ki khobor", "ok", "okay", "accha", "acha",
        "thx", "thanks", "thank you", "bye", "good morning", "good night", "gn", "gm",
        "nothing", "kisu na", "kichu na", "thik ache", "না", "কিছু না", "আচ্ছা", "হ্যালো", "কেমন আছো"
    )

    private val URGENT_CUES = listOf(
        "urgent", "emergency", "asap", "right now", "immediately", "call me", "hospital", "accident",
        "taratari", "joldi", "dorokar", "ekhoni", "call dao", "phone dao", "khub dorkar",
        "জরুরি", "দরকারি", "এখনি", "তাড়াতাড়ি", "তাড়াতাড়ি", "কল দাও", "ফোন দাও", "হাসপাতাল"
    )

    private val IMPORTANT_CUES = listOf(
        "meeting", "class", "exam", "assignment", "project", "presentation", "deadline", "schedule",
        "payment", "fee", "taka", "bkash", "nagad", "rocket", "money", "parcel", "delivery", "order",
        "tomorrow", "today", "tonight", "address", "location", "number", "email", "link", "file",
        "submit", "remind", "note", "tell him", "tell her", "inform", "important", "issue", "problem",
        "kal", "ajke", "rat", "sokal", "bikal", "pathao", "bolbe", "bole dio", "janaye dio", "hisab",
        "মিটিং", "ক্লাস", "পরীক্ষা", "অ্যাসাইনমেন্ট", "টাকা", "বিকাশ", "নগদ", "ডেলিভারি",
        "পার্সেল", "ঠিকানা", "নম্বর", "লিংক", "কালকে", "আজকে", "জানিয়ে", "জানিয়ে", "নোট", "সমস্যা", "দরকার"
    )

    fun extract(
        messages: List<String>,
        previousAssistantOfferedNote: Boolean = false
    ): ExtractedOfflineTopic? {
        val cleaned = messages.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return null
        val combined = cleaned.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        val low = combined.lowercase()
        val stripped = low.replace(Regex("[^a-z0-9\\u0980-\\u09FF ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (stripped.isBlank() || stripped in CASUAL_ONLY) return null

        val isUrgent = URGENT_CUES.any { low.contains(it) }
        val hasImportantCue = IMPORTANT_CUES.any { low.contains(it) }
        val isSubstantiveFollowUp = previousAssistantOfferedNote &&
            !OfflineAssistantPolicy.isIdentityOrConfusionQuery(combined) &&
            stripped.length >= 12 &&
            stripped.split(" ").count { it.length >= 2 } >= 3

        if (!isUrgent && !hasImportantCue && !isSubstantiveFollowUp) return null

        val topic = buildTopicTitle(combined, isUrgent)
        val summary = combined.take(240)
        return ExtractedOfflineTopic(
            topic = topic,
            summary = summary,
            isUrgent = isUrgent
        )
    }

    private fun buildTopicTitle(text: String, isUrgent: Boolean): String {
        val firstClause = text.split("\n", ".", "?", "!")
            .firstOrNull { it.trim().length >= 4 }
            ?.trim()
            ?: text
        val clipped = if (firstClause.length > 52) firstClause.take(49).trimEnd() + "..." else firstClause
        return if (isUrgent && !clipped.startsWith("[URGENT]", ignoreCase = true)) {
            "[Urgent] $clipped".take(64)
        } else {
            clipped.take(64)
        }
    }
}
