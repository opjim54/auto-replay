package com.example.engine

/** What a message is asking the memory system to do. */
enum class MemoryCommand { SAVE, FORGET, RECALL_QUESTION, NONE }

data class MemoryIntent(
    val command: MemoryCommand,
    /** True if the message explicitly refers to the past ("mone ase?", "age ki bolsilam?"). */
    val explicitRecall: Boolean,
    /** True if the message is a question (memory may be relevant if keywords overlap). */
    val isQuestion: Boolean,
    /** Messages that mention passwords / OTP / PIN are never stored. */
    val containsSecret: Boolean
)

data class ExtractedFact(val key: String, val value: String)

/**
 * Pure (Android-free) logic of the per-chat "brain":
 *  - detects save / forget / recall intents in Bangla, Banglish and English,
 *  - extracts a short key/value fact (heuristic fallback when the AI extractor is unavailable),
 *  - computes search keywords and ranks only the RELEVANT memories for a question,
 *    so long-term memory is never dumped into ordinary conversations (saves tokens & latency).
 */
object MemoryBrain {
    // Order matters: FORGET phrases are checked first because "mone rekho na" contains "mone rekh".
    private val FORGET_PATTERNS = listOf(
        "vuila jao", "vuila ja", "bhuila jao", "bhuila ja", "vule jao", "bhule jao", "vule ja", "bhule ja",
        "vulai jao", "bhulai jao", "vuile jao", "delete koro", "delete kore dao", "delete kor", "delete kore felo",
        "muche dao", "muche felo", "muchhe dao", "forget it", "forget this", "forget that", "forget about",
        "remove it", "remove this", "mone rekho na", "mone rakhio na", "mone rakhte hobe na", "mone rakhar dorkar nai",
        "ভুলে যাও", "ভুলে যা", "ভুইলা যাও", "মুছে দাও", "মুছে ফেলো", "ডিলিট কর", "মনে রেখো না", "মনে রাখতে হবে না"
    )
    private val SAVE_PATTERNS = listOf(
        "mone rakh", "mone rekh", "mone raikh", "mone rakba", "mone rakhba", "mone rakhis", "mone rakhio",
        "mone rakhben", "mone thake", "mone thakbe", "vulo na", "bhulo na", "vulba na", "bhulba na", "vuilo na",
        "bhuilo na", "vulis na", "bhulis na", "vulben na", "note kore rakh", "note kore nao", "note rakh", "likhe rakh",
        "save kore rakh", "save koro", "save kor", "save it", "save this", "save that", "remember this",
        "remember that", "remember it", "remember my", "please remember", "don't forget", "dont forget",
        "মনে রাখ", "মনে রেখ", "ভুলো না", "ভুলবে না", "ভুলিস না", "নোট করে রাখ", "সেভ করে রাখ", "সেভ করো", "লিখে রাখ"
    )
    private val RECALL_CUES = listOf(
        "mone ase", "mone ache", "mone acho", "mone pore", "mone ase ki", "remember", "bolsilam", "bolechilam",
        "bolchilam", "bolsila", "bolechile", "disilam", "dichilam", "disila", "dicchila", "age ki", "ager kotha",
        "save korsila", "rakhsila", "rekhecho", "rakhso", "ki bolsi", "ki bolechilam",
        "মনে আছে", "বলেছিলাম", "দিয়েছিলাম", "আগে কি", "আগে কী"
    )
    private val QUESTION_WORDS = Regex(
        "(?i)(\\?|(?<![a-z])(ki|kii|kobe|kothay|koi|kon|koto|ke|kar|what|when|where|which|who|whats|what's)(?![a-z])|কি|কী|কবে|কোথায়|কোন|কত|কে)"
    )
    private val SECRET_WORDS = Regex("(?i)(password|passcode|pass word|otp|pin code|\\bpin\\b|cvv|card number|পাসওয়ার্ড|ওটিপি)")

    private val FILLER = Regex(
        "(?i)(?<![\\p{L}])(eita|eta|oita|ota|ei kotha|please|pls|plz|ok|okay|accha|acha|ektu|ki|re|to|toh|bhai|vai)(?![\\p{L}])"
    )

    /** Words ignored when matching a question against saved memories. */
    private val STOP_WORDS = setOf(
        "ki", "kii", "kobe", "koi", "kothay", "kon", "koto", "ke", "kar", "ami", "amar", "tumi", "tomar", "tumar",
        "apni", "apnar", "eta", "eita", "oita", "ota", "na", "ar", "o", "to", "toh", "the", "a", "an", "is", "are",
        "what", "when", "where", "who", "which", "my", "your", "you", "i", "me", "mone", "ase", "ache", "acho",
        "bolo", "bolsilam", "bolsila", "age", "hoy", "hobe", "kore", "korbo", "please", "re", "bhai", "vai", "kotha",
        "কি", "কী", "কবে", "আমার", "তোমার", "আমি", "তুমি", "এটা", "ওটা", "মনে", "আছে", "বলো"
    )

