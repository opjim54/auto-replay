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
    val autoReplyEnabled: Boolean = false,
    val alwaysReplyMode: Boolean = false, // false = Smart Idle Guard (only when screen off / not scrolling)
    val skipActiveForegroundApp: Boolean = true, // skip replying in the app currently open/active
    val replyDelaySeconds: Int = 4, // 0 to 10 sec minimum natural delay (aggregation window runs in parallel)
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
    val groupAutoReplyEnabled: Boolean = false,
    val groupWhitelistOnly: Boolean = true,
    val accountEmail: String = "",
    val accountName: String = "",
    val isLoggedIn: Boolean = false,
    val adminKeyHash: String = "",
    val isAdminMode: Boolean = false,
    val registeredUserCount: Int = 0,

    // ---- v6: AI behaviour defaults (each contact/group profile can override) ----
    /** OWNER = reply in the owner's own voice, ASSISTANT = reply as the owner's assistant. */
    val replyIdentity: String = "OWNER",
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
    val imageConsentAccepted: Boolean = false,

    // ---- model routing ----
    val freeModelsOnly: Boolean = true,
    val allowPaidModels: Boolean = false,
    /** BALANCED, QUALITY_FIRST, SPEED_FIRST */
    val modelPriorityMode: String = "BALANCED",
    val lastModelDiscoveryAt: Long = 0L,

    // ---- privacy ----
    val privacyFirstMode: Boolean = false,
    val privacyConsentAccepted: Boolean = false,
    val shareContactNotesWithAi: Boolean = false,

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
    val hasBackupPassphrase: Boolean = false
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
        val BACKUP_PASSPHRASE_ENC = stringPreferencesKey("backup_passphrase_enc")
    }

    val settingsFlow: Flow<EchoSettings> = context.dataStore.data.map { prefs ->
        val rawAccounts = prefs[Keys.REGISTERED_ACCOUNTS_JSON].orEmpty()
        val accountsCount = runCatching {
            if (rawAccounts.isBlank()) 0 else JSONArray(rawAccounts).length()
        }.getOrDefault(0)
        val loggedIn = prefs[Keys.IS_LOGGED_IN] ?: false

        EchoSettings(
            autoReplyEnabled = prefs[Keys.AUTO_REPLY_ENABLED] ?: false,
            alwaysReplyMode = prefs[Keys.ALWAYS_REPLY_MODE] ?: false,
            skipActiveForegroundApp = prefs[Keys.SKIP_ACTIVE_APP] ?: true,
            replyDelaySeconds = (prefs[Keys.REPLY_DELAY_SECONDS] ?: 4).coerceIn(0, 10),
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
            groupAutoReplyEnabled = prefs[Keys.GROUP_AUTO_REPLY_ENABLED] ?: false,
            groupWhitelistOnly = prefs[Keys.GROUP_WHITELIST_ONLY] ?: true,
            accountEmail = prefs[Keys.ACCOUNT_EMAIL] ?: "",
            accountName = prefs[Keys.ACCOUNT_NAME] ?: "",
            isLoggedIn = loggedIn,
            adminKeyHash = prefs[Keys.ADMIN_KEY_HASH] ?: "",
            isAdminMode = prefs[Keys.IS_ADMIN_MODE] ?: false,
            registeredUserCount = maxOf(accountsCount, if (loggedIn) 1 else 0),
            replyIdentity = prefs[Keys.REPLY_IDENTITY] ?: "OWNER",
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
            imageConsentAccepted = prefs[Keys.IMAGE_CONSENT] ?: false,
            freeModelsOnly = prefs[Keys.FREE_MODELS_ONLY] ?: true,
            allowPaidModels = prefs[Keys.ALLOW_PAID_MODELS] ?: false,
            modelPriorityMode = prefs[Keys.MODEL_PRIORITY_MODE] ?: "BALANCED",
            lastModelDiscoveryAt = prefs[Keys.LAST_MODEL_DISCOVERY_AT] ?: 0L,
            privacyFirstMode = prefs[Keys.PRIVACY_FIRST_MODE] ?: false,
            privacyConsentAccepted = prefs[Keys.PRIVACY_CONSENT] ?: false,
            shareContactNotesWithAi = prefs[Keys.SHARE_CONTACT_NOTES] ?: false,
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
            hasBackupPassphrase = !prefs[Keys.BACKUP_PASSPHRASE_ENC].isNullOrBlank()
        )
    }

    suspend fun getSettingsOnce(): EchoSettings = settingsFlow.first()

    suspend fun setAutoReplyEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_REPLY_ENABLED] = enabled }
    }

    suspend fun setAlwaysReplyMode(always: Boolean) {
        context.dataStore.edit { it[Keys.ALWAYS_REPLY_MODE] = always }
    }

    suspend fun setSkipActiveForegroundApp(skip: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_ACTIVE_APP] = skip }
    }

    suspend fun setReplyDelaySeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.REPLY_DELAY_SECONDS] = seconds.coerceIn(0, 10) }
    }

    suspend fun toggleAppEnabled(packageName: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.DISABLED_PACKAGES] ?: emptySet()).toMutableSet()
            if (enabled) current.remove(packageName) else current.add(packageName)
            prefs[Keys.DISABLED_PACKAGES] = current
        }
    }

    suspend fun setAllAppsEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DISABLED_PACKAGES] = if (enabled) emptySet() else SupportedMessagingApps.ALL_PACKAGES
        }
    }

    suspend fun setAutoDetectOtherReplyApps(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_DETECT_OTHER_APPS] = enabled }
    }

    suspend fun toggleLoggedInExclusion(packageName: String, excluded: Boolean) {
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.EXCLUDED_LOGGED_IN_PACKAGES] ?: emptySet()).toMutableSet()
            if (excluded) current.add(packageName) else current.remove(packageName)
            prefs[Keys.EXCLUDED_LOGGED_IN_PACKAGES] = current
        }
    }

    suspend fun setOwnerName(name: String) {
        context.dataStore.edit { it[Keys.OWNER_NAME] = name.trim() }
    }

    suspend fun setCustomOfflineMessage(message: String) {
        context.dataStore.edit { it[Keys.CUSTOM_OFFLINE_MSG] = message.trim() }
    }

    suspend fun setUseExactCustomOfflineMessage(exact: Boolean) {
        context.dataStore.edit { it[Keys.USE_EXACT_CUSTOM_OFFLINE_MSG] = exact }
    }

    suspend fun setSearchGroundingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SEARCH_GROUNDING_ENABLED] = enabled }
    }

    suspend fun setWakeWordName(name: String) {
        context.dataStore.edit { it[Keys.WAKE_WORD_NAME] = name.trim().ifBlank { "Jim" } }
    }

    suspend fun setBackgroundVoiceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BACKGROUND_VOICE_ENABLED] = enabled }
    }

    suspend fun setGroupAutoReplyEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GROUP_AUTO_REPLY_ENABLED] = enabled }
    }

    suspend fun setGroupWhitelistOnly(whitelistOnly: Boolean) {
        context.dataStore.edit { it[Keys.GROUP_WHITELIST_ONLY] = whitelistOnly }
    }

    suspend fun registerAccount(name: String, email: String, rawPassword: String): Result<Unit> {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Please enter your full name."))
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (rawPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password must be at least 4 characters."))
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
                put("passwordHash", SecurityUtils.hashPassword(cleanEmail, rawPassword))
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
            val enteredHash = SecurityUtils.hashPassword(cleanEmail, rawPassword)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("email").equals(cleanEmail, ignoreCase = true)) {
                    accountExists = true
                    if (item.optString("passwordHash") == enteredHash) {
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

    suspend fun setAdminAccessKey(newKey: String) {
        val trimmed = newKey.trim()
        if (trimmed.isEmpty()) return
        val hashed = SecurityUtils.hashAdminKey(trimmed)
        context.dataStore.edit { it[Keys.ADMIN_KEY_HASH] = hashed }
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
    // v6 setters
    // ---------------------------------------------------------------------------------------

    suspend fun setReplyIdentity(v: String) = edit { it[Keys.REPLY_IDENTITY] = v }
    suspend fun setResponseLength(v: String) = edit { it[Keys.RESPONSE_LENGTH] = v }
    suspend fun setLanguageMatchMode(v: String) = edit { it[Keys.LANGUAGE_MATCH_MODE] = v }
    suspend fun setPreferredLanguage(v: String) = edit { it[Keys.PREFERRED_LANGUAGE] = v.trim() }
    suspend fun setDefaultPersonality(v: String) = edit { it[Keys.DEFAULT_PERSONALITY] = v }
    suspend fun setCharacterMode(v: String) = edit { it[Keys.CHARACTER_MODE] = v }
    suspend fun setEnabledPersonalities(v: Set<String>) = edit { it[Keys.ENABLED_PERSONALITIES] = v }
    suspend fun setGenderPresentation(v: String) = edit { it[Keys.GENDER_PRESENTATION] = v }
    suspend fun setPersonalityIntensity(v: Int) = edit { it[Keys.PERSONALITY_INTENSITY] = v.coerceIn(1, 5) }
    suspend fun setFormality(v: Int) = edit { it[Keys.FORMALITY] = v.coerceIn(0, 4) }
    suspend fun setRomanticTone(v: Int) = edit { it[Keys.ROMANTIC_TONE] = v.coerceIn(0, 4) }
    suspend fun setHumorLevel(v: Int) = edit { it[Keys.HUMOR_LEVEL] = v.coerceIn(0, 4) }
    suspend fun setEmojiLevel(v: Int) = edit { it[Keys.EMOJI_LEVEL] = v.coerceIn(0, 4) }
    suspend fun setPoeticLanguage(v: Boolean) = edit { it[Keys.POETIC_LANGUAGE] = v }
    suspend fun setUseSlang(v: Boolean) = edit { it[Keys.USE_SLANG] = v }
    suspend fun setCustomPersonalityText(v: String) = edit { it[Keys.CUSTOM_PERSONALITY_TEXT] = v.trim() }
    suspend fun setAggregationWindowMs(v: Int) = edit { it[Keys.AGGREGATION_WINDOW_MS] = v.coerceIn(1000, 12000) }
    suspend fun setAggregationMaxWaitMs(v: Int) = edit { it[Keys.AGGREGATION_MAX_WAIT_MS] = v.coerceIn(4000, 45000) }
    suspend fun setReactionsEnabled(v: Boolean) = edit { it[Keys.REACTIONS_ENABLED] = v }
    suspend fun setReactionFrequency(v: String) = edit { it[Keys.REACTION_FREQUENCY] = v }
    suspend fun setAllowedReactions(v: String) = edit { it[Keys.ALLOWED_REACTIONS] = v.trim() }
    suspend fun setImageAnalysisEnabled(v: Boolean) = edit { it[Keys.IMAGE_ANALYSIS_ENABLED] = v }
    suspend fun setImageConsentAccepted(v: Boolean) = edit { it[Keys.IMAGE_CONSENT] = v }
    suspend fun setFreeModelsOnly(v: Boolean) = edit { it[Keys.FREE_MODELS_ONLY] = v }
    suspend fun setAllowPaidModels(v: Boolean) = edit { it[Keys.ALLOW_PAID_MODELS] = v }
    suspend fun setModelPriorityMode(v: String) = edit { it[Keys.MODEL_PRIORITY_MODE] = v }
    suspend fun setLastModelDiscoveryAt(v: Long) = edit { it[Keys.LAST_MODEL_DISCOVERY_AT] = v }
    suspend fun setPrivacyFirstMode(v: Boolean) = edit { it[Keys.PRIVACY_FIRST_MODE] = v }
    suspend fun setPrivacyConsentAccepted(v: Boolean) = edit { it[Keys.PRIVACY_CONSENT] = v }
    suspend fun setShareContactNotesWithAi(v: Boolean) = edit { it[Keys.SHARE_CONTACT_NOTES] = v }
    suspend fun setAlertVolumeEnabled(v: Boolean) = edit { it[Keys.ALERT_VOLUME_ENABLED] = v }
    suspend fun setAlertStream(v: String) = edit { it[Keys.ALERT_STREAM] = v }
    suspend fun setAlertTrigger(v: String) = edit { it[Keys.ALERT_TRIGGER] = v }
    suspend fun setAlertKeywords(v: String) = edit { it[Keys.ALERT_KEYWORDS] = v.trim() }
    suspend fun setAlertDurationSec(v: Int) = edit { it[Keys.ALERT_DURATION_SEC] = v.coerceIn(3, 60) }
    suspend fun setMemoryEnabled(v: Boolean) = edit { it[Keys.MEMORY_ENABLED] = v }
    suspend fun setShortTermWindow(v: Int) = edit { it[Keys.SHORT_TERM_WINDOW] = v.coerceIn(4, 30) }

    suspend fun setDriveConnection(connected: Boolean, email: String) = edit {
        it[Keys.DRIVE_CONNECTED] = connected
        it[Keys.DRIVE_ACCOUNT_EMAIL] = email
    }

    suspend fun setPendingBackup(pending: Boolean) = edit { it[Keys.PENDING_BACKUP] = pending }

    suspend fun recordBackupResult(success: Boolean, status: String) = edit {
        if (success) {
            it[Keys.LAST_BACKUP_AT] = System.currentTimeMillis()
            it[Keys.PENDING_BACKUP] = false
        }
        it[Keys.LAST_BACKUP_STATUS] = status.take(160)
    }

    /** Stores the backup passphrase already encrypted with the Android Keystore (never plaintext). */
    suspend fun setBackupPassphraseEncrypted(encrypted: String) = edit { it[Keys.BACKUP_PASSPHRASE_ENC] = encrypted }

    suspend fun getBackupPassphraseEncrypted(): String =
        context.dataStore.data.first()[Keys.BACKUP_PASSPHRASE_ENC].orEmpty()

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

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
        "backup_passphrase_enc"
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
