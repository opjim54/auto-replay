package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.MemoryService
import com.example.data.EchoRepository
import com.example.data.local.ChatType
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.PendingMessageEntity
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.service.BroadcastNotificationBanner
import com.example.service.PUSH_NOTIFICATION_TTL_MS
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EchoPilotUpgradeRobolectricTest {

    private lateinit var context: Context
    private lateinit var repository: EchoRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        repository = EchoRepository.getInstance(context)
    }

    @Test
    fun pushNotificationsAutoExpireAfter24HoursWithAccurateAuditWithoutTouchingOtherTables() = runBlocking {
        val now = 1_750_000_000_000L
        val oldSentAt = now - PUSH_NOTIFICATION_TTL_MS - 60_000L // 24h + 1m ago
        val freshSentAt = now - (2L * 60L * 60L * 1000L) // 2h ago

        val unrelatedLog = ReplyLogEntity(
            senderName = "Test Contact",
            appPackage = "com.whatsapp",
            appLabel = "WhatsApp",
            incomingMessage = "Hello?",
            replyMessage = "Hey!",
            providerUsed = "Gemini",
            modelUsed = "gemini-4-hydrogen",
            fallbackTrace = "ok",
            latencyMs = 120L,
            status = ReplyStatus.SENT.name,
            timestamp = oldSentAt
        )
        repository.insertLog(unrelatedLog)

        val expiredBanner = BroadcastNotificationBanner(
            id = 990_001L,
            title = "Old Broadcast",
            body = "Should vanish at 24h",
            url = "https://example.com",
            audioRouteLabel = "Alarm Stream",
            timestampMs = oldSentAt,
            expiresAtMs = oldSentAt + PUSH_NOTIFICATION_TTL_MS
        )
        val freshBanner = BroadcastNotificationBanner(
            id = 990_002L,
            title = "Active Broadcast",
            body = "Still inside 24h window",
            url = "",
            audioRouteLabel = "Media Stream",
            timestampMs = freshSentAt,
            expiresAtMs = freshSentAt + PUSH_NOTIFICATION_TTL_MS
        )
        repository.recordPushBroadcast(expiredBanner)
        repository.recordPushBroadcast(freshBanner)

        val removed = repository.cleanupExpiredPushNotifications(now)
        assertTrue("Expected old notification to expire", removed >= 1)

        val active = repository.getActivePushNotificationsOnce(now)
        assertFalse("Expired notification must be deleted", active.any { it.id == 990_001L })
        assertTrue("Fresh notification must stay active", active.any { it.id == 990_002L })

        val audit = repository.getPushAuditHistoryOnce()
        assertTrue("Audit must record SENT for old banner", audit.any { it.notificationId == 990_001L && it.action == "SENT" })
        assertTrue("Audit must record EXPIRED_24H for old banner", audit.any { it.notificationId == 990_001L && it.action == "EXPIRED_24H" })
        assertFalse("Fresh banner must not be marked EXPIRED_24H", audit.any { it.notificationId == 990_002L && it.action == "EXPIRED_24H" })

        val logs = repository.getRecentLogsOnce(20)
        assertTrue("Unrelated reply_logs must stay intact", logs.any { it.senderName == "Test Contact" && it.replyMessage == "Hey!" })

        repository.deletePushNotification(990_002L, "Test cleanup")
    }

    @Test
    fun savingActiveGroupInMemoryAutomaticallyActivatesAndWhitelistsIt() = runBlocking {
        repository.setGroupAutoReplyEnabled(false)

        repository.saveProfile(
            ConversationProfileEntity(
                chatType = ChatType.GROUP,
                displayName = "CSE 21 Squad",
                matchKey = "cse21squad",
                appPackage = "com.whatsapp",
                groupPurpose = "Class notes and schedule",
                notes = "Never joke about attendance",
                isActive = true,
                autoReplyEnabled = true
            )
        )

        val settings = repository.getSettingsOnce()
        assertTrue("Group Auto-Reply should auto-enable when saving active group", settings.groupAutoReplyEnabled)

        val rule = repository.findMatchingGroupRule("CSE 21 Squad", "com.whatsapp")
        assertNotNull("Group must be automatically added to ALLOW rules", rule)
        assertEquals("ALLOW", rule?.listType)
        assertEquals("Class notes and schedule", rule?.topicFocus)
    }

    @Test
    fun strictProfileAndMemoryIsolationBetweenContactsAndGroups() = runBlocking {
        repository.saveProfile(
            ConversationProfileEntity(
                chatType = ChatType.DIRECT,
                displayName = "Abir Hasan",
                matchKey = "abirhasan",
                appPackage = "com.whatsapp",
                relationship = "Brother",
                isActive = true
            )
        )

        val wrongPrefix = repository.findProfile("Abir", "com.whatsapp", ChatType.DIRECT)
        assertNull("Partial prefix 'Abir' must not leak 'Abir Hasan' profile", wrongPrefix)

        val exactMatch = repository.findProfile("Abir Hasan", "com.whatsapp", ChatType.DIRECT)
        assertNotNull("Exact contact name must match", exactMatch)

        val chatA = "com.whatsapp|d|rafi_isolated"
        val chatB = "com.whatsapp|d|sumi_isolated"
        repository.saveMemoryFact(chatA, "Rafi", ChatType.DIRECT, "exam_date", "Monday 10am", "Rafi", "exam Monday 10am")
        repository.saveMemoryFact(chatB, "Sumi", ChatType.DIRECT, "exam_date", "Friday 3pm", "Sumi", "exam Friday 3pm")

        val memsA = repository.getSavedMemories(chatA)
        val memsB = repository.getSavedMemories(chatB)
        assertEquals(listOf("Monday 10am"), memsA.filter { it.key == "exam_date" }.map { it.value })
        assertEquals(listOf("Friday 3pm"), memsB.filter { it.key == "exam_date" }.map { it.value })

        val aiEngine = com.example.ai.AiFallbackEngine(repository)
        val memService = MemoryService(repository, aiEngine)
        val topicRecall = memService.process(
            chatId = chatA,
            chatName = "Rafi",
            chatType = ChatType.DIRECT,
            messages = listOf("Rafi" to "Amader exam kobe bolsilam?"),
            useAiExtractor = false
        )
        assertTrue(
            "Topic-matched saved memory for chatA must be recalled cleanly",
            topicRecall.relevantFacts.any { it.value == "Monday 10am" }
        )
        assertFalse(
            "chatB memory must never leak into chatA",
            topicRecall.relevantFacts.any { it.value == "Friday 3pm" }
        )
    }

    @Test
    fun clearPendingRemovesCrossChannelSmsOrphansAndSmsPrefixStripsProperly() = runBlocking {
        val smsKey = "sms|d|+8801712345678"
        val msgAppKey = "com.google.android.apps.messaging|d|+8801712345678"

        repository.savePending(
            PendingMessageEntity(
                messageId = "msg_pending_direct_sms_1",
                conversationKey = smsKey,
                appPackage = "sms",
                chatName = "+8801712345678",
                isGroup = false,
                sender = "+8801712345678",
                text = "Koi tumi?",
                messageTimestamp = 1000L
            )
        )
        repository.savePending(
            PendingMessageEntity(
                messageId = "msg_pending_notif_sms_1",
                conversationKey = msgAppKey,
                appPackage = "com.google.android.apps.messaging",
                chatName = "+8801712345678",
                isGroup = false,
                sender = "+8801712345678",
                text = "Koi tumi?",
                messageTimestamp = 1001L
            )
        )

        repository.clearPendingForConversation(smsKey, "+8801712345678", "+8801712345678")

        val remaining = repository.getAllPending()
        assertFalse(remaining.any { it.messageId == "msg_pending_direct_sms_1" })
        assertFalse(remaining.any { it.messageId == "msg_pending_notif_sms_1" })
        assertTrue(repository.isProcessed("msg_pending_direct_sms_1"))
        assertTrue(repository.isProcessed("msg_pending_notif_sms_1"))

        val extractedSmsNum = smsKey.substringAfter("sms|d|", smsKey.removePrefix("sms|"))
        assertEquals("+8801712345678", extractedSmsNum)
    }

    @Test
    fun portablePreferenceChangeMarksPendingBackupWhenDriveConnected() = runBlocking {
        repository.preferences.setDriveConnection(true, "owner@gmail.com")
        repository.preferences.setPendingBackup(false)

        repository.setOwnerName("Tanvir")

        val updated = repository.getSettingsOnce()
        assertEquals("Tanvir", updated.ownerName)
        assertTrue("Changing portable setting with Drive connected must set pendingBackup", updated.pendingBackup)
    }

    @Test
    fun groupMembersAndOfflineTopicsAreStrictlyIsolatedAndCascadeOnProfileDelete() = runBlocking {
        val g1Id = repository.saveProfileWithMembers(
            ConversationProfileEntity(
                chatType = ChatType.GROUP,
                displayName = "Alpha Project Group",
                matchKey = "alphaprojectgroup",
                appPackage = "com.whatsapp",
                isActive = true,
                autoReplyEnabled = true
            ),
            listOf(
                com.example.data.local.GroupMemberEntity(
                    groupProfileId = 0L,
                    actualName = "Rahim",
                    nickname = "Raj",
                    preferredCallingName = "Raju",
                    relationship = "Friend",
                    groupRole = "Lead"
                )
            )
        )
        val g2Id = repository.saveProfileWithMembers(
            ConversationProfileEntity(
                chatType = ChatType.GROUP,
                displayName = "Beta Study Group",
                matchKey = "betastudygroup",
                appPackage = "com.whatsapp",
                isActive = true,
                autoReplyEnabled = true
            ),
            listOf(
                com.example.data.local.GroupMemberEntity(
                    groupProfileId = 0L,
                    actualName = "Nadia",
                    preferredCallingName = "Nadia Apu",
                    relationship = "Classmate"
                )
            )
        )

        val g1Members = repository.getGroupMembers(g1Id)
        val g2Members = repository.getGroupMembers(g2Id)
        assertEquals(listOf("Raju"), g1Members.map { it.effectiveCallingName() })
        assertEquals(listOf("Nadia Apu"), g2Members.map { it.effectiveCallingName() })
        assertFalse("Group 1 must not contain Group 2 members", g1Members.any { it.actualName == "Nadia" })

        repository.deleteProfile(g1Id)
        assertTrue("Deleting Group 1 profile must cascade delete its group_members", repository.getGroupMembers(g1Id).isEmpty())
        assertEquals(1, repository.getGroupMembers(g2Id).size)

        val topicId = repository.insertOfflineTopic(
            com.example.data.local.OfflineTopicEntity(
                chatId = "com.whatsapp|d|sajib",
                chatName = "Sajib",
                chatType = ChatType.DIRECT,
                appPackage = "com.whatsapp",
                senderName = "Sajib",
                topic = "Client meeting at 4 PM",
                summary = "Please bring the signed proposal",
                sourceMessage = "Bhai 4 tay client meeting ache, proposal niye ashben"
            )
        )
        assertTrue(topicId > 0L)
        assertEquals(1, repository.getUnresolvedOfflineTopicsOnce().count { it.id == topicId })

        repository.setOfflineTopicResolved(topicId, true)
        assertFalse(repository.getUnresolvedOfflineTopicsOnce().any { it.id == topicId })

        repository.clearResolvedOfflineTopics()
        assertFalse(repository.getOfflineTopicsOnce().any { it.id == topicId })
    }

    @Test
    fun backupV2RoundTripValidatesChecksumDecryptsKeysAndMigratesLegacyV1Members() = runBlocking {
        repository.setOwnerName("Hasib")
        repository.saveProfileWithMembers(
            ConversationProfileEntity(
                chatType = ChatType.GROUP,
                displayName = "Product Team",
                matchKey = "productteam",
                appPackage = "org.telegram.messenger",
                isActive = true,
                autoReplyEnabled = true
            ),
            listOf(
                com.example.data.local.GroupMemberEntity(
                    groupProfileId = 0L,
                    actualName = "Tariq",
                    preferredCallingName = "Tariq Bhai",
                    relationship = "Manager"
                )
            )
        )
        repository.insertOfflineTopic(
            com.example.data.local.OfflineTopicEntity(
                chatId = "org.telegram.messenger|g|product_team",
                chatName = "Product Team",
                chatType = ChatType.GROUP,
                appPackage = "org.telegram.messenger",
                senderName = "Tariq",
                topic = "Release checklist",
                summary = "Finalize QA signoff",
                sourceMessage = "Release checklist signoff kore dio"
            )
        )
        val alarmId = repository.insertAlarm(
            com.example.data.local.CustomAlarmEntity(
                topic = "Morning Standup",
                triggerAtMillis = System.currentTimeMillis() + 3_600_000L
            )
        )
        assertTrue(alarmId > 0L)

        val passEncrypted = com.example.core.KeystoreCrypto.encrypt("secret-pass-99")
        repository.preferences.setBackupPassphraseEncrypted(passEncrypted)

        val backupManager = com.example.backup.BackupManager(context)
        val json = backupManager.buildJson()
        val validated = backupManager.parseAndValidate(json)
        assertEquals(1, validated.groupMembers.size)
        assertEquals(1, validated.offlineTopics.size)
        assertEquals(1, validated.customAlarms.size)

        // Tampering with JSON must trigger BackupInvalidException due to SHA-256 mismatch
        val tampered = json.replace("Release checklist", "Tampered topic")
        var threwChecksum = false
        try {
            backupManager.parseAndValidate(tampered)
        } catch (_: com.example.backup.BackupInvalidException) {
            threwChecksum = true
        }
        assertTrue("Tampered backup JSON must fail checksum validation", threwChecksum)

        // Wipe and restore
        repository.database.groupMemberDao().deleteAll()
        repository.database.conversationProfileDao().deleteAll()
        repository.database.offlineTopicDao().deleteAll()
        repository.database.customAlarmDao().deleteAll()
        repository.setOwnerName("Wiped")

        val report = backupManager.restore(validated, "secret-pass-99".toCharArray(), allowWithoutKeys = true)
        assertTrue("Restore report must have restored profile & member counts", (report.counts["group_members"] ?: 0) >= 1)
        assertEquals("Hasib", repository.getSettingsOnce().ownerName)
        assertTrue("Last restore timestamp should be recorded", repository.getSettingsOnce().lastRestoreAt > 0L)
        assertEquals("Tariq Bhai", repository.getOfflineTopicsOnce().firstOrNull()?.let {
            repository.database.groupMemberDao().getAll().firstOrNull()?.effectiveCallingName()
        })

        // Legacy v1 backup without group_members array should auto-migrate profile.members text
        val legacyRoot = org.json.JSONObject(json)
        legacyRoot.put("version", 1)
        val legacyPayload = legacyRoot.getJSONObject("payload")
        legacyPayload.remove("group_members")
        val legacyProfiles = legacyPayload.getJSONArray("profiles")
        if (legacyProfiles.length() > 0) {
            legacyProfiles.getJSONObject(0).put("members", "Arif - Brother - Apu Bhai, Rina - Cousin")
        }
        legacyRoot.put("checksum", com.example.backup.BackupManager.sha256(com.example.backup.BackupManager.canonical(legacyPayload)))

        val legacyValidated = backupManager.parseAndValidate(legacyRoot.toString())
        assertTrue("Legacy v1 validated backup has empty explicit groupMembers", legacyValidated.groupMembers.isEmpty())
        backupManager.restore(legacyValidated, "secret-pass-99".toCharArray(), allowWithoutKeys = true)

        val migratedMembers = repository.database.groupMemberDao().getAll()
        assertTrue("Legacy text members must migrate into structured group_members rows", migratedMembers.size >= 2)
        assertTrue(migratedMembers.any { it.actualName == "Arif" && it.preferredCallingName == "Apu Bhai" })
    }

    @Test
    fun freshInstallDetectionReflectsDatabaseState() = runBlocking {
        repository.database.savedMemoryDao().deleteAll()
        repository.database.chatMemoryDao().deleteAll()
        repository.database.groupMemberDao().deleteAll()
        repository.database.conversationProfileDao().deleteAll()
        repository.database.userNoteDao().deleteAll()
        repository.database.offlineTopicDao().deleteAll()
        repository.database.customAlarmDao().deleteAll()
        repository.database.blacklistDao().deleteAll()
        repository.database.closePersonDao().deleteAll()

        assertTrue("Clean DB must report fresh install", repository.isFreshInstallForAutoRestore())

        repository.addNote("Test Note", "Check fresh install", "Personal")
        assertFalse("Once user adds data, isFreshInstallForAutoRestore must be false", repository.isFreshInstallForAutoRestore())
    }
}
