package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ReplyLogDao {
    @Query("SELECT * FROM reply_logs ORDER BY timestamp DESC LIMIT 150")
    fun observeRecentLogs(): Flow<List<ReplyLogEntity>>

    @Query("SELECT * FROM reply_logs ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentLogsOnce(limit: Int = 10): List<ReplyLogEntity>

    @Query(
        "SELECT * FROM reply_logs WHERE appPackage = :appPackage AND senderName = :senderName AND status = 'SENT' AND timestamp >= :sinceMs ORDER BY timestamp ASC LIMIT 12"
    )
    suspend fun getRecentConversationWithSender(
        appPackage: String,
        senderName: String,
        sinceMs: Long
    ): List<ReplyLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ReplyLogEntity): Long

    @Query("DELETE FROM reply_logs")
    suspend fun clearLogs()

    @Query("DELETE FROM reply_logs WHERE timestamp < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    @Query("DELETE FROM reply_logs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface UserNoteDao {
    @Query("SELECT * FROM user_notes ORDER BY updatedAt DESC")
    fun observeAllNotes(): Flow<List<UserNoteEntity>>

    @Query("SELECT * FROM user_notes WHERE isActive = 1 ORDER BY updatedAt DESC")
    suspend fun getActiveNotesOnce(): List<UserNoteEntity>

    @Query("SELECT * FROM user_notes ORDER BY updatedAt DESC")
    suspend fun getAllNotesOnce(): List<UserNoteEntity>

    @Query("DELETE FROM user_notes")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: UserNoteEntity): Long

    @Update
    suspend fun updateNote(note: UserNoteEntity)

    @Query("DELETE FROM user_notes WHERE id = :id")
    suspend fun deleteNoteById(id: Long)
}

@Dao
interface TrainedTaskDao {
    @Query("SELECT * FROM trained_tasks ORDER BY usageCount DESC, createdAt DESC")
    fun observeAllTasks(): Flow<List<TrainedTaskEntity>>

    @Query("SELECT * FROM trained_tasks")
    suspend fun getAllTasksOnce(): List<TrainedTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TrainedTaskEntity): Long

    @Query("UPDATE trained_tasks SET usageCount = usageCount + 1 WHERE id = :id")
    suspend fun incrementUsage(id: Long)

    @Query("DELETE FROM trained_tasks WHERE id = :id")
    suspend fun deleteTaskById(id: Long)

    @Query("DELETE FROM trained_tasks")
    suspend fun deleteAll()
}

@Dao
interface BlacklistDao {
    @Query("SELECT * FROM blacklist_contacts ORDER BY createdAt DESC")
    fun observeAllBlacklist(): Flow<List<BlacklistContactEntity>>

    @Query("SELECT * FROM blacklist_contacts")
    suspend fun getAllBlacklistOnce(): List<BlacklistContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlacklist(item: BlacklistContactEntity): Long

    @Query("DELETE FROM blacklist_contacts WHERE id = :id")
    suspend fun deleteBlacklistById(id: Long)

    @Query("DELETE FROM blacklist_contacts")
    suspend fun deleteAll()
}

