package com.example.backup

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.core.KeystoreCrypto
import com.example.core.PassphraseCrypto
import com.example.data.EchoRepository
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.BlacklistContactEntity
import com.example.data.local.ChatMemoryEntity
import com.example.data.local.ChatType
import com.example.data.local.ClosePersonEntity
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.CustomAlarmEntity
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.OfflineTopicEntity
import com.example.data.local.ProviderType
import com.example.data.local.PushNotificationAuditEntity
import com.example.data.local.PushNotificationEntity
import com.example.data.local.SavedMemoryEntity
import com.example.data.local.ScheduledSmsEntity
import com.example.data.local.TrainedTaskEntity
import com.example.data.local.UserNoteEntity
import com.example.device.PlannerSchedulers
import com.example.engine.GroupMemberMatcher
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONStringer
import java.security.MessageDigest

class BackupInvalidException(message: String) : IllegalArgumentException(message)
class BackupPassphraseException(message: String) : IllegalArgumentException(message)

/** A fully parsed + validated backup. Nothing is written until [BackupManager.restore]. */
class ValidatedBackup internal constructor(
    val revision: Long = 0L,
    val createdAt: Long,
    val appVersion: String,
    val hasEncryptedKeys: Boolean,
    val counts: Map<String, Int>,
    internal val settings: List<Pair<String, Any>>,
    internal val secure: JSONObject?,
    internal val providers: List<AiProviderConfigEntity>,
    internal val chatMemory: List<ChatMemoryEntity>,
    internal val savedMemory: List<SavedMemoryEntity>,
    internal val deleteHistory: List<DeleteHistoryEntity>,
    internal val profiles: List<ConversationProfileEntity>,
    internal val groupMembers: List<GroupMemberEntity>,
    internal val groupRules: List<GroupChatRuleEntity>,
    internal val blacklist: List<BlacklistContactEntity>,
    internal val notes: List<UserNoteEntity>,
    internal val closePeople: List<ClosePersonEntity>,
    internal val tasks: List<TrainedTaskEntity>,
    internal val offlineTopics: List<OfflineTopicEntity>,
    internal val scheduledSms: List<ScheduledSmsEntity>,
    internal val customAlarms: List<CustomAlarmEntity>,
    internal val pushNotifications: List<PushNotificationEntity>,
    internal val pushAudit: List<PushNotificationAuditEntity>
)

data class RestoreReport(val keysRestored: Boolean, val counts: Map<String, Int>)

/**
 * Builds and restores the single `app_backup.json` used by Google Drive (appDataFolder) and by the
 * manual Download export/import:
 *   - Full app settings (every DataStore preference) + all three memory tables
 *     (chat_memory, saved_memory, delete_history) + profiles, group lists, blacklist, notes, tasks.
 *   - API keys are NEVER written in plaintext: they are encrypted with the user's backup password
 *     (PBKDF2 + AES-GCM). Without a password the keys are simply left out.
 *   - A SHA-256 checksum over the canonical payload detects corruption; restore validates
 *     everything first and then replaces data inside ONE Room transaction (no partial restore).
 */
class BackupManager(context: Context) {
    private val appContext = context.applicationContext
    private val repository = EchoRepository.getInstance(appContext)
    private val db = repository.database

