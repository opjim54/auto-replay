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

        // --- Upgraded AI Character traits & Adaptive preference ---
        check("all 12 personalities have rich promptTraits",
            Personality.entries.all { it.promptTraits.length >= 40 && it.description.isNotBlank() })
        val pPref = PersonalitySelector.choose("ADAPTIVE", Personality.LITERARY, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("kemon acho"), null)
        check("adaptive uses manual preference when no strong signal", pPref.primary == Personality.LITERARY, pPref)
        val pSadOverride = PersonalitySelector.choose("ADAPTIVE", Personality.FUNNY, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("aj onk mon kharap"), null)
        check("explicit Funny stays primary but is guarded when sender is sad",
            pSadOverride.primary == Personality.FUNNY && pSadOverride.secondary == Personality.SUPPORTIVE && pSadOverride.moodNote.contains("no jokes"), pSadOverride)
        val pNoExplicit = PersonalitySelector.choose("ADAPTIVE", Personality.FRIENDLY, emptySet(), RelationshipKind.FRIEND, GenderPresentation.NEUTRAL, false, listOf("aj onk mon kharap"), null)
        check("non-explicit adaptive still switches to Supportive when sad", pNoExplicit.primary == Personality.SUPPORTIVE, pNoExplicit)

        // --- Anti-robotic & anti-repetition ReplyQualityGuard ---
        val robotic = ReplyQualityGuard.validate("Certainly! As an AI, I understand how you feel and I hope this helps.", "Jim", AddressForm.TUMI, false, ScriptStyle.ENGLISH, "MATCH", ResponseLength.BALANCED)
        check("flags robotic AI phrases", robotic.problems.any { "robotic" in it }, robotic.problems)
        val repeat = ReplyQualityGuard.validate(
            "Accha thik ase ami ekhon ektu busy achi.",
            "Jim",
            AddressForm.TUMI,
            false,
            ScriptStyle.BANGLISH,
            "MATCH",
            ResponseLength.SHORT,
            recentOutgoing = listOf("Accha thik ase ami ekhon ektu busy achi")
        )
        check("flags near-duplicate recent reply", repeat.problems.any { "repeated" in it }, repeat.problems)

        // --- PromptComposer recentOutgoing + humanization ---
        val ctxWithHistory = ctx.copy(recentOutgoing = listOf("Bhalo achi, tumi?"))
        val cp2 = PromptComposer.compose(ctxWithHistory)
        check("prompt includes recentOutgoing guard", cp2.user.contains("RECENT REPLIES YOU ALREADY SENT") && cp2.user.contains("Bhalo achi, tumi?"))
        check("prompt forbids robotic cliches", cp2.system.contains("robotic AI"))

        assertTrue("Failed checks:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun naturalVoicePlayerNormalizesAndSplitsMixedLanguageSpeech() {
        val raw = "Hey **boss**! Check https://example.com → এখন সব ঠিক আছে। Wait... done!"
        val chunks = com.example.ai.NaturalVoicePlayer.prepareSpeechChunks(raw)
        assertTrue("Expected non-empty speech chunks", chunks.isNotEmpty())
        assertTrue("Markdown/URL stripped cleanly", chunks.none { "*" in it.text || "https://" in it.text })
        assertTrue("Detected Bengali chunk", chunks.any { it.localeTag == "bn" })
        assertTrue("Detected English chunk", chunks.any { it.localeTag == "en" })
    }

    @Test
    fun groupMemberMatcherAndPromptComposerIsolateAndFormatNicknames() {
        val rahim = com.example.data.local.GroupMemberEntity(
            id = 1L,
            groupProfileId = 42L,
            actualName = "Rahim Uddin",
            nickname = "Raj",
            preferredCallingName = "Raju",
            relationship = "Friend",
            groupRole = "Admin",
            personalDetails = "Studying CSE in Dhaka"
        )
        val sara = com.example.data.local.GroupMemberEntity(
            id = 2L,
            groupProfileId = 42L,
            actualName = "Sara Rahman",
            nickname = "",
            preferredCallingName = "Sara Apu",
            relationship = "Colleague"
        )
        val members = listOf(rahim, sara)

        val matchedByActual = GroupMemberMatcher.matchMember("Rahim Uddin", members)
        assertTrue("Expected Rahim Uddin match", matchedByActual?.id == 1L && matchedByActual.effectiveCallingName() == "Raju")

        val matchedByNick = GroupMemberMatcher.matchMember("Raj", members)
        assertTrue("Expected nickname Raj match", matchedByNick?.id == 1L)

        val noMatch = GroupMemberMatcher.matchMember("KarimMia", members)
        assertTrue("Unlisted sender must not confuse with Rahim or Sara", noMatch == null)

        val legacyParsed = GroupMemberMatcher.parseLegacyMembersText(
            groupProfileId = 99L,
            rawMembers = "Rahim - Friend - Raju, Sara - Sister"
        )
        assertTrue("Expected 2 parsed members", legacyParsed.size == 2)
        assertTrue(legacyParsed[0].actualName == "Rahim" && legacyParsed[0].preferredCallingName == "Raju")
        assertTrue(legacyParsed[1].actualName == "Sara" && legacyParsed[1].relationship == "Sister")

        val sBanglish = LanguageStyleDetector.detect(listOf("Koi re Raju?"))
        val groupCtx = ReplyContext(
            ownerName = "Rafiq",
            replyIdentity = "ASSISTANT",
            appLabel = "WhatsApp",
            isGroup = true,
            chatName = "CSE Squad",
            replyTarget = "Rahim Uddin",
            newMessages = listOf(TranscriptLine("Rahim Uddin", "Meeting kobe?", false, 100L)),
            history = emptyList(),
            addressForm = AddressForm.TUMI,
            customAddress = "",
            relationship = RelationshipKind.FRIEND,
            relationshipLabel = "Friend",
            nickname = "",
            styleInstruction = LanguageStyleDetector.styleInstruction(sBanglish, "MATCH", "Banglish"),
            personality = PersonalityChoice(Personality.FRIENDLY, null, "friendly", adaptive = false),
            customPersonality = "",
            gender = GenderPresentation.NEUTRAL,
            intensity = 3,
            formality = 1,
            romanticTone = 0,
            humorLevel = 2,
            emojiLevel = 2,
            poeticLanguage = false,
            useSlang = false,
            length = ResponseLength.SHORT,
            memories = emptyList(),
            memoryHistory = emptyList(),
            memoryActionNote = "",
            profileContext = emptyList(),
            groupContext = listOf("Purpose: Project coordination"),
            topicsToAvoid = "",
            specialInstructions = "",
            allowNoReply = true,
            replyFrequency = "SMART",
            isEmergency = false,
            customOfflineMessage = "",
            isFirstContact = false,
            imageCount = 0,
            inaccessibleImageCount = 0,
            nowLabel = "Mon 10:00 AM",
            activeMemberCallName = "Raju",
            activeMemberSummary = GroupMemberMatcher.formatMemberContext(rahim),
            groupMembersDirectory = GroupMemberMatcher.formatDirectory(members)
        )
        val composed = PromptComposer.compose(groupCtx)
        assertTrue("Prompt system should include ACTIVE GROUP SENDER", composed.system.contains("ACTIVE GROUP SENDER"))
        assertTrue("Prompt system should include calling name Raju", composed.system.contains("Raju"))
        assertTrue("Prompt system should include GROUP MEMBERS DIRECTORY", composed.system.contains("GROUP MEMBERS DIRECTORY"))
    }

    @Test
    fun offlineAssistantPolicyAndTopicExtractorBehaveAccurately() {
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("Who are you?"))
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("Tumi ke?"))
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("Tumi ki pagol hoyecho?"))
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("তুমি কি পাগল হয়েছো?"))
        assertTrue(OfflineAssistantPolicy.isHostileOrSkeptical("Tumi ki pagol hoyecho?"))

        val bnDisclosure = OfflineAssistantPolicy.disclosureForScript(ScriptStyle.BANGLA_UNICODE, "Rafiq")
        assertTrue("Must contain configured owner name Rafiq", bnDisclosure.contains("Rafiq"))
        assertTrue("Must not contain hardcoded Jim", !bnDisclosure.contains("Jim", ignoreCase = true))
        assertTrue(
            "Exact Bengali disclosure structure expected",
            bnDisclosure == "Rafiq এখন অফলাইন। আমি তার অ্যাসিস্ট্যান্ট, তার হয়ে রিপ্লাই দিচ্ছি। দরকারি কিছু থাকলে বলতে পারেন, আমি বিষয়টা নোট করে রাখব। Rafiq অনলাইন হলে আপনার মেসেজ দেখে নেবে।"
        )

        val leakedJimCheck = ReplyQualityGuard.validate(
            raw = "Jim এখন অফলাইনে আছে, আমি তার AI Assistant।",
            ownerName = "Rafiq",
            form = AddressForm.APNI,
            isGroup = false,
            expectedScript = ScriptStyle.BANGLA_UNICODE,
            languageMode = "MATCH",
            length = ResponseLength.BALANCED,
            isIdentityQuery = true
        )
        assertTrue(
            "Should flag hardcoded Jim leak when configured ownerName is Rafiq",
            leakedJimCheck.problems.any { it.contains("wrong owner name", ignoreCase = true) }
        )

        val cleanOwnerCheck = ReplyQualityGuard.validate(
            raw = bnDisclosure,
            ownerName = "Rafiq",
            form = AddressForm.APNI,
            isGroup = false,
            expectedScript = ScriptStyle.BANGLA_UNICODE,
            languageMode = "MATCH",
            length = ResponseLength.BALANCED,
            isIdentityQuery = true
        )
        assertTrue("Configured disclosure should pass owner-name check: ${cleanOwnerCheck.problems}", cleanOwnerCheck.problems.isEmpty())

        assertTrue("Casual greeting should be ignored", OfflineTopicExtractor.extract(listOf("hi")) == null)
        assertTrue("Casual kemon acho should be ignored", OfflineTopicExtractor.extract(listOf("kemon acho")) == null)
        assertTrue("Casual ok should be ignored", OfflineTopicExtractor.extract(listOf("ok")) == null)

        val important = OfflineTopicExtractor.extract(listOf("Kal 10 tay meeting ache, project file pathao"))
        assertTrue("Important topic should be extracted", important != null && !important.isUrgent)
        assertTrue("Summary keeps detail", important?.summary?.contains("project file") == true)

        val urgent = OfflineTopicExtractor.extract(listOf("Urgent call me hospital"))
        assertTrue("Urgent topic should be flagged isUrgent", urgent != null && urgent.isUrgent && urgent.topic.startsWith("[Urgent]"))

        val followUp = OfflineTopicExtractor.extract(
            messages = listOf("Amar laptop charger tomar bag e rekhe aschi"),
            previousAssistantOfferedNote = true
        )
        assertTrue("Substantive follow-up after assistant note offer should be saved", followUp != null)
    }

    @Test
    fun literaryCharacterPoeticGuruGombhirAndUseSlangRules() {
        assertTrue(Personality.LITERARY.promptTraits.contains("কর্ণদ্বয় ব্যাকুল হয়ে আছে"))
        assertTrue(Personality.entries.all { it.promptTraits.length >= 90 })

        // Adaptive mode must preserve user-selected Literary character even on mild humor cues
        val stayLiterary = PersonalitySelector.choose(
            mode = "ADAPTIVE",
            manual = Personality.LITERARY,
            enabled = Personality.DEFAULT_LIBRARY,
            relationship = RelationshipKind.FRIEND,
            gender = GenderPresentation.NEUTRAL,
            isGroup = false,
            incomingTexts = listOf("hahaha keno bolcho?"),
            previous = null
        )
        assertTrue("Selected Literary character must stay primary", stayLiterary.primary == Personality.LITERARY)

        val bnStyle = LanguageStyleDetector.detect(listOf("কেমন আছো?"))
        val poeticPrompt = PromptComposer.compose(
            ReplyContext(
                ownerName = "Jim", replyIdentity = "OWNER", appLabel = "Messenger", isGroup = false,
                chatName = "Hafsa", replyTarget = "Hafsa",
                newMessages = listOf(TranscriptLine("Hafsa", "কেমন আছো?", false, 1L)),
                history = emptyList(), addressForm = AddressForm.TUMI, customAddress = "",
                relationship = RelationshipKind.FRIEND, relationshipLabel = "Friend", nickname = "",
                styleInstruction = LanguageStyleDetector.styleInstruction(bnStyle, "MATCH", "Bangla"),
                personality = stayLiterary, customPersonality = "", gender = GenderPresentation.NEUTRAL,
                intensity = 4, formality = 2, romanticTone = 0, humorLevel = 1, emojiLevel = 1,
                poeticLanguage = true, useSlang = true, length = ResponseLength.SHORT,
                memories = emptyList(), memoryHistory = emptyList(), memoryActionNote = "",
                profileContext = emptyList(), groupContext = emptyList(), topicsToAvoid = "",
                specialInstructions = "", allowNoReply = false, replyFrequency = "SMART",
                isEmergency = false, customOfflineMessage = "", isFirstContact = false,
                imageCount = 0, inaccessibleImageCount = 0, nowLabel = "Sun 8:00 PM"
            )
        )
        assertTrue(poeticPrompt.system.contains("GURU-GOMBHIR LITERARY LANGUAGE"))
        assertTrue(poeticPrompt.system.contains("কর্ণদ্বয় ব্যাকুল হয়ে আছে"))
        assertTrue("Literary/Poetic dignity must suppress street slang", !poeticPrompt.system.contains("USE SLANG (ON)"))

        val slangPrompt = PromptComposer.compose(
            ReplyContext(
                ownerName = "Jim", replyIdentity = "OWNER", appLabel = "Messenger", isGroup = false,
                chatName = "Sajib", replyTarget = "Sajib",
                newMessages = listOf(TranscriptLine("Sajib", "ki obostha?", false, 2L)),
                history = emptyList(), addressForm = AddressForm.TUMI, customAddress = "",
                relationship = RelationshipKind.BEST_FRIEND, relationshipLabel = "Best friend", nickname = "",
                styleInstruction = LanguageStyleDetector.styleInstruction(LanguageStyleDetector.detect(listOf("ki obostha?")), "MATCH", "Banglish"),
                personality = PersonalityChoice(Personality.CASUAL, null, "casual", adaptive = false),
                customPersonality = "", gender = GenderPresentation.NEUTRAL,
                intensity = 3, formality = 0, romanticTone = 0, humorLevel = 2, emojiLevel = 2,
                poeticLanguage = false, useSlang = true, length = ResponseLength.SHORT,
                memories = emptyList(), memoryHistory = emptyList(), memoryActionNote = "",
                profileContext = emptyList(), groupContext = emptyList(), topicsToAvoid = "",
                specialInstructions = "", allowNoReply = false, replyFrequency = "SMART",
                isEmergency = false, customOfflineMessage = "", isFirstContact = false,
                imageCount = 0, inaccessibleImageCount = 0, nowLabel = "Sun 8:05 PM"
            )
        )
        assertTrue(slangPrompt.system.contains("USE SLANG (ON)"))
        assertTrue(slangPrompt.system.contains("pera nai"))
    }

    @Test
    fun groupReplyGatekeeperFiltersTrivialChatterAndRespectsAllThreeModes() {
        val owners = listOf("Jim")
        val others = listOf("Karim", "Raju", "Sara")

        // SMART mode skips trivial banter, reactions, off-topic statements, and messages aimed at other members
        assertTrue(!GroupReplyGatekeeper.evaluate("SMART", listOf("hahaha 😂"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(!GroupReplyGatekeeper.evaluate("SMART", listOf("ok accha"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(!GroupReplyGatekeeper.evaluate("SMART", listOf("Karim tui koi re?"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(!GroupReplyGatekeeper.evaluate("SMART", listOf("Ami bashay jaitesi ekhon"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)

        // SMART mode allows direct mentions, questions, group topics, identity queries, and emergencies
        assertTrue(GroupReplyGatekeeper.evaluate("SMART", listOf("Kal class kobe sir ki bolsen?"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(GroupReplyGatekeeper.evaluate("SMART", listOf("@Jim koi tui?"), owners, others, "Class notes", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(GroupReplyGatekeeper.evaluate("SMART", listOf("Tumi ke? Ken reply diccho?"), owners, others, "Class notes", false, true, false, false, null, 100_000L, false).shouldReply)

        // MENTIONS_ONLY rejects unmentioned group questions & avoids partial word false-positives ("time" != "im")
        assertTrue(!GroupReplyGatekeeper.evaluate("MENTIONS_ONLY", listOf("Kal exam kobe?"), owners, others, "", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(!GroupReplyGatekeeper.evaluate("MENTIONS_ONLY", listOf("What time is dinner?"), listOf("Im"), others, "", false, false, false, false, null, 100_000L, false).shouldReply)
        assertTrue(GroupReplyGatekeeper.evaluate("MENTIONS_ONLY", listOf("Jim bhai file ta pathao"), owners, others, "", false, false, false, false, null, 100_000L, false).shouldReply)

        // ALWAYS mode accepts any non-empty group batch
        assertTrue(GroupReplyGatekeeper.evaluate("ALWAYS", listOf("hahaha"), owners, others, "", false, false, false, false, null, 100_000L, false).shouldReply)
    }

    @Test
    fun emojiKnowledgeSpellingAndAntiInterrogationWorkInInboxAndGroups() {
        // Crying emoji alone -> genuine sad mood, emoji-only
        val cryOnly = EmojiKnowledge.analyze(listOf("😭😭"))
        assertTrue(cryOnly.isSadMood && !cryOnly.isPlayfulOrLaughing && cryOnly.isEmojiOnlyMessage)

        // Crying emoji paired with haha -> playful laughing, NOT genuine sadness
        val playfulCry = EmojiKnowledge.analyze(listOf("haha 😭"))
        assertTrue(playfulCry.isPlayfulOrLaughing && !playfulCry.isSadMood && !playfulCry.isEmojiOnlyMessage)

        // Angry emoji -> angry/annoyed mood & calm personality override (never Funny/Playful)
        val angryOnly = EmojiKnowledge.analyze(listOf("😡🤬"))
        assertTrue(angryOnly.isAngryOrAnnoyed && angryOnly.isEmojiOnlyMessage)
        val calmPick = PersonalitySelector.choose(
            mode = "ADAPTIVE",
            manual = Personality.FUNNY,
            enabled = Personality.DEFAULT_LIBRARY,
            relationship = RelationshipKind.FRIEND,
            gender = GenderPresentation.NEUTRAL,
            isGroup = false,
            incomingTexts = listOf("😡"),
            previous = Personality.PLAYFUL
        )
        assertTrue("Explicit Funny must stay primary with a calm mood guard, got $calmPick",
            calmPick.primary == Personality.FUNNY && calmPick.moodNote.contains("calm"))
        val calmAuto = PersonalitySelector.choose("ADAPTIVE", null, Personality.DEFAULT_LIBRARY, RelationshipKind.FRIEND,
            GenderPresentation.NEUTRAL, false, listOf("😡"), Personality.PLAYFUL)
        assertTrue("Without an explicit character, angry emoji switches to calm SUPPORTIVE/GENTLEMAN, got ${calmAuto.primary}",
            calmAuto.primary == Personality.SUPPORTIVE || calmAuto.primary == Personality.GENTLEMAN)

        // Thumbs up & love emoji
        val thumbs = EmojiKnowledge.analyze(listOf("👍"))
        assertTrue(thumbs.isEmojiOnlyMessage && thumbs.summaryForPrompt.any { it.contains("Approval") })

        // Spelling corrections: fixes Bangla & Banglish typos while preserving valid casual dialect ("tumar", "kmn")
        val fixedBn = SpellingGuide.fixSpelling("তূমি কি করচে? তুমার কর্নদ্বয় বেকুল হয়েচে।")
        assertTrue("Expected corrected Bangla, got: $fixedBn", fixedBn == "তুমি কি করছে? তোমার কর্ণদ্বয় ব্যাকুল হয়েছে।")
        val fixedBl = SpellingGuide.fixSpelling("Hellow apner tumer tumar kmn?")
        assertTrue("Expected corrected Banglish keeping tumar/kmn, got: $fixedBl", fixedBl == "Hello apnar tomar tumar kmn?")

        // Anti-interrogation validation: blocks meta-emoji questions, emoji-only interrogation, and stacked questions
        val metaQ = ReplyQualityGuard.validate("Ei emoji keno pathale?", "Jim", AddressForm.TUMI, isGroup = false, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT, incomingWasEmojiOnly = false)
        assertTrue("Meta-emoji question must be flagged", metaQ.problems.any { "emoji" in it })

        val emojiOnlyQ = ReplyQualityGuard.validate("Ki hoise?", "Jim", AddressForm.TUMI, isGroup = false, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT, incomingWasEmojiOnly = true)
        assertTrue("Asking a question to an emoji-only message must be flagged", emojiOnlyQ.problems.any { "emoji-only" in it })

        val stackedQ = ReplyQualityGuard.validate("Kothay gecho? Ki korcho?", "Jim", AddressForm.TUMI, isGroup = true, ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT)
        assertTrue("Stacked questions in short chat must be flagged", stackedQ.problems.any { "stacked" in it })

        val warmStatement = ReplyQualityGuard.validate("মন খারাপ করো না, সব ঠিক হয়ে যাবে।", "Jim", AddressForm.TUMI, isGroup = false, ScriptStyle.BANGLA_UNICODE, "MATCH", ResponseLength.SHORT, incomingWasEmojiOnly = true)
        assertTrue("Warm empathetic statement without questions should pass: ${warmStatement.problems}", warmStatement.problems.isEmpty())

        // Both Inbox (isGroup = false) and Group (isGroup = true) prompts receive emoji mood + anti-interrogation + spelling training
        for (groupFlag in listOf(false, true)) {
            val composed = PromptComposer.compose(
                ReplyContext(
                    ownerName = "Jim", replyIdentity = "OWNER", appLabel = "WhatsApp", isGroup = groupFlag,
                    chatName = "TestChat", replyTarget = "Rafi",
                    newMessages = listOf(TranscriptLine("Rafi", "😭", false, 10L)),
                    history = emptyList(), addressForm = AddressForm.TUMI, customAddress = "",
                    relationship = RelationshipKind.FRIEND, relationshipLabel = "Friend", nickname = "",
                    styleInstruction = "Match Banglish", personality = calmPick, customPersonality = "",
                    gender = GenderPresentation.NEUTRAL, intensity = 3, formality = 1, romanticTone = 0,
                    humorLevel = 1, emojiLevel = 2, poeticLanguage = false, useSlang = false,
                    length = ResponseLength.SHORT, memories = emptyList(), memoryHistory = emptyList(),
                    memoryActionNote = "", profileContext = emptyList(), groupContext = emptyList(),
                    topicsToAvoid = "", specialInstructions = "", allowNoReply = groupFlag, replyFrequency = "ALWAYS",
                    isEmergency = false, customOfflineMessage = "", isFirstContact = false,
                    imageCount = 0, inaccessibleImageCount = 0, nowLabel = "Mon 9:00 PM",
                    emojiContext = cryOnly.summaryForPrompt, incomingWasEmojiOnly = cryOnly.isEmojiOnlyMessage
                )
            )
            assertTrue("Prompt (isGroup=$groupFlag) must contain ANTI-INTERROGATION", composed.system.contains("ANTI-INTERROGATION"))
            assertTrue("Prompt (isGroup=$groupFlag) must contain EMOJI MOOD & MEANING", composed.system.contains("EMOJI MOOD & MEANING"))
            assertTrue("Prompt (isGroup=$groupFlag) must contain SPELLING PRECISION", composed.system.contains("SPELLING PRECISION"))
        }
    }

    @Test
    fun driveOAuthScopesUseAppDataAndDriveFileOnly() {
        val scopes = com.example.backup.DriveAuth.REQUIRED_SCOPES
        assertTrue("drive.appdata scope required", com.example.backup.DriveAuth.SCOPE_APPDATA in scopes)
        assertTrue("drive.file scope required", com.example.backup.DriveAuth.SCOPE_DRIVE_FILE in scopes)
        assertTrue("userinfo.email scope required", com.example.backup.DriveAuth.SCOPE_EMAIL in scopes)
        assertTrue("Full Drive scope must NOT be requested", com.example.backup.DriveAuth.SCOPE_FULL_DRIVE_FORBIDDEN !in scopes)
    }
}