    /** Aliases so a Banglish/Bangla question finds an English snake_case key. */
    private val KEY_ALIASES: Map<String, List<String>> = mapOf(
        "name" to listOf("nam", "naam", "name", "নাম"),
        "birthday" to listOf("birthday", "jonmodin", "jonmodine", "bday", "জন্মদিন"),
        "class" to listOf("class", "klass", "ক্লাস", "bondho", "khola", "off", "chuti"),
        "exam" to listOf("exam", "porikkha", "porikha", "পরীক্ষা"),
        "phone" to listOf("phone", "number", "nombor", "mobile", "ফোন", "নাম্বার"),
        "address" to listOf("address", "thikana", "basa", "bari", "ঠিকানা", "বাসা"),
        "meeting" to listOf("meeting", "dekha", "appointment", "দেখা"),
        "food" to listOf("khabar", "food", "favorite", "fav", "pochondo", "পছন্দ"),
        "color" to listOf("color", "colour", "rong", "রং"),
        "day" to listOf("sombar", "mongolbar", "budhbar", "brihospotibar", "shukrobar", "shonibar", "robibar")
    )

    private fun normalize(text: String): String = ChatIdentity.normalize(text)

    fun detect(text: String): MemoryIntent {
        val t = normalize(text)
        val secret = SECRET_WORDS.containsMatchIn(t)
        val isQuestion = QUESTION_WORDS.containsMatchIn(t)
        val explicitRecall = RECALL_CUES.any { it in t }
        val command = when {
            FORGET_PATTERNS.any { it in t } -> MemoryCommand.FORGET
            SAVE_PATTERNS.any { it in t } && !(isQuestion && explicitRecall) -> MemoryCommand.SAVE
            isQuestion || explicitRecall -> MemoryCommand.RECALL_QUESTION
            else -> MemoryCommand.NONE
        }
        return MemoryIntent(command, explicitRecall, isQuestion, secret)
    }

    /** Removes the trigger phrase and filler, keeping only the fact itself. */
    fun stripTriggers(text: String): String {
        var out = ChatIdentity.clean(text)
        (FORGET_PATTERNS + SAVE_PATTERNS).sortedByDescending { it.length }.forEach { phrase ->
            out = out.replace(Regex(Regex.escape(phrase) + "[\\p{L}\\p{M}]*", RegexOption.IGNORE_CASE), " ")
        }
        out = out.replace(FILLER, " ")
        return out.replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', '.', '!', '?', '।', ' ', '-', ':')
            .trim()
    }