    companion object {
        const val FORMAT = "jimpilot-backup"
        const val LEGACY_FORMAT = "echopilot-backup"
        const val VERSION = 2
        const val FILE_NAME = "app_backup.json"

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { ((it.toInt() and 0xFF) + 0x100).toString(16).substring(1) }

        /** Sorted-key canonical JSON so the checksum doesn't depend on map ordering. */
        fun canonical(value: Any?): String {
            val stringer = JSONStringer()
            writeCanonical(stringer, value)
            return stringer.toString()
        }

        private fun writeCanonical(s: JSONStringer, value: Any?) {
            when (value) {
                is JSONObject -> {
                    s.`object`()
                    val keys = mutableListOf<String>()
                    val it = value.keys()
                    while (it.hasNext()) keys += it.next()
                    keys.sorted().forEach { k -> s.key(k); writeCanonical(s, value.opt(k)) }
                    s.endObject()
                }
                is JSONArray -> {
                    s.array()
                    for (i in 0 until value.length()) writeCanonical(s, value.opt(i))
                    s.endArray()
                }
                null, JSONObject.NULL -> s.value(null)
                is Number -> s.value(normalizeNumber(value))
                else -> s.value(value)
            }
        }

        /** org.json prints whole doubles as "1" — normalize so build-time and parse-time checksums agree. */
        private fun normalizeNumber(n: Number): String = when (n) {
            is Double, is Float -> {
                val d = n.toDouble()
                if (!d.isInfinite() && !d.isNaN() && d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
            }
            else -> n.toString()
        }
    }

    // ------------------------------------------------------------------------------------------
    // Build
    // ------------------------------------------------------------------------------------------

    /** Built backup plus the metadata the uploader needs for versioning and verification. */
    data class BuiltBackup(val json: String, val revision: Long, val checksum: String, val createdAt: Long, val keysIncluded: Boolean)

    suspend fun buildJson(): String = build().json

    suspend fun build(): BuiltBackup {
        repository.ensureSeeded()
        val prefs = repository.preferences
        // Premium (admin-managed) providers are entitlements, not user data: they are re-synced from
        // the backend after sign-in and must never be written into a backup.
        val providers = repository.getProvidersOnce().filter { it.providerType != ProviderType.PREMIUM_PROXY.name }
        val revision = prefs.getSettingsOnce().backupRevision + 1
        val passphrase = KeystoreCrypto.decrypt(prefs.getBackupPassphraseEncrypted())
        val secure = if (passphrase.isNotBlank()) {
            val keys = JSONObject()
            providers.forEach { p ->
                if (p.allConfiguredKeys().isNotEmpty()) {
                    keys.put(p.providerType + "|" + p.displayName, JSONObject().put("apiKey", p.apiKey).put("apiKeysCsv", p.apiKeysCsv))
                }
            }
            PassphraseCrypto.encryptToJson(keys.toString(), passphrase.toCharArray())
        } else null

        val now = System.currentTimeMillis()
        val payload = JSONObject()
            .put("settings", prefs.exportForBackup())
            .put("providers", JSONArray(providers.map { providerToJson(it) }))
            .put("secure_credentials", secure ?: JSONObject.NULL)
            .put(
                "memory",
                JSONObject()
                    .put("chat_memory", JSONArray(db.chatMemoryDao().getAll().map { chatMemoryToJson(it) }))
                    .put("saved_memory", JSONArray(db.savedMemoryDao().getAll().map { savedToJson(it) }))
                    .put("delete_history", JSONArray(db.deleteHistoryDao().getAll().map { historyToJson(it) }))
            )
            .put("profiles", JSONArray(db.conversationProfileDao().getAll().map { profileToJson(it) }))
            .put("group_members", JSONArray(db.groupMemberDao().getAll().map { groupMemberToJson(it) }))
            .put("group_rules", JSONArray(db.groupChatRuleDao().getAllOnce().map { ruleToJson(it) }))
            .put("blacklist", JSONArray(db.blacklistDao().getAllBlacklistOnce().map { blacklistToJson(it) }))
            .put("notes", JSONArray(db.userNoteDao().getAllNotesOnce().map { noteToJson(it) }))
            .put("close_people", JSONArray(db.closePersonDao().getAllOnce().map { closeToJson(it) }))
            .put("trained_tasks", JSONArray(db.trainedTaskDao().getAllTasksOnce().map { taskToJson(it) }))
            .put("offline_topics", JSONArray(db.offlineTopicDao().getAll().map { offlineTopicToJson(it) }))
            .put("scheduled_sms", JSONArray(db.scheduledSmsDao().getAllOnce().map { scheduledSmsToJson(it) }))
            .put("custom_alarms", JSONArray(db.customAlarmDao().getAllOnce().map { alarmToJson(it) }))
            .put("push_notifications", JSONArray(db.pushNotificationDao().getAll().filter { it.expiresAt > now }.map { pushToJson(it) }))
            .put("push_notification_audit", JSONArray(db.pushNotificationAuditDao().getAll().map { pushAuditToJson(it) }))

        val checksum = sha256(canonical(payload))
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("revision", revision)
            .put("created_at", now)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("keys_included", secure != null)
            .put("checksum", checksum)
            .put("payload", payload)
        return BuiltBackup(root.toString(2), revision, checksum, now, secure != null)
    }

    // ------------------------------------------------------------------------------------------
    // Validate
    // ------------------------------------------------------------------------------------------

    fun parseAndValidate(raw: String): ValidatedBackup {
        val root = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw BackupInvalidException("This file is not valid JSON.")
        }
        val fmt = root.optString("format")
        if (fmt != FORMAT && fmt != LEGACY_FORMAT) throw BackupInvalidException("This is not a JimPilot backup file.")
        val version = root.optInt("version", -1)
        if (version < 1 || version > VERSION) throw BackupInvalidException("Unsupported backup version ($version). Update the app first.")
        val payload = root.optJSONObject("payload") ?: throw BackupInvalidException("Backup payload is missing.")
        val checksum = root.optString("checksum")
        if (checksum.isBlank() || checksum != sha256(canonical(payload))) {
            throw BackupInvalidException("Backup checksum mismatch — the file is corrupted or was edited.")
        }
        return try {
            val memory = payload.getJSONObject("memory")
            val settings = repository.preferences.parseBackupSettings(payload.getJSONObject("settings"))
            val chat = memory.getJSONArray("chat_memory").objects().map { chatMemoryFromJson(it) }
            val saved = memory.getJSONArray("saved_memory").objects().map { savedFromJson(it) }
            val history = memory.getJSONArray("delete_history").objects().map { historyFromJson(it) }
            val profiles = payload.optJSONArray("profiles").objects().map { profileFromJson(it) }
            val groupMembers = payload.optJSONArray("group_members").objects().map { groupMemberFromJson(it) }
            val rules = payload.optJSONArray("group_rules").objects().map { ruleFromJson(it) }
            val black = payload.optJSONArray("blacklist").objects().map { blacklistFromJson(it) }
            val notes = payload.optJSONArray("notes").objects().map { noteFromJson(it) }
            val close = payload.optJSONArray("close_people").objects().map { closeFromJson(it) }
            val tasks = payload.optJSONArray("trained_tasks").objects().map { taskFromJson(it) }
            val offlineTopics = payload.optJSONArray("offline_topics").objects().map { offlineTopicFromJson(it) }
            val scheduledSms = payload.optJSONArray("scheduled_sms").objects().map { scheduledSmsFromJson(it) }
            val customAlarms = payload.optJSONArray("custom_alarms").objects().map { alarmFromJson(it) }
            val pushNotifications = payload.optJSONArray("push_notifications").objects().map { pushFromJson(it) }
            val pushAudit = payload.optJSONArray("push_notification_audit").objects().map { pushAuditFromJson(it) }
            val providers = payload.optJSONArray("providers").objects().map { providerFromJson(it) }
            val secure = payload.optJSONObject("secure_credentials")
            ValidatedBackup(
                revision = root.optLong("revision", 0L),
                createdAt = root.optLong("created_at"),
                appVersion = root.optString("app_version"),
                hasEncryptedKeys = secure != null,
                counts = linkedMapOf(
                    "chat_memory" to chat.size,
                    "saved_memory" to saved.size,
                    "delete_history" to history.size,
                    "profiles" to profiles.size,
                    "group_members" to groupMembers.size,
                    "group_rules" to rules.size,
                    "offline_topics" to offlineTopics.size,
                    "scheduled_sms" to scheduledSms.size,
                    "custom_alarms" to customAlarms.size,
                    "settings" to settings.size
                ),
                settings = settings,
                secure = secure,
                providers = providers,
                chatMemory = chat,
                savedMemory = saved,
                deleteHistory = history,
                profiles = profiles,
                groupMembers = groupMembers,
                groupRules = rules,
                blacklist = black,
                notes = notes,
                closePeople = close,
                tasks = tasks,
                offlineTopics = offlineTopics,
                scheduledSms = scheduledSms,
                customAlarms = customAlarms,
                pushNotifications = pushNotifications,
                pushAudit = pushAudit
            )
        } catch (e: BackupInvalidException) {
            throw e
        } catch (e: Exception) {
            throw BackupInvalidException("Backup content is incomplete or corrupted (${e.javaClass.simpleName}).")
        }
    }

