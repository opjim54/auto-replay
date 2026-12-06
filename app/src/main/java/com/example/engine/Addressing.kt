package com.example.engine

/** Form of address the AI must use with a contact. */
enum class AddressForm(val label: String) {
    AUTO("Automatic"),
    TUMI("তুমি / তোমার"),
    APNI("আপনি / আপনার"),
    TUI("তুই / তোর"),
    CUSTOM("Custom");

    companion object {
        fun parse(raw: String?): AddressForm = entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

/** Normalized relationship categories (free-text relationships are mapped onto these). */
enum class RelationshipKind(val label: String) {
    BEST_FRIEND("Best friend"),
    FRIEND("Friend"),
    ROMANTIC("Girlfriend / Boyfriend / Partner"),
    CLOSE("Close person"),
    CLASSMATE("Classmate"),
    PARENT("Parent"),
    SIBLING("Sibling"),
    ELDER_RELATIVE("Elder relative"),
    RELATIVE("Relative"),
    TEACHER("Teacher"),
    COLLEAGUE("Colleague"),
    PROFESSIONAL("Professional contact"),
    UNKNOWN("Unknown");

    val isRomantic: Boolean get() = this == ROMANTIC
    val isFormal: Boolean get() = this == TEACHER || this == PROFESSIONAL || this == COLLEAGUE || this == ELDER_RELATIVE
    val isFamily: Boolean get() = this == PARENT || this == SIBLING || this == ELDER_RELATIVE || this == RELATIVE

    companion object {
        fun from(raw: String?): RelationshipKind {
            val r = raw.orEmpty().lowercase()
            if (r.isBlank()) return UNKNOWN
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }?.let { return it }
            return when {
                "best" in r -> BEST_FRIEND
                "girlfriend" in r || "boyfriend" in r || Regex("\\b(gf|bf)\\b").containsMatchIn(r) ||
                    "wife" in r || "husband" in r || "partner" in r || "jaan" in r || "spouse" in r || "fiance" in r -> ROMANTIC
                "class" in r || "batch" in r -> CLASSMATE
                "mom" in r || "mother" in r || "dad" in r || "father" in r || "ammu" in r || "abbu" in r ||
                    "parent" in r || "maa" in r || "baba" in r -> PARENT
                "brother" in r || "sister" in r || "sibling" in r || "bhai" in r || "bon" in r || "apu" in r -> SIBLING
                "uncle" in r || "aunt" in r || "grand" in r || "nana" in r || "nani" in r || "dada" in r ||
                    "dadi" in r || "mama" in r || "chacha" in r || "khala" in r || "fupu" in r || "elder" in r -> ELDER_RELATIVE
                "family" in r || "relative" in r || "cousin" in r -> RELATIVE
                "teacher" in r || "sir" in r || "madam" in r || "professor" in r || "mentor" in r -> TEACHER
                "colleague" in r || "office" in r || "coworker" in r || "co-worker" in r -> COLLEAGUE
                "client" in r || "boss" in r || "professional" in r || "business" in r || "customer" in r -> PROFESSIONAL
                "close" in r -> CLOSE
                "friend" in r || "dost" in r || "bondhu" in r -> FRIEND
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Decides how to address a person. Priority:
 *  1. The user's explicit per-contact choice (always wins).
 *  2. Relationship defaults (friend / best friend / partner / close -> তুমি; professional -> আপনি).
 *  3. Mirror the sender's own register for unknown contacts (never escalate to তুই automatically).
 */
object AddressingPolicy {
    fun resolve(
        profileForm: AddressForm,
        relationship: RelationshipKind,
        senderCue: AddressCue,
        isGroup: Boolean
    ): AddressForm {
        if (profileForm != AddressForm.AUTO) return profileForm
        return when (relationship) {
            RelationshipKind.BEST_FRIEND, RelationshipKind.FRIEND, RelationshipKind.ROMANTIC,
            RelationshipKind.CLOSE, RelationshipKind.CLASSMATE, RelationshipKind.SIBLING,
            RelationshipKind.PARENT -> AddressForm.TUMI
            RelationshipKind.TEACHER, RelationshipKind.COLLEAGUE, RelationshipKind.PROFESSIONAL,
            RelationshipKind.ELDER_RELATIVE -> AddressForm.APNI
            RelationshipKind.RELATIVE, RelationshipKind.UNKNOWN -> when (senderCue) {
                AddressCue.APNI -> AddressForm.APNI
                AddressCue.TUMI, AddressCue.TUI -> AddressForm.TUMI // never auto-escalate to তুই
                AddressCue.NONE -> if (isGroup) AddressForm.TUMI else AddressForm.APNI
            }
        }
    }

    fun instruction(form: AddressForm, customAddress: String, addresseeName: String): String = when (form) {
        AddressForm.TUMI ->
            "Address $addresseeName with তুমি/তোমার/তোমাকে (Banglish: tumi/tomar/tomake) and matching verb forms " +
                "(acho, korcho, jabe/jaba, khaiso). NEVER use তুই/তোর/তোকে (tui/tor/toke) or তুই-verb forms (achis, korchis, jabi)."
        AddressForm.APNI ->
            "Address $addresseeName respectfully with আপনি/আপনার/আপনাকে (Banglish: apni/apnar/apnake) and matching verb forms " +
                "(achen, korchen, jaben). Never use তুমি or তুই forms."
        AddressForm.TUI ->
            "The owner explicitly chose তুই/তোর (Banglish: tui/tor/toke) for $addresseeName — use it naturally and affectionately, never rudely."
        AddressForm.CUSTOM ->
            "Address $addresseeName exactly like this (owner's instruction): ${customAddress.ifBlank { "politely" }}."
        AddressForm.AUTO -> "Address $addresseeName politely, mirroring how they address you."
    }
}

/**
 * Validates a generated reply against the required form of address. Violations trigger ONE
 * regeneration with a corrective instruction; only if the model still fails is a minimal
 * deterministic pronoun correction applied (last resort, never the primary mechanism).
 */
object AddressingValidator {
    private const val BN_L = "(?<![\\p{L}\\p{M}])"
    private const val BN_R = "(?![\\p{L}\\p{M}])"
    private val TUI_LATIN = Regex("(?i)(?<![a-z])(tui|tor|toke|tore|tora|torey|achis|asis|korchis|korsis|korish|jabi|khabi|bolbi|korbi|dibi|parbi|ashbi|asbi)(?![a-z])")
    private val TUI_BN = Regex("$BN_L(তুই|তোর|তোকে|তোরে|তোরা|আছিস|করছিস|করিস|যাবি|খাবি|বলবি|করবি|দিবি|পারবি|আসবি)$BN_R")
    private val TUMI_LATIN = Regex("(?i)(?<![a-z])(tumi|tomar|tumar|tomake|tumake|tmi|tmr)(?![a-z])")
    private val TUMI_BN = Regex("$BN_L(তুমি|তোমার|তোমাকে)$BN_R")
    private val APNI_LATIN = Regex("(?i)(?<![a-z])(apni|apnar|apnake)(?![a-z])")
    private val APNI_BN = Regex("$BN_L(আপনি|আপনার|আপনাকে)$BN_R")

    fun violations(reply: String, form: AddressForm, isGroup: Boolean): List<String> {
        val found = mutableListOf<String>()
        fun collect(r: Regex) = r.findAll(reply).forEach { found += it.value }
        when (form) {
            AddressForm.TUI, AddressForm.CUSTOM, AddressForm.AUTO -> Unit
            AddressForm.TUMI -> {
                collect(TUI_LATIN); collect(TUI_BN)
                if (!isGroup) { collect(APNI_LATIN); collect(APNI_BN) }
            }
            AddressForm.APNI -> {
                collect(TUI_LATIN); collect(TUI_BN)
                if (!isGroup) { collect(TUMI_LATIN); collect(TUMI_BN) }
            }
        }
        return found.distinct()
    }

    /** Last-resort correction of the most common তুই-forms into তুমি-forms. */
    fun correctTuiToTumi(reply: String): String {
        val pairs = listOf(
            "তুই" to "তুমি", "তোর" to "তোমার", "তোকে" to "তোমাকে", "তোরে" to "তোমাকে", "তোরা" to "তোমরা",
            "আছিস" to "আছো", "করছিস" to "করছো", "করিস" to "করো", "যাবি" to "যাবে", "খাবি" to "খাবে",
            "বলবি" to "বলবে", "করবি" to "করবে", "দিবি" to "দিবে", "পারবি" to "পারবে", "আসবি" to "আসবে"
        )
        var out = reply
        for ((from, to) in pairs) {
            out = out.replace(Regex("$BN_L$from$BN_R"), to)
        }
        val latin = listOf(
            "tui" to "tumi", "tor" to "tomar", "toke" to "tomake", "tore" to "tomake", "tora" to "tomra",
            "torey" to "tomake", "achis" to "acho", "asis" to "aso", "korchis" to "korcho", "korsis" to "korso",
            "korish" to "koro", "jabi" to "jabe", "khabi" to "khabe", "bolbi" to "bolbe", "korbi" to "korbe",
            "dibi" to "dibe", "parbi" to "parbe", "ashbi" to "ashbe", "asbi" to "asbe"
        )
        for ((from, to) in latin) {
            out = Regex("(?i)(?<![a-z])$from(?![a-z])").replace(out) { m ->
                if (m.value.first().isUpperCase()) to.replaceFirstChar { it.uppercase() } else to
            }
        }
        return out
    }
}
