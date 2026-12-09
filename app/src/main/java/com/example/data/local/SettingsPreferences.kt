package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.SecurityUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "echopilot_prefs")

data class MessagingAppSpec(
    val packageName: String,
    val label: String,
    val shortCode: String
)

object SupportedMessagingApps {
    val ALL = listOf(
        MessagingAppSpec("com.whatsapp", "WhatsApp", "WA"),
        MessagingAppSpec("com.whatsapp.w4b", "WhatsApp Business", "WB"),
        MessagingAppSpec("com.facebook.orca", "Messenger", "MSG"),
        MessagingAppSpec("com.facebook.mlite", "Messenger Lite", "MSGL"),
        MessagingAppSpec("com.facebook.katana", "Facebook", "FB"),
        MessagingAppSpec("com.facebook.lite", "Facebook Lite", "FBL"),
        MessagingAppSpec("com.instagram.android", "Instagram", "IG"),
        MessagingAppSpec("com.instagram.barcelona", "Threads", "THR"),
        MessagingAppSpec("org.telegram.messenger", "Telegram", "TG"),
        MessagingAppSpec("org.thunderdog.challegram", "Telegram X", "TGX"),
        MessagingAppSpec("org.telegram.plus", "Telegram Plus", "TGP"),
        MessagingAppSpec("com.snapchat.android", "Snapchat", "SC"),
        MessagingAppSpec("com.discord", "Discord", "DC"),
        MessagingAppSpec("com.twitter.android", "X (Twitter)", "X"),
        MessagingAppSpec("com.zhiliaoapp.musically", "TikTok", "TT"),
        MessagingAppSpec("com.zhiliaoapp.musically.go", "TikTok Lite", "TTL"),
        MessagingAppSpec("com.linkedin.android", "LinkedIn", "IN"),
        MessagingAppSpec("com.imo.android.imoim", "imo", "IMO"),
        MessagingAppSpec("com.viber.voip", "Viber", "VB"),
        MessagingAppSpec("org.thoughtcrime.securesms", "Signal", "SIG"),
        MessagingAppSpec("jp.naver.line.android", "LINE", "LINE"),
        MessagingAppSpec("com.tencent.mm", "WeChat", "WC"),
        MessagingAppSpec("com.reddit.frontpage", "Reddit", "RD"),
        MessagingAppSpec("com.skype.raider", "Skype", "SK"),
        MessagingAppSpec("com.Slack", "Slack", "SLK"),
        MessagingAppSpec("com.microsoft.teams", "Microsoft Teams", "TMS"),
        MessagingAppSpec("com.google.android.apps.dynamite", "Google Chat", "GCH"),
        MessagingAppSpec("com.google.android.apps.messaging", "Google Messages (SMS)", "SMS"),
        MessagingAppSpec("com.samsung.android.messaging", "Samsung Messages", "SSMS")
    )

    val ALL_PACKAGES: Set<String> = ALL.map { it.packageName }.toSet()

    fun isKnown(pkg: String): Boolean = pkg in ALL_PACKAGES

    fun labelFor(pkg: String): String =
        ALL.firstOrNull { it.packageName == pkg }?.label
            ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
}