    // ------------------------------------------------------------------------------------------
    // Restore (all-or-nothing)
    // ------------------------------------------------------------------------------------------

    /**
     * All-or-nothing restore across BOTH stores (Room + DataStore). A safety snapshot of the current
     * data is written first; if anything fails after the database transaction committed (e.g. the
     * settings write), the snapshot is restored so the app never ends up half-restored.
     */
    suspend fun restore(backup: ValidatedBackup, passphrase: CharArray?, allowWithoutKeys: Boolean): RestoreReport {
        val snapshotFile = java.io.File(appContext.filesDir, "pre_restore_snapshot.json")
        val snapshot = runCatching { buildJson() }.getOrNull()
        if (snapshot != null) runCatching { snapshotFile.writeText(snapshot) }
        return try {
            restoreInternal(backup, passphrase, allowWithoutKeys)
        } catch (e: BackupPassphraseException) {
            throw e // thrown before anything was written
        } catch (e: Exception) {
            if (snapshot != null) {
                runCatching { restoreInternal(parseAndValidate(snapshot), null, allowWithoutKeys = true) }
                    .onFailure { android.util.Log.e("BackupManager", "Rollback after failed restore also failed", it) }
            }
            throw e
        } finally {
            runCatching { snapshotFile.delete() }
        }
    }

