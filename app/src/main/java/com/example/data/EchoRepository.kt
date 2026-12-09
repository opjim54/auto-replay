package com.example.data

import android.content.Context
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.backup.BackupScheduler
import com.example.core.KeystoreCrypto
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.AppDatabase
import com.example.data.local.BlacklistContactEntity
import com.example.data.local.ChatMemoryEntity
import com.example.data.local.ChatType
import com.example.data.local.ClosePersonEntity
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.CustomAlarmEntity
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.EchoSettings
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.ModelCatalogEntity
import com.example.data.local.OfflineTopicEntity
import com.example.data.local.PendingMessageEntity
import com.example.data.local.PlatformCapabilityEntity
import com.example.data.local.ProcessedMessageEntity
import com.example.data.local.ProviderType
import com.example.data.local.PushNotificationAuditEntity
import com.example.data.local.PushNotificationEntity
import com.example.data.local.ReplyLogEntity
import com.example.data.local.SavedMemoryEntity
import com.example.data.local.ScheduledSmsEntity
import com.example.data.local.SettingsPreferences
import com.example.data.local.TrainedTaskEntity
import com.example.data.local.UserNoteEntity
import com.example.engine.ChatIdentity
import com.example.engine.GroupMemberMatcher
import com.example.engine.MemoryBrain
import com.example.service.BroadcastNotificationBanner
import com.example.service.PUSH_NOTIFICATION_TTL_MS
import com.example.service.PushNotificationBus
import com.example.service.PushNotificationCleanupWorker
import com.example.service.PushNotificationDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Result of storing a fact in long-term memory. */
data class MemorySaveOutcome(val status: String, val key: String, val value: String, val previousValue: String)

class EchoRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.getInstance(appContext)
    private val prefs = SettingsPreferences(appContext)
    private val seedMutex = Mutex()
    @Volatile
    private var seeded = false

    /** ciphertext -> plaintext cache so the Keystore isn't hit on every routing decision. */
    private val decryptCache = ConcurrentHashMap<String, String>()

    val settingsFlow: Flow<EchoSettings> = prefs.settingsFlow
    val logsFlow: Flow<List<ReplyLogEntity>> = db.replyLogDao().observeRecentLogs()
    val notesFlow: Flow<List<UserNoteEntity>> = db.userNoteDao().observeAllNotes()
    val trainedTasksFlow: Flow<List<TrainedTaskEntity>> = db.trainedTaskDao().observeAllTasks()
    val blacklistFlow: Flow<List<BlacklistContactEntity>> = db.blacklistDao().observeAllBlacklist()
    val providersFlow: Flow<List<AiProviderConfigEntity>> =
        db.aiProviderDao().observeProviders().map { list -> list.map { decryptProvider(it) } }
    val closePeopleFlow: Flow<List<ClosePersonEntity>> = db.closePersonDao().observeAllClosePeople()
    val scheduledSmsFlow: Flow<List<ScheduledSmsEntity>> = db.scheduledSmsDao().observeAllScheduledSms()
    val groupRulesFlow: Flow<List<GroupChatRuleEntity>> = db.groupChatRuleDao().observeAllGroupRules()
    val customAlarmsFlow: Flow<List<CustomAlarmEntity>> = db.customAlarmDao().observeAllAlarms()
    val savedMemoryFlow: Flow<List<SavedMemoryEntity>> = db.savedMemoryDao().observeAll()
    val chatMemoryFlow: Flow<List<ChatMemoryEntity>> = db.chatMemoryDao().observeAll()
    val deleteHistoryFlow: Flow<List<DeleteHistoryEntity>> = db.deleteHistoryDao().observeAll()
    val profilesFlow: Flow<List<ConversationProfileEntity>> = db.conversationProfileDao().observeAll()
    val allGroupMembersFlow: Flow<List<GroupMemberEntity>> = db.groupMemberDao().observeAll()
    fun observeGroupMembers(groupProfileId: Long): Flow<List<GroupMemberEntity>> =
        db.groupMemberDao().observeByGroup(groupProfileId)
    val offlineTopicsFlow: Flow<List<OfflineTopicEntity>> = db.offlineTopicDao().observeAll()
    val modelCatalogFlow: Flow<List<ModelCatalogEntity>> = db.modelCatalogDao().observeAll()
    val platformCapabilitiesFlow: Flow<List<PlatformCapabilityEntity>> = db.platformCapabilityDao().observeAll()
    val pendingMessagesFlow: Flow<List<PendingMessageEntity>> = db.pendingMessageDao().observeAll()

    init {
        prefs.onPortableChange = { markBackupDirty() }
    }
    val activePushNotificationsFlow: Flow<List<BroadcastNotificationBanner>> =
        db.pushNotificationDao().observeAll().map { list ->
            val now = System.currentTimeMillis()
            val active = list.filter { it.expiresAt > now }.map {
                BroadcastNotificationBanner(
                    id = it.id,
                    title = it.title,
                    body = it.body,
                    url = it.url,
                    audioRouteLabel = it.audioRouteLabel,
                    timestampMs = it.sentAt,
                    expiresAtMs = it.expiresAt
                )
            }
            PushNotificationBus.syncActive(active)
            active
        }
    val pushAuditHistoryFlow: Flow<List<PushNotificationAuditEntity>> =
        db.pushNotificationAuditDao().observeRecent()

    // ------------------------------------------------------------------------------------------
    // Secrets at rest
    // ------------------------------------------------------------------------------------------

    private fun decryptValue(stored: String): String {
        if (!KeystoreCrypto.isEncrypted(stored)) return stored
        return decryptCache.getOrPut(stored) { KeystoreCrypto.decrypt(stored) }
    }

    private fun decryptProvider(p: AiProviderConfigEntity): AiProviderConfigEntity =
        p.copy(apiKey = decryptValue(p.apiKey), apiKeysCsv = decryptValue(p.apiKeysCsv))

    private fun encryptProvider(p: AiProviderConfigEntity): AiProviderConfigEntity =
        p.copy(apiKey = KeystoreCrypto.encrypt(p.apiKey), apiKeysCsv = KeystoreCrypto.encrypt(p.apiKeysCsv))

    private suspend fun providersDecrypted(): List<AiProviderConfigEntity> =
        db.aiProviderDao().getProvidersOnce().map { decryptProvider(it) }

    private suspend fun writeProvider(p: AiProviderConfigEntity) {
        db.aiProviderDao().updateProvider(encryptProvider(p))
    }

    /**
     * Every data change lands here. [lazy] changes (the rolling short-term chat window, which changes
     * on every message) are batched into a slower job so busy chats don't upload every 20 seconds;
     * whichever job runs first uploads the complete current state.
     */
    private suspend fun markBackupDirty(lazy: Boolean = false) {
        com.example.backup.BackupChangeCounter.bump()
        runCatching {
            if (prefs.getSettingsOnce().driveConnected) {
                prefs.setPendingBackup(true)
                runCatching {
                    if (lazy) BackupScheduler.enqueueLazy(appContext) else BackupScheduler.enqueue(appContext)
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Seeding / one-time upgrades
    // ------------------------------------------------------------------------------------------

    suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            val isAdmin = prefs.getSettingsOnce().isAdminMode
            if (db.aiProviderDao().countProviders() == 0) {
                val baseDefaults = AppDatabase.defaultProviders()
                val seededProviders = if (isAdmin) applyAdminKeysToList(baseDefaults) else baseDefaults
                db.aiProviderDao().insertProviders(seededProviders.map { encryptProvider(it) })
            } else {
                db.aiProviderDao().getProvidersOnce().forEach { raw ->
                    val existing = decryptProvider(raw)
                    val storedPlaintext = (raw.apiKey.isNotBlank() && !KeystoreCrypto.isEncrypted(raw.apiKey)) ||
                        (raw.apiKeysCsv.isNotBlank() && !KeystoreCrypto.isEncrypted(raw.apiKeysCsv))
                    var updated = existing
                    if (existing.visionModelsCsv.isBlank()) {
                        val defaultVision = AppDatabase.defaultVisionModelsFor(existing.providerType)
                        if (defaultVision.isNotBlank()) updated = updated.copy(visionModelsCsv = defaultVision)
                    }
                    // Add the new candidate models (still verified at runtime by the discovery engine).
                    val candidates = AppDatabase.defaultTextModelsFor(existing.providerType)
                        .split(",").map { it.trim() }.filter { it.isNotBlank() }
                    val mergedText = (existing.textModelsList() + candidates).distinct()
                    if (candidates.isNotEmpty() && mergedText.size != existing.textModelsList().size) {
                        updated = updated.copy(freeModelsCsv = mergedText.filter { it != updated.selectedModel }.joinToString(","))
                    }
                    val visionCandidates = AppDatabase.defaultVisionModelsFor(existing.providerType)
                        .split(",").map { it.trim() }.filter { it.isNotBlank() }
                    val mergedVision = (existing.visionModelsList() + visionCandidates).distinct()
                    if (mergedVision.size != existing.visionModelsList().size) {
                        updated = updated.copy(visionModelsCsv = mergedVision.joinToString(","))
                    }
                    if (existing.providerType == ProviderType.GEMINI_FIREBASE.name) {
                        updated = updated.copy(
                            isEnabled = true,
                            lastStatus = "READY",
                            baseUrl = "firebase://ai-logic",
                            selectedModel = "gemini-4-hydrogen",
                            freeTierConfirmed = true,
                            allowPrivateData = true,
                            allowImages = true,
                            freeModelsCsv = "gemini-4-hydrogen,gemini-3.5-flash-lite,gemini-3.8-flash",
                            visionModelsCsv = "gemini-4-hydrogen,gemini-3.5-flash-lite,gemini-3.8-flash"
                        )
                    } else if (!isAdmin && existing.providerType != ProviderType.PREMIUM_PROXY.name &&
                        existing.allConfiguredKeys().isEmpty() && existing.isEnabled
                    ) {
                        updated = updated.copy(isEnabled = false, lastStatus = "NEEDS_KEY")
                    }
                    if (existing.providerType == ProviderType.KIRO.name && existing.displayName.startsWith("Kiro AI")) {
                        updated = updated.copy(displayName = existing.displayName.replaceFirst("Kiro AI", "xKiro"))
                    }
                    // Also upgrades legacy plaintext API keys to Android-Keystore encryption.
                    if (updated != existing || storedPlaintext) writeProvider(updated)
                }
            }
            if (db.trainedTaskDao().getAllTasksOnce().isEmpty()) {
                AppDatabase.defaultTrainedTasks().forEach { task -> db.trainedTaskDao().insertTask(task) }
            }
            // Back-fill normalized whitelist keys for rules created before v6.
            db.groupChatRuleDao().getAllOnce().filter { it.matchKey.isBlank() }.forEach { rule ->
                db.groupChatRuleDao().updateGroupRule(rule.copy(matchKey = ChatIdentity.normalize(rule.groupName)))
            }
            // Re-normalize profile keys copied by the SQL migration & backfill legacy text members.
            db.conversationProfileDao().getAll().forEach { p ->
                val key = ChatIdentity.normalize(p.displayName)
                if (p.matchKey != key) {
                    runCatching { db.conversationProfileDao().upsert(p.copy(matchKey = key)) }
                }
                if (p.chatType == ChatType.GROUP && p.members.isNotBlank() &&
                    db.groupMemberDao().getByGroup(p.id).isEmpty()
                ) {
                    val migrated = GroupMemberMatcher.parseLegacyMembersText(p.id, p.members)
                    if (migrated.isNotEmpty()) db.groupMemberDao().insertAll(migrated)
                }
            }
            val now = System.currentTimeMillis()
            db.processedMessageDao().prune(now - 3L * 24 * 60 * 60 * 1000)
            db.replyLogDao().deleteOlderThan(now - 30L * 24 * 60 * 60 * 1000)
            db.pendingMessageDao().deleteAlreadyProcessed()
            db.pendingMessageDao().deleteOlderThan(now - 24L * 60 * 60 * 1000)
            cleanupExpiredPushNotifications(now)
            seeded = true
        }
    }

    private fun buildConfigKeysFor(providerType: String): List<String> {
        // SECURITY: keys compiled into BuildConfig can be extracted from any APK. They are only used
        // in debug builds; production sharing of admin keys goes through the Premium backend proxy.
        if (!BuildConfig.DEBUG) return emptyList()
        val raw = when (providerType) {
            ProviderType.KIRO.name -> BuildConfig.KIRO_API_KEY
            ProviderType.GROQ_XAI.name -> BuildConfig.GROQ_API_KEY
            ProviderType.OPENROUTER.name -> BuildConfig.OPENROUTER_API_KEY
            else -> ""
        }.trim().takeIf { it.isNotBlank() && !it.startsWith("MY_") }.orEmpty()
        return parseKeyInput(raw)
    }

    private fun applyAdminKeysToList(list: List<AiProviderConfigEntity>): List<AiProviderConfigEntity> {
        return list.map { provider ->
            val adminKeys = buildConfigKeysFor(provider.providerType)
            val merged = (provider.allConfiguredKeys() + adminKeys).distinct()
            val shouldEnable = provider.providerType == ProviderType.GEMINI_FIREBASE.name || merged.isNotEmpty()
            val status = if (shouldEnable) "READY" else "NEEDS_KEY"
            provider.copy(
                apiKey = merged.firstOrNull().orEmpty(),
                apiKeysCsv = merged.joinToString(","),
                isEnabled = shouldEnable || provider.isEnabled,
                lastStatus = status,
                lastError = "",
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    suspend fun activateAdminDefaultProviders() {
        ensureSeeded()
        applyAdminKeysToList(providersDecrypted().filter { it.providerType != ProviderType.PREMIUM_PROXY.name }).forEach { writeProvider(it) }
    }

    suspend fun enforceNormalUserProviders(stripAdminBuildKeys: Boolean = true) {
        ensureSeeded()
        providersDecrypted().filter { it.providerType != ProviderType.PREMIUM_PROXY.name }.forEach { provider ->
            val isFirebase = provider.providerType == ProviderType.GEMINI_FIREBASE.name
            val adminKeys = if (stripAdminBuildKeys) buildConfigKeysFor(provider.providerType).toSet() else emptySet()
            val remaining = provider.allConfiguredKeys().filter { it !in adminKeys }
            val hasUserKey = remaining.isNotEmpty()
            val shouldEnable = isFirebase || (hasUserKey && provider.isEnabled)
            val status = if (isFirebase || hasUserKey) "READY" else "NEEDS_KEY"
            writeProvider(
                provider.copy(
                    apiKey = remaining.firstOrNull().orEmpty(),
                    apiKeysCsv = remaining.joinToString(","),
                    isEnabled = shouldEnable,
                    lastStatus = status,
                    lastError = "",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun getSettingsOnce(): EchoSettings {
        ensureSeeded()
        return prefs.getSettingsOnce()
    }

    suspend fun getProvidersOnce(): List<AiProviderConfigEntity> {
        ensureSeeded()
        return providersDecrypted()
    }

    suspend fun getActiveNotesOnce(): List<UserNoteEntity> = db.userNoteDao().getActiveNotesOnce()
    suspend fun getAllTasksOnce(): List<TrainedTaskEntity> = db.trainedTaskDao().getAllTasksOnce()
    suspend fun getAllBlacklistOnce(): List<BlacklistContactEntity> = db.blacklistDao().getAllBlacklistOnce()
    suspend fun getRecentLogsOnce(limit: Int = 10): List<ReplyLogEntity> = db.replyLogDao().getRecentLogsOnce(limit)

    suspend fun insertLog(log: ReplyLogEntity) = db.replyLogDao().insertLog(log)
    suspend fun clearLogs() = db.replyLogDao().clearLogs()
    suspend fun deleteLog(id: Long) = db.replyLogDao().deleteById(id)

    suspend fun addNote(title: String, content: String, category: String) {
        db.userNoteDao().insertNote(UserNoteEntity(title = title.trim(), content = content.trim(), category = category))
        markBackupDirty()
    }

    suspend fun toggleNoteActive(note: UserNoteEntity, active: Boolean) {
        db.userNoteDao().updateNote(note.copy(isActive = active, updatedAt = System.currentTimeMillis()))
        markBackupDirty()
    }

    suspend fun deleteNote(id: Long) {
        db.userNoteDao().deleteNoteById(id)
        markBackupDirty()
    }

    suspend fun saveTrainedTask(taskName: String, description: String, actionCommandsJson: String): Long {
        val id = db.trainedTaskDao().insertTask(
            TrainedTaskEntity(taskName = taskName.trim(), description = description.trim(), actionCommandsJson = actionCommandsJson)
        )
        markBackupDirty()
        return id
    }

    suspend fun incrementTaskUsage(id: Long) = db.trainedTaskDao().incrementUsage(id)
    suspend fun deleteTrainedTask(id: Long) {
        db.trainedTaskDao().deleteTaskById(id)
        markBackupDirty()
    }

    suspend fun addBlacklist(contactOrKeyword: String, appPackage: String = "") {
        db.blacklistDao().insertBlacklist(BlacklistContactEntity(contactOrKeyword = contactOrKeyword.trim(), appPackage = appPackage))
        markBackupDirty()
    }

    suspend fun deleteBlacklist(id: Long) {
        db.blacklistDao().deleteBlacklistById(id)
        markBackupDirty()
    }

    suspend fun getActiveClosePeopleOnce(): List<ClosePersonEntity> = db.closePersonDao().getActiveClosePeopleOnce()

    // ------------------------------------------------------------------------------------------
    // Contact & group profiles (personalization)
    // ------------------------------------------------------------------------------------------

    suspend fun saveProfile(profile: ConversationProfileEntity): Long {
        val clean = profile.copy(
            displayName = ChatIdentity.clean(profile.displayName),
            matchKey = ChatIdentity.normalize(profile.displayName),
            updatedAt = System.currentTimeMillis()
        )
        val id = db.conversationProfileDao().upsert(clean)
        // Automatic Group Activation: saving an active group in Memory registers and activates it
        // in group chat rules without requiring an extra manual step in Command.
        if (clean.chatType == ChatType.GROUP && clean.displayName.isNotBlank()) {
            val existingRules = db.groupChatRuleDao().getAllOnce().filter { rule ->
                ChatIdentity.matchScore(rule.groupName, clean.displayName) >= 2 &&
                    (clean.appPackage.isBlank() || rule.platformPackage.isBlank() || rule.platformPackage == clean.appPackage)
            }
            val hasExplicitBlock = existingRules.any { it.isEnabled && it.listType == "BLOCK" }
            if (clean.isActive && clean.autoReplyEnabled && !hasExplicitBlock) {
                addGroupRule(clean.displayName, clean.appPackage, clean.groupPurpose, "ALLOW")
                if (!prefs.getSettingsOnce().groupAutoReplyEnabled) {
                    prefs.setGroupAutoReplyEnabled(true)
                }
            } else if (!clean.isActive || !clean.autoReplyEnabled) {
                existingRules.filter { it.listType == "ALLOW" && it.isEnabled }.forEach { rule ->
                    db.groupChatRuleDao().updateGroupRule(rule.copy(isEnabled = false))
                }
            }
        }
        markBackupDirty()
        return id
    }

    suspend fun saveProfileWithMembers(
        profile: ConversationProfileEntity,
        members: List<GroupMemberEntity>
    ): Long {
        val cleanMembersSummary = if (profile.chatType == ChatType.GROUP && members.isNotEmpty()) {
            members.joinToString(", ") { m ->
                val call = m.effectiveCallingName()
                if (!call.equals(m.actualName, ignoreCase = true) && call.isNotBlank()) {
                    "${m.actualName} ($call)"
                } else {
                    m.actualName
                }
            }
        } else {
            profile.members
        }
        val profileToSave = profile.copy(members = cleanMembersSummary)
        val savedId = saveProfile(profileToSave)
        if (profile.chatType == ChatType.GROUP && savedId > 0L) {
            db.withTransaction {
                db.groupMemberDao().deleteByGroup(savedId)
                val now = System.currentTimeMillis()
                val normalizedMembers = members
                    .filter { it.actualName.isNotBlank() }
                    .map { m ->
                        m.copy(
                            id = 0L,
                            groupProfileId = savedId,
                            actualName = m.actualName.trim(),
                            nickname = m.nickname.trim(),
                            preferredCallingName = m.preferredCallingName.trim(),
                            relationship = m.relationship.trim(),
                            groupRole = m.groupRole.trim(),
                            personalDetails = m.personalDetails.trim(),
                            specialInstructions = m.specialInstructions.trim(),
                            notes = m.notes.trim(),
                            updatedAt = now
                        )
                    }
                if (normalizedMembers.isNotEmpty()) {
                    db.groupMemberDao().insertAll(normalizedMembers)
                }
            }
            markBackupDirty()
        }
        return savedId
    }

    suspend fun getGroupMembers(groupProfileId: Long): List<GroupMemberEntity> =
        db.groupMemberDao().getByGroup(groupProfileId)

    suspend fun upsertGroupMember(member: GroupMemberEntity): Long {
        val id = db.groupMemberDao().upsert(member.copy(updatedAt = System.currentTimeMillis()))
        markBackupDirty()
        return id
    }

    suspend fun deleteGroupMember(id: Long) {
        db.groupMemberDao().deleteById(id)
        markBackupDirty()
    }

    suspend fun deleteProfile(id: Long) {
        db.withTransaction {
            db.groupMemberDao().deleteByGroup(id)
            db.conversationProfileDao().deleteById(id)
        }
        markBackupDirty()
    }

    suspend fun getProfileById(id: Long): ConversationProfileEntity? = db.conversationProfileDao().getById(id)

    // Offline Topics (saved strictly after DB confirmation for owner review)
    suspend fun getOfflineTopicsOnce(): List<OfflineTopicEntity> = db.offlineTopicDao().getAll()
    suspend fun getUnresolvedOfflineTopicsOnce(): List<OfflineTopicEntity> = db.offlineTopicDao().getUnresolved()
    suspend fun getOfflineTopicsByChatOnce(chatId: String): List<OfflineTopicEntity> = db.offlineTopicDao().getByChat(chatId)

    suspend fun insertOfflineTopic(topic: OfflineTopicEntity): Long {
        val id = db.offlineTopicDao().insert(topic)
        if (id > 0L) markBackupDirty()
        return id
    }

    suspend fun setOfflineTopicResolved(id: Long, resolved: Boolean) {
        db.offlineTopicDao().setResolved(id, resolved)
        markBackupDirty()
    }

    suspend fun deleteOfflineTopic(id: Long) {
        db.offlineTopicDao().deleteById(id)
        markBackupDirty()
    }

    suspend fun clearResolvedOfflineTopics() {
        val all = db.offlineTopicDao().getAll()
        all.filter { it.isResolved }.forEach { db.offlineTopicDao().deleteById(it.id) }
        markBackupDirty()
    }

    /**
     * Finds the profile for a chat. Exact app match beats "all apps"; exact name beats
     * letters-only or containment matches. Nicknames are matched too.
     * Direct contacts require score >= 2 so short/prefix names never leak between contacts.
     */
    suspend fun findProfile(name: String, appPackage: String, chatType: String): ConversationProfileEntity? {
        if (name.isBlank()) return null
        val minScore = if (chatType == ChatType.DIRECT) 20 else 10
        return db.conversationProfileDao().getActiveByType(chatType)
            .filter { it.appPackage.isBlank() || it.appPackage == appPackage }
            .map { p ->
                val score = maxOf(
                    ChatIdentity.matchScore(p.displayName, name),
                    if (p.nickname.isNotBlank()) ChatIdentity.matchScore(p.nickname, name) else 0
                )
                p to score * 10 + if (p.appPackage == appPackage) 1 else 0
            }
            .filter { it.second >= minScore }
            .maxByOrNull { it.second }
            ?.first
    }

    // ------------------------------------------------------------------------------------------
    // Memory brain
    // ------------------------------------------------------------------------------------------

    /** Adds a message to the chat's short-term window and trims it to the newest [window] rows. */
    suspend fun appendChatMemory(
        chatId: String,
        chatType: String,
        chatName: String,
        appPackage: String,
        sender: String,
        text: String,
        isOutgoing: Boolean,
        timestamp: Long,
        window: Int
    ) {
        if (text.isBlank()) return
        db.withTransaction {
            db.chatMemoryDao().insert(
                ChatMemoryEntity(
                    chatId = chatId,
                    chatType = chatType,
                    chatName = chatName,
                    appPackage = appPackage,
                    messageText = text.take(1200),
                    sender = sender,
                    isOutgoing = isOutgoing,
                    timestamp = timestamp
                )
            )
            db.chatMemoryDao().trimToLatest(chatId, window)
        }
        markBackupDirty(lazy = true)
    }

    suspend fun getChatWindow(chatId: String, limit: Int): List<ChatMemoryEntity> = db.chatMemoryDao().getRecent(chatId, limit)

    suspend fun getSavedMemories(chatId: String): List<SavedMemoryEntity> = db.savedMemoryDao().getByChat(chatId)

    suspend fun getMemoryHistory(chatId: String, limit: Int = 20): List<DeleteHistoryEntity> =
        db.deleteHistoryDao().getByChat(chatId, limit)

    suspend fun saveMemoryFact(
        chatId: String,
        chatName: String,
        chatType: String,
        key: String,
        value: String,
        savedBy: String,
        sourceText: String
    ): MemorySaveOutcome {
        val now = System.currentTimeMillis()
        val outcome = db.withTransaction {
            val existing = db.savedMemoryDao().getByChatAndKey(chatId, key)
            when {
                existing == null -> {
                    db.savedMemoryDao().upsert(
                        SavedMemoryEntity(
                            chatId = chatId, chatName = chatName, chatType = chatType, key = key, value = value,
                            keywords = MemoryBrain.keywordsFor(key, value), savedBy = savedBy,
                            sourceText = sourceText.take(300), createdAt = now, updatedAt = now
                        )
                    )
                    MemorySaveOutcome("SAVED", key, value, "")
                }
                existing.value.equals(value, ignoreCase = true) -> {
                    db.savedMemoryDao().update(existing.copy(updatedAt = now))
                    MemorySaveOutcome("UNCHANGED", key, value, existing.value)
                }
                else -> {
                    db.savedMemoryDao().update(
                        existing.copy(
                            value = value, keywords = MemoryBrain.keywordsFor(key, value), savedBy = savedBy,
                            sourceText = sourceText.take(300), updatedAt = now
                        )
                    )
                    db.deleteHistoryDao().insert(
                        DeleteHistoryEntity(
                            chatId = chatId, chatName = chatName, key = key, action = "UPDATED",
                            previousValue = existing.value, newValue = value, changedBy = savedBy,
                            reason = "Updated by $savedBy in chat", timestamp = now
                        )
                    )
                    MemorySaveOutcome("UPDATED", key, value, existing.value)
                }
            }
        }
        markBackupDirty()
        return outcome
    }

    /** Deletes a memory but keeps its history ("vuila jao" / "delete koro" / manual delete). */
    suspend fun forgetMemory(memory: SavedMemoryEntity, changedBy: String, reason: String, action: String = "DELETED") {
        db.withTransaction {
            db.savedMemoryDao().deleteById(memory.id)
            db.deleteHistoryDao().insert(
                DeleteHistoryEntity(
                    chatId = memory.chatId, chatName = memory.chatName, key = memory.key, action = action,
                    previousValue = memory.value, newValue = "", changedBy = changedBy, reason = reason
                )
            )
        }
        markBackupDirty()
    }

    suspend fun editMemoryManually(id: Long, newKey: String, newValue: String) {
        val memory = db.savedMemoryDao().getById(id) ?: return
        val cleanKey = newKey.trim().lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').ifBlank { memory.key }
        val cleanValue = newValue.trim().ifBlank { return }
        db.withTransaction {
            if (cleanKey != memory.key) {
                db.savedMemoryDao().getByChatAndKey(memory.chatId, cleanKey)?.let { clash ->
                    db.savedMemoryDao().deleteById(clash.id)
                }
            }
            db.savedMemoryDao().update(
                memory.copy(key = cleanKey, value = cleanValue, keywords = MemoryBrain.keywordsFor(cleanKey, cleanValue),
                    updatedAt = System.currentTimeMillis())
            )
            db.deleteHistoryDao().insert(
                DeleteHistoryEntity(
                    chatId = memory.chatId, chatName = memory.chatName, key = cleanKey, action = "EDITED_MANUALLY",
                    previousValue = "${memory.key} = ${memory.value}", newValue = cleanValue, changedBy = "Owner (app)",
                    reason = "Edited manually in My Memory"
                )
            )
        }
        markBackupDirty()
    }

    suspend fun deleteMemoryManually(id: Long) {
        val memory = db.savedMemoryDao().getById(id) ?: return
        forgetMemory(memory, "Owner (app)", "Deleted manually in My Memory", action = "DELETED_MANUALLY")
    }

    suspend fun clearChatMemories(chatId: String) {
        val items = db.savedMemoryDao().getByChat(chatId)
        db.withTransaction {
            items.forEach { m ->
                db.deleteHistoryDao().insert(
                    DeleteHistoryEntity(chatId = m.chatId, chatName = m.chatName, key = m.key, action = "CLEARED",
                        previousValue = m.value, changedBy = "Owner (app)", reason = "Chat memory cleared")
                )
            }
            db.savedMemoryDao().deleteByChat(chatId)
            db.chatMemoryDao().deleteByChat(chatId)
        }
        markBackupDirty()
    }

    suspend fun clearAllMemories() {
        val items = db.savedMemoryDao().getAll()
        db.withTransaction {
            items.forEach { m ->
                db.deleteHistoryDao().insert(
                    DeleteHistoryEntity(chatId = m.chatId, chatName = m.chatName, key = m.key, action = "CLEARED",
                        previousValue = m.value, changedBy = "Owner (app)", reason = "Clear All from My Memory")
                )
            }
            db.savedMemoryDao().deleteAll()
            db.chatMemoryDao().deleteAll()
        }
        markBackupDirty()
    }

    // ------------------------------------------------------------------------------------------
    // Idempotency + pending queue
    // ------------------------------------------------------------------------------------------

    /** Returns true only the first time a message id is seen (atomic, survives restarts). */
    suspend fun markProcessed(messageId: String, conversationKey: String): Boolean =
        db.processedMessageDao().insertIgnore(ProcessedMessageEntity(messageId, conversationKey)) != -1L

    suspend fun isProcessed(messageId: String): Boolean = db.processedMessageDao().countById(messageId) > 0

    suspend fun savePending(item: PendingMessageEntity) {
        if (db.processedMessageDao().countById(item.messageId) > 0) return
        if (db.pendingMessageDao().countByMessageId(item.messageId) == 0) db.pendingMessageDao().insert(item)
    }

    suspend fun getAllPending(): List<PendingMessageEntity> = db.pendingMessageDao().getAll()
    suspend fun deletePendingByMessageIds(ids: List<String>) {
        if (ids.isNotEmpty()) db.pendingMessageDao().deleteByMessageIds(ids)
    }
    suspend fun deletePendingConversation(conversationKey: String) = db.pendingMessageDao().deleteByConversation(conversationKey)

    /**
     * Clears pending rows for a conversation plus any cross-channel SMS orphans (e.g. when a text
     * arrived via both `sms|d|<number>` and `com.google.android.apps.messaging|d|<name>`).
     */
    suspend fun clearPendingForConversation(
        conversationKey: String,
        chatTitle: String = "",
        smsNumber: String = ""
    ): List<PendingMessageEntity> {
        val current = db.pendingMessageDao().getAll()
        if (current.isEmpty()) return emptyList()
        val smsPackages = setOf(
            "sms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms"
        )
        val isSmsConv = conversationKey.startsWith("sms|") ||
            conversationKey.substringBefore('|') in smsPackages
        val numberOrTitle = smsNumber.ifBlank { chatTitle }.trim()
        val matched = current.filter { row ->
            row.conversationKey == conversationKey ||
                (isSmsConv && row.appPackage in smsPackages && numberOrTitle.isNotBlank() &&
                    (ChatIdentity.matchScore(row.chatName, numberOrTitle) >= 2 ||
                        ChatIdentity.matchScore(row.sender, numberOrTitle) >= 2))
        }
        if (matched.isNotEmpty()) {
            val ids = matched.map { it.messageId }
            matched.forEach { markProcessed(it.messageId, it.conversationKey) }
            db.pendingMessageDao().deleteByMessageIds(ids)
        }
        db.pendingMessageDao().deleteByConversation(conversationKey)
        return matched
    }

    suspend fun markPendingConversation(conversationKey: String, status: String, nextAttemptAt: Long, error: String) =
        db.pendingMessageDao().markConversation(conversationKey, status, nextAttemptAt, error.take(200))

    // ------------------------------------------------------------------------------------------
    // Admin Push Notifications (24h TTL + automatic deletion & audit history)
    // ------------------------------------------------------------------------------------------

    suspend fun recordPushBroadcast(
        banner: BroadcastNotificationBanner,
        ttlMs: Long = PUSH_NOTIFICATION_TTL_MS
    ) {
        val sentAt = banner.timestampMs
        val expiresAt = sentAt + ttlMs
        db.withTransaction {
            db.pushNotificationDao().upsert(
                PushNotificationEntity(
                    id = banner.id,
                    title = banner.title,
                    body = banner.body,
                    url = banner.url,
                    audioRouteLabel = banner.audioRouteLabel,
                    sentAt = sentAt,
                    expiresAt = expiresAt
                )
            )
            db.pushNotificationAuditDao().insert(
                PushNotificationAuditEntity(
                    notificationId = banner.id,
                    title = banner.title,
                    body = banner.body,
                    url = banner.url,
                    audioRouteLabel = banner.audioRouteLabel,
                    action = "SENT",
                    sentAt = sentAt,
                    eventAt = sentAt,
                    detail = "Dispatched (${banner.audioRouteLabel}); scheduled 24h auto-cleanup"
                )
            )
        }
        PushNotificationCleanupWorker.schedulePeriodic(appContext)
        val next = db.pushNotificationDao().getNextExpiry(System.currentTimeMillis())
        PushNotificationCleanupWorker.scheduleNextExpiry(appContext, next)
    }

    /**
     * Deletes push notifications whose 24-hour TTL has elapsed while leaving all unrelated
     * tables (reply logs, memories, settings, tasks) untouched. Records EXPIRED_24H in audit history.
     */
    suspend fun cleanupExpiredPushNotifications(now: Long = System.currentTimeMillis()): Int {
        val expired = db.withTransaction {
            val rows = db.pushNotificationDao().getExpired(now)
            if (rows.isEmpty()) return@withTransaction emptyList<PushNotificationEntity>()
            val auditRows = rows.map { row ->
                PushNotificationAuditEntity(
                    notificationId = row.id,
                    title = row.title,
                    body = row.body,
                    url = row.url,
                    audioRouteLabel = row.audioRouteLabel,
                    action = "EXPIRED_24H",
                    sentAt = row.sentAt,
                    eventAt = now,
                    detail = "Automatically removed after 24 hours"
                )
            }
            db.pushNotificationAuditDao().insertAll(auditRows)
            db.pushNotificationDao().deleteByIds(rows.map { it.id })
            rows
        }
        if (expired.isNotEmpty()) {
            val ids = expired.map { it.id }
            PushNotificationBus.removeIds(ids.toSet())
            PushNotificationDispatcher.cancelSystemNotifications(appContext, ids)
        }
        val next = db.pushNotificationDao().getNextExpiry(now)
        PushNotificationCleanupWorker.scheduleNextExpiry(appContext, next)
        return expired.size
    }

    suspend fun deletePushNotification(id: Long, reason: String = "Deleted manually from Admin Panel") {
        val deleted = db.withTransaction {
            val row = db.pushNotificationDao().getById(id) ?: return@withTransaction null
            db.pushNotificationAuditDao().insert(
                PushNotificationAuditEntity(
                    notificationId = row.id,
                    title = row.title,
                    body = row.body,
                    url = row.url,
                    audioRouteLabel = row.audioRouteLabel,
                    action = "DELETED",
                    sentAt = row.sentAt,
                    eventAt = System.currentTimeMillis(),
                    detail = reason
                )
            )
            db.pushNotificationDao().deleteById(id)
            row
        }
        if (deleted != null) {
            PushNotificationBus.removeIds(setOf(id))
            PushNotificationDispatcher.cancelSystemNotifications(appContext, listOf(id))
            val next = db.pushNotificationDao().getNextExpiry(System.currentTimeMillis())
            PushNotificationCleanupWorker.scheduleNextExpiry(appContext, next)
        }
    }

    suspend fun getActivePushNotificationsOnce(now: Long = System.currentTimeMillis()): List<PushNotificationEntity> {
        cleanupExpiredPushNotifications(now)
        return db.pushNotificationDao().getAll().filter { it.expiresAt > now }
    }

    suspend fun getPushAuditHistoryOnce(): List<PushNotificationAuditEntity> =
        db.pushNotificationAuditDao().getAll()

    // ------------------------------------------------------------------------------------------
    // Platform capabilities
    // ------------------------------------------------------------------------------------------

    suspend fun recordCapability(pkg: String, label: String, update: (PlatformCapabilityEntity) -> PlatformCapabilityEntity) {
        val current = db.platformCapabilityDao().get(pkg) ?: PlatformCapabilityEntity(packageName = pkg, appLabel = label)
        db.platformCapabilityDao().upsert(
            update(current).copy(appLabel = label, notificationsSeen = current.notificationsSeen + 1, lastSeenAt = System.currentTimeMillis())
        )
    }

    // ------------------------------------------------------------------------------------------
    // Model catalog
    // ------------------------------------------------------------------------------------------

    suspend fun getCatalogForProvider(providerId: Long): List<ModelCatalogEntity> = db.modelCatalogDao().getForProvider(providerId)
    suspend fun getCatalogEntry(providerId: Long, modelId: String): ModelCatalogEntity? = db.modelCatalogDao().get(providerId, modelId)
    suspend fun upsertCatalog(item: ModelCatalogEntity) { db.modelCatalogDao().upsert(item) }
    suspend fun deleteStaleDiscovered(providerId: Long, before: Long) = db.modelCatalogDao().deleteStaleDiscovered(providerId, before)

    suspend fun updateProviderRouting(id: Long, quotaInfo: String? = null, cooldownUntil: Long? = null) {
        quotaInfo?.let { db.aiProviderDao().updateQuotaInfo(id, it.take(160)) }
        cooldownUntil?.let { db.aiProviderDao().updateCooldown(id, it) }
    }

    suspend fun resetModelHealth(providerId: Long) {
        db.modelCatalogDao().getForProvider(providerId).forEach { m ->
            db.modelCatalogDao().update(m.copy(health = "UNTESTED", cooldownUntil = 0L, consecutiveFailures = 0, lastError = ""))
        }
        db.aiProviderDao().updateCooldown(providerId, 0L)
    }

    suspend fun resetAllProviderHealth() {
        db.aiProviderDao().getProvidersOnce().forEach { p ->
            resetModelHealth(p.id)
        }
    }

    // ------------------------------------------------------------------------------------------
    // Scheduled / Pending SMS
    // ------------------------------------------------------------------------------------------

    suspend fun getPendingScheduledSmsOnce(): List<ScheduledSmsEntity> = db.scheduledSmsDao().getPendingScheduledSmsOnce()
    suspend fun getScheduledSmsByIdOnce(id: Long): ScheduledSmsEntity? = db.scheduledSmsDao().getByIdOnce(id)
    suspend fun insertScheduledSms(item: ScheduledSmsEntity): Long {
        val id = db.scheduledSmsDao().insertScheduledSms(item)
        markBackupDirty()
        return id
    }
    suspend fun updateScheduledSms(item: ScheduledSmsEntity) {
        db.scheduledSmsDao().updateScheduledSms(item)
        markBackupDirty()
    }
    suspend fun deleteScheduledSms(id: Long) {
        db.scheduledSmsDao().deleteById(id)
        markBackupDirty()
    }

    // ------------------------------------------------------------------------------------------
    // Group whitelist / blacklist
    // ------------------------------------------------------------------------------------------

    suspend fun getEnabledGroupRulesOnce(): List<GroupChatRuleEntity> = db.groupChatRuleDao().getEnabledGroupRulesOnce()

    /** Best enabled ALLOW/BLOCK entry for a group title (invisible-character safe). */
    suspend fun findGroupListEntry(groupName: String, appPackage: String): GroupChatRuleEntity? {
        if (groupName.isBlank()) return null
        return getEnabledGroupRulesOnce()
            .filter { it.platformPackage.isBlank() || it.platformPackage == appPackage }
            .map { it to ChatIdentity.matchScore(it.groupName, groupName) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<GroupChatRuleEntity, Int>> { it.second }
                .thenByDescending { if (it.first.listType == "BLOCK") 1 else 0 })
            .firstOrNull()?.first
    }

    suspend fun findMatchingGroupRule(groupName: String, appPackage: String): GroupChatRuleEntity? =
        findGroupListEntry(groupName, appPackage)?.takeIf { it.listType != "BLOCK" }

    suspend fun addGroupRule(groupName: String, platformPackage: String, topicFocus: String, listType: String = "ALLOW") {
        val clean = ChatIdentity.clean(groupName)
        if (clean.isBlank()) return
        val key = ChatIdentity.normalize(clean)
        val existing = db.groupChatRuleDao().getAllOnce().firstOrNull {
            it.matchKey == key && it.platformPackage == platformPackage.trim()
        }
        if (existing != null) {
            db.groupChatRuleDao().updateGroupRule(
                existing.copy(isEnabled = true, listType = listType, topicFocus = topicFocus.trim().ifBlank { existing.topicFocus })
            )
        } else {
            db.groupChatRuleDao().insertGroupRule(
                GroupChatRuleEntity(groupName = clean, platformPackage = platformPackage.trim(), topicFocus = topicFocus.trim(),
                    matchKey = key, listType = listType)
            )
        }
        markBackupDirty()
    }

    suspend fun toggleGroupRule(rule: GroupChatRuleEntity, enabled: Boolean) {
        db.groupChatRuleDao().updateGroupRule(rule.copy(isEnabled = enabled))
        markBackupDirty()
    }

    suspend fun updateGroupRule(rule: GroupChatRuleEntity) {
        db.groupChatRuleDao().updateGroupRule(rule.copy(matchKey = ChatIdentity.normalize(rule.groupName)))
        markBackupDirty()
    }

    suspend fun deleteGroupRule(id: Long) {
        db.groupChatRuleDao().deleteById(id)
        markBackupDirty()
    }

    // ------------------------------------------------------------------------------------------
    // Custom alarms
    // ------------------------------------------------------------------------------------------

    suspend fun getEnabledAlarmsOnce(): List<CustomAlarmEntity> = db.customAlarmDao().getEnabledAlarmsOnce()
    suspend fun getAlarmByIdOnce(id: Long): CustomAlarmEntity? = db.customAlarmDao().getByIdOnce(id)
    suspend fun insertAlarm(alarm: CustomAlarmEntity): Long {
        val id = db.customAlarmDao().insertAlarm(alarm)
        markBackupDirty()
        return id
    }
    suspend fun updateAlarm(alarm: CustomAlarmEntity) {
        db.customAlarmDao().updateAlarm(alarm)
        markBackupDirty()
    }
    suspend fun deleteAlarm(id: Long) {
        db.customAlarmDao().deleteById(id)
        markBackupDirty()
    }

    suspend fun isFreshInstallForAutoRestore(): Boolean {
        return db.savedMemoryDao().getAll().isEmpty() &&
            db.chatMemoryDao().getAll().isEmpty() &&
            db.conversationProfileDao().getAll().isEmpty() &&
            db.groupMemberDao().getAll().isEmpty() &&
            db.userNoteDao().getAllNotesOnce().isEmpty() &&
            db.offlineTopicDao().getAll().isEmpty() &&
            db.customAlarmDao().getAllOnce().isEmpty() &&
            db.blacklistDao().getAllBlacklistOnce().isEmpty() &&
            db.closePersonDao().getAllOnce().isEmpty()
    }

    // ------------------------------------------------------------------------------------------
    // Providers
    // ------------------------------------------------------------------------------------------

    suspend fun saveProvider(provider: AiProviderConfigEntity) {
        val isAdmin = prefs.getSettingsOnce().isAdminMode
        val hasKeys = provider.allConfiguredKeys().isNotEmpty()
        val isReady = (isAdmin && provider.providerType == ProviderType.GEMINI_FIREBASE.name) || hasKeys
        db.aiProviderDao().insertProvider(
            encryptProvider(
                provider.copy(
                    isEnabled = if (!isReady) false else provider.isEnabled,
                    lastStatus = if (isReady) "READY" else "NEEDS_KEY",
                    lastError = "",
                    updatedAt = System.currentTimeMillis()
                )
            )
        )
        markBackupDirty()
    }

    suspend fun updateProvider(provider: AiProviderConfigEntity) {
        val isAdmin = prefs.getSettingsOnce().isAdminMode
        val hasKeys = provider.allConfiguredKeys().isNotEmpty()
        val isReady = (isAdmin && provider.providerType == ProviderType.GEMINI_FIREBASE.name) || hasKeys
        val previous = db.aiProviderDao().getProvidersOnce().firstOrNull { it.id == provider.id }?.let { decryptProvider(it) }
        val keysChanged = previous != null && previous.allConfiguredKeys() != provider.allConfiguredKeys()
        val status = when {
            !isReady -> "NEEDS_KEY"
            keysChanged || provider.lastStatus == "NEEDS_KEY" || provider.lastStatus == "INVALID_KEY" -> "READY"
            else -> provider.lastStatus
        }
        writeProvider(provider.copy(lastStatus = status, updatedAt = System.currentTimeMillis()))
        if (keysChanged) resetModelHealth(provider.id)
        markBackupDirty()
    }

    suspend fun deleteProvider(id: Long) {
        db.aiProviderDao().deleteProviderById(id)
        db.modelCatalogDao().deleteForProvider(id)
        markBackupDirty()
    }

    suspend fun updateProviderTelemetry(id: Long, status: String, error: String, latencyMs: Long) {
        db.aiProviderDao().updateProviderTelemetry(id, status, error, latencyMs)
    }

    // ------------------------------------------------------------------------------------------
    // Settings passthroughs
    // ------------------------------------------------------------------------------------------

    suspend fun setAutoReplyEnabled(enabled: Boolean) = prefs.setAutoReplyEnabled(enabled)
    suspend fun setAlwaysReplyMode(always: Boolean) = prefs.setAlwaysReplyMode(always)
    suspend fun setSkipActiveForegroundApp(skip: Boolean) = prefs.setSkipActiveForegroundApp(skip)
    suspend fun setReplyDelaySeconds(seconds: Int) = prefs.setReplyDelaySeconds(seconds)
    suspend fun toggleAppEnabled(packageName: String, enabled: Boolean) = prefs.toggleAppEnabled(packageName, enabled)
    suspend fun setAllAppsEnabled(enabled: Boolean) = prefs.setAllAppsEnabled(enabled)
    suspend fun setAutoDetectOtherReplyApps(enabled: Boolean) = prefs.setAutoDetectOtherReplyApps(enabled)
    suspend fun toggleLoggedInExclusion(packageName: String, excluded: Boolean) = prefs.toggleLoggedInExclusion(packageName, excluded)
    suspend fun setOwnerName(name: String) = prefs.setOwnerName(name)
    suspend fun setCustomOfflineMessage(message: String) = prefs.setCustomOfflineMessage(message)
    suspend fun setUseExactCustomOfflineMessage(exact: Boolean) = prefs.setUseExactCustomOfflineMessage(exact)
    suspend fun setSearchGroundingEnabled(enabled: Boolean) = prefs.setSearchGroundingEnabled(enabled)
    suspend fun setWakeWordName(name: String) = prefs.setWakeWordName(name)
    suspend fun setBackgroundVoiceEnabled(enabled: Boolean) = prefs.setBackgroundVoiceEnabled(enabled)
    suspend fun setGroupAutoReplyEnabled(enabled: Boolean) = prefs.setGroupAutoReplyEnabled(enabled)
    suspend fun setGroupWhitelistOnly(whitelistOnly: Boolean) = prefs.setGroupWhitelistOnly(whitelistOnly)
    suspend fun setLastModelDiscoveryAt(v: Long) = prefs.setLastModelDiscoveryAt(v)

    /** Gives the ViewModel / backup code access to the typed preference store. */
    val preferences: SettingsPreferences get() = prefs
    val applicationContext: Context get() = appContext

    suspend fun registerAccount(name: String, email: String, password: String): Result<Unit> {
        val res = prefs.registerAccount(name, email, password)
        if (res.isSuccess) enforceNormalUserProviders(stripAdminBuildKeys = true)
        return res
    }

    suspend fun loginWithCredentials(email: String, password: String): Result<String> {
        val res = prefs.loginWithCredentials(email, password)
        if (res.isSuccess) enforceNormalUserProviders(stripAdminBuildKeys = true)
        return res
    }

    suspend fun logoutAccount() {
        prefs.logoutAccount()
        enforceNormalUserProviders(stripAdminBuildKeys = true)
    }

    suspend fun setAdminAccessKey(newKey: String) = prefs.setAdminAccessKey(newKey)
    suspend fun setAdminMode(isAdmin: Boolean) = prefs.setAdminMode(isAdmin)
    suspend fun updateActiveTelemetry(providerName: String, modelName: String) = prefs.updateActiveTelemetry(providerName, modelName)

    fun parseKeyInput(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return emptyList()
        // Supports JSON {"keys": [...]} or ["..."] or comma/newline/space separated keys
        val stripped = trimmed
            .replace("{\"keys\":", "")
            .replace("\"keys\":", "")
            .replace("{", "")
            .replace("}", "")
            .replace("[", "")
            .replace("]", "")
        return stripped.split(",", "\n", "\r", ";", " ")
            .map { it.trim().trim('"', '\'') }
            .filter { it.length >= 8 }
            .distinct()
    }

    /** Public trigger used by the settings observer and the "Backup now" path. */
    suspend fun requestBackup() = markBackupDirty()

    /**
     * Restore helper: providers are matched by type (custom providers by name) so ids stay stable;
     * keys from the backup are merged in and re-encrypted with this device's Keystore.
     */
    // ------------------------------------------------------------------------------------------
    // Premium Access (admin-managed providers reached through the secure proxy)
    // ------------------------------------------------------------------------------------------

    data class PremiumProviderSpec(
        val providerId: String,
        val displayName: String,
        val proxyUrl: String,
        val models: List<String>,
        val visionModels: List<String>,
        val defaultModel: String,
        val priority: Int
    )

    /**
     * Mirrors the server-side entitlement into local routing entries. They carry NO API key: the
     * engine authenticates each call with a short-lived Firebase ID token, and the server decides.
     */
    suspend fun syncPremiumProviders(specs: List<PremiumProviderSpec>) {
        ensureSeeded()
        val existing = db.aiProviderDao().getProvidersOnce().filter { it.providerType == ProviderType.PREMIUM_PROXY.name }
        val wanted = specs.associateBy { "Premium · ${it.displayName}" }
        existing.filter { it.displayName !in wanted.keys }.forEach { db.aiProviderDao().deleteProviderById(it.id) }
        wanted.forEach { (name, spec) ->
            val text = (listOf(spec.defaultModel) + spec.models).filter { it.isNotBlank() }.distinct()
            val vision = spec.visionModels.distinct()
            val current = existing.firstOrNull { it.displayName == name }
            val entity = AiProviderConfigEntity(
                id = current?.id ?: 0,
                providerType = ProviderType.PREMIUM_PROXY.name,
                displayName = name,
                baseUrl = spec.proxyUrl,
                apiKey = "",
                apiKeysCsv = "",
                selectedModel = text.firstOrNull() ?: vision.firstOrNull().orEmpty(),
                freeModelsCsv = text.drop(1).joinToString(","),
                visionModelsCsv = vision.joinToString(","),
                priorityOrder = spec.priority.coerceIn(0, 9),
                isEnabled = current?.isEnabled ?: true,
                lastStatus = "READY",
                lastError = "",
                freeTierConfirmed = true,
                allowPrivateData = current?.allowPrivateData ?: true,
                allowImages = current?.allowImages ?: true,
                cooldownUntil = 0L
            )
            val id = if (current == null) db.aiProviderDao().insertProvider(entity) else {
                db.aiProviderDao().updateProvider(entity); current.id
            }
            // Catalog is rebuilt from the server list so models the admin removed disappear immediately.
            db.modelCatalogDao().deleteForProvider(id)
            (text + vision).distinct().forEach { modelId ->
                db.modelCatalogDao().upsert(
                    ModelCatalogEntity(
                        providerId = id, modelId = modelId, displayName = modelId, isFree = true,
                        freeBasis = "PREMIUM_ENTITLEMENT", supportsVision = modelId in vision,
                        health = "UNTESTED", lastCheckedAt = System.currentTimeMillis(), source = "DISCOVERED"
                    )
                )
            }
        }
    }

    suspend fun removePremiumProviders() {
        db.aiProviderDao().getProvidersOnce()
            .filter { it.providerType == ProviderType.PREMIUM_PROXY.name }
            .forEach { db.aiProviderDao().deleteProviderById(it.id) }
    }

    /** Stores an admin cloud broadcast once (stable negative id) and returns true if it is new. */
    suspend fun importCloudBroadcast(cloudId: String, title: String, body: String, url: String, sentAt: Long, expiresAt: Long): Boolean {
        if (expiresAt <= System.currentTimeMillis()) return false
        val localId = -((cloudId.hashCode().toLong() and 0x7fffffffL) + 1L)
        if (db.pushNotificationDao().getById(localId) != null) return false
        db.pushNotificationDao().upsert(
            PushNotificationEntity(id = localId, title = title, body = body, url = url, audioRouteLabel = "Cloud", sentAt = sentAt, expiresAt = expiresAt)
        )
        return true
    }

    internal suspend fun restoreProviders(restored: List<AiProviderConfigEntity>, keysByProvider: Map<String, Pair<String, String>>) {
        val current = providersDecrypted()
        restored.forEach { incoming ->
            val match = current.firstOrNull { c ->
                if (incoming.providerType == ProviderType.CUSTOM.name) c.displayName == incoming.displayName && c.providerType == incoming.providerType
                else c.providerType == incoming.providerType
            }
            val restoredKeys = keysByProvider[incoming.providerType + "|" + incoming.displayName]
            val base = incoming.copy(
                id = match?.id ?: 0,
                apiKey = restoredKeys?.first ?: match?.apiKey.orEmpty(),
                apiKeysCsv = restoredKeys?.second ?: match?.apiKeysCsv.orEmpty(),
                lastStatus = "READY",
                lastError = "",
                cooldownUntil = 0L
            )
            val hasKeys = base.allConfiguredKeys().isNotEmpty()
            val fixed = base.copy(
                isEnabled = base.isEnabled && (hasKeys || base.providerType == ProviderType.GEMINI_FIREBASE.name),
                lastStatus = if (hasKeys) "READY" else "NEEDS_KEY"
            )
            if (match != null) writeProvider(fixed) else db.aiProviderDao().insertProvider(encryptProvider(fixed))
        }
    }

    /** Raw database handle for the backup/restore engine (same process, same singleton). */
    internal val database: AppDatabase get() = db

    companion object {
        @Volatile
        private var INSTANCE: EchoRepository? = null

        fun getInstance(context: Context): EchoRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: EchoRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