data class EchoSettings(
    val autoReplyEnabled: Boolean = true,
    val alwaysReplyMode: Boolean = true, // true = always reply; false = Smart Idle Guard
    val skipActiveForegroundApp: Boolean = false, // false = reply even if app is currently in foreground during testing
    val replyDelaySeconds: Int = 2, // natural responsive delay
    val disabledPackages: Set<String> = emptySet(),
    val autoDetectOtherReplyApps: Boolean = true, // automatically reply to any other social/chat app with RemoteInput
    val excludedLoggedInPackages: Set<String> = emptySet(), // platforms user is logged in & wants skipped
    val ownerName: String = "",
    val customOfflineMessage: String = "",
    val useExactCustomOfflineMessage: Boolean = false,
    val activeProviderName: String = "Google Gemini (Primary)",
    val activeModelName: String = "gemini-4-hydrogen",
    val searchGroundingEnabled: Boolean = true,
    val wakeWordName: String = "Jim",
    val backgroundVoiceEnabled: Boolean = false,
    val groupAutoReplyEnabled: Boolean = true,
    val groupWhitelistOnly: Boolean = false,
    val accountEmail: String = "",
    val accountName: String = "",
    val isLoggedIn: Boolean = false,
    val adminKeyHash: String = "",
    val isAdminMode: Boolean = false,
    val registeredUserCount: Int = 0,

    // ---- v6: AI behaviour defaults (each contact/group profile can override) ----
    /**
     * ASSISTANT (default) = reply as the owner's assistant (never claims to be the owner).
     * OWNER = write in the owner's natural voice, but still honest when asked who is replying.
     */
    val replyIdentity: String = "ASSISTANT",
    /** AUTO, VERY_SHORT, SHORT, BALANCED, DETAILED */
    val responseLength: String = "AUTO",
    /** MATCH = mirror sender language & writing style, PREFERRED = always preferredLanguage, ASK = per chat */
    val languageMatchMode: String = "MATCH",
    val preferredLanguage: String = "Banglish",
    val defaultPersonality: String = "FRIENDLY",
    /** FIXED or ADAPTIVE */
    val characterMode: String = "ADAPTIVE",
    val enabledPersonalities: Set<String> = emptySet(),
    /** MALE, FEMALE, NEUTRAL */
    val genderPresentation: String = "NEUTRAL",
    val personalityIntensity: Int = 3,
    val formality: Int = 2,
    val romanticTone: Int = 1,
    val humorLevel: Int = 2,
    val emojiLevel: Int = 2,
    val poeticLanguage: Boolean = false,
    val useSlang: Boolean = false,
    val customPersonalityText: String = "",

    // ---- message aggregation ----
    val aggregationWindowMs: Int = 3500,
    val aggregationMaxWaitMs: Int = 15000,

    // ---- reactions ----
    val reactionsEnabled: Boolean = false,
    /** LOW, MEDIUM, HIGH */
    val reactionFrequency: String = "LOW",
    val allowedReactions: String = "😍,❤️,😊,😂,🥺,😮,👍",

    // ---- vision ----
    val imageAnalysisEnabled: Boolean = true,
    val imageConsentAccepted: Boolean = true,

    // ---- model routing ----
    val freeModelsOnly: Boolean = true,
    val allowPaidModels: Boolean = false,
    /** BALANCED, QUALITY_FIRST, SPEED_FIRST */
    val modelPriorityMode: String = "BALANCED",
    val lastModelDiscoveryAt: Long = 0L,

    // ---- privacy ----
    val privacyFirstMode: Boolean = false,
    val privacyConsentAccepted: Boolean = true,
    val shareContactNotesWithAi: Boolean = true,

    // ---- foreground alert volume ----
    val alertVolumeEnabled: Boolean = false,
    /** ALARM or MEDIA */
    val alertStream: String = "ALARM",
    /** EMERGENCY, EVERY_REPLY, KEYWORDS */
    val alertTrigger: String = "EMERGENCY",
    val alertKeywords: String = "",
    val alertDurationSec: Int = 8,

    // ---- memory brain ----
    val memoryEnabled: Boolean = true,
    val shortTermWindow: Int = 10,

    // ---- Google Drive backup ----
    val driveConnected: Boolean = false,
    val driveAccountEmail: String = "",
    val pendingBackup: Boolean = false,
    val lastBackupAt: Long = 0L,
    val lastBackupStatus: String = "",
    val lastRestoreAt: Long = 0L,
    val lastRestoreStatus: String = "",
    val autoRestoreOnConnect: Boolean = true,
    val hasBackupPassphrase: Boolean = false,

    // ---- App language, onboarding guide & update URLs ----
    val appLanguage: String = "en",
    val dismissedHowToUse: Boolean = false,
    val updateCheckUrl: String = "",
    val defaultUpdateApkUrl: String = "",
    val tutorialVideoUrl: String = "",
    val tutorialVideoTitle: String = "",

    // ---- configuration freshness (local bookkeeping) ----
    /** Epoch millis of the latest portable settings change — replies after this ignore older reply styles. */
    val configUpdatedAt: Long = 0L,
    /** Monotonic revision of the last successfully uploaded Drive backup. */
    val backupRevision: Long = 0L,

    // ---- Premium Access (server is the source of truth; cached for display only) ----
    val premiumBadge: Boolean = false,
    val premiumAccountEmail: String = "",
    val premiumSyncedAt: Long = 0L,
    val premiumStatus: String = "",
    /** Server-verified admin custom claim (Cloud Admin Panel). Never granted by an access key. */
    val cloudAdmin: Boolean = false,
    val premiumBackendUrl: String = ""
) {
    val enabledPackages: Set<String>
        get() = SupportedMessagingApps.ALL_PACKAGES - disabledPackages

    fun resolvedBossDisplayName(): String {
        return ownerName.trim().ifBlank { accountName.trim().ifBlank { "Owner" } }
    }
}

class SettingsPreferences(private val context: Context) {
    private object Keys {
        val AUTO_REPLY_ENABLED = booleanPreferencesKey("auto_reply_enabled")
        val ALWAYS_REPLY_MODE = booleanPreferencesKey("always_reply_mode")
        val SKIP_ACTIVE_APP = booleanPreferencesKey("skip_active_foreground_app")
        val REPLY_DELAY_SECONDS = intPreferencesKey("reply_delay_seconds")
        val DISABLED_PACKAGES = stringSetPreferencesKey("disabled_packages")
        val AUTO_DETECT_OTHER_APPS = booleanPreferencesKey("auto_detect_other_apps")
        val EXCLUDED_LOGGED_IN_PACKAGES = stringSetPreferencesKey("excluded_logged_in_packages")
        val OWNER_NAME = stringPreferencesKey("owner_name")
        val CUSTOM_OFFLINE_MSG = stringPreferencesKey("custom_offline_message")
        val USE_EXACT_CUSTOM_OFFLINE_MSG = booleanPreferencesKey("use_exact_custom_offline_message")
        val ACTIVE_PROVIDER_NAME = stringPreferencesKey("active_provider_name")
        val ACTIVE_MODEL_NAME = stringPreferencesKey("active_model_name")
        val SEARCH_GROUNDING_ENABLED = booleanPreferencesKey("search_grounding_enabled")
        val WAKE_WORD_NAME = stringPreferencesKey("wake_word_name")
        val BACKGROUND_VOICE_ENABLED = booleanPreferencesKey("background_voice_enabled")
        val GROUP_AUTO_REPLY_ENABLED = booleanPreferencesKey("group_auto_reply_enabled")
        val GROUP_WHITELIST_ONLY = booleanPreferencesKey("group_whitelist_only")
        val ACCOUNT_EMAIL = stringPreferencesKey("account_email")
        val ACCOUNT_NAME = stringPreferencesKey("account_name")
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val ADMIN_KEY_HASH = stringPreferencesKey("admin_key_hash")
        val IS_ADMIN_MODE = booleanPreferencesKey("is_admin_mode")
        val REGISTERED_ACCOUNTS_JSON = stringPreferencesKey("registered_accounts_json")

