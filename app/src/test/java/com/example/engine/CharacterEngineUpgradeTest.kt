package com.example.engine

import com.example.data.local.GroupMemberEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.0 upgrade checks: character switching, stale-configuration handling, character voice
 * validation, assistant identity and group member isolation. Pure JVM.
 */
class CharacterEngineUpgradeTest {

    private fun ctx(
        personality: PersonalityChoice,
        script: ScriptStyle = ScriptStyle.BANGLISH,
        history: List<TranscriptLine> = emptyList(),
        configChangedAt: Long = 0L,
        configChangeNote: String = "",
        replyIdentity: String = "ASSISTANT",
        isGroup: Boolean = false,
        members: List<String> = emptyList()
    ) = ReplyContext(
        ownerName = "Jim", replyIdentity = replyIdentity, appLabel = "Messenger", isGroup = isGroup,
        chatName = if (isGroup) "Friends Group" else "Hafsa", replyTarget = if (isGroup) "Rafi" else "Hafsa",
        newMessages = listOf(TranscriptLine("Hafsa", "Ki korcho?", false, 2_000L)), history = history,
        addressForm = AddressForm.TUMI, customAddress = "", relationship = RelationshipKind.FRIEND, relationshipLabel = "Friend",
        nickname = "", styleInstruction = "Reply in Banglish.", personality = personality, customPersonality = "",
        gender = GenderPresentation.NEUTRAL, intensity = 3, formality = 2, romanticTone = 1, humorLevel = 2, emojiLevel = 2,
        poeticLanguage = false, useSlang = false, length = ResponseLength.SHORT, memories = emptyList(), memoryHistory = emptyList(),
        memoryActionNote = "", profileContext = emptyList(), groupContext = emptyList(), topicsToAvoid = "", specialInstructions = "",
        allowNoReply = false, replyFrequency = "SMART", isEmergency = false, customOfflineMessage = "", isFirstContact = false,
        imageCount = 0, inaccessibleImageCount = 0, nowLabel = "now", groupMembersDirectory = members,
        scriptStyle = script, configChangedAt = configChangedAt, configChangeNote = configChangeNote
    )

    @Test
    fun everyCharacterHasAFullSpecWithExamplesInAllScripts() {
        Personality.entries.forEach { p ->
            val s = CharacterProfiles.spec(p)
            assertTrue("$p register", s.register.length > 20)
            assertTrue("$p examples", s.exampleBangla.isNotBlank() && s.exampleBanglish.isNotBlank() && s.exampleEnglish.isNotBlank())
            assertTrue("$p never-list", s.never.isNotEmpty())
            assertTrue("$p bangla example is Bangla script", LanguageStyleDetector.banglaRatio(s.exampleBangla) > 0.5)
        }
        // The calibration examples must pass their own character's validator.
        Personality.entries.forEach { p ->
            val s = CharacterProfiles.spec(p)
            assertTrue("$p bn example passes", CharacterProfiles.violations(p, s.exampleBangla, ScriptStyle.BANGLA_UNICODE).isEmpty())
            assertTrue("$p banglish example passes: ${CharacterProfiles.violations(p, s.exampleBanglish, ScriptStyle.BANGLISH)}",
                CharacterProfiles.violations(p, s.exampleBanglish, ScriptStyle.BANGLISH).isEmpty())
        }
    }

