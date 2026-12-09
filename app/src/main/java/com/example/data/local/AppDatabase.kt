package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ReplyLogEntity::class,
        UserNoteEntity::class,
        TrainedTaskEntity::class,
        BlacklistContactEntity::class,
        AiProviderConfigEntity::class,
        ClosePersonEntity::class,
        ScheduledSmsEntity::class,
        GroupChatRuleEntity::class,
        CustomAlarmEntity::class,
        ChatMemoryEntity::class,
        SavedMemoryEntity::class,
        DeleteHistoryEntity::class,
        ConversationProfileEntity::class,
        ProcessedMessageEntity::class,
        PendingMessageEntity::class,
        ModelCatalogEntity::class,
        PlatformCapabilityEntity::class,
        PushNotificationEntity::class,
        PushNotificationAuditEntity::class,
        GroupMemberEntity::class,
        OfflineTopicEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun replyLogDao(): ReplyLogDao
    abstract fun userNoteDao(): UserNoteDao
    abstract fun trainedTaskDao(): TrainedTaskDao
    abstract fun blacklistDao(): BlacklistDao
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun closePersonDao(): ClosePersonDao
    abstract fun scheduledSmsDao(): ScheduledSmsDao
    abstract fun groupChatRuleDao(): GroupChatRuleDao
    abstract fun customAlarmDao(): CustomAlarmDao
    abstract fun chatMemoryDao(): ChatMemoryDao
    abstract fun savedMemoryDao(): SavedMemoryDao
    abstract fun deleteHistoryDao(): DeleteHistoryDao
    abstract fun conversationProfileDao(): ConversationProfileDao
    abstract fun processedMessageDao(): ProcessedMessageDao
    abstract fun pendingMessageDao(): PendingMessageDao
    abstract fun modelCatalogDao(): ModelCatalogDao
    abstract fun platformCapabilityDao(): PlatformCapabilityDao
    abstract fun pushNotificationDao(): PushNotificationDao
    abstract fun pushNotificationAuditDao(): PushNotificationAuditDao
    abstract fun groupMemberDao(): GroupMemberDao
    abstract fun offlineTopicDao(): OfflineTopicDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN visionModelsCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN isSummary INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS close_people (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        accountName TEXT NOT NULL,
                        relationship TEXT NOT NULL,
                        bossAffectionLabel TEXT NOT NULL DEFAULT '',
                        shortDescription TEXT NOT NULL DEFAULT '',
                        isActive INTEGER NOT NULL DEFAULT 1,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS scheduled_sms (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        recipientNameOrNumber TEXT NOT NULL,
                        platformPackage TEXT NOT NULL,
                        platformLabel TEXT NOT NULL,
                        messageText TEXT NOT NULL,
                        scheduledAtMillis INTEGER NOT NULL,
                        status TEXT NOT NULL DEFAULT 'PENDING',
                        statusDetail TEXT NOT NULL DEFAULT '',
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS group_chat_rules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        groupName TEXT NOT NULL,
                        platformPackage TEXT NOT NULL DEFAULT '',
                        topicFocus TEXT NOT NULL DEFAULT '',
                        isEnabled INTEGER NOT NULL DEFAULT 1,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS custom_alarms (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        topic TEXT NOT NULL,
                        notes TEXT NOT NULL DEFAULT '',
                        triggerAtMillis INTEGER NOT NULL,
                        repeatDaily INTEGER NOT NULL DEFAULT 0,
                        soundType TEXT NOT NULL DEFAULT 'BUILTIN',
                        soundName TEXT NOT NULL DEFAULT 'Sunrise Chimes',
                        soundUriOrKey TEXT NOT NULL DEFAULT 'sunrise_chimes',
                        speakTopicTts INTEGER NOT NULL DEFAULT 1,
                        isEnabled INTEGER NOT NULL DEFAULT 1,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }


        /**
         * v5 -> v6: memory brain, conversation profiles, idempotency + pending queue, model catalog,
         * platform capabilities, richer reply diagnostics and free-only/privacy provider metadata.
         * Non-destructive: every existing row (logs, providers, close people, group rules) is kept.
         */
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // reply_logs diagnostics
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN conversationKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN messageCount INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN errorCategory TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN httpStatus INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN processingMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN isGroup INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN groupName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reply_logs ADD COLUMN batchId TEXT NOT NULL DEFAULT ''")

                // group whitelist robustness
                db.execSQL("ALTER TABLE group_chat_rules ADD COLUMN matchKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE group_chat_rules ADD COLUMN listType TEXT NOT NULL DEFAULT 'ALLOW'")

                // provider free-only + privacy metadata
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN freeTierConfirmed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN allowPrivateData INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN allowImages INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN prohibitsPersonalData INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN quotaInfo TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN cooldownUntil INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE ai_providers SET prohibitsPersonalData = 1, allowPrivateData = 0, allowImages = 0 " +
                        "WHERE providerType = 'OPENROUTER'"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_memory` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chat_id` TEXT NOT NULL,
                        `chat_type` TEXT NOT NULL,
                        `chat_name` TEXT NOT NULL,
                        `app_package` TEXT NOT NULL,
                        `message_text` TEXT NOT NULL,
                        `sender` TEXT NOT NULL,
                        `is_outgoing` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_memory_chat_id_timestamp` ON `chat_memory` (`chat_id`, `timestamp`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_memory` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chat_id` TEXT NOT NULL,
                        `chat_name` TEXT NOT NULL,
                        `chat_type` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `saved_by` TEXT NOT NULL,
                        `source_text` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_memory_chat_id_key` ON `saved_memory` (`chat_id`, `key`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `delete_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chat_id` TEXT NOT NULL,
                        `chat_name` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `previous_value` TEXT NOT NULL,
                        `new_value` TEXT NOT NULL,
                        `changed_by` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delete_history_chat_id` ON `delete_history` (`chat_id`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `conversation_profiles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chat_type` TEXT NOT NULL,
                        `display_name` TEXT NOT NULL,
                        `match_key` TEXT NOT NULL,
                        `app_package` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL DEFAULT '',
                        `relationship` TEXT NOT NULL DEFAULT '',
                        `address_form` TEXT NOT NULL DEFAULT 'AUTO',
                        `custom_address` TEXT NOT NULL DEFAULT '',
                        `preferred_language` TEXT NOT NULL DEFAULT '',
                        `language_mode` TEXT NOT NULL DEFAULT 'DEFAULT',
                        `writing_style` TEXT NOT NULL DEFAULT '',
                        `personality` TEXT NOT NULL DEFAULT '',
                        `character_mode` TEXT NOT NULL DEFAULT 'DEFAULT',
                        `gender` TEXT NOT NULL DEFAULT 'DEFAULT',
                        `personality_intensity` INTEGER NOT NULL DEFAULT -1,
                        `formality` INTEGER NOT NULL DEFAULT -1,
                        `romantic_tone` INTEGER NOT NULL DEFAULT -1,
                        `humor_level` INTEGER NOT NULL DEFAULT -1,
                        `emoji_level` INTEGER NOT NULL DEFAULT -1,
                        `reply_length` TEXT NOT NULL DEFAULT 'DEFAULT',
                        `poetic_language` INTEGER NOT NULL DEFAULT 0,
                        `use_slang` INTEGER NOT NULL DEFAULT 0,
                        `custom_personality` TEXT NOT NULL DEFAULT '',
                        `interests` TEXT NOT NULL DEFAULT '',
                        `context` TEXT NOT NULL DEFAULT '',
                        `preferences` TEXT NOT NULL DEFAULT '',
                        `topics_to_avoid` TEXT NOT NULL DEFAULT '',
                        `special_instructions` TEXT NOT NULL DEFAULT '',
                        `notes` TEXT NOT NULL DEFAULT '',
                        `group_purpose` TEXT NOT NULL DEFAULT '',
                        `members` TEXT NOT NULL DEFAULT '',
                        `inside_jokes` TEXT NOT NULL DEFAULT '',
                        `reply_frequency` TEXT NOT NULL DEFAULT 'SMART',
                        `allowed_senders` TEXT NOT NULL DEFAULT '',
                        `auto_reply_enabled` INTEGER NOT NULL DEFAULT 1,
                        `reactions_enabled` INTEGER NOT NULL DEFAULT 1,
                        `share_with_ai` INTEGER NOT NULL DEFAULT 1,
                        `is_active` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_conversation_profiles_match_key_chat_type_app_package` " +
                        "ON `conversation_profiles` (`match_key`, `chat_type`, `app_package`)"
                )
                // Carry the legacy "Close People" over as contact profiles. The old free-text
                // "bossAffectionLabel" presets (e.g. "Tor Bondhu") are intentionally NOT copied —
                // they were the root cause of the AI inserting "Tor ..." into replies.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO conversation_profiles
                        (chat_type, display_name, match_key, app_package, relationship, notes, is_active, created_at, updated_at)
                    SELECT 'DIRECT', accountName, lower(trim(accountName)), '', relationship, shortDescription, isActive, createdAt, createdAt
                    FROM close_people
                    """.trimIndent()
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `processed_messages` (`messageId` TEXT NOT NULL, `conversationKey` TEXT NOT NULL, " +
                        "`processedAt` INTEGER NOT NULL, PRIMARY KEY(`messageId`))"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `messageId` TEXT NOT NULL,
                        `conversationKey` TEXT NOT NULL,
                        `appPackage` TEXT NOT NULL,
                        `chatName` TEXT NOT NULL,
                        `isGroup` INTEGER NOT NULL,
                        `sender` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `hasImage` INTEGER NOT NULL,
                        `messageTimestamp` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `attempts` INTEGER NOT NULL,
                        `nextAttemptAt` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `model_catalog` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` INTEGER NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isFree` INTEGER NOT NULL,
                        `freeBasis` TEXT NOT NULL,
                        `supportsVision` INTEGER NOT NULL,
                        `supportsReasoning` INTEGER NOT NULL,
                        `contextWindow` INTEGER NOT NULL,
                        `maxOutputTokens` INTEGER NOT NULL,
                        `health` TEXT NOT NULL,
                        `avgLatencyMs` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `failureCount` INTEGER NOT NULL,
                        `consecutiveFailures` INTEGER NOT NULL,
                        `cooldownUntil` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `lastCheckedAt` INTEGER NOT NULL,
                        `pricingInfo` TEXT NOT NULL,
                        `source` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_model_catalog_providerId_modelId` ON `model_catalog` (`providerId`, `modelId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `platform_capabilities` (
                        `packageName` TEXT NOT NULL,
                        `appLabel` TEXT NOT NULL,
                        `notificationsSeen` INTEGER NOT NULL,
                        `messagingStyle` INTEGER NOT NULL,
                        `senderIdentified` INTEGER NOT NULL,
                        `groupIdentified` INTEGER NOT NULL,
                        `contentAccess` INTEGER NOT NULL,
                        `imageAccess` INTEGER NOT NULL,
                        `replyAction` INTEGER NOT NULL,
                        `reactionAction` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        `lastNote` TEXT NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v6 -> v7: Persistent admin push notifications with exact 24h auto-expiry (`expires_at`)
         * and immutable delivery/deletion audit history (`push_notification_audit`).
         */
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `push_notifications` (
                        `id` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `audio_route_label` TEXT NOT NULL,
                        `sent_at` INTEGER NOT NULL,
                        `expires_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_push_notifications_expires_at` ON `push_notifications` (`expires_at`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `push_notification_audit` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `notification_id` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `audio_route_label` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `sent_at` INTEGER NOT NULL,
                        `event_at` INTEGER NOT NULL,
                        `detail` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_push_notification_audit_notification_id` ON `push_notification_audit` (`notification_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_push_notification_audit_event_at` ON `push_notification_audit` (`event_at`)"
                )
            }
        }

        /**
         * v7 -> v8: structured group member profiles (`group_members`) and offline pending topics
         * (`offline_topics`) captured while the owner is offline. Non-destructive.
         */
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_members` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `group_profile_id` INTEGER NOT NULL,
                        `actual_name` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL DEFAULT '',
                        `preferred_calling_name` TEXT NOT NULL DEFAULT '',
                        `relationship` TEXT NOT NULL DEFAULT '',
                        `group_role` TEXT NOT NULL DEFAULT '',
                        `personal_details` TEXT NOT NULL DEFAULT '',
                        `special_instructions` TEXT NOT NULL DEFAULT '',
                        `notes` TEXT NOT NULL DEFAULT '',
                        `updated_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_members_group_profile_id` ON `group_members` (`group_profile_id`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_topics` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chat_id` TEXT NOT NULL,
                        `chat_name` TEXT NOT NULL,
                        `chat_type` TEXT NOT NULL DEFAULT 'DIRECT',
                        `app_package` TEXT NOT NULL DEFAULT '',
                        `sender_name` TEXT NOT NULL,
                        `topic` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `source_message` TEXT NOT NULL DEFAULT '',
                        `is_resolved` INTEGER NOT NULL DEFAULT 0,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_topics_chat_id` ON `offline_topics` (`chat_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_topics_created_at` ON `offline_topics` (`created_at`)"
                )
            }
        }

        /** v9: per-member gender presentation, pronouns and communication preferences (non-destructive). */
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE group_members ADD COLUMN gender_presentation TEXT NOT NULL DEFAULT 'DEFAULT'")
                db.execSQL("ALTER TABLE group_members ADD COLUMN pronouns TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE group_members ADD COLUMN communication_style TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "echopilot_database"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                    .fallbackToDestructiveMigration(true)
                    .build().also { db ->
                        INSTANCE = db
                    }
            }
        }

        /**
         * Candidate model IDs only. They are NOT trusted blindly: the Free Model Discovery engine
         * verifies every candidate against the provider's live model catalog at runtime and the
         * router skips anything that is unavailable, deprecated or not verifiably free.
         */
        fun defaultVisionModelsFor(providerType: String): String = when (providerType) {
            ProviderType.GEMINI_FIREBASE.name -> "gemini-4-hydrogen,gemini-3.5-flash-lite,gemini-3.8-flash"
            ProviderType.KIRO.name -> "qwen/qwen3-vl-plus:free,qwen/qwen3.8-omni-flash:free,cohere/command-a-vision"
            ProviderType.GROQ_XAI.name -> ""
            ProviderType.OPENROUTER.name ->
                "nvidia/nemotron-3.5-super-vl:free,nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free"
            else -> ""
        }

        fun defaultTextModelsFor(providerType: String): String = when (providerType) {
            ProviderType.GEMINI_FIREBASE.name -> "gemini-4-hydrogen,gemini-3.5-flash-lite,gemini-3.8-flash"
            ProviderType.KIRO.name ->
                "qwen/qwen3.8-max:free,qwen/qwen3.8-omni-flash:free,sensenova/sensenova-6.8-flash-lite"
            ProviderType.GROQ_XAI.name -> "qwen/qwen3.8-27b"
            ProviderType.OPENROUTER.name ->
                "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free,nvidia/nemotron-3.5-super-vl:free,openrouter/free"
            else -> ""
        }

        fun defaultProviders(): List<AiProviderConfigEntity> = listOf(
            AiProviderConfigEntity(
                providerType = ProviderType.GEMINI_FIREBASE.name,
                displayName = "Google Gemini (Primary)",
                baseUrl = "firebase://ai-logic",
                apiKey = "",
                selectedModel = "gemini-4-hydrogen",
                freeModelsCsv = defaultTextModelsFor(ProviderType.GEMINI_FIREBASE.name),
                visionModelsCsv = defaultVisionModelsFor(ProviderType.GEMINI_FIREBASE.name),
                priorityOrder = 1,
                isEnabled = true,
                lastStatus = "READY",
                freeTierConfirmed = true,
                allowPrivateData = true,
                allowImages = true
            ),
            AiProviderConfigEntity(
                providerType = ProviderType.KIRO.name,
                displayName = "xKiro (2nd Fallback)",
                baseUrl = "https://api.kiro.ai/v1/chat/completions",
                apiKey = "",
                selectedModel = "qwen/qwen3.8-max:free",
                freeModelsCsv = defaultTextModelsFor(ProviderType.KIRO.name),
                visionModelsCsv = defaultVisionModelsFor(ProviderType.KIRO.name),
                priorityOrder = 2,
                isEnabled = false,
                lastStatus = "NEEDS_KEY"
            ),
            AiProviderConfigEntity(
                providerType = ProviderType.GROQ_XAI.name,
                displayName = "Groq (3rd Fallback)",
                baseUrl = "https://api.groq.com/openai/v1/chat/completions",
                apiKey = "",
                selectedModel = "qwen/qwen3.8-27b",
                freeModelsCsv = defaultTextModelsFor(ProviderType.GROQ_XAI.name),
                visionModelsCsv = defaultVisionModelsFor(ProviderType.GROQ_XAI.name),
                priorityOrder = 3,
                isEnabled = false,
                lastStatus = "NEEDS_KEY"
            ),
            AiProviderConfigEntity(
                providerType = ProviderType.OPENROUTER.name,
                displayName = "OpenRouter Free (4th Backup)",
                baseUrl = "https://openrouter.ai/api/v1/chat/completions",
                apiKey = "",
                selectedModel = "openrouter/free",
                freeModelsCsv = defaultTextModelsFor(ProviderType.OPENROUTER.name),
                visionModelsCsv = defaultVisionModelsFor(ProviderType.OPENROUTER.name),
                priorityOrder = 4,
                isEnabled = false,
                lastStatus = "NEEDS_KEY",
                prohibitsPersonalData = true,
                allowPrivateData = false,
                allowImages = false
            )
        )

        fun defaultTrainedTasks(): List<TrainedTaskEntity> = listOf(
            TrainedTaskEntity(
                taskName = "Night Guard",
                description = "Enable Auto-Reply, set Smart Idle mode (reply only when screen off), and silence media volume.",
                actionCommandsJson = """["SET_AUTO_REPLY:true","SET_ALWAYS_REPLY:false","VOLUME_MUTE"]"""
            ),
            TrainedTaskEntity(
                taskName = "Always Available",
                description = "Turn ON Auto-Reply and Always Reply mode for all messaging platforms.",
                actionCommandsJson = """["SET_AUTO_REPLY:true","SET_ALWAYS_REPLY:true"]"""
            )
        )
    }
}