        val REPLY_IDENTITY = stringPreferencesKey("reply_identity")
        val RESPONSE_LENGTH = stringPreferencesKey("response_length")
        val LANGUAGE_MATCH_MODE = stringPreferencesKey("language_match_mode")
        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val DEFAULT_PERSONALITY = stringPreferencesKey("default_personality")
        val CHARACTER_MODE = stringPreferencesKey("character_mode")
        val ENABLED_PERSONALITIES = stringSetPreferencesKey("enabled_personalities")
        val GENDER_PRESENTATION = stringPreferencesKey("gender_presentation")
        val PERSONALITY_INTENSITY = intPreferencesKey("personality_intensity")
        val FORMALITY = intPreferencesKey("formality")
        val ROMANTIC_TONE = intPreferencesKey("romantic_tone")
        val HUMOR_LEVEL = intPreferencesKey("humor_level")
        val EMOJI_LEVEL = intPreferencesKey("emoji_level")
        val POETIC_LANGUAGE = booleanPreferencesKey("poetic_language")
        val USE_SLANG = booleanPreferencesKey("use_slang")
        val CUSTOM_PERSONALITY_TEXT = stringPreferencesKey("custom_personality_text")
        val AGGREGATION_WINDOW_MS = intPreferencesKey("aggregation_window_ms")
        val AGGREGATION_MAX_WAIT_MS = intPreferencesKey("aggregation_max_wait_ms")
        val REACTIONS_ENABLED = booleanPreferencesKey("reactions_enabled")
        val REACTION_FREQUENCY = stringPreferencesKey("reaction_frequency")
        val ALLOWED_REACTIONS = stringPreferencesKey("allowed_reactions")
        val IMAGE_ANALYSIS_ENABLED = booleanPreferencesKey("image_analysis_enabled")
        val IMAGE_CONSENT = booleanPreferencesKey("image_consent_accepted")
        val FREE_MODELS_ONLY = booleanPreferencesKey("free_models_only")
        val ALLOW_PAID_MODELS = booleanPreferencesKey("allow_paid_models")
        val MODEL_PRIORITY_MODE = stringPreferencesKey("model_priority_mode")
        val LAST_MODEL_DISCOVERY_AT = longPreferencesKey("last_model_discovery_at")
        val PRIVACY_FIRST_MODE = booleanPreferencesKey("privacy_first_mode")
        val PRIVACY_CONSENT = booleanPreferencesKey("privacy_consent_accepted")
        val SHARE_CONTACT_NOTES = booleanPreferencesKey("share_contact_notes_with_ai")
        val ALERT_VOLUME_ENABLED = booleanPreferencesKey("alert_volume_enabled")
        val ALERT_STREAM = stringPreferencesKey("alert_stream")
        val ALERT_TRIGGER = stringPreferencesKey("alert_trigger")
        val ALERT_KEYWORDS = stringPreferencesKey("alert_keywords")
        val ALERT_DURATION_SEC = intPreferencesKey("alert_duration_sec")
        val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
        val SHORT_TERM_WINDOW = intPreferencesKey("short_term_window")
        val DRIVE_CONNECTED = booleanPreferencesKey("drive_connected")
        val DRIVE_ACCOUNT_EMAIL = stringPreferencesKey("drive_account_email")
        val PENDING_BACKUP = booleanPreferencesKey("pending_backup")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val LAST_BACKUP_STATUS = stringPreferencesKey("last_backup_status")
        val LAST_RESTORE_AT = longPreferencesKey("last_restore_at")
        val LAST_RESTORE_STATUS = stringPreferencesKey("last_restore_status")
        val AUTO_RESTORE_ON_CONNECT = booleanPreferencesKey("auto_restore_on_connect")
        val BACKUP_PASSPHRASE_ENC = stringPreferencesKey("backup_passphrase_enc")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DISMISSED_HOW_TO_USE = booleanPreferencesKey("dismissed_how_to_use")
        val UPDATE_CHECK_URL = stringPreferencesKey("update_check_url")
        val DEFAULT_UPDATE_APK_URL = stringPreferencesKey("default_update_apk_url")
        val TUTORIAL_VIDEO_URL = stringPreferencesKey("tutorial_video_url")
        val TUTORIAL_VIDEO_TITLE = stringPreferencesKey("tutorial_video_title")
        val CONFIG_UPDATED_AT = longPreferencesKey("config_updated_at")
        val BACKUP_REVISION = longPreferencesKey("backup_revision")
        val PREMIUM_BADGE = booleanPreferencesKey("premium_badge")
        val PREMIUM_ACCOUNT_EMAIL = stringPreferencesKey("premium_account_email")
        val PREMIUM_SYNCED_AT = longPreferencesKey("premium_synced_at")
        val PREMIUM_STATUS = stringPreferencesKey("premium_status")
        val CLOUD_ADMIN = booleanPreferencesKey("cloud_admin")
        val PREMIUM_BACKEND_URL = stringPreferencesKey("premium_backend_url")
    }