    @Test
    fun explicitCharacterAlwaysWinsAndSwitchingTakesEffectImmediately() {
        val first = PersonalitySelector.choose("ADAPTIVE", Personality.LITERARY, emptySet(), RelationshipKind.FRIEND,
            GenderPresentation.NEUTRAL, false, listOf("office er project ta kemon cholche sir?"), null, explicit = true)
        assertEquals("keyword 'office/project/sir' must not override an explicit character", Personality.LITERARY, first.primary)
        // User switches to Gentleman; even with a 'previous' Literary the new choice is used.
        val switched = PersonalitySelector.choose("ADAPTIVE", Personality.GENTLEMAN, emptySet(), RelationshipKind.FRIEND,
            GenderPresentation.NEUTRAL, false, listOf("kemon acho"), Personality.LITERARY, explicit = true)
        assertEquals(Personality.GENTLEMAN, switched.primary)
        // Switching TO the default Friendly in a profile is explicit too (old bug: previous character stuck for 20 min).
        val toFriendly = PersonalitySelector.choose("ADAPTIVE", Personality.FRIENDLY, emptySet(), RelationshipKind.FRIEND,
            GenderPresentation.NEUTRAL, false, listOf("kemon acho"), Personality.LITERARY, explicit = true)
        assertEquals(Personality.FRIENDLY, toFriendly.primary)
        // Slang character works even if the saved enabled-library predates it.
        val slang = PersonalitySelector.choose("ADAPTIVE", Personality.SLANG_BUDDY, setOf(Personality.FRIENDLY), RelationshipKind.FRIEND,
            GenderPresentation.NEUTRAL, false, listOf("ki obostha"), null, explicit = true)
        assertEquals(Personality.SLANG_BUDDY, slang.primary)
    }

    @Test
    fun promptContainsOnlyTheActiveCharacterAndPutsItLast() {
        val p = PromptComposer.compose(ctx(PersonalityChoice(Personality.GENTLEMAN, null, "x", false)))
        assertTrue(p.system.contains("ACTIVE CHARACTER: 🎩 Gentleman"))
        assertFalse("no other character spec leaks in", p.system.contains("ACTIVE CHARACTER: 📜"))
        assertTrue("character block is the last section", p.system.lastIndexOf("CHARACTER (applies to this reply") > p.system.lastIndexOf("QUALITY RULES"))
        assertTrue("Banglish calibration example used", p.system.contains(CharacterProfiles.spec(Personality.GENTLEMAN).exampleBanglish))
        assertTrue(p.user.trim().endsWith("entirely in the Gentleman voice, in Banglish (Latin letters)."))
    }

    @Test
    fun staleRepliesAreLabelledAfterAConfigurationChange() {
        val history = listOf(
            TranscriptLine("Hafsa", "hi", false, 100L),
            TranscriptLine("Jim", "Ohho, tai naki? 😜", true, 200L),
            TranscriptLine("Jim", "Ei to bose achi", true, 900L)
        )
        val p = PromptComposer.compose(ctx(PersonalityChoice(Personality.SERIOUS_INTELLECTUAL, null, "x", false), history = history,
            configChangedAt = 500L, configChangeNote = "The owner updated this contact's settings"))
        assertTrue(p.system.startsWith("SETTINGS UPDATED (HIGHEST PRIORITY)"))
        assertTrue(p.user.contains("Ohho, tai naki? 😜 [old settings — do not imitate this tone]"))
        assertFalse("replies after the change are not labelled", p.user.contains("Ei to bose achi [old settings"))
        assertTrue(p.user.contains("apply the UPDATED settings"))
    }

    @Test
    fun characterValidatorCatchesVoiceBreaksButNotNaturalText() {
        assertTrue(CharacterProfiles.violations(Personality.SERIOUS_INTELLECTUAL, "haha bro eta to joss 😂", ScriptStyle.BANGLISH).isNotEmpty())
        assertTrue(CharacterProfiles.violations(Personality.GENTLEMAN, "lol thik ache bro", ScriptStyle.BANGLISH).isNotEmpty())
        assertTrue("flat Bangla is not Literary",
            CharacterProfiles.violations(Personality.LITERARY, "আমি এখন কাজ করছি, তুমি কী করছ বলো তো?", ScriptStyle.BANGLA_UNICODE).isNotEmpty())
        assertTrue(CharacterProfiles.violations(Personality.LITERARY, "গোধূলির আলোয় মনটা আজ বড় নীরব, তুমি কেমন আছ বলো তো?", ScriptStyle.BANGLA_UNICODE).isEmpty())
        assertTrue("slang buddy may use slang", CharacterProfiles.violations(Personality.SLANG_BUDDY, "Ei to mama, chill e achi 😎", ScriptStyle.BANGLISH).isEmpty())
        assertTrue("no jokes for a sad sender",
            CharacterProfiles.violations(Personality.FUNNY, "haha chinta koro na 😂", ScriptStyle.BANGLISH, moodSerious = true).isNotEmpty())
        // 'mama' (uncle) is a normal kinship word, never flagged for dignified characters.
        assertTrue(CharacterProfiles.violations(Personality.GENTLEMAN, "Mama, apni kemon achen? Bhalo thakben.", ScriptStyle.BANGLISH).isEmpty())
        val guarded = ReplyQualityGuard.validate("haha bro joss", "Jim", AddressForm.TUMI, false, ScriptStyle.BANGLISH, "MATCH",
            ResponseLength.SHORT, character = Personality.PROFESSIONAL)
        assertTrue(guarded.problems.any { it.contains("Professional") })
    }

