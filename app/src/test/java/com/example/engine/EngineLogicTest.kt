package com.example.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the reply "brain": whitelist normalization, language/style detection,
 * তুমি/আপনি/তুই addressing, reply validation, memory save/forget/recall, adaptive personality,
 * prompt composition and reactions. Run with: ./gradlew :app:testDebugUnitTest
 */
class EngineLogicTest {
    private data class Mem(val key: String, val value: String, val kw: String, val ts: Long)

    private val failures = mutableListOf<String>()

    private fun check(name: String, cond: Boolean, detail: Any? = null) {
        if (!cond) failures += "$name -> $detail"
    }

    @Test
    fun engineBehavesAsSpecified() {

        // --- ChatIdentity: invisible chars in group titles (whitelist bug) ---
        val a = "DEPARTMENT OF BANGLA 🖤💥(ADDA GROUP)💥🖤"
        val b = "\u2068DEPARTMENT OF BANGLA 🖤\uFE0F💥(ADDA GROUP)💥🖤\u2069"
        check("group title with bidi/VS16 matches exactly", ChatIdentity.matchScore(a, b) == 3, ChatIdentity.matchScore(a, b))
        check("rule without emoji matches group", ChatIdentity.namesMatch("Department of Bangla", a))
        check("short rule does not over-match", !ChatIdentity.namesMatch("Ban", a))
        check("phone numbers match on last 8 digits", ChatIdentity.namesMatch("+8801712345678", "01712345678"))
        check("conversation keys equal across variants",
            ChatIdentity.conversationKey("com.facebook.orca", true, a) == ChatIdentity.conversationKey("com.facebook.orca", true, b))
        check("message id stable", ChatIdentity.messageId("k","Hafsa",1L,"hi") == ChatIdentity.messageId("k","Hafsa",1L,"hi "))

        // --- Language detection ---
        val s1 = LanguageStyleDetector.detect(listOf("Hi, kemon acho?"))
        check("Banglish detected", s1.script == ScriptStyle.BANGLISH, s1.script)
        check("tumi cue detected", s1.addressCue == AddressCue.TUMI, s1.addressCue)
        val s2 = LanguageStyleDetector.detect(listOf("তুমি কেমন আছো?"))
        check("Bangla unicode detected", s2.script == ScriptStyle.BANGLA_UNICODE, s2.script)
        val s3 = LanguageStyleDetector.detect(listOf("How are you?"))
        check("English detected", s3.script == ScriptStyle.ENGLISH, s3.script)
        val s4 = LanguageStyleDetector.detect(listOf("Tumi kmn acho?"))
        check("casual spelling kmn", s4.usesCasualSpelling && s4.script == ScriptStyle.BANGLISH, s4)
        val s5 = LanguageStyleDetector.detect(listOf("আজকে meeting টা কখন?"))
        check("Mixed detected", s5.script == ScriptStyle.MIXED_BN_EN || s5.script == ScriptStyle.BANGLA_UNICODE, s5.script)
        val s6 = LanguageStyleDetector.detect(listOf("ki koros tui?"))
        check("tui cue detected", s6.addressCue == AddressCue.TUI, s6.addressCue)

        // --- Addressing policy ---
        check("friend -> tumi", AddressingPolicy.resolve(AddressForm.AUTO, RelationshipKind.FRIEND, AddressCue.TUI, false) == AddressForm.TUMI)
        check("best friend -> tumi (never tui)", AddressingPolicy.resolve(AddressForm.AUTO, RelationshipKind.from("Best Friend"), AddressCue.NONE, false) == AddressForm.TUMI)
        check("explicit tui respected", AddressingPolicy.resolve(AddressForm.TUI, RelationshipKind.FRIEND, AddressCue.NONE, false) == AddressForm.TUI)
        check("professional -> apni", AddressingPolicy.resolve(AddressForm.AUTO, RelationshipKind.from("Client"), AddressCue.NONE, false) == AddressForm.APNI)
        check("unknown mirrors tumi", AddressingPolicy.resolve(AddressForm.AUTO, RelationshipKind.UNKNOWN, AddressCue.TUMI, false) == AddressForm.TUMI)
        check("GF relationship parsed", RelationshipKind.from("Girlfriend (GF)") == RelationshipKind.ROMANTIC)

        // --- Addressing validator on the screenshot reply ---
        val bad = "Hellow Hafsa! Ami bhalo achi, tumi kemon aso? Tumi toh Tor Bondhu jim-er sweet friend"
        val v = AddressingValidator.violations(bad, AddressForm.TUMI, false)
        check("detects 'Tor' violation", v.any { it.equals("Tor", true) }, v)
        check("tumi reply passes", AddressingValidator.violations("Hello! Ami bhalo achi. Tumi kemon acho?", AddressForm.TUMI, false).isEmpty())
        check("bangla tui detected", AddressingValidator.violations("তুই কেমন আছিস?", AddressForm.TUMI, false).size == 2)
        check("correction tui->tumi", AddressingValidator.correctTuiToTumi("তুই কেমন আছিস? Tor ki khobor") == "তুমি কেমন আছো? Tomar ki khobor",
            AddressingValidator.correctTuiToTumi("তুই কেমন আছিস? Tor ki khobor"))

        // --- Quality guard ---
        val q = ReplyQualityGuard.validate("Reply: \"Hellow! Ami valo achi\"", "Jim", AddressForm.TUMI, false, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT)
        check("cleans label, quotes and Hellow", q.cleaned == "Hello! Ami valo achi", q.cleaned)
        val q2 = ReplyQualityGuard.validate("আমি ভালো আছি", "Jim", AddressForm.TUMI, false, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT)
        check("flags script mismatch", q2.problems.any { "Bengali script" in it }, q2.problems)
        val q3 = ReplyQualityGuard.validate("[NO_REPLY]", "Jim", AddressForm.TUMI, true, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT)
        check("no-reply token", q3.noReply)

        // --- Memory brain ---
        val m1 = MemoryBrain.detect("tumar nam ami nehal disi mone rakhba")
        check("save detected (Hafsa)", m1.command == MemoryCommand.SAVE, m1)
        val f1 = MemoryBrain.heuristicExtract("tumar nam ami nehal disi mone rakhba", "Hafsa")
        check("assistant_name extracted", f1?.key == "assistant_name" && f1.value.startsWith("Nehal"), f1)
        val f2 = MemoryBrain.heuristicExtract("Class Sombar bondho, Brihospotibar khola, eita mone rakho.", "Rafi")
        check("class_off_day extracted", f2?.key == "class_off_day" && f2.value == "Sombar bondho, Brihospotibar khola", f2)
        check("forget detected", MemoryBrain.detect("oita vuila jao").command == MemoryCommand.FORGET)
        check("mone rekho na is forget", MemoryBrain.detect("eta mone rekho na").command == MemoryCommand.FORGET)
        check("eita vulo na is save", MemoryBrain.detect("kal 5 tay party, eita vulo na").command == MemoryCommand.SAVE)
        check("recall question", MemoryBrain.detect("tumar nam ki?").command == MemoryCommand.RECALL_QUESTION)
        check("secret flagged", MemoryBrain.detect("amar password 1234 mone rakho").containsSecret)
        check("bangla save", MemoryBrain.detect("আমার জন্মদিন ৫ মার্চ, মনে রেখো").command == MemoryCommand.SAVE)
        check("plain chat is NONE", MemoryBrain.detect("accha thik ase").command == MemoryCommand.NONE)

        val mems = listOf(
            Mem("assistant_name", "Nehal (Hafsa ei nam dise)", MemoryBrain.keywordsFor("assistant_name", "Nehal (Hafsa ei nam dise)"), 10),
            Mem("class_off_day", "Sombar bondho, Brihospotibar khola", MemoryBrain.keywordsFor("class_off_day", "Sombar bondho, Brihospotibar khola"), 20),
            Mem("birthday", "5 March", MemoryBrain.keywordsFor("birthday", "5 March"), 5)
        )
        val r1 = MemoryBrain.rank("tumar nam ki?", mems, { it.kw }, { it.ts }, explicitRecall = false)
        check("recall name -> assistant_name only", r1.map { it.key } == listOf("assistant_name"), r1.map { it.key })
        val r2 = MemoryBrain.rank("Class kobe bondho?", mems, { it.kw }, { it.ts }, explicitRecall = false)
        check("recall class -> class_off_day", r2.firstOrNull()?.key == "class_off_day", r2.map { it.key })
        val r3 = MemoryBrain.rank("kemon acho?", mems, { it.kw }, { it.ts }, explicitRecall = false)
        check("ordinary chat loads NO memory", r3.isEmpty(), r3.map { it.key })
        val r4 = MemoryBrain.rank("Age ki bolsilam?", mems, { it.kw }, { it.ts }, explicitRecall = true)
        check("explicit recall falls back to recent", r4.size == 3 && r4.first().key == "class_off_day", r4.map { it.key })
        val tgt = MemoryBrain.pickForgetTarget("amar birthday ta vuila jao", mems, { it.kw }, { it.ts })
        check("forget target by keyword", tgt?.key == "birthday", tgt)
        val tgt2 = MemoryBrain.pickForgetTarget("vuila jao", mems, { it.kw }, { it.ts })
        check("forget target defaults to most recent", tgt2?.key == "class_off_day", tgt2)
        check("extractor json parse", MemoryBrain.parseExtractorJson("Sure: {\"key\": \"Class Off Day\", \"value\": \"Sombar bondho\"}") == ExtractedFact("class_off_day", "Sombar bondho"))

        // --- Personality selector ---
        val p1 = PersonalitySelector.choose("ADAPTIVE", null, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("aj mon kharap 😢"), null)
        check("sad -> supportive", p1.primary == Personality.SUPPORTIVE, p1)
        val p2 = PersonalitySelector.choose("ADAPTIVE", null, emptySet(), RelationshipKind.TEACHER, GenderPresentation.MALE, false, listOf("love you ❤\uFE0F"), null)
        check("no romance for teacher", p2.primary != Personality.ROMANTIC_MAN && p2.primary != Personality.ROMANTIC_WOMAN, p2)
        val p3 = PersonalitySelector.choose("ADAPTIVE", null, emptySet(), RelationshipKind.ROMANTIC, GenderPresentation.FEMALE, false, listOf("miss you jaan"), null)
        check("partner affection -> romantic woman", p3.primary == Personality.ROMANTIC_WOMAN, p3)
        val p4 = PersonalitySelector.choose("FIXED", Personality.LITERARY, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("haha"), null)
        check("manual fixed overrides", p4.primary == Personality.LITERARY, p4)
        val p5 = PersonalitySelector.choose("ADAPTIVE", null, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("accha"), Personality.FUNNY)
        check("consistency keeps previous", p5.primary == Personality.FUNNY, p5)

        // --- Prompt composer smoke ---
        val ctx = ReplyContext(
            ownerName = "Jim", replyIdentity = "OWNER", appLabel = "Messenger", isGroup = false, chatName = "Hafsa", replyTarget = "Hafsa",
            newMessages = listOf(TranscriptLine("Hafsa", "hi", false, 1), TranscriptLine("Hafsa", "Kemon aco?", false, 2)),
            history = emptyList(), addressForm = AddressForm.TUMI, customAddress = "", relationship = RelationshipKind.FRIEND,
            relationshipLabel = "Friend", nickname = "", styleInstruction = LanguageStyleDetector.styleInstruction(s1, "MATCH", "Banglish"),
            personality = p1, customPersonality = "", gender = GenderPresentation.NEUTRAL, intensity = 3, formality = 1, romanticTone = 0,
            humorLevel = 2, emojiLevel = 2, poeticLanguage = false, useSlang = false, length = ResponseLength.auto(listOf("hi","Kemon aco?")),
            memories = emptyList(), memoryHistory = emptyList(), memoryActionNote = "", profileContext = emptyList(), groupContext = emptyList(),
            topicsToAvoid = "", specialInstructions = "", allowNoReply = false, replyFrequency = "SMART", isEmergency = false,
            customOfflineMessage = "", isFirstContact = true, imageCount = 0, inaccessibleImageCount = 0, nowLabel = "Sun 7:00 PM"
        )
        val cp = PromptComposer.compose(ctx)
        check("prompt has tumi rule", cp.system.contains("NEVER use তুই"))
        check("prompt groups both messages", cp.user.contains("Hafsa: hi") && cp.user.contains("Hafsa: Kemon aco?"))
        check("auto length short", ResponseLength.auto(listOf("hi","Kemon aco?")) == ResponseLength.SHORT)

        // --- Reaction planner ---
        check("funny -> 😂", ReactionPlanner.choose("hahaha 😂", listOf("😂","❤\uFE0F"), "HIGH", 0) == "😂")
        check("neutral -> none", ReactionPlanner.choose("kal dekha hobe", listOf("😂","❤\uFE0F"), "HIGH", 0) == null)


        assertTrue("Failed checks:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