    val settingsFlow: Flow<EchoSettings> = context.dataStore.data.map { prefs ->
        val rawAccounts = prefs[Keys.REGISTERED_ACCOUNTS_JSON].orEmpty()
        val accountsCount = runCatching {
            if (rawAccounts.isBlank()) 0 else JSONArray(rawAccounts).length()
        }.getOrDefault(0)
        val loggedIn = prefs[Keys.IS_LOGGED_IN] ?: false

        EchoSettings(
            autoReplyEnabled = prefs[Keys.AUTO_REPLY_ENABLED] ?: true,
            alwaysReplyMode = prefs[Keys.ALWAYS_REPLY_MODE] ?: true,
            skipActiveForegroundApp = prefs[Keys.SKIP_ACTIVE_APP] ?: false,
            replyDelaySeconds = (prefs[Keys.REPLY_DELAY_SECONDS] ?: 2).coerceIn(0, 10),
            disabledPackages = prefs[Keys.DISABLED_PACKAGES] ?: emptySet(),
            autoDetectOtherReplyApps = prefs[Keys.AUTO_DETECT_OTHER_APPS] ?: true,
            excludedLoggedInPackages = prefs[Keys.EXCLUDED_LOGGED_IN_PACKAGES] ?: emptySet(),
            ownerName = prefs[Keys.OWNER_NAME] ?: "",
            customOfflineMessage = prefs[Keys.CUSTOM_OFFLINE_MSG] ?: "",
            useExactCustomOfflineMessage = prefs[Keys.USE_EXACT_CUSTOM_OFFLINE_MSG] ?: false,
            activeProviderName = prefs[Keys.ACTIVE_PROVIDER_NAME] ?: "Google Gemini (Primary)",
            activeModelName = prefs[Keys.ACTIVE_MODEL_NAME] ?: "gemini-4-hydrogen",
            searchGroundingEnabled = prefs[Keys.SEARCH_GROUNDING_ENABLED] ?: true,
            wakeWordName = (prefs[Keys.WAKE_WORD_NAME] ?: "Jim").ifBlank { "Jim" },
            backgroundVoiceEnabled = prefs[Keys.BACKGROUND_VOICE_ENABLED] ?: false,
            groupAutoReplyEnabled = prefs[Keys.GROUP_AUTO_REPLY_ENABLED] ?: true,
            groupWhitelistOnly = prefs[Keys.GROUP_WHITELIST_ONLY] ?: false,
            accountEmail = prefs[Keys.ACCOUNT_EMAIL] ?: "",
            accountName = prefs[Keys.ACCOUNT_NAME] ?: "",
            isLoggedIn = loggedIn,
            adminKeyHash = prefs[Keys.ADMIN_KEY_HASH] ?: "",
            isAdminMode = prefs[Keys.IS_ADMIN_MODE] ?: false,
            registeredUserCount = maxOf(accountsCount, if (loggedIn) 1 else 0),
            replyIdentity = prefs[Keys.REPLY_IDENTITY] ?: "ASSISTANT",
            responseLength = prefs[Keys.RESPONSE_LENGTH] ?: "AUTO",
            languageMatchMode = prefs[Keys.LANGUAGE_MATCH_MODE] ?: "MATCH",
            preferredLanguage = prefs[Keys.PREFERRED_LANGUAGE] ?: "Banglish",
            defaultPersonality = prefs[Keys.DEFAULT_PERSONALITY] ?: "FRIENDLY",
            characterMode = prefs[Keys.CHARACTER_MODE] ?: "ADAPTIVE",
            enabledPersonalities = prefs[Keys.ENABLED_PERSONALITIES] ?: emptySet(),
            genderPresentation = prefs[Keys.GENDER_PRESENTATION] ?: "NEUTRAL",
            personalityIntensity = (prefs[Keys.PERSONALITY_INTENSITY] ?: 3).coerceIn(1, 5),
            formality = (prefs[Keys.FORMALITY] ?: 2).coerceIn(0, 4),
            romanticTone = (prefs[Keys.ROMANTIC_TONE] ?: 1).coerceIn(0, 4),
            humorLevel = (prefs[Keys.HUMOR_LEVEL] ?: 2).coerceIn(0, 4),
            emojiLevel = (prefs[Keys.EMOJI_LEVEL] ?: 2).coerceIn(0, 4),
            poeticLanguage = prefs[Keys.POETIC_LANGUAGE] ?: false,
            useSlang = prefs[Keys.USE_SLANG] ?: false,
            customPersonalityText = prefs[Keys.CUSTOM_PERSONALITY_TEXT] ?: "",
            aggregationWindowMs = (prefs[Keys.AGGREGATION_WINDOW_MS] ?: 3500).coerceIn(1000, 12000),
            aggregationMaxWaitMs = (prefs[Keys.AGGREGATION_MAX_WAIT_MS] ?: 15000).coerceIn(4000, 45000),
            reactionsEnabled = prefs[Keys.REACTIONS_ENABLED] ?: false,
            reactionFrequency = prefs[Keys.REACTION_FREQUENCY] ?: "LOW",
            allowedReactions = prefs[Keys.ALLOWED_REACTIONS] ?: "😍,❤️,😊,😂,🥺,😮,👍",
            imageAnalysisEnabled = prefs[Keys.IMAGE_ANALYSIS_ENABLED] ?: true,
            imageConsentAccepted = prefs[Keys.IMAGE_CONSENT] ?: true,
            freeModelsOnly = prefs[Keys.FREE_MODELS_ONLY] ?: true,
            allowPaidModels = prefs[Keys.ALLOW_PAID_MODELS] ?: false,
            modelPriorityMode = prefs[Keys.MODEL_PRIORITY_MODE] ?: "BALANCED",
            lastModelDiscoveryAt = prefs[Keys.LAST_MODEL_DISCOVERY_AT] ?: 0L,
            privacyFirstMode = prefs[Keys.PRIVACY_FIRST_MODE] ?: false,
            privacyConsentAccepted = prefs[Keys.PRIVACY_CONSENT] ?: true,
            shareContactNotesWithAi = prefs[Keys.SHARE_CONTACT_NOTES] ?: true,
            alertVolumeEnabled = prefs[Keys.ALERT_VOLUME_ENABLED] ?: false,
            alertStream = prefs[Keys.ALERT_STREAM] ?: "ALARM",
            alertTrigger = prefs[Keys.ALERT_TRIGGER] ?: "EMERGENCY",
            alertKeywords = prefs[Keys.ALERT_KEYWORDS] ?: "",
            alertDurationSec = (prefs[Keys.ALERT_DURATION_SEC] ?: 8).coerceIn(3, 60),
            memoryEnabled = prefs[Keys.MEMORY_ENABLED] ?: true,
            shortTermWindow = (prefs[Keys.SHORT_TERM_WINDOW] ?: 10).coerceIn(4, 30),
            driveConnected = prefs[Keys.DRIVE_CONNECTED] ?: false,
            driveAccountEmail = prefs[Keys.DRIVE_ACCOUNT_EMAIL] ?: "",
            pendingBackup = prefs[Keys.PENDING_BACKUP] ?: false,
            lastBackupAt = prefs[Keys.LAST_BACKUP_AT] ?: 0L,
            lastBackupStatus = prefs[Keys.LAST_BACKUP_STATUS] ?: "",
            lastRestoreAt = prefs[Keys.LAST_RESTORE_AT] ?: 0L,
            lastRestoreStatus = prefs[Keys.LAST_RESTORE_STATUS] ?: "",
            autoRestoreOnConnect = prefs[Keys.AUTO_RESTORE_ON_CONNECT] ?: true,
            hasBackupPassphrase = !prefs[Keys.BACKUP_PASSPHRASE_ENC].isNullOrBlank(),
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "en",
            dismissedHowToUse = prefs[Keys.DISMISSED_HOW_TO_USE] ?: false,
            updateCheckUrl = prefs[Keys.UPDATE_CHECK_URL] ?: "",
            defaultUpdateApkUrl = prefs[Keys.DEFAULT_UPDATE_APK_URL] ?: "",
            tutorialVideoUrl = prefs[Keys.TUTORIAL_VIDEO_URL] ?: "",
            tutorialVideoTitle = prefs[Keys.TUTORIAL_VIDEO_TITLE] ?: "",
            configUpdatedAt = prefs[Keys.CONFIG_UPDATED_AT] ?: 0L,
            backupRevision = prefs[Keys.BACKUP_REVISION] ?: 0L,
            premiumBadge = prefs[Keys.PREMIUM_BADGE] ?: false,
            premiumAccountEmail = prefs[Keys.PREMIUM_ACCOUNT_EMAIL] ?: "",
            premiumSyncedAt = prefs[Keys.PREMIUM_SYNCED_AT] ?: 0L,
            premiumStatus = prefs[Keys.PREMIUM_STATUS] ?: "",
            cloudAdmin = prefs[Keys.CLOUD_ADMIN] ?: false,
            premiumBackendUrl = prefs[Keys.PREMIUM_BACKEND_URL] ?: ""
        )
    }