    @Test
    fun assistantIdentityIsHonestAndUsesTheConfiguredName() {
        assertEquals(
            "Rafiq ekhon offline. Ami tar assistant, tar hoye reply dicchi. Dorkari kichu thakle bolte paren, ami bishoyta note kore rakhbo. Rafiq online hole apnar message dekhe nibe.",
            OfflineAssistantPolicy.banglishDisclosure("Rafiq")
        )
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("Tumi ki pagol hoiso?"))
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("ki sob bolteso egula"))
        assertTrue(OfflineAssistantPolicy.isIdentityOrConfusionQuery("eta ki Rafiq naki?", "Rafiq"))
        assertFalse(OfflineAssistantPolicy.isIdentityOrConfusionQuery("kal class ache?", "Rafiq"))
        assertTrue(OfflineAssistantPolicy.claimsOwnerRead("Rafiq already dekheche tomar message", "Rafiq"))
        assertTrue(OfflineAssistantPolicy.claimsOwnerRead("Rafiq has seen it", "Rafiq"))
        assertFalse(OfflineAssistantPolicy.claimsOwnerRead("Rafiq online hole dekhe nibe", "Rafiq"))
        val v = ReplyQualityGuard.validate("Rafiq already dekheche, chinta koro na", "Rafiq", AddressForm.TUMI, false,
            ScriptStyle.BANGLISH, "MATCH", ResponseLength.SHORT)
        assertTrue(v.problems.any { it.contains("already saw") })
        val owner = PromptComposer.compose(ctx(PersonalityChoice(Personality.FRIENDLY, null, "x", false), replyIdentity = "OWNER"))
        assertTrue("OWNER mode still answers honestly when asked", owner.system.contains("answer honestly that you are Jim's assistant"))
        assertTrue(owner.system.contains("never claim Jim has already seen/read a message"))
    }

    @Test
    fun groupMembersAreMatchedStrictlyAndAmbiguityIsNeverGuessed() {
        val members = listOf(
            GroupMemberEntity(id = 1, groupProfileId = 9, actualName = "Rafi", preferredCallingName = "রাফি", pronouns = "he/him"),
            GroupMemberEntity(id = 2, groupProfileId = 9, actualName = "Absa", preferredCallingName = "আবসা", genderPresentation = "FEMALE"),
            GroupMemberEntity(id = 3, groupProfileId = 9, actualName = "Nehal", preferredCallingName = "নেহাল", communicationStyle = "short replies")
        )
        assertEquals("রাফি", GroupMemberMatcher.matchMember("Rafi", members)?.effectiveCallingName())
        assertEquals("আবসা", GroupMemberMatcher.matchMember("Absa", members)?.effectiveCallingName())
        assertEquals("নেহাল", GroupMemberMatcher.matchMember("Nehal", members)?.effectiveCallingName())
        assertNull(GroupMemberMatcher.matchMember("Karim", members))
        val twins = members + GroupMemberEntity(id = 4, groupProfileId = 9, actualName = "Rafi", preferredCallingName = "Rafi Bhai")
        assertNull("two members called Rafi -> do not guess", GroupMemberMatcher.matchMember("Rafi", twins))
        val ctxLine = GroupMemberMatcher.formatMemberContext(members[1])
        assertTrue(ctxLine.contains("gender presentation=female"))
        assertTrue(GroupMemberMatcher.formatMemberContext(members[0]).contains("pronouns=he/him"))
        assertTrue(GroupMemberMatcher.formatMemberContext(members[2]).contains("talk to them: short replies"))
    }
}
