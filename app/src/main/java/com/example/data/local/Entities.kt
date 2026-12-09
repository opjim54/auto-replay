package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ProviderType {
    GEMINI_FIREBASE,
    KIRO,
    GROQ_XAI,
    OPENROUTER,
    CUSTOM,
    /** Admin-managed provider reached only through the secure backend proxy (Premium Access). */
    PREMIUM_PROXY
}

enum class ReplyStatus {
    SENT,
    SKIPPED_PHONE_ACTIVE,
    SKIPPED_LOGGED_IN_APP,
    SKIPPED_BLACKLIST,
    SKIPPED_APP_DISABLED,
    SKIPPED_GROUP_DISABLED,
    SKIPPED_GROUP_NOT_ALLOWED,
    SKIPPED_DUPLICATE,
    SKIPPED_NO_REPLY_NEEDED,
    SKIPPED_USER_REPLIED,
    SKIPPED_CONTACT_DISABLED,
    FAILED,
    PENDING,
    RETRYING,
    UNSUPPORTED;

    companion object {
        /** Coarse category used by the Reply Logs filter chips. */
        fun bucketOf(status: String): String = when {
            status == SENT.name -> "SENT"
            status == FAILED.name -> "FAILED"
            status == PENDING.name -> "PENDING"
            status == RETRYING.name -> "RETRYING"
            status == UNSUPPORTED.name -> "UNSUPPORTED"
            status.startsWith("SKIPPED") -> "SKIPPED"
            else -> status
        }
    }
}

/** Machine-readable error category stored on every non-successful reply log. */
enum class ErrorCategory(val label: String) {
    NONE(""),
    INVALID_API_KEY("Invalid API key"),
    MODEL_UNAVAILABLE("Model unavailable"),
    QUOTA_EXHAUSTED("Provider quota exhausted"),
    RATE_LIMITED("Rate limit reached"),
    NETWORK("Network connection error"),
    TIMEOUT("Provider timed out"),
    PROVIDER_ERROR("Provider server error"),
    NO_PROVIDER("No eligible free provider available"),
    PRIVACY_BLOCKED("Blocked by privacy settings"),
    MISSING_PERMISSION("Missing notification permission"),
    REPLY_ACTION_UNSUPPORTED("Unsupported reply action"),
    REPLY_ACTION_EXPIRED("Reply action expired (notification was replaced)"),
    IMAGE_INACCESSIBLE("Image attachment inaccessible"),
    GROUP_NOT_ALLOWED("Group not allowed"),
    DUPLICATE("Duplicate notification"),
    SEND_FAILED("Message sending failed"),
    EMPTY_REPLY("AI returned an empty reply"),
    UNKNOWN("Unexpected error")
}

@Entity(tableName = "reply_logs")
data class ReplyLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderName: String,
    val appPackage: String,
    val appLabel: String,
    val incomingMessage: String,
    val replyMessage: String,
    val providerUsed: String,
    val modelUsed: String,
    val fallbackTrace: String,
    val latencyMs: Long,
    val status: String, // ReplyStatus.name
    val isEmergency: Boolean = false,
    val isSummary: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    // v6 diagnostics
    val conversationKey: String = "",
    val messageCount: Int = 1,
    val errorCategory: String = "",
    val httpStatus: Int = 0,
    val processingMs: Long = 0L,
    val isGroup: Boolean = false,
    val groupName: String = "",
    val batchId: String = ""
)

@Entity(tableName = "user_notes")
data class UserNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val category: String = "Personal", // Personal, Schedule, Emergency, Style
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "trained_tasks")
data class TrainedTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskName: String,
    val description: String,
    val actionCommandsJson: String, // JSON array of structured command strings
    val usageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "blacklist_contacts")
data class BlacklistContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactOrKeyword: String,
    val appPackage: String = "", // Empty means applies to all apps
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "close_people")
data class ClosePersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountName: String,
    val relationship: String, // e.g. Girlfriend (GF), Boyfriend (BF), Mom/Dad, Best Friend
    val bossAffectionLabel: String = "", // e.g. "Apnar Jan / BF"
    val shortDescription: String = "",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "scheduled_sms")
data class ScheduledSmsEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipientNameOrNumber: String,
    val platformPackage: String, // "android.provider.Telephony.SMS" or social app package
    val platformLabel: String,
    val messageText: String,
    val scheduledAtMillis: Long,
    val status: String = "PENDING", // PENDING, SENT, READY_TO_SEND, FAILED
    val statusDetail: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "group_chat_rules")