    suspend fun setTutorialVideo(url: String, title: String) = editPortable {
        it[Keys.TUTORIAL_VIDEO_URL] = url.trim()
        it[Keys.TUTORIAL_VIDEO_TITLE] = title.trim()
    }

    @Volatile
    var onPortableChange: (suspend () -> Unit)? = null

    suspend fun getSettingsOnce(): EchoSettings = settingsFlow.first()

    suspend fun setAutoReplyEnabled(enabled: Boolean) = editPortable { it[Keys.AUTO_REPLY_ENABLED] = enabled }

    suspend fun setAlwaysReplyMode(always: Boolean) = editPortable { it[Keys.ALWAYS_REPLY_MODE] = always }

    suspend fun setSkipActiveForegroundApp(skip: Boolean) = editPortable { it[Keys.SKIP_ACTIVE_APP] = skip }

    suspend fun setReplyDelaySeconds(seconds: Int) = editPortable { it[Keys.REPLY_DELAY_SECONDS] = seconds.coerceIn(0, 10) }

    suspend fun toggleAppEnabled(packageName: String, enabled: Boolean) = editPortable { prefs ->
        val current = (prefs[Keys.DISABLED_PACKAGES] ?: emptySet()).toMutableSet()
        if (enabled) current.remove(packageName) else current.add(packageName)
        prefs[Keys.DISABLED_PACKAGES] = current
    }

    suspend fun setAllAppsEnabled(enabled: Boolean) = editPortable { prefs ->
        prefs[Keys.DISABLED_PACKAGES] = if (enabled) emptySet() else SupportedMessagingApps.ALL_PACKAGES
    }

    suspend fun setAutoDetectOtherReplyApps(enabled: Boolean) = editPortable { it[Keys.AUTO_DETECT_OTHER_APPS] = enabled }

    suspend fun toggleLoggedInExclusion(packageName: String, excluded: Boolean) = editPortable { prefs ->
        val current = (prefs[Keys.EXCLUDED_LOGGED_IN_PACKAGES] ?: emptySet()).toMutableSet()
        if (excluded) current.add(packageName) else current.remove(packageName)
        prefs[Keys.EXCLUDED_LOGGED_IN_PACKAGES] = current
    }

    suspend fun setOwnerName(name: String) = editPortable { it[Keys.OWNER_NAME] = name.trim() }

    suspend fun setCustomOfflineMessage(message: String) = editPortable { it[Keys.CUSTOM_OFFLINE_MSG] = message.trim() }

    suspend fun setUseExactCustomOfflineMessage(exact: Boolean) = editPortable { it[Keys.USE_EXACT_CUSTOM_OFFLINE_MSG] = exact }

    suspend fun setSearchGroundingEnabled(enabled: Boolean) = editPortable { it[Keys.SEARCH_GROUNDING_ENABLED] = enabled }

    suspend fun setWakeWordName(name: String) = editPortable { it[Keys.WAKE_WORD_NAME] = name.trim().ifBlank { "Jim" } }

    suspend fun setBackgroundVoiceEnabled(enabled: Boolean) = editPortable { it[Keys.BACKGROUND_VOICE_ENABLED] = enabled }

    suspend fun setGroupAutoReplyEnabled(enabled: Boolean) = editPortable { it[Keys.GROUP_AUTO_REPLY_ENABLED] = enabled }

    suspend fun setGroupWhitelistOnly(whitelistOnly: Boolean) = editPortable { it[Keys.GROUP_WHITELIST_ONLY] = whitelistOnly }