@Dao
interface AiProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY priorityOrder ASC, id ASC")
    fun observeProviders(): Flow<List<AiProviderConfigEntity>>

    @Query("SELECT * FROM ai_providers ORDER BY priorityOrder ASC, id ASC")
    suspend fun getProvidersOnce(): List<AiProviderConfigEntity>

    @Query("SELECT COUNT(*) FROM ai_providers")
    suspend fun countProviders(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProvider(provider: AiProviderConfigEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProviders(providers: List<AiProviderConfigEntity>)

    @Update
    suspend fun updateProvider(provider: AiProviderConfigEntity)

    @Query("DELETE FROM ai_providers WHERE id = :id")
    suspend fun deleteProviderById(id: Long)

    @Query("UPDATE ai_providers SET quotaInfo = :quotaInfo WHERE id = :id")
    suspend fun updateQuotaInfo(id: Long, quotaInfo: String)

    @Query("UPDATE ai_providers SET cooldownUntil = :cooldownUntil WHERE id = :id")
    suspend fun updateCooldown(id: Long, cooldownUntil: Long)

    @Query(
        "UPDATE ai_providers SET lastStatus = :status, lastError = :error, lastLatencyMs = :latencyMs, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateProviderTelemetry(
        id: Long,
        status: String,
        error: String,
        latencyMs: Long,
        updatedAt: Long = System.currentTimeMillis()
    )
}

@Dao
interface ClosePersonDao {
    @Query("SELECT * FROM close_people ORDER BY createdAt DESC")
    fun observeAllClosePeople(): Flow<List<ClosePersonEntity>>

    @Query("SELECT * FROM close_people WHERE isActive = 1")
    suspend fun getActiveClosePeopleOnce(): List<ClosePersonEntity>

    @Query("SELECT * FROM close_people")
    suspend fun getAllOnce(): List<ClosePersonEntity>

    @Query("DELETE FROM close_people")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClosePerson(person: ClosePersonEntity): Long

    @Update
    suspend fun updateClosePerson(person: ClosePersonEntity)

    @Query("DELETE FROM close_people WHERE id = :id")
    suspend fun deleteClosePersonById(id: Long)
}

@Dao
interface ScheduledSmsDao {
    @Query("SELECT * FROM scheduled_sms ORDER BY scheduledAtMillis ASC")
    fun observeAllScheduledSms(): Flow<List<ScheduledSmsEntity>>

    @Query("SELECT * FROM scheduled_sms WHERE status = 'PENDING'")
    suspend fun getPendingScheduledSmsOnce(): List<ScheduledSmsEntity>

    @Query("SELECT * FROM scheduled_sms WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: Long): ScheduledSmsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScheduledSms(item: ScheduledSmsEntity): Long

    @Update
    suspend fun updateScheduledSms(item: ScheduledSmsEntity)

    @Query("SELECT * FROM scheduled_sms ORDER BY scheduledAtMillis ASC")
    suspend fun getAllOnce(): List<ScheduledSmsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ScheduledSmsEntity>)

    @Query("DELETE FROM scheduled_sms WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM scheduled_sms")
    suspend fun deleteAll()
}

@Dao
interface GroupChatRuleDao {
    @Query("SELECT * FROM group_chat_rules ORDER BY createdAt DESC")
    fun observeAllGroupRules(): Flow<List<GroupChatRuleEntity>>

    @Query("SELECT * FROM group_chat_rules WHERE isEnabled = 1")
    suspend fun getEnabledGroupRulesOnce(): List<GroupChatRuleEntity>

    @Query("SELECT * FROM group_chat_rules ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<GroupChatRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<GroupChatRuleEntity>)

    @Query("DELETE FROM group_chat_rules")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroupRule(rule: GroupChatRuleEntity): Long

    @Update
    suspend fun updateGroupRule(rule: GroupChatRuleEntity)

    @Query("DELETE FROM group_chat_rules WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CustomAlarmDao {
    @Query("SELECT * FROM custom_alarms ORDER BY triggerAtMillis ASC")
    fun observeAllAlarms(): Flow<List<CustomAlarmEntity>>

    @Query("SELECT * FROM custom_alarms WHERE isEnabled = 1")
    suspend fun getEnabledAlarmsOnce(): List<CustomAlarmEntity>

    @Query("SELECT * FROM custom_alarms WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: Long): CustomAlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlarm(alarm: CustomAlarmEntity): Long

    @Update
    suspend fun updateAlarm(alarm: CustomAlarmEntity)

    @Query("SELECT * FROM custom_alarms ORDER BY triggerAtMillis ASC")
    suspend fun getAllOnce(): List<CustomAlarmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CustomAlarmEntity>)

    @Query("DELETE FROM custom_alarms WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM custom_alarms")
    suspend fun deleteAll()
}

// ---------------------------------------------------------------------------------------------
// v6 DAOs
// ---------------------------------------------------------------------------------------------

@Dao
interface ChatMemoryDao {
    @Insert
    suspend fun insert(item: ChatMemoryEntity): Long

    @Insert
    suspend fun insertAll(items: List<ChatMemoryEntity>)

    /** Sliding window: keep only the newest [keep] rows for this chat. */
    @Query(
        "DELETE FROM chat_memory WHERE chat_id = :chatId AND id NOT IN " +
            "(SELECT id FROM chat_memory WHERE chat_id = :chatId ORDER BY timestamp DESC, id DESC LIMIT :keep)"
    )
    suspend fun trimToLatest(chatId: String, keep: Int)

    @Query("SELECT * FROM (SELECT * FROM chat_memory WHERE chat_id = :chatId ORDER BY timestamp DESC, id DESC LIMIT :limit) ORDER BY timestamp ASC, id ASC")
    suspend fun getRecent(chatId: String, limit: Int): List<ChatMemoryEntity>

    @Query("SELECT * FROM chat_memory ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ChatMemoryEntity>>

    @Query("SELECT * FROM chat_memory ORDER BY chat_id, timestamp ASC")
    suspend fun getAll(): List<ChatMemoryEntity>

    @Query("DELETE FROM chat_memory WHERE chat_id = :chatId")
    suspend fun deleteByChat(chatId: String)

    @Query("DELETE FROM chat_memory")
    suspend fun deleteAll()
}

@Dao
interface SavedMemoryDao {
    @Query("SELECT * FROM saved_memory ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<SavedMemoryEntity>>

    @Query("SELECT * FROM saved_memory ORDER BY chat_id, updated_at DESC")
    suspend fun getAll(): List<SavedMemoryEntity>

    @Query("SELECT * FROM saved_memory WHERE chat_id = :chatId ORDER BY updated_at DESC")
    suspend fun getByChat(chatId: String): List<SavedMemoryEntity>

    @Query("SELECT * FROM saved_memory WHERE chat_id = :chatId AND `key` = :key LIMIT 1")
    suspend fun getByChatAndKey(chatId: String, key: String): SavedMemoryEntity?

    @Query("SELECT * FROM saved_memory WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SavedMemoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SavedMemoryEntity>)

    @Update
    suspend fun update(item: SavedMemoryEntity)

    @Query("DELETE FROM saved_memory WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM saved_memory WHERE chat_id = :chatId")
    suspend fun deleteByChat(chatId: String)

    @Query("DELETE FROM saved_memory")
    suspend fun deleteAll()
}

@Dao
interface DeleteHistoryDao {
    @Insert
    suspend fun insert(item: DeleteHistoryEntity): Long

    @Insert
    suspend fun insertAll(items: List<DeleteHistoryEntity>)

    @Query("SELECT * FROM delete_history ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<DeleteHistoryEntity>>

    @Query("SELECT * FROM delete_history ORDER BY timestamp ASC")
    suspend fun getAll(): List<DeleteHistoryEntity>

    @Query("SELECT * FROM delete_history WHERE chat_id = :chatId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getByChat(chatId: String, limit: Int = 30): List<DeleteHistoryEntity>

    @Query("DELETE FROM delete_history")
    suspend fun deleteAll()
}

@Dao
interface ConversationProfileDao {
    @Query("SELECT * FROM conversation_profiles ORDER BY chat_type ASC, display_name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ConversationProfileEntity>>

    @Query("SELECT * FROM conversation_profiles")
    suspend fun getAll(): List<ConversationProfileEntity>

    @Query("SELECT * FROM conversation_profiles WHERE chat_type = :chatType AND is_active = 1")
    suspend fun getActiveByType(chatType: String): List<ConversationProfileEntity>

    @Query("SELECT * FROM conversation_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ConversationProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ConversationProfileEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ConversationProfileEntity>)

    @Query("DELETE FROM conversation_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM conversation_profiles")
    suspend fun deleteAll()
}

@Dao
interface ProcessedMessageDao {
    /** Returns -1 when the id was already recorded (i.e. duplicate). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(item: ProcessedMessageEntity): Long

    @Query("SELECT COUNT(*) FROM processed_messages WHERE messageId = :messageId")
    suspend fun countById(messageId: String): Int

    @Query("DELETE FROM processed_messages WHERE processedAt < :beforeMs")
    suspend fun prune(beforeMs: Long)
}

@Dao
interface PendingMessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PendingMessageEntity): Long

    @Query("SELECT * FROM pending_messages ORDER BY messageTimestamp ASC")
    suspend fun getAll(): List<PendingMessageEntity>

    @Query("SELECT * FROM pending_messages ORDER BY messageTimestamp ASC")
    fun observeAll(): Flow<List<PendingMessageEntity>>

    @Query("SELECT COUNT(*) FROM pending_messages WHERE messageId = :messageId")
    suspend fun countByMessageId(messageId: String): Int

    @Query("UPDATE pending_messages SET status = :status, attempts = attempts + 1, nextAttemptAt = :nextAttemptAt, lastError = :error WHERE conversationKey = :conversationKey")
    suspend fun markConversation(conversationKey: String, status: String, nextAttemptAt: Long, error: String)

    @Query("DELETE FROM pending_messages WHERE conversationKey = :conversationKey")
    suspend fun deleteByConversation(conversationKey: String)

    @Query("DELETE FROM pending_messages WHERE messageId IN (:messageIds)")
    suspend fun deleteByMessageIds(messageIds: List<String>)

    @Query("DELETE FROM pending_messages WHERE createdAt < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    @Query("DELETE FROM pending_messages WHERE messageId IN (SELECT messageId FROM processed_messages)")
    suspend fun deleteAlreadyProcessed()
}

@Dao
interface ModelCatalogDao {
    @Query("SELECT * FROM model_catalog ORDER BY providerId ASC, isFree DESC, modelId ASC")
    fun observeAll(): Flow<List<ModelCatalogEntity>>

    @Query("SELECT * FROM model_catalog")
    suspend fun getAll(): List<ModelCatalogEntity>

    @Query("SELECT * FROM model_catalog WHERE providerId = :providerId")
    suspend fun getForProvider(providerId: Long): List<ModelCatalogEntity>

    @Query("SELECT * FROM model_catalog WHERE providerId = :providerId AND modelId = :modelId LIMIT 1")
    suspend fun get(providerId: Long, modelId: String): ModelCatalogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ModelCatalogEntity): Long

    @Update
    suspend fun update(item: ModelCatalogEntity)

    @Query("DELETE FROM model_catalog WHERE providerId = :providerId AND source = 'DISCOVERED' AND lastCheckedAt < :beforeMs")
    suspend fun deleteStaleDiscovered(providerId: Long, beforeMs: Long)

    @Query("DELETE FROM model_catalog WHERE providerId = :providerId")
    suspend fun deleteForProvider(providerId: Long)
}

@Dao
interface PlatformCapabilityDao {
    @Query("SELECT * FROM platform_capabilities ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<PlatformCapabilityEntity>>

    @Query("SELECT * FROM platform_capabilities WHERE packageName = :pkg LIMIT 1")
    suspend fun get(pkg: String): PlatformCapabilityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlatformCapabilityEntity)
}

@Dao
interface PushNotificationDao {
    @Query("SELECT * FROM push_notifications ORDER BY sent_at DESC")
    fun observeAll(): Flow<List<PushNotificationEntity>>

    @Query("SELECT * FROM push_notifications ORDER BY sent_at DESC")
    suspend fun getAll(): List<PushNotificationEntity>

    @Query("SELECT * FROM push_notifications WHERE expires_at <= :now")
    suspend fun getExpired(now: Long): List<PushNotificationEntity>

    @Query("SELECT MIN(expires_at) FROM push_notifications WHERE expires_at > :now")
    suspend fun getNextExpiry(now: Long): Long?

    @Query("SELECT * FROM push_notifications WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PushNotificationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PushNotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<PushNotificationEntity>)

    @Query("DELETE FROM push_notifications WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM push_notifications WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM push_notifications")
    suspend fun deleteAll()
}

@Dao
interface PushNotificationAuditDao {
    @Query("SELECT * FROM push_notification_audit ORDER BY event_at DESC LIMIT 120")
    fun observeRecent(): Flow<List<PushNotificationAuditEntity>>

    @Query("SELECT * FROM push_notification_audit ORDER BY event_at DESC")
    suspend fun getAll(): List<PushNotificationAuditEntity>

    @Insert
    suspend fun insert(item: PushNotificationAuditEntity): Long

    @Insert
    suspend fun insertAll(items: List<PushNotificationAuditEntity>)

    @Query("DELETE FROM push_notification_audit")
    suspend fun deleteAll()
}

@Dao
interface GroupMemberDao {
    @Query("SELECT * FROM group_members ORDER BY group_profile_id ASC, actual_name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE group_profile_id = :groupProfileId ORDER BY actual_name COLLATE NOCASE ASC")
    fun observeByGroup(groupProfileId: Long): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members ORDER BY group_profile_id ASC, actual_name COLLATE NOCASE ASC")
    suspend fun getAll(): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE group_profile_id = :groupProfileId ORDER BY actual_name COLLATE NOCASE ASC")
    suspend fun getByGroup(groupProfileId: Long): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): GroupMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: GroupMemberEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(members: List<GroupMemberEntity>)

    @Query("DELETE FROM group_members WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM group_members WHERE group_profile_id = :groupProfileId")
    suspend fun deleteByGroup(groupProfileId: Long)

    @Query("DELETE FROM group_members")
    suspend fun deleteAll()
}

@Dao
interface OfflineTopicDao {
    @Query("SELECT * FROM offline_topics ORDER BY is_resolved ASC, created_at DESC")
    fun observeAll(): Flow<List<OfflineTopicEntity>>

    @Query("SELECT * FROM offline_topics ORDER BY created_at DESC")
    suspend fun getAll(): List<OfflineTopicEntity>

    @Query("SELECT * FROM offline_topics WHERE chat_id = :chatId ORDER BY created_at DESC")
    suspend fun getByChat(chatId: String): List<OfflineTopicEntity>

    @Query("SELECT * FROM offline_topics WHERE is_resolved = 0 ORDER BY created_at DESC")
    suspend fun getUnresolved(): List<OfflineTopicEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(topic: OfflineTopicEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(topics: List<OfflineTopicEntity>)

    @Query("UPDATE offline_topics SET is_resolved = :resolved WHERE id = :id")
    suspend fun setResolved(id: Long, resolved: Boolean)

    @Query("DELETE FROM offline_topics WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM offline_topics")
    suspend fun deleteAll()
}