data class GroupChatRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupName: String,
    val platformPackage: String = "", // Empty = all platforms
    val topicFocus: String = "",
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** Normalized group title (see ChatIdentity.normalize) used for robust whitelist matching. */
    val matchKey: String = "",
    /** ALLOW = whitelist entry, BLOCK = blacklist entry. */
    val listType: String = "ALLOW"
)

@Entity(tableName = "custom_alarms")
data class CustomAlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topic: String,
    val notes: String = "",
    val triggerAtMillis: Long,
    val repeatDaily: Boolean = false,
    val soundType: String = "BUILTIN", // BUILTIN, PHONE_URI, ONLINE_URL, SYSTEM
    val soundName: String = "Sunrise Chimes",
    val soundUriOrKey: String = "sunrise_chimes",
    val speakTopicTts: Boolean = true,
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_providers")
data class AiProviderConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerType: String, // ProviderType.name
    val displayName: String,
    val baseUrl: String,
    val apiKey: String = "",
    val apiKeysCsv: String = "",
    val selectedModel: String,
    val freeModelsCsv: String,
    val visionModelsCsv: String = "",
    val priorityOrder: Int,
    val isEnabled: Boolean = true,
    val lastStatus: String = "READY", // READY, ACTIVE, RATE_LIMITED, ERROR, NEEDS_KEY
    val lastError: String = "",
    val lastLatencyMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    // v6: free-only routing & privacy metadata
    /** User confirmed this key belongs to a no-billing / free plan (zero-cost guaranteed). */
    val freeTierConfirmed: Boolean = false,
    /** User allows private chat content to be sent to this provider. */
    val allowPrivateData: Boolean = true,
    /** User allows images to be sent to this provider. */
    val allowImages: Boolean = true,
    /** Provider's free endpoints prohibit personal/confidential data (e.g. some OpenRouter free routes). */
    val prohibitsPersonalData: Boolean = false,
    /** Human-readable quota / key info reported by the provider (if any). */
    val quotaInfo: String = "",
    /** Provider-wide cooldown (rate limit / quota) — epoch millis. */
    val cooldownUntil: Long = 0L
) {
    fun allConfiguredKeys(): List<String> {
        val combined = buildList {
            if (apiKey.isNotBlank()) add(apiKey.trim())
            apiKeysCsv.split(",", "\n", ";")
                .map { it.trim().trim('"', '[', ']', ' ') }
                .filter { it.isNotBlank() }
                .forEach { add(it) }
        }
        return combined.distinct()
    }

    fun textModelsList(): List<String> {
        return buildList {
            if (selectedModel.isNotBlank()) add(selectedModel.trim())
            freeModelsCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { add(it) }
        }.distinct()
    }

    fun visionModelsList(): List<String> {
        return visionModelsCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
}

// ---------------------------------------------------------------------------------------------
// v6 — Memory brain (per chat / per group), personalization profiles, reliability tables
// ---------------------------------------------------------------------------------------------

object ChatType {
    const val DIRECT = "DIRECT"
    const val GROUP = "GROUP"
}

/** Short-term memory: sliding window of the latest messages (default 10) for every chat/group. */
@Entity(
    tableName = "chat_memory",
    indices = [Index(value = ["chat_id", "timestamp"])]
)
data class ChatMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "chat_type") val chatType: String,
    @ColumnInfo(name = "chat_name") val chatName: String,
    @ColumnInfo(name = "app_package") val appPackage: String = "",
    @ColumnInfo(name = "message_text") val messageText: String,
    val sender: String,
    @ColumnInfo(name = "is_outgoing") val isOutgoing: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

/** Long-term memory: facts someone explicitly asked to remember ("mone rakho", "save it", ...). */
@Entity(
    tableName = "saved_memory",
    indices = [Index(value = ["chat_id", "key"], unique = true)]
)
data class SavedMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "chat_name") val chatName: String = "",
    @ColumnInfo(name = "chat_type") val chatType: String = ChatType.DIRECT,
    val key: String,
    val value: String,
    /** Space separated search keywords (value words + key aliases), used for cheap relevant recall. */
    val keywords: String = "",
    @ColumnInfo(name = "saved_by") val savedBy: String = "",
    @ColumnInfo(name = "source_text") val sourceText: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