    /**
     * Heuristic key/value extraction (used when the AI extractor is unavailable or fails).
     * Example: "Class Sombar bondho, Brihospotibar khola, eita mone rakho."
     *          -> key=class_off_day, value="Sombar bondho, Brihospotibar khola"
     */
    fun heuristicExtract(text: String, sender: String): ExtractedFact? {
        val fact = stripTriggers(text)
        if (fact.length < 2) return null
        val lower = fact.lowercase()
        fun has(vararg words: String) = words.any { w ->
            Regex("(?<![\\p{L}])${Regex.escape(w)}(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        }
        val key = when {
            has("nam", "naam", "name", "নাম") && has("tomar", "tumar", "tor", "your", "তোমার", "তোর") -> "assistant_name"
            has("nam", "naam", "name", "নাম") && has("amar", "my", "আমার") -> "sender_name"
            has("nam", "naam", "name", "নাম") -> "name"
            has("birthday", "jonmodin", "bday", "জন্মদিন") -> "birthday"
            has("class", "ক্লাস") && has("bondho", "off", "chuti", "khola", "বন্ধ", "ছুটি") -> "class_off_day"
            has("class", "ক্লাস") -> "class_schedule"
            has("exam", "porikkha", "porikha", "পরীক্ষা") -> "exam"
            has("phone", "number", "nombor", "mobile", "ফোন") -> "phone_number"
            has("address", "thikana", "basa", "ঠিকানা") -> "address"
            has("meeting", "appointment", "dekha") -> "meeting"
            else -> {
                val words = lower.split(Regex("[^\\p{L}\\p{N}]+"))
                    .filter { it.length >= 3 && it !in STOP_WORDS }
                    .take(2)
                if (words.isEmpty()) "note" else "note_" + words.joinToString("_") { asciiSlug(it) }.trim('_')
            }
        }
        val value = when (key) {
            "class_off_day", "class_schedule" -> fact.replace(Regex("(?i)^(class|ক্লাস)\\s*[:,-]?\\s*"), "")
            "assistant_name", "sender_name", "name" -> extractName(fact) ?: fact
            else -> fact
        }.take(160).trim().ifBlank { fact.take(160) }
        val annotated = if (key == "assistant_name" && sender.isNotBlank()) "$value ($sender ei nam dise)" else value
        return ExtractedFact(key.take(48), annotated)
    }

    private val NAME_SKIP = setOf(
        "ami", "amar", "tumi", "tumar", "tomar", "tor", "ei", "holo", "hocche", "hoilo", "is", "to", "ta", "my", "your",
        "dilam", "disi", "dichi", "dise", "dilo", "rakhlam", "rakhsi", "rakhchi", "naam", "nam", "name", "the",
        "আমি", "আমার", "তোমার", "তোর", "হলো", "দিলাম", "দিয়েছি", "নাম"
    )

    /** "tumar nam ami nehal disi" -> "Nehal"; "amar nam Hafsa" -> "Hafsa". */
    fun extractName(fact: String): String? {
        val words = ChatIdentity.clean(fact).split(Regex("[^\\p{L}\\p{M}]+")).filter { it.isNotBlank() }
        val idx = words.indexOfFirst { it.lowercase() in setOf("nam", "naam", "name", "নাম") }
        if (idx < 0) return null
        val after = words.drop(idx + 1).firstOrNull { it.lowercase() !in NAME_SKIP && it.length >= 2 }
        val before = words.take(idx).lastOrNull { it.lowercase() !in NAME_SKIP && it.length >= 2 }
        val picked = after ?: before ?: return null
        return picked.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun asciiSlug(word: String): String =
        word.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.ifBlank { "x" }

    private fun jsonField(raw: String, field: String): String? {
        val m = Regex("\"$field\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(raw) ?: return null
        return m.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\n", " ")
            .replace("\\\\", "\\")
    }

    /** Parses the AI extractor's JSON answer: {"key": "...", "value": "..."} (tolerates extra text). */
    fun parseExtractorJson(raw: String): ExtractedFact? {
        val key = jsonField(raw, "key")?.lowercase()
            ?.replace(Regex("[^a-z0-9_]+"), "_")?.trim('_')?.take(48)
        val value = jsonField(raw, "value")?.trim()?.take(160)
        if (key.isNullOrBlank() || value.isNullOrBlank()) return null
        return ExtractedFact(key, value)
    }

    /** Search keywords stored alongside a memory: value words + key words + aliases. */
    fun keywordsFor(key: String, value: String): String {
        val words = mutableSetOf<String>()
        key.split('_').filter { it.length >= 2 }.forEach { part ->
            words += part
            KEY_ALIASES[part]?.let { words += it }
        }
        KEY_ALIASES.forEach { (canonical, aliases) ->
            if (key.contains(canonical)) words += aliases
        }
        tokenize(value).forEach { words += it }
        return words.joinToString(" ")
    }

    fun tokenize(text: String): List<String> =
        normalize(text).split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }

    /**
     * Ranks memories by keyword overlap with the question. Only memories with overlap > 0 are
     * returned; when the question is an explicit recall ("age ki bolsilam?") and nothing overlaps,
     * the [fallbackRecent] most recent memories are returned instead.
     */
    fun <T> rank(
        question: String,
        items: List<T>,
        keywordsOf: (T) -> String,
        recencyOf: (T) -> Long,
        explicitRecall: Boolean,
        limit: Int = 5,
        fallbackRecent: Int = 3
    ): List<T> {
        val q = tokenize(question).toSet()
        val scored = items.map { item ->
            val kw = keywordsOf(item).split(' ').filter { it.isNotBlank() }.toSet()
            item to q.count { token -> kw.contains(token) || kw.any { k -> k.length >= 4 && token.length >= 4 && (k.startsWith(token) || token.startsWith(k)) } }
        }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<T, Int>> { it.second }.thenByDescending { recencyOf(it.first) })
            .map { it.first }
        if (scored.isNotEmpty()) return scored.take(limit)
        return if (explicitRecall) items.sortedByDescending(recencyOf).take(fallbackRecent) else emptyList()
    }

    /** Picks which memory a "vuila jao / delete koro" message refers to. */
    fun <T> pickForgetTarget(text: String, items: List<T>, keywordsOf: (T) -> String, recencyOf: (T) -> Long): T? {
        if (items.isEmpty()) return null
        val ranked = rank(stripTriggers(text), items, keywordsOf, recencyOf, explicitRecall = false, limit = 1)
        return ranked.firstOrNull() ?: items.maxByOrNull(recencyOf)
    }
}