    suspend fun registerAccount(name: String, email: String, rawPassword: String): Result<Unit> {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Please enter your full name."))
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (rawPassword.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }

        var duplicate = false
        context.dataStore.edit { prefs ->
            val raw = prefs[Keys.REGISTERED_ACCOUNTS_JSON].orEmpty()
            val arr = runCatching { if (raw.isBlank()) JSONArray() else JSONArray(raw) }
                .getOrElse { JSONArray() }
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("email").equals(cleanEmail, ignoreCase = true)) {
                    duplicate = true
                    return@edit
                }
            }
            val accountObj = JSONObject().apply {
                put("name", cleanName)
                put("email", cleanEmail)
                put("passwordHash", SecurityUtils.hashPasswordV2(rawPassword))
                put("createdAt", System.currentTimeMillis())
            }
            arr.put(accountObj)
            prefs[Keys.REGISTERED_ACCOUNTS_JSON] = arr.toString()
            prefs[Keys.ACCOUNT_NAME] = cleanName
            prefs[Keys.ACCOUNT_EMAIL] = cleanEmail
            if (prefs[Keys.OWNER_NAME].isNullOrBlank()) {
                prefs[Keys.OWNER_NAME] = cleanName
            }
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.IS_ADMIN_MODE] = false
        }
        return if (duplicate) {
            Result.failure(IllegalStateException("Account already exists for $cleanEmail. Switch to Sign In."))
        } else {
            Result.success(Unit)
        }
    }

    suspend fun loginWithCredentials(email: String, rawPassword: String): Result<String> {
        val cleanEmail = email.trim().lowercase()
        if (!cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (rawPassword.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your password."))
        }

        var matchedName: String? = null
        var accountExists = false
        context.dataStore.edit { prefs ->
            val raw = prefs[Keys.REGISTERED_ACCOUNTS_JSON].orEmpty()
            val arr = runCatching { if (raw.isBlank()) JSONArray() else JSONArray(raw) }
                .getOrElse { JSONArray() }
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("email").equals(cleanEmail, ignoreCase = true)) {
                    accountExists = true
                    val stored = item.optString("passwordHash")
                    if (SecurityUtils.verifyPassword(cleanEmail, rawPassword, stored)) {
                        if (!SecurityUtils.isV2Hash(stored)) {
                            // Transparent upgrade of legacy static-salt hashes to PBKDF2.
                            item.put("passwordHash", SecurityUtils.hashPasswordV2(rawPassword))
                            prefs[Keys.REGISTERED_ACCOUNTS_JSON] = arr.toString()
                        }
                        val acctName = item.optString("name").ifBlank { "Member" }
                        matchedName = acctName
                        prefs[Keys.ACCOUNT_NAME] = acctName
                        prefs[Keys.ACCOUNT_EMAIL] = cleanEmail
                        if (prefs[Keys.OWNER_NAME].isNullOrBlank()) {
                            prefs[Keys.OWNER_NAME] = acctName
                        }
                        prefs[Keys.IS_LOGGED_IN] = true
                        prefs[Keys.IS_ADMIN_MODE] = false
                    }
                    break
                }
            }
        }
        val nameOut = matchedName
        return when {
            nameOut != null -> Result.success(nameOut)
            accountExists -> Result.failure(IllegalArgumentException("Incorrect password. Please try again."))
            else -> Result.failure(IllegalArgumentException("No account found for $cleanEmail. Create one first."))
        }
    }

    suspend fun logoutAccount() {
        context.dataStore.edit {
            it[Keys.IS_LOGGED_IN] = false
            it[Keys.IS_ADMIN_MODE] = false
        }
    }

    /** Signs in using the primary restored account when recovering a backup while signed out. */
    suspend fun markLoggedInFromRestoredBackup() {
        context.dataStore.edit { prefs ->
            val raw = prefs[Keys.REGISTERED_ACCOUNTS_JSON].orEmpty()
            val arr = runCatching { if (raw.isBlank()) JSONArray() else JSONArray(raw) }.getOrElse { JSONArray() }
            val first = if (arr.length() > 0) arr.optJSONObject(0) else null
            if (first != null) {
                val acctName = first.optString("name").ifBlank { prefs[Keys.OWNER_NAME] ?: "Member" }
                val acctEmail = first.optString("email")
                prefs[Keys.ACCOUNT_NAME] = acctName
                if (acctEmail.isNotBlank()) prefs[Keys.ACCOUNT_EMAIL] = acctEmail
                if (prefs[Keys.OWNER_NAME].isNullOrBlank()) prefs[Keys.OWNER_NAME] = acctName
                prefs[Keys.IS_LOGGED_IN] = true
            } else if (!prefs[Keys.ACCOUNT_EMAIL].isNullOrBlank() || !prefs[Keys.OWNER_NAME].isNullOrBlank()) {
                prefs[Keys.IS_LOGGED_IN] = true
            }
        }
    }

    suspend fun setAdminAccessKey(newKey: String) {
        val trimmed = newKey.trim()
        if (trimmed.isEmpty()) return
        val hashed = SecurityUtils.hashAdminKey(trimmed)
        editPortable { it[Keys.ADMIN_KEY_HASH] = hashed }
    }

    suspend fun setAdminMode(isAdmin: Boolean) {
        context.dataStore.edit { it[Keys.IS_ADMIN_MODE] = isAdmin }
    }

    suspend fun updateActiveTelemetry(providerName: String, modelName: String) {
        context.dataStore.edit {
            it[Keys.ACTIVE_PROVIDER_NAME] = providerName
            it[Keys.ACTIVE_MODEL_NAME] = modelName
        }
    }

    // ---------------------------------------------------------------------------------------
    // v6 setters (trigger auto-backup via editPortable)
    // ---------------------------------------------------------------------------------------

    suspend fun setReplyIdentity(v: String) = editPortable { it[Keys.REPLY_IDENTITY] = v }
    suspend fun setResponseLength(v: String) = editPortable { it[Keys.RESPONSE_LENGTH] = v }
    suspend fun setLanguageMatchMode(v: String) = editPortable { it[Keys.LANGUAGE_MATCH_MODE] = v }
    suspend fun setPreferredLanguage(v: String) = editPortable { it[Keys.PREFERRED_LANGUAGE] = v.trim() }
    suspend fun setDefaultPersonality(v: String) = editPortable { it[Keys.DEFAULT_PERSONALITY] = v }
    suspend fun setCharacterMode(v: String) = editPortable { it[Keys.CHARACTER_MODE] = v }
    suspend fun setEnabledPersonalities(v: Set<String>) = editPortable { it[Keys.ENABLED_PERSONALITIES] = v }
    suspend fun setGenderPresentation(v: String) = editPortable { it[Keys.GENDER_PRESENTATION] = v }
    suspend fun setPersonalityIntensity(v: Int) = editPortable { it[Keys.PERSONALITY_INTENSITY] = v.coerceIn(1, 5) }
    suspend fun setFormality(v: Int) = editPortable { it[Keys.FORMALITY] = v.coerceIn(0, 4) }
    suspend fun setRomanticTone(v: Int) = editPortable { it[Keys.ROMANTIC_TONE] = v.coerceIn(0, 4) }
    suspend fun setHumorLevel(v: Int) = editPortable { it[Keys.HUMOR_LEVEL] = v.coerceIn(0, 4) }
    suspend fun setEmojiLevel(v: Int) = editPortable { it[Keys.EMOJI_LEVEL] = v.coerceIn(0, 4) }
    suspend fun setPoeticLanguage(v: Boolean) = editPortable { it[Keys.POETIC_LANGUAGE] = v }
    suspend fun setUseSlang(v: Boolean) = editPortable { it[Keys.USE_SLANG] = v }
    suspend fun setCustomPersonalityText(v: String) = editPortable { it[Keys.CUSTOM_PERSONALITY_TEXT] = v.trim() }
    suspend fun setAggregationWindowMs(v: Int) = editPortable { it[Keys.AGGREGATION_WINDOW_MS] = v.coerceIn(1000, 12000) }
    suspend fun setAggregationMaxWaitMs(v: Int) = editPortable { it[Keys.AGGREGATION_MAX_WAIT_MS] = v.coerceIn(4000, 45000) }
    suspend fun setReactionsEnabled(v: Boolean) = editPortable { it[Keys.REACTIONS_ENABLED] = v }
    suspend fun setReactionFrequency(v: String) = editPortable { it[Keys.REACTION_FREQUENCY] = v }
    suspend fun setAllowedReactions(v: String) = editPortable { it[Keys.ALLOWED_REACTIONS] = v.trim() }
    suspend fun setImageAnalysisEnabled(v: Boolean) = editPortable { it[Keys.IMAGE_ANALYSIS_ENABLED] = v }
    suspend fun setImageConsentAccepted(v: Boolean) = editPortable { it[Keys.IMAGE_CONSENT] = v }
    suspend fun setFreeModelsOnly(v: Boolean) = editPortable { it[Keys.FREE_MODELS_ONLY] = v }
    suspend fun setAllowPaidModels(v: Boolean) = editPortable { it[Keys.ALLOW_PAID_MODELS] = v }
    suspend fun setModelPriorityMode(v: String) = editPortable { it[Keys.MODEL_PRIORITY_MODE] = v }
    suspend fun setLastModelDiscoveryAt(v: Long) = editLocalOnly { it[Keys.LAST_MODEL_DISCOVERY_AT] = v }
    suspend fun setPrivacyFirstMode(v: Boolean) = editPortable { it[Keys.PRIVACY_FIRST_MODE] = v }
    suspend fun setPrivacyConsentAccepted(v: Boolean) = editPortable { it[Keys.PRIVACY_CONSENT] = v }
    suspend fun setShareContactNotesWithAi(v: Boolean) = editPortable { it[Keys.SHARE_CONTACT_NOTES] = v }
    suspend fun setAlertVolumeEnabled(v: Boolean) = editPortable { it[Keys.ALERT_VOLUME_ENABLED] = v }
    suspend fun setAlertStream(v: String) = editPortable { it[Keys.ALERT_STREAM] = v }
    suspend fun setAlertTrigger(v: String) = editPortable { it[Keys.ALERT_TRIGGER] = v }
    suspend fun setAlertKeywords(v: String) = editPortable { it[Keys.ALERT_KEYWORDS] = v.trim() }
    suspend fun setAlertDurationSec(v: Int) = editPortable { it[Keys.ALERT_DURATION_SEC] = v.coerceIn(3, 60) }
    suspend fun setMemoryEnabled(v: Boolean) = editPortable { it[Keys.MEMORY_ENABLED] = v }
    suspend fun setShortTermWindow(v: Int) = editPortable { it[Keys.SHORT_TERM_WINDOW] = v.coerceIn(4, 30) }

    suspend fun setDriveConnection(connected: Boolean, email: String) = editLocalOnly {
        it[Keys.DRIVE_CONNECTED] = connected
        it[Keys.DRIVE_ACCOUNT_EMAIL] = email
    }

    suspend fun setPendingBackup(pending: Boolean) = editLocalOnly { it[Keys.PENDING_BACKUP] = pending }

    suspend fun recordBackupResult(success: Boolean, status: String) = editLocalOnly {
        if (success) {
            it[Keys.LAST_BACKUP_AT] = System.currentTimeMillis()
            it[Keys.PENDING_BACKUP] = false
        }
        it[Keys.LAST_BACKUP_STATUS] = status.take(160)
    }

    suspend fun recordRestoreResult(success: Boolean, status: String) = editLocalOnly {
        if (success) {
            it[Keys.LAST_RESTORE_AT] = System.currentTimeMillis()
            it[Keys.PENDING_BACKUP] = false
        }
        it[Keys.LAST_RESTORE_STATUS] = status.take(160)
    }

    suspend fun setAutoRestoreOnConnect(enabled: Boolean) = editPortable { it[Keys.AUTO_RESTORE_ON_CONNECT] = enabled }

    /** Stores the backup passphrase already encrypted with the Android Keystore (never plaintext). */
    suspend fun setBackupPassphraseEncrypted(encrypted: String) = editLocalOnly { it[Keys.BACKUP_PASSPHRASE_ENC] = encrypted }

    suspend fun getBackupPassphraseEncrypted(): String =
        context.dataStore.data.first()[Keys.BACKUP_PASSPHRASE_ENC].orEmpty()

    suspend fun setAppLanguage(lang: String) = editPortable { it[Keys.APP_LANGUAGE] = lang.trim() }
    suspend fun setDismissedHowToUse(dismissed: Boolean) = editLocalOnly { it[Keys.DISMISSED_HOW_TO_USE] = dismissed }
    suspend fun setUpdateCheckUrl(url: String) = editPortable { it[Keys.UPDATE_CHECK_URL] = url.trim() }
    suspend fun setDefaultUpdateApkUrl(url: String) = editPortable { it[Keys.DEFAULT_UPDATE_APK_URL] = url.trim() }

    private suspend fun editLocalOnly(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    private suspend fun editPortable(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit {
            block(it)
            it[Keys.CONFIG_UPDATED_AT] = System.currentTimeMillis()
        }
        onPortableChange?.invoke()
    }

    suspend fun setBackupRevision(rev: Long) = editLocalOnly { it[Keys.BACKUP_REVISION] = rev }

    /** Caches the server-verified entitlement for display. Never grants anything by itself. */
    suspend fun setPremiumState(badge: Boolean, email: String, status: String, cloudAdmin: Boolean) = editLocalOnly {
        it[Keys.PREMIUM_BADGE] = badge
        it[Keys.PREMIUM_ACCOUNT_EMAIL] = email
        it[Keys.PREMIUM_STATUS] = status.take(200)
        it[Keys.PREMIUM_SYNCED_AT] = System.currentTimeMillis()
        it[Keys.CLOUD_ADMIN] = cloudAdmin
    }

    suspend fun clearPremiumState() = editLocalOnly {
        it[Keys.PREMIUM_BADGE] = false
        it[Keys.PREMIUM_STATUS] = ""
        it[Keys.CLOUD_ADMIN] = false
        it[Keys.PREMIUM_ACCOUNT_EMAIL] = ""
    }

    suspend fun setPremiumBackendUrl(url: String) = editLocalOnly { it[Keys.PREMIUM_BACKEND_URL] = url.trim().trimEnd('/') }

    /**
     * Keys that are never written into a backup file and never overwritten by a restore:
     * the live login session and backup/device-bound bookkeeping.
     */
    val nonPortableKeyNames: Set<String> = setOf(
        "is_logged_in",
        "is_admin_mode",
        "drive_connected",
        "drive_account_email",
        "pending_backup",
        "last_backup_at",
        "last_backup_status",
        "last_restore_at",
        "last_restore_status",
        "backup_passphrase_enc",
        "dismissed_how_to_use",
        "config_updated_at",
        "backup_revision",
        "premium_badge",
        "premium_account_email",
        "premium_synced_at",
        "premium_status",
        "cloud_admin",
        "premium_backend_url"
    )

    /** Typed JSON dump of every DataStore preference (except [nonPortableKeyNames]). */
    suspend fun exportForBackup(): JSONObject {
        val prefs = context.dataStore.data.first()
        val out = JSONObject()
        prefs.asMap().forEach { (key, value) ->
            if (key.name in nonPortableKeyNames) return@forEach
            val entry = JSONObject()
            when (value) {
                is Boolean -> entry.put("t", "b").put("v", value)
                is Int -> entry.put("t", "i").put("v", value)
                is Long -> entry.put("t", "l").put("v", value)
                is Float -> entry.put("t", "f").put("v", value.toDouble())
                is Double -> entry.put("t", "d").put("v", value)
                is String -> entry.put("t", "s").put("v", value)
                is Set<*> -> entry.put("t", "ss").put("v", JSONArray(value.map { it.toString() }))
                else -> return@forEach
            }
            out.put(key.name, entry)
        }
        return out
    }

    /** Parses + validates a backup's settings section without touching DataStore. Throws on corruption. */
    fun parseBackupSettings(json: JSONObject): List<Pair<String, Any>> {
        val parsed = mutableListOf<Pair<String, Any>>()
        val names = json.keys()
        while (names.hasNext()) {
            val name = names.next()
            if (name in nonPortableKeyNames) continue
            val entry = json.optJSONObject(name) ?: throw IllegalArgumentException("Invalid setting entry: $name")
            val value: Any = when (entry.optString("t")) {
                "b" -> entry.getBoolean("v")
                "i" -> entry.getInt("v")
                "l" -> entry.getLong("v")
                "f" -> entry.getDouble("v").toFloat()
                "d" -> entry.getDouble("v")
                "s" -> entry.getString("v")
                "ss" -> {
                    val arr = entry.getJSONArray("v")
                    (0 until arr.length()).map { arr.getString(it) }.toSet()
                }
                else -> throw IllegalArgumentException("Unknown setting type for $name")
            }
            parsed += name to value
        }
        return parsed
    }

    /** Overwrites all portable preferences in ONE atomic DataStore edit (input already validated). */
    suspend fun applyBackupSettings(parsed: List<Pair<String, Any>>) {
        context.dataStore.edit { prefs ->
            prefs.asMap().keys
                .filter { it.name !in nonPortableKeyNames }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    prefs.remove(key as Preferences.Key<Any>)
                }
            prefs[Keys.CONFIG_UPDATED_AT] = System.currentTimeMillis()
            parsed.forEach { (name, value) ->
                when (value) {
                    is Boolean -> prefs[booleanPreferencesKey(name)] = value
                    is Int -> prefs[intPreferencesKey(name)] = value
                    is Long -> prefs[longPreferencesKey(name)] = value
                    is Float -> prefs[floatPreferencesKey(name)] = value
                    is Double -> prefs[doublePreferencesKey(name)] = value
                    is String -> prefs[stringPreferencesKey(name)] = value
                    is Set<*> -> prefs[stringSetPreferencesKey(name)] = value.map { it.toString() }.toSet()
                }
            }
        }
    }
}