/** Change/deletion history for saved memories (never deleted by "vuila jao"). */
@Entity(
    tableName = "delete_history",
    indices = [Index(value = ["chat_id"])]
)
data class DeleteHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "chat_name") val chatName: String = "",
    val key: String,
    /** UPDATED, DELETED, CLEARED, EDITED_MANUALLY, DELETED_MANUALLY */
    val action: String,
    @ColumnInfo(name = "previous_value") val previousValue: String = "",
    @ColumnInfo(name = "new_value") val newValue: String = "",
    @ColumnInfo(name = "changed_by") val changedBy: String = "",
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Per-contact or per-group personalization. `appPackage` empty = applies on every platform.
 * Fields holding -1 / "DEFAULT" inherit the global AI behaviour settings.
 */
@Entity(
    tableName = "conversation_profiles",
    indices = [Index(value = ["match_key", "chat_type", "app_package"], unique = true)]
)
data class ConversationProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_type") val chatType: String = ChatType.DIRECT,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "match_key") val matchKey: String,
    @ColumnInfo(name = "app_package") val appPackage: String = "",
    val nickname: String = "",
    val relationship: String = "",
    @ColumnInfo(name = "address_form") val addressForm: String = "AUTO",
    @ColumnInfo(name = "custom_address") val customAddress: String = "",
    @ColumnInfo(name = "preferred_language") val preferredLanguage: String = "",
    @ColumnInfo(name = "language_mode") val languageMode: String = "DEFAULT",
    @ColumnInfo(name = "writing_style") val writingStyle: String = "",
    val personality: String = "",
    @ColumnInfo(name = "character_mode") val characterMode: String = "DEFAULT",
    val gender: String = "DEFAULT",
    @ColumnInfo(name = "personality_intensity") val personalityIntensity: Int = -1,
    val formality: Int = -1,
    @ColumnInfo(name = "romantic_tone") val romanticTone: Int = -1,
    @ColumnInfo(name = "humor_level") val humorLevel: Int = -1,
    @ColumnInfo(name = "emoji_level") val emojiLevel: Int = -1,
    @ColumnInfo(name = "reply_length") val replyLength: String = "DEFAULT",
    @ColumnInfo(name = "poetic_language") val poeticLanguage: Boolean = false,
    @ColumnInfo(name = "use_slang") val useSlang: Boolean = false,
    @ColumnInfo(name = "custom_personality") val customPersonality: String = "",
    val interests: String = "",
    val context: String = "",
    val preferences: String = "",
    @ColumnInfo(name = "topics_to_avoid") val topicsToAvoid: String = "",
    @ColumnInfo(name = "special_instructions") val specialInstructions: String = "",
    val notes: String = "",
    @ColumnInfo(name = "group_purpose") val groupPurpose: String = "",
    val members: String = "",
    @ColumnInfo(name = "inside_jokes") val insideJokes: String = "",
    @ColumnInfo(name = "reply_frequency") val replyFrequency: String = "SMART",
    @ColumnInfo(name = "allowed_senders") val allowedSenders: String = "",
    @ColumnInfo(name = "auto_reply_enabled") val autoReplyEnabled: Boolean = true,
    @ColumnInfo(name = "reactions_enabled") val reactionsEnabled: Boolean = true,
    @ColumnInfo(name = "share_with_ai") val shareWithAi: Boolean = true,
    @ColumnInfo(name = "is_active") val isActive: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

/** Idempotency ledger: every incoming message id that has been consumed by the reply pipeline. */
@Entity(tableName = "processed_messages")
data class ProcessedMessageEntity(
    @PrimaryKey val messageId: String,
    val conversationKey: String,
    val processedAt: Long = System.currentTimeMillis()
)

/** Messages waiting for a reply — survives process death so the queue can be recovered. */
@Entity(tableName = "pending_messages")
data class PendingMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: String,
    val conversationKey: String,
    val appPackage: String,
    val chatName: String,
    val isGroup: Boolean,
    val sender: String,
    val text: String,
    val hasImage: Boolean = false,
    val messageTimestamp: Long,
    val status: String = "QUEUED",
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0L,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** Runtime model catalog (discovered from the provider APIs, never only hardcoded). */
@Entity(
    tableName = "model_catalog",
    indices = [Index(value = ["providerId", "modelId"], unique = true)]
)
data class ModelCatalogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: Long,
    val modelId: String,
    val displayName: String = "",
    val isFree: Boolean = false,
    /** CATALOG_PRICING, FREE_SUFFIX, USER_CONFIRMED_FREE_TIER, NOT_VERIFIED, PAID */
    val freeBasis: String = "NOT_VERIFIED",
    val supportsVision: Boolean = false,
    val supportsReasoning: Boolean = false,
    val contextWindow: Int = 0,
    val maxOutputTokens: Int = 0,
    /** OK, RATE_LIMITED, UNAVAILABLE, QUOTA_EXHAUSTED, ERROR, UNTESTED */
    val health: String = "UNTESTED",
    val avgLatencyMs: Long = 0L,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val cooldownUntil: Long = 0L,
    val lastError: String = "",
    val lastCheckedAt: Long = 0L,
    val pricingInfo: String = "",
    /** DISCOVERED (listed by provider API) or CONFIGURED (user/candidate list only) */
    val source: String = "CONFIGURED"
)