    private suspend fun restoreInternal(backup: ValidatedBackup, passphrase: CharArray?, allowWithoutKeys: Boolean): RestoreReport {
        // Decrypt credentials BEFORE touching anything so a wrong password can't leave a half-restore.
        var keysByProvider: Map<String, Pair<String, String>> = emptyMap()
        var keysRestored = false
        if (backup.secure != null) {
            val decrypted = if (passphrase != null && passphrase.isNotEmpty()) {
                runCatching { PassphraseCrypto.decryptFromJson(backup.secure, passphrase) }.getOrNull()
            } else null
            if (decrypted == null && !allowWithoutKeys) {
                throw BackupPassphraseException("Wrong backup password — API keys could not be decrypted.")
            }
            if (decrypted != null) {
                val obj = JSONObject(decrypted)
                val map = mutableMapOf<String, Pair<String, String>>()
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = obj.getJSONObject(k)
                    map[k] = v.optString("apiKey") to v.optString("apiKeysCsv")
                }
                keysByProvider = map
                keysRestored = true
            }
        }

        val now = System.currentTimeMillis()
        db.withTransaction {
            db.chatMemoryDao().deleteAll()
            db.savedMemoryDao().deleteAll()
            db.deleteHistoryDao().deleteAll()
            db.groupMemberDao().deleteAll()
            db.conversationProfileDao().deleteAll()
            db.groupChatRuleDao().deleteAll()
            db.blacklistDao().deleteAll()
            db.userNoteDao().deleteAll()
            db.closePersonDao().deleteAll()
            db.trainedTaskDao().deleteAll()
            db.offlineTopicDao().deleteAll()
            db.scheduledSmsDao().deleteAll()
            db.customAlarmDao().deleteAll()
            db.pushNotificationDao().deleteAll()
            db.pushNotificationAuditDao().deleteAll()

            db.chatMemoryDao().insertAll(backup.chatMemory)
            db.savedMemoryDao().insertAll(backup.savedMemory)
            db.deleteHistoryDao().insertAll(backup.deleteHistory)
            db.conversationProfileDao().insertAll(backup.profiles)
            if (backup.groupMembers.isNotEmpty()) {
                db.groupMemberDao().insertAll(backup.groupMembers)
            } else {
                // Migrate legacy plain-text group member lists on older v1 backups.
                db.conversationProfileDao().getAll()
                    .filter { it.chatType == ChatType.GROUP && it.members.isNotBlank() }
                    .forEach { profile ->
                        val parsed = GroupMemberMatcher.parseLegacyMembersText(profile.id, profile.members)
                        if (parsed.isNotEmpty()) db.groupMemberDao().insertAll(parsed)
                    }
            }
            db.groupChatRuleDao().insertAll(backup.groupRules)
            backup.blacklist.forEach { db.blacklistDao().insertBlacklist(it) }
            backup.notes.forEach { db.userNoteDao().insertNote(it) }
            backup.closePeople.forEach { db.closePersonDao().insertClosePerson(it) }
            backup.tasks.forEach { db.trainedTaskDao().insertTask(it) }
            db.offlineTopicDao().insertAll(backup.offlineTopics)
            db.scheduledSmsDao().insertAll(backup.scheduledSms)
            db.customAlarmDao().insertAll(backup.customAlarms)
            db.pushNotificationDao().insertAll(backup.pushNotifications.filter { it.expiresAt > now })
            db.pushNotificationAuditDao().insertAll(backup.pushAudit)
            repository.restoreProviders(backup.providers, keysByProvider)
        }
        repository.resetAllProviderHealth()
        // Settings were validated in parseAndValidate; this is a single atomic DataStore edit.
        repository.preferences.applyBackupSettings(backup.settings)
        repository.preferences.recordRestoreResult(
            true,
            "Restored ${backup.counts.values.sum()} entries${if (!keysRestored && backup.hasEncryptedKeys) " (no keys)" else ""}"
        )
        runCatching { PlannerSchedulers.rescheduleAllPending(appContext, repository) }
        return RestoreReport(keysRestored, backup.counts)
    }

    // ------------------------------------------------------------------------------------------
    // JSON mappers (ids are kept so delete_history keeps pointing at the same chats)
    // ------------------------------------------------------------------------------------------

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private fun providerToJson(p: AiProviderConfigEntity) = JSONObject()
        .put("providerType", p.providerType).put("displayName", p.displayName).put("baseUrl", p.baseUrl)
        .put("selectedModel", p.selectedModel).put("freeModelsCsv", p.freeModelsCsv).put("visionModelsCsv", p.visionModelsCsv)
        .put("priorityOrder", p.priorityOrder).put("isEnabled", p.isEnabled).put("freeTierConfirmed", p.freeTierConfirmed)
        .put("allowPrivateData", p.allowPrivateData).put("allowImages", p.allowImages)
        .put("prohibitsPersonalData", p.prohibitsPersonalData)

    private fun providerFromJson(o: JSONObject) = AiProviderConfigEntity(
        providerType = o.getString("providerType"), displayName = o.getString("displayName"), baseUrl = o.getString("baseUrl"),
        selectedModel = o.getString("selectedModel"), freeModelsCsv = o.optString("freeModelsCsv"),
        visionModelsCsv = o.optString("visionModelsCsv"), priorityOrder = o.optInt("priorityOrder", 9),
        isEnabled = o.optBoolean("isEnabled", false), freeTierConfirmed = o.optBoolean("freeTierConfirmed", false),
        allowPrivateData = o.optBoolean("allowPrivateData", true), allowImages = o.optBoolean("allowImages", true),
        prohibitsPersonalData = o.optBoolean("prohibitsPersonalData", false)
    )

    private fun chatMemoryToJson(m: ChatMemoryEntity) = JSONObject()
        .put("id", m.id).put("chat_id", m.chatId).put("chat_type", m.chatType).put("chat_name", m.chatName)
        .put("app_package", m.appPackage).put("message_text", m.messageText).put("sender", m.sender)
        .put("is_outgoing", m.isOutgoing).put("timestamp", m.timestamp)

    private fun chatMemoryFromJson(o: JSONObject) = ChatMemoryEntity(
        id = o.optLong("id"), chatId = o.getString("chat_id"), chatType = o.getString("chat_type"),
        chatName = o.getString("chat_name"), appPackage = o.optString("app_package"), messageText = o.getString("message_text"),
        sender = o.getString("sender"), isOutgoing = o.optBoolean("is_outgoing"), timestamp = o.getLong("timestamp")
    )

    private fun savedToJson(m: SavedMemoryEntity) = JSONObject()
        .put("id", m.id).put("chat_id", m.chatId).put("chat_name", m.chatName).put("chat_type", m.chatType)
        .put("key", m.key).put("value", m.value).put("keywords", m.keywords).put("saved_by", m.savedBy)
        .put("source_text", m.sourceText).put("created_at", m.createdAt).put("updated_at", m.updatedAt)

    private fun savedFromJson(o: JSONObject) = SavedMemoryEntity(
        id = o.optLong("id"), chatId = o.getString("chat_id"), chatName = o.optString("chat_name"),
        chatType = o.optString("chat_type", "DIRECT"), key = o.getString("key"), value = o.getString("value"),
        keywords = o.optString("keywords"), savedBy = o.optString("saved_by"), sourceText = o.optString("source_text"),
        createdAt = o.getLong("created_at"), updatedAt = o.optLong("updated_at", o.getLong("created_at"))
    )

    private fun historyToJson(h: DeleteHistoryEntity) = JSONObject()
        .put("id", h.id).put("chat_id", h.chatId).put("chat_name", h.chatName).put("key", h.key).put("action", h.action)
        .put("previous_value", h.previousValue).put("new_value", h.newValue).put("changed_by", h.changedBy)
        .put("reason", h.reason).put("timestamp", h.timestamp)

    private fun historyFromJson(o: JSONObject) = DeleteHistoryEntity(
        id = o.optLong("id"), chatId = o.getString("chat_id"), chatName = o.optString("chat_name"), key = o.getString("key"),
        action = o.getString("action"), previousValue = o.optString("previous_value"), newValue = o.optString("new_value"),
        changedBy = o.optString("changed_by"), reason = o.optString("reason"), timestamp = o.getLong("timestamp")
    )

    private fun profileToJson(p: ConversationProfileEntity) = JSONObject()
        .put("id", p.id).put("chat_type", p.chatType).put("display_name", p.displayName).put("match_key", p.matchKey)
        .put("app_package", p.appPackage).put("nickname", p.nickname).put("relationship", p.relationship)
        .put("address_form", p.addressForm).put("custom_address", p.customAddress).put("preferred_language", p.preferredLanguage)
        .put("language_mode", p.languageMode).put("writing_style", p.writingStyle).put("personality", p.personality)
        .put("character_mode", p.characterMode).put("gender", p.gender).put("personality_intensity", p.personalityIntensity)
        .put("formality", p.formality).put("romantic_tone", p.romanticTone).put("humor_level", p.humorLevel)
        .put("emoji_level", p.emojiLevel).put("reply_length", p.replyLength).put("poetic_language", p.poeticLanguage)
        .put("use_slang", p.useSlang).put("custom_personality", p.customPersonality).put("interests", p.interests)
        .put("context", p.context).put("preferences", p.preferences).put("topics_to_avoid", p.topicsToAvoid)
        .put("special_instructions", p.specialInstructions).put("notes", p.notes).put("group_purpose", p.groupPurpose)
        .put("members", p.members).put("inside_jokes", p.insideJokes).put("reply_frequency", p.replyFrequency)
        .put("allowed_senders", p.allowedSenders).put("auto_reply_enabled", p.autoReplyEnabled)
        .put("reactions_enabled", p.reactionsEnabled).put("share_with_ai", p.shareWithAi).put("is_active", p.isActive)
        .put("created_at", p.createdAt).put("updated_at", p.updatedAt)

    private fun profileFromJson(o: JSONObject) = ConversationProfileEntity(
        id = o.optLong("id"), chatType = o.getString("chat_type"), displayName = o.getString("display_name"),
        matchKey = o.getString("match_key"), appPackage = o.optString("app_package"), nickname = o.optString("nickname"),
        relationship = o.optString("relationship"), addressForm = o.optString("address_form", "AUTO"),
        customAddress = o.optString("custom_address"), preferredLanguage = o.optString("preferred_language"),
        languageMode = o.optString("language_mode", "DEFAULT"), writingStyle = o.optString("writing_style"),
        personality = o.optString("personality"), characterMode = o.optString("character_mode", "DEFAULT"),
        gender = o.optString("gender", "DEFAULT"), personalityIntensity = o.optInt("personality_intensity", -1),
        formality = o.optInt("formality", -1), romanticTone = o.optInt("romantic_tone", -1),
        humorLevel = o.optInt("humor_level", -1), emojiLevel = o.optInt("emoji_level", -1),
        replyLength = o.optString("reply_length", "DEFAULT"), poeticLanguage = o.optBoolean("poetic_language"),
        useSlang = o.optBoolean("use_slang"), customPersonality = o.optString("custom_personality"),
        interests = o.optString("interests"), context = o.optString("context"), preferences = o.optString("preferences"),
        topicsToAvoid = o.optString("topics_to_avoid"), specialInstructions = o.optString("special_instructions"),
        notes = o.optString("notes"), groupPurpose = o.optString("group_purpose"), members = o.optString("members"),
        insideJokes = o.optString("inside_jokes"), replyFrequency = o.optString("reply_frequency", "SMART"),
        allowedSenders = o.optString("allowed_senders"), autoReplyEnabled = o.optBoolean("auto_reply_enabled", true),
        reactionsEnabled = o.optBoolean("reactions_enabled", true), shareWithAi = o.optBoolean("share_with_ai", true),
        isActive = o.optBoolean("is_active", true), createdAt = o.optLong("created_at"), updatedAt = o.optLong("updated_at")
    )

    private fun ruleToJson(r: GroupChatRuleEntity) = JSONObject()
        .put("id", r.id).put("groupName", r.groupName).put("platformPackage", r.platformPackage).put("topicFocus", r.topicFocus)
        .put("isEnabled", r.isEnabled).put("createdAt", r.createdAt).put("matchKey", r.matchKey).put("listType", r.listType)

    private fun ruleFromJson(o: JSONObject) = GroupChatRuleEntity(
        id = o.optLong("id"), groupName = o.getString("groupName"), platformPackage = o.optString("platformPackage"),
        topicFocus = o.optString("topicFocus"), isEnabled = o.optBoolean("isEnabled", true), createdAt = o.optLong("createdAt"),
        matchKey = o.optString("matchKey"), listType = o.optString("listType", "ALLOW")
    )

    private fun blacklistToJson(b: BlacklistContactEntity) = JSONObject()
        .put("contactOrKeyword", b.contactOrKeyword).put("appPackage", b.appPackage).put("createdAt", b.createdAt)

    private fun blacklistFromJson(o: JSONObject) = BlacklistContactEntity(
        contactOrKeyword = o.getString("contactOrKeyword"), appPackage = o.optString("appPackage"), createdAt = o.optLong("createdAt")
    )

    private fun noteToJson(n: UserNoteEntity) = JSONObject()
        .put("title", n.title).put("content", n.content).put("category", n.category).put("isActive", n.isActive).put("updatedAt", n.updatedAt)

    private fun noteFromJson(o: JSONObject) = UserNoteEntity(
        title = o.getString("title"), content = o.getString("content"), category = o.optString("category", "Personal"),
        isActive = o.optBoolean("isActive", true), updatedAt = o.optLong("updatedAt")
    )

    private fun closeToJson(c: ClosePersonEntity) = JSONObject()
        .put("accountName", c.accountName).put("relationship", c.relationship).put("bossAffectionLabel", c.bossAffectionLabel)
        .put("shortDescription", c.shortDescription).put("isActive", c.isActive).put("createdAt", c.createdAt)

    private fun closeFromJson(o: JSONObject) = ClosePersonEntity(
        accountName = o.getString("accountName"), relationship = o.optString("relationship"),
        bossAffectionLabel = o.optString("bossAffectionLabel"), shortDescription = o.optString("shortDescription"),
        isActive = o.optBoolean("isActive", true), createdAt = o.optLong("createdAt")
    )

    private fun taskToJson(t: TrainedTaskEntity) = JSONObject()
        .put("taskName", t.taskName).put("description", t.description).put("actionCommandsJson", t.actionCommandsJson)
        .put("usageCount", t.usageCount).put("createdAt", t.createdAt)

    private fun taskFromJson(o: JSONObject) = TrainedTaskEntity(
        taskName = o.getString("taskName"), description = o.optString("description"),
        actionCommandsJson = o.optString("actionCommandsJson", "[]"), usageCount = o.optInt("usageCount"),
        createdAt = o.optLong("createdAt")
    )

    private fun groupMemberToJson(m: GroupMemberEntity) = JSONObject()
        .put("id", m.id).put("group_profile_id", m.groupProfileId).put("actual_name", m.actualName)
        .put("nickname", m.nickname).put("preferred_calling_name", m.preferredCallingName)
        .put("relationship", m.relationship).put("group_role", m.groupRole)
        .put("personal_details", m.personalDetails).put("special_instructions", m.specialInstructions)
        .put("notes", m.notes).put("updated_at", m.updatedAt)
        .put("gender_presentation", m.genderPresentation).put("pronouns", m.pronouns)
        .put("communication_style", m.communicationStyle)

    private fun groupMemberFromJson(o: JSONObject) = GroupMemberEntity(
        id = o.optLong("id"), groupProfileId = o.getLong("group_profile_id"), actualName = o.getString("actual_name"),
        nickname = o.optString("nickname"), preferredCallingName = o.optString("preferred_calling_name"),
        relationship = o.optString("relationship"), groupRole = o.optString("group_role"),
        personalDetails = o.optString("personal_details"), specialInstructions = o.optString("special_instructions"),
        notes = o.optString("notes"), updatedAt = o.optLong("updated_at"),
        genderPresentation = o.optString("gender_presentation", "DEFAULT"),
        pronouns = o.optString("pronouns"),
        communicationStyle = o.optString("communication_style")
    )

    private fun offlineTopicToJson(t: OfflineTopicEntity) = JSONObject()
        .put("id", t.id).put("chat_id", t.chatId).put("chat_name", t.chatName).put("chat_type", t.chatType)
        .put("app_package", t.appPackage).put("sender_name", t.senderName).put("topic", t.topic)
        .put("summary", t.summary).put("source_message", t.sourceMessage)
        .put("is_resolved", t.isResolved).put("created_at", t.createdAt)

    private fun offlineTopicFromJson(o: JSONObject) = OfflineTopicEntity(
        id = o.optLong("id"), chatId = o.getString("chat_id"), chatName = o.getString("chat_name"),
        chatType = o.optString("chat_type", ChatType.DIRECT), appPackage = o.optString("app_package"),
        senderName = o.optString("sender_name"), topic = o.getString("topic"), summary = o.optString("summary"),
        sourceMessage = o.optString("source_message"), isResolved = o.optBoolean("is_resolved", false),
        createdAt = o.optLong("created_at")
    )

    private fun scheduledSmsToJson(s: ScheduledSmsEntity) = JSONObject()
        .put("id", s.id).put("recipientNameOrNumber", s.recipientNameOrNumber)
        .put("platformPackage", s.platformPackage).put("platformLabel", s.platformLabel)
        .put("messageText", s.messageText).put("scheduledAtMillis", s.scheduledAtMillis)
        .put("status", s.status).put("statusDetail", s.statusDetail).put("createdAt", s.createdAt)

    private fun scheduledSmsFromJson(o: JSONObject) = ScheduledSmsEntity(
        id = o.optLong("id"), recipientNameOrNumber = o.getString("recipientNameOrNumber"),
        platformPackage = o.getString("platformPackage"), platformLabel = o.optString("platformLabel"),
        messageText = o.getString("messageText"), scheduledAtMillis = o.getLong("scheduledAtMillis"),
        status = o.optString("status", "PENDING"), statusDetail = o.optString("statusDetail"),
        createdAt = o.optLong("createdAt")
    )

    private fun alarmToJson(a: CustomAlarmEntity) = JSONObject()
        .put("id", a.id).put("topic", a.topic).put("notes", a.notes).put("triggerAtMillis", a.triggerAtMillis)
        .put("repeatDaily", a.repeatDaily).put("soundType", a.soundType).put("soundName", a.soundName)
        .put("soundUriOrKey", a.soundUriOrKey).put("speakTopicTts", a.speakTopicTts)
        .put("isEnabled", a.isEnabled).put("createdAt", a.createdAt)

    private fun alarmFromJson(o: JSONObject) = CustomAlarmEntity(
        id = o.optLong("id"), topic = o.getString("topic"), notes = o.optString("notes"),
        triggerAtMillis = o.getLong("triggerAtMillis"), repeatDaily = o.optBoolean("repeatDaily", false),
        soundType = o.optString("soundType", "BUILTIN"), soundName = o.optString("soundName", "Sunrise Chimes"),
        soundUriOrKey = o.optString("soundUriOrKey", "sunrise_chimes"), speakTopicTts = o.optBoolean("speakTopicTts", true),
        isEnabled = o.optBoolean("isEnabled", true), createdAt = o.optLong("createdAt")
    )

    private fun pushToJson(p: PushNotificationEntity) = JSONObject()
        .put("id", p.id).put("title", p.title).put("body", p.body).put("url", p.url)
        .put("audio_route_label", p.audioRouteLabel).put("sent_at", p.sentAt).put("expires_at", p.expiresAt)

    private fun pushFromJson(o: JSONObject) = PushNotificationEntity(
        id = o.getLong("id"), title = o.getString("title"), body = o.getString("body"),
        url = o.optString("url"), audioRouteLabel = o.optString("audio_route_label"),
        sentAt = o.getLong("sent_at"), expiresAt = o.getLong("expires_at")
    )

    private fun pushAuditToJson(p: PushNotificationAuditEntity) = JSONObject()
        .put("id", p.id).put("notification_id", p.notificationId).put("title", p.title).put("body", p.body)
        .put("url", p.url).put("audio_route_label", p.audioRouteLabel).put("action", p.action)
        .put("sent_at", p.sentAt).put("event_at", p.eventAt).put("detail", p.detail)

    private fun pushAuditFromJson(o: JSONObject) = PushNotificationAuditEntity(
        id = o.optLong("id"), notificationId = o.getLong("notification_id"), title = o.getString("title"),
        body = o.getString("body"), url = o.optString("url"), audioRouteLabel = o.optString("audio_route_label"),
        action = o.getString("action"), sentAt = o.getLong("sent_at"), eventAt = o.getLong("event_at"),
        detail = o.optString("detail")
    )
}
