package com.example.engine

import java.security.MessageDigest
import java.text.Normalizer

/**
 * Stable identifiers for chats, groups and messages.
 *
 * Root cause of the old "Group is not in your Allowed Groups whitelist" bug: group titles were
 * compared as raw strings. Messenger/WhatsApp titles frequently carry invisible formatting
 * characters (bidi isolates U+2066..U+2069, LRM/RLM, zero-width joiners inside emoji, emoji
 * variation selectors U+FE0F) that differ between notification variants of the SAME group, so a
 * rule that matched one notification silently failed on the next. Everything is now normalized
 * (NFKC + strip all Unicode format characters + collapse whitespace + lowercase) before matching.
 */
object ChatIdentity {
    private val FORMAT_CHARS = Regex("[\\p{Cf}\\uFE00-\\uFE0F\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\uFEFF]")
    private val WHITESPACE = Regex("\\s+")

    /** Visible text only (keeps case and emoji). */
    fun clean(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .replace(FORMAT_CHARS, "")
            .replace(WHITESPACE, " ")
            .trim()

    /** Case-insensitive key with invisible characters removed (emoji kept). */
    fun normalize(raw: String): String = clean(raw).lowercase()

    /** Letters and digits only — drops emoji, brackets and punctuation. */
    fun core(raw: String): String =
        normalize(raw)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(WHITESPACE, " ")
            .trim()

    private fun digits(raw: String): String = raw.filter { it.isDigit() }

    /** Unique id for a chat: package + direct/group + normalized title. */
    fun conversationKey(appPackage: String, isGroup: Boolean, title: String): String =
        "$appPackage|${if (isGroup) "g" else "d"}|${normalize(title)}"

    /** Robust name comparison used for group whitelists and contact profiles. */
    fun namesMatch(a: String, b: String): Boolean = matchScore(a, b) > 0

    /**
     * 3 = exact normalized match, 2 = same letters/digits, 1 = safe containment
     * (both sides >= 5 letters), 0 = no match. Phone numbers match on the last 8 digits.
     */
    fun matchScore(a: String, b: String): Int {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return 0
        if (na == nb) return 3
        val da = digits(a)
        val db = digits(b)
        if (da.length >= 7 && db.length >= 7 && da.takeLast(8) == db.takeLast(8)) return 3
        val ca = core(a)
        val cb = core(b)
        if (ca.isNotEmpty() && ca == cb) return 2
        if (ca.length >= 5 && cb.length >= 5 && (ca.contains(cb) || cb.contains(ca))) return 1
        return 0
    }

    /** Deterministic id for an incoming message (stable across notification re-posts). */
    fun messageId(conversationKey: String, sender: String, timestamp: Long, text: String): String =
        sha1("$conversationKey|${normalize(sender)}|$timestamp|${normalize(text).take(200)}")

    fun sha1(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> ((b.toInt() and 0xFF) + 0x100).toString(16).substring(1) }
    }
}