/** What each messaging app actually exposes through Android notifications (observed at runtime). */
@Entity(tableName = "platform_capabilities")
data class PlatformCapabilityEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val notificationsSeen: Int = 0,
    val messagingStyle: Boolean = false,
    val senderIdentified: Boolean = false,
    val groupIdentified: Boolean = false,
    val contentAccess: Boolean = false,
    val imageAccess: Boolean = false,
    val replyAction: Boolean = false,
    val reactionAction: Boolean = false,
    val lastSeenAt: Long = 0L,
    val lastNote: String = ""
)

/**
 * Admin broadcast push notifications stored locally with an exact 24-hour TTL (`expiresAt`).
 * Automatically purged after 24 hours by PushNotificationCleanupWorker & repository sweeps.
 */
@Entity(
    tableName = "push_notifications",
    indices = [Index(value = ["expires_at"])]
)
data class PushNotificationEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val body: String,
    val url: String = "",
    @ColumnInfo(name = "audio_route_label") val audioRouteLabel: String = "",
    @ColumnInfo(name = "sent_at") val sentAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long
)

/**
 * Immutable delivery and 24-hour auto-deletion audit history for admin push notifications.
 * Kept accurate even after the active notification record is removed at 24h.
 */
@Entity(
    tableName = "push_notification_audit",
    indices = [Index(value = ["notification_id"]), Index(value = ["event_at"])]
)
data class PushNotificationAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "notification_id") val notificationId: Long,
    val title: String,
    val body: String,
    val url: String = "",
    @ColumnInfo(name = "audio_route_label") val audioRouteLabel: String = "",
    /** SENT, EXPIRED_24H, DELETED */
    val action: String,
    @ColumnInfo(name = "sent_at") val sentAt: Long,
    @ColumnInfo(name = "event_at") val eventAt: Long = System.currentTimeMillis(),
    val detail: String = ""
)

/**
 * Structured member profile belonging strictly to a single group (`group_profile_id`).
 * Stores real name, nickname, preferred calling name ("Raju", "Nehal Bhai"), role, relationship,
 * personal details, special instructions and notes. Never shared outside that group.
 */
@Entity(
    tableName = "group_members",
    indices = [Index(value = ["group_profile_id"])]
)
data class GroupMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "group_profile_id") val groupProfileId: Long,
    @ColumnInfo(name = "actual_name") val actualName: String,
    val nickname: String = "",
    @ColumnInfo(name = "preferred_calling_name") val preferredCallingName: String = "",
    val relationship: String = "",
    @ColumnInfo(name = "group_role") val groupRole: String = "",
    @ColumnInfo(name = "personal_details") val personalDetails: String = "",
    @ColumnInfo(name = "special_instructions") val specialInstructions: String = "",
    val notes: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    /** v9: MALE / FEMALE / NEUTRAL / DEFAULT — only used for correct Bangla/English gendered wording. */
    @ColumnInfo(name = "gender_presentation") val genderPresentation: String = "DEFAULT",
    /** v9: free text, e.g. "he/him", "she/her", "they/them", "উনি". */
    val pronouns: String = "",
    /** v9: individual personality / communication preference ("short replies", "loves cricket banter"). */
    @ColumnInfo(name = "communication_style") val communicationStyle: String = ""
) {
    fun effectiveCallingName(): String =
        preferredCallingName.trim().ifBlank { nickname.trim().ifBlank { actualName.trim() } }
}

/**
 * Important messages / topics captured while the owner was offline so they can review and
 * resolve them on return. Persisted strictly before any reply claims a topic was saved.
 */
@Entity(
    tableName = "offline_topics",
    indices = [Index(value = ["chat_id"]), Index(value = ["created_at"])]
)
data class OfflineTopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "chat_name") val chatName: String,
    @ColumnInfo(name = "chat_type") val chatType: String = ChatType.DIRECT,
    @ColumnInfo(name = "app_package") val appPackage: String = "",
    @ColumnInfo(name = "sender_name") val senderName: String,
    val topic: String,
    val summary: String,
    @ColumnInfo(name = "source_message") val sourceMessage: String = "",
    @ColumnInfo(name = "is_resolved") val isResolved: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)
