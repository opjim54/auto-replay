package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiFallbackEngine
import com.example.ai.AiReplyResult
import com.example.ai.LiveVoiceManager
import com.example.ai.VoiceCommandProcessor
import com.example.ai.VoiceLiveState
import com.example.ai.VoiceTurnResult
import com.example.data.EchoRepository
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.BlacklistContactEntity
import com.example.data.local.CustomAlarmEntity
import com.example.data.local.EchoSettings
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.ProviderType
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.data.local.ChatMemoryEntity
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.ModelCatalogEntity
import com.example.data.local.PendingMessageEntity
import com.example.data.local.PlatformCapabilityEntity
import com.example.data.local.SavedMemoryEntity
import com.example.data.local.SettingsPreferences
import com.example.ai.ErrorClassifier
import com.example.backup.BackupInvalidException
import com.example.backup.BackupManager
import com.example.backup.BackupPassphraseException
import com.example.backup.BackupScheduler
import com.example.backup.DriveAuth
import com.example.backup.DriveBackupClient
import com.example.backup.LocalBackupFiles
import com.example.backup.ValidatedBackup
import com.example.core.KeystoreCrypto
import com.example.service.ReplyPipeline
import android.content.Intent
import android.content.IntentSender
import com.example.data.local.ScheduledSmsEntity
import com.example.data.local.SupportedMessagingApps
import com.example.data.local.TrainedTaskEntity
import com.example.data.local.UserNoteEntity
import com.example.device.DeviceContextDetector
import com.example.device.DeviceGuardSnapshot
import com.example.device.PhoneController
import com.example.device.PlannerSchedulers
import com.example.core.SecurityUtils
import com.example.service.AlarmRingingReceiver
import com.example.service.AlarmToneLibrary
import com.example.service.AppUpdateService
import com.example.service.AutoReplyForegroundService
import com.example.service.BroadcastNotificationBanner
import com.example.service.BuiltinAlarmTone
import com.example.service.PushNotificationBus
import com.example.service.PushNotificationDispatcher
import com.example.service.ReplyListenerBus
import com.example.service.ScheduledSmsReceiver
import com.example.service.VoiceWakeBus
import com.example.service.VoiceWakeForegroundService
import com.example.update.AppUpdateBus
import com.example.update.AppUpdateManager
import com.example.update.AppUpdateUiState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "EchoPilotViewModel"

sealed interface SandboxState {
    data object Idle : SandboxState
    data object Loading : SandboxState
    data class Success(val result: AiReplyResult) : SandboxState
    data class Error(val message: String) : SandboxState
}

class EchoPilotViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val repository = EchoRepository.getInstance(appContext)
    private val aiEngine = AiFallbackEngine(repository)
    private val phoneController = PhoneController(appContext, repository)
    private val voiceProcessor = VoiceCommandProcessor(repository, aiEngine, phoneController)

    val settings: StateFlow<EchoSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EchoSettings()
    )

    val logs: StateFlow<List<ReplyLogEntity>> = repository.logsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val notes: StateFlow<List<UserNoteEntity>> = repository.notesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val trainedTasks: StateFlow<List<TrainedTaskEntity>> = repository.trainedTasksFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val blacklist: StateFlow<List<BlacklistContactEntity>> = repository.blacklistFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val providers: StateFlow<List<AiProviderConfigEntity>> = repository.providersFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val scheduledSms: StateFlow<List<ScheduledSmsEntity>> = repository.scheduledSmsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val groupRules: StateFlow<List<GroupChatRuleEntity>> = repository.groupRulesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val customAlarms: StateFlow<List<CustomAlarmEntity>> = repository.customAlarmsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _downloadedOnlineTones = MutableStateFlow<List<BuiltinAlarmTone>>(emptyList())
    val downloadedOnlineTones: StateFlow<List<BuiltinAlarmTone>> = _downloadedOnlineTones.asStateFlow()

    private val _alarmStatusBanner = MutableStateFlow<String?>(null)
    val alarmStatusBanner: StateFlow<String?> = _alarmStatusBanner.asStateFlow()

    private val _downloadingTone = MutableStateFlow(false)
    val downloadingTone: StateFlow<Boolean> = _downloadingTone.asStateFlow()

    private val _guardSnapshot = MutableStateFlow(DeviceContextDetector.snapshot(appContext))
    val guardSnapshot: StateFlow<DeviceGuardSnapshot> = _guardSnapshot.asStateFlow()

    private val _sandboxState = MutableStateFlow<SandboxState>(SandboxState.Idle)
    val sandboxState: StateFlow<SandboxState> = _sandboxState.asStateFlow()

    private val _voiceHistory = MutableStateFlow<List<VoiceTurnResult>>(emptyList())
    val voiceHistory: StateFlow<List<VoiceTurnResult>> = _voiceHistory.asStateFlow()

    private val _voiceBusy = MutableStateFlow(false)
    val voiceBusy: StateFlow<Boolean> = _voiceBusy.asStateFlow()

    private val liveVoiceManager = LiveVoiceManager(
        context = appContext,
        scope = viewModelScope,
        repository = repository,
        phoneController = phoneController,
        voiceProcessor = voiceProcessor,
        onChatTurnRecorded = { turn ->
            _voiceHistory.value = listOf(turn) + _voiceHistory.value
        },
        getRecentTurns = { _voiceHistory.value }
    )

    val liveVoiceState: StateFlow<VoiceLiveState> = liveVoiceManager.state
    val wakeLastHeard: StateFlow<String> = VoiceWakeBus.lastHeard
    val wakeLastExecuted: StateFlow<String> = VoiceWakeBus.lastExecuted
    val wakeServiceStatus: StateFlow<String> = VoiceWakeBus.serviceStatus
    val wakeServiceActive: StateFlow<Boolean> = VoiceWakeBus.isServiceActive
    val listenerConnected: StateFlow<Boolean> = ReplyListenerBus.isListenerConnected
    val lastListenerEvent: StateFlow<String> = ReplyListenerBus.lastDiagnosticEvent
    val appUpdateState: StateFlow<AppUpdateUiState> = AppUpdateBus.state
    val activePushBanner: StateFlow<BroadcastNotificationBanner?> = PushNotificationBus.activeBanner
    val pushHistory: StateFlow<List<BroadcastNotificationBanner>> = PushNotificationBus.history

    private val _providerTestBanner = MutableStateFlow<String?>(null)
    val providerTestBanner: StateFlow<String?> = _providerTestBanner.asStateFlow()

    private val _adminBroadcastBanner = MutableStateFlow<String?>(null)
    val adminBroadcastBanner: StateFlow<String?> = _adminBroadcastBanner.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    private val _testingProviderId = MutableStateFlow<Long?>(null)
    val testingProviderId: StateFlow<Long?> = _testingProviderId.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            refreshDeviceGuard()
            val current = repository.getSettingsOnce()
            _settingsLoaded.value = true
            if (current.autoReplyEnabled) {
                runCatching { AutoReplyForegroundService.start(appContext) }
            }
            val hasMic = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (current.backgroundVoiceEnabled && hasMic) {
                runCatching { VoiceWakeForegroundService.start(appContext) }
            }
            runCatching { PlannerSchedulers.rescheduleAllPending(appContext, repository) }
        }
        viewModelScope.launch {
            runCatching { AppUpdateManager.checkForUpdate() }
        }
    }

    fun startAppUpdateDownload() {
        val info = AppUpdateBus.state.value.info ?: return
        runCatching { AppUpdateService.start(appContext, info) }
            .onFailure { err ->
                AppUpdateBus.markError(info, err.localizedMessage ?: "Unable to start download service")
            }
    }

    fun installDownloadedApk() {
        val path = AppUpdateBus.state.value.downloadedApkPath
        val file = if (!path.isNullOrBlank()) File(path) else AppUpdateManager.targetApkFile(appContext)
        if (!file.exists()) {
            startAppUpdateDownload()
            return
        }
        if (!AppUpdateManager.canRequestPackageInstalls(appContext)) {
            AppUpdateManager.openInstallPermissionSettings(appContext)
            return
        }
        AppUpdateManager.launchApkInstaller(appContext, file)
    }

    fun dismissOptionalUpdate() {
        AppUpdateBus.dismissOptionalUpdate()
    }

    fun refreshDeviceGuard() {
        _guardSnapshot.value = DeviceContextDetector.snapshot(appContext)
        ReplyListenerBus.requestRebind(appContext)
    }

    fun rebindNotificationListener() {
        ReplyListenerBus.requestRebind(appContext)
        refreshDeviceGuard()
    }

    fun setAutoReplyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoReplyEnabled(enabled)
            if (enabled) {
                AutoReplyForegroundService.start(appContext)
                ReplyListenerBus.requestRebind(appContext)
            } else {
                AutoReplyForegroundService.stop(appContext)
            }
        }
    }

    fun setAlwaysReplyMode(always: Boolean) {
        viewModelScope.launch { repository.setAlwaysReplyMode(always) }
    }

    fun setSkipActiveForegroundApp(skip: Boolean) {
        viewModelScope.launch { repository.setSkipActiveForegroundApp(skip) }
    }

    fun setReplyDelaySeconds(seconds: Int) {
        viewModelScope.launch { repository.setReplyDelaySeconds(seconds) }
    }

    fun toggleAppEnabled(packageName: String, enabled: Boolean) {
        viewModelScope.launch { repository.toggleAppEnabled(packageName, enabled) }
    }

    fun setAllAppsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAllAppsEnabled(enabled) }
    }

    fun setAutoDetectOtherReplyApps(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoDetectOtherReplyApps(enabled) }
    }

    fun toggleLoggedInExclusion(packageName: String, excluded: Boolean) {
        viewModelScope.launch { repository.toggleLoggedInExclusion(packageName, excluded) }
    }

    fun setOwnerName(name: String) {
        viewModelScope.launch { repository.setOwnerName(name) }
    }

    fun setCustomOfflineMessage(message: String) {
        viewModelScope.launch { repository.setCustomOfflineMessage(message) }
    }

    fun setUseExactCustomOfflineMessage(exact: Boolean) {
        viewModelScope.launch { repository.setUseExactCustomOfflineMessage(exact) }
    }

    fun setSearchGroundingEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSearchGroundingEnabled(enabled) }
    }

    fun setWakeWordName(name: String) {
        viewModelScope.launch { repository.setWakeWordName(name) }
    }

    fun setBackgroundVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBackgroundVoiceEnabled(enabled)
            if (enabled) {
                runCatching { VoiceWakeForegroundService.start(appContext) }
                    .onFailure { Log.e(TAG, "Unable to start VoiceWakeForegroundService", it) }
            } else {
                VoiceWakeForegroundService.stop(appContext)
            }
        }
    }

    fun addKeysToProvider(provider: AiProviderConfigEntity, rawKeysInput: String) {
        val parsed = repository.parseKeyInput(rawKeysInput)
        if (parsed.isEmpty()) return
        val merged = (provider.allConfiguredKeys() + parsed).distinct()
        viewModelScope.launch {
            repository.updateProvider(
                provider.copy(
                    apiKey = merged.firstOrNull().orEmpty(),
                    apiKeysCsv = merged.joinToString(","),
                    isEnabled = true,
                    lastStatus = "READY",
                    lastError = ""
                )
            )
        }
    }

    fun removeKeyFromProvider(provider: AiProviderConfigEntity, keyToRemove: String) {
        val remaining = provider.allConfiguredKeys().filter { it != keyToRemove }
        val isAdmin = settings.value.isAdminMode
        val keepEnabled = remaining.isNotEmpty() || (isAdmin && provider.providerType == ProviderType.GEMINI_FIREBASE.name)
        viewModelScope.launch {
            repository.updateProvider(
                provider.copy(
                    apiKey = remaining.firstOrNull().orEmpty(),
                    apiKeysCsv = remaining.joinToString(","),
                    isEnabled = if (!keepEnabled) false else provider.isEnabled,
                    lastStatus = if (keepEnabled) "READY" else "NEEDS_KEY"
                )
            )
        }
    }

    fun runSandboxReplyTest(
        senderName: String,
        appPackage: String,
        incomingMessage: String,
        imageUri: Uri? = null,
        isGroupChat: Boolean = false,
        groupName: String = ""
    ) {
        if (incomingMessage.isBlank() && imageUri == null) return
        viewModelScope.launch {
            _sandboxState.value = SandboxState.Loading
            try {
                val imageBytes = imageUri?.let { readAndCompressImage(it) }
                // Same pipeline as real chats (memory, personality, language, routing) — just not sent.
                val result = ReplyPipeline.preview(
                    context = appContext,
                    senderName = senderName.ifBlank { "Friend" },
                    appPackage = appPackage,
                    message = incomingMessage.trim(),
                    imageJpeg = imageBytes,
                    isGroup = isGroupChat,
                    groupName = groupName
                )
                _sandboxState.value = SandboxState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sandbox auto-reply failed", e)
                val ce = ErrorClassifier.classify(e)
                _sandboxState.value = SandboxState.Error("${ce.category.label}: ${ce.message}")
            }
        }
    }

    private fun readAndCompressImage(uri: Uri): ByteArray? {
        return try {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val bmp = BitmapFactory.decodeStream(stream) ?: return null
                val maxDim = 1024
                val scale = minOf(
                    maxDim.toFloat() / bmp.width.coerceAtLeast(1),
                    maxDim.toFloat() / bmp.height.coerceAtLeast(1),
                    1f
                )
                val target = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * scale).toInt().coerceAtLeast(1),
                        (bmp.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else bmp
                java.io.ByteArrayOutputStream().use { out ->
                    target.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    out.toByteArray()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read picked image: ${e.message}")
            null
        }
    }

    // Voice Assistant controls
    fun toggleContinuousVoiceChat() {
        liveVoiceManager.toggleVoiceChat()
    }

    fun startVoiceCommandListening() {
        liveVoiceManager.startSingleTurnListening { recognizedText ->
            submitVoiceOrTextCommand(recognizedText, speakResponse = true)
        }
    }

    fun stopVoiceCommandListening() {
        liveVoiceManager.stopSingleTurnListening()
    }

    fun toggleLiveAudioConversation() {
        liveVoiceManager.startLiveConversation()
    }

    fun stopLiveAudioConversation() {
        liveVoiceManager.stopLiveConversation()
    }

    fun dismissVoiceError() {
        liveVoiceManager.dismissError()
    }

    fun saveCurrentSettingsPreset(presetName: String) {
        if (presetName.isBlank()) return
        viewModelScope.launch {
            _voiceBusy.value = true
            try {
                val summary = phoneController.saveCurrentSettingsAsTask(presetName.trim())
                val turn = VoiceTurnResult(
                    userText = "Save current settings as '$presetName'",
                    assistantText = summary,
                    executedActions = summary,
                    savedWorkflowName = presetName.trim(),
                    providerUsed = "Memory Save"
                )
                _voiceHistory.value = listOf(turn) + _voiceHistory.value
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Save current settings preset failed", e)
            } finally {
                _voiceBusy.value = false
            }
        }
    }

    fun submitVoiceOrTextCommand(input: String, speakResponse: Boolean = true) {
        if (input.isBlank()) return
        viewModelScope.launch {
            _voiceBusy.value = true
            try {
                val result = kotlinx.coroutines.withTimeout(35_000L) {
                    voiceProcessor.processCommand(input, recentTurns = _voiceHistory.value)
                }
                _voiceHistory.value = listOf(result) + _voiceHistory.value
                if (speakResponse) {
                    liveVoiceManager.speak(result.assistantText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice command failed", e)
                val errTurn = VoiceTurnResult(
                    userText = input,
                    assistantText = "Error: ${e.localizedMessage ?: "Command failed"}",
                    executedActions = "",
                    savedWorkflowName = null,
                    providerUsed = "Error"
                )
                _voiceHistory.value = listOf(errTurn) + _voiceHistory.value
            } finally {
                _voiceBusy.value = false
            }
        }
    }

    fun runTrainedTask(task: TrainedTaskEntity) {
        viewModelScope.launch {
            _voiceBusy.value = true
            try {
                val summary = phoneController.runSavedTaskByName(task.taskName)
                val turn = VoiceTurnResult(
                    userText = "Run '${task.taskName}'",
                    assistantText = summary,
                    executedActions = summary,
                    savedWorkflowName = null,
                    providerUsed = "Memory Recall"
                )
                _voiceHistory.value = listOf(turn) + _voiceHistory.value
                liveVoiceManager.speak("Applied ${task.taskName}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Run trained task failed", e)
            } finally {
                _voiceBusy.value = false
            }
        }
    }

    fun saveManualTrainedTask(name: String, description: String, commandsCsv: String) {
        if (name.isBlank() || commandsCsv.isBlank()) return
        viewModelScope.launch {
            val cmds = commandsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val json = org.json.JSONArray().apply { cmds.forEach { put(it) } }.toString()
            repository.saveTrainedTask(name, description.ifBlank { commandsCsv }, json)
        }
    }

    fun deleteTrainedTask(id: Long) {
        viewModelScope.launch { repository.deleteTrainedTask(id) }
    }

    // Notes & Blacklist
    fun addNote(title: String, content: String, category: String) {
        if (title.isBlank() && content.isBlank()) return
        viewModelScope.launch {
            repository.addNote(
                title = title.ifBlank { "Personal Note" },
                content = content.ifBlank { title },
                category = category
            )
        }
    }

    fun toggleNoteActive(note: UserNoteEntity, active: Boolean) {
        viewModelScope.launch { repository.toggleNoteActive(note, active) }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repository.deleteNote(id) }
    }

    fun addBlacklist(contactOrKeyword: String, appPackage: String = "") {
        if (contactOrKeyword.isBlank()) return
        viewModelScope.launch { repository.addBlacklist(contactOrKeyword, appPackage) }
    }

    fun deleteBlacklist(id: Long) {
        viewModelScope.launch { repository.deleteBlacklist(id) }
    }

    // Group Chat Auto-Reply & Whitelist Rules
    fun setGroupAutoReplyEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setGroupAutoReplyEnabled(enabled) }
    }

    fun setGroupWhitelistOnly(whitelistOnly: Boolean) {
        viewModelScope.launch { repository.setGroupWhitelistOnly(whitelistOnly) }
    }

    fun addGroupRule(groupName: String, platformPackage: String, topicFocus: String) {
        addGroupListEntry(groupName, platformPackage, topicFocus, "ALLOW")
    }

    fun addGroupListEntry(groupName: String, platformPackage: String, topicFocus: String, listType: String) {
        if (groupName.isBlank()) return
        viewModelScope.launch {
            repository.addGroupRule(groupName, platformPackage, topicFocus, listType)
        }
    }

    /** Group Details whitelist chips: ALLOW / BLOCK / null = remove from both lists. */
    fun setGroupListStatus(groupName: String, platformPackage: String, listType: String?) {
        if (groupName.isBlank()) return
        viewModelScope.launch {
            if (listType != null) {
                repository.addGroupRule(groupName, platformPackage, "", listType)
            } else {
                groupRules.value
                    .filter { com.example.engine.ChatIdentity.namesMatch(it.groupName, groupName) &&
                        (it.platformPackage.isBlank() || platformPackage.isBlank() || it.platformPackage == platformPackage) }
                    .forEach { repository.deleteGroupRule(it.id) }
            }
        }
    }

    fun toggleGroupRule(rule: GroupChatRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.toggleGroupRule(rule, enabled) }
    }

    fun deleteGroupRule(id: Long) {
        viewModelScope.launch { repository.deleteGroupRule(id) }
    }

    // Pending / Scheduled SMS
    fun scheduleSms(
        recipientNameOrNumber: String,
        platformPackage: String,
        platformLabel: String,
        messageText: String,
        scheduledAtMillis: Long
    ) {
        if (recipientNameOrNumber.isBlank() || messageText.isBlank()) return
        viewModelScope.launch {
            val entity = ScheduledSmsEntity(
                recipientNameOrNumber = recipientNameOrNumber.trim(),
                platformPackage = platformPackage,
                platformLabel = platformLabel,
                messageText = messageText.trim(),
                scheduledAtMillis = scheduledAtMillis,
                status = "PENDING",
                statusDetail = "Scheduled"
            )
            val newId = repository.insertScheduledSms(entity)
            PlannerSchedulers.scheduleSms(appContext, entity.copy(id = newId))
        }
    }

    fun sendScheduledSmsNow(item: ScheduledSmsEntity) {
        viewModelScope.launch {
            PlannerSchedulers.cancelSms(appContext, item.id)
            ScheduledSmsReceiver.executeScheduledSend(appContext, repository, item)
        }
    }

    fun deleteScheduledSms(id: Long) {
        viewModelScope.launch {
            PlannerSchedulers.cancelSms(appContext, id)
            repository.deleteScheduledSms(id)
        }
    }

    // All-in-One Alarms
    fun scheduleCustomAlarm(
        topic: String,
        notes: String,
        triggerAtMillis: Long,
        repeatDaily: Boolean,
        soundType: String,
        soundName: String,
        soundUriOrKey: String,
        speakTopicTts: Boolean
    ) {
        viewModelScope.launch {
            val entity = CustomAlarmEntity(
                topic = topic.trim().ifBlank { "EchoPilot Alarm" },
                notes = notes.trim(),
                triggerAtMillis = triggerAtMillis,
                repeatDaily = repeatDaily,
                soundType = soundType,
                soundName = soundName.ifBlank { "Sunrise Chimes" },
                soundUriOrKey = soundUriOrKey.ifBlank { "sunrise_chimes" },
                speakTopicTts = speakTopicTts,
                isEnabled = true
            )
            val newId = repository.insertAlarm(entity)
            val saved = entity.copy(id = newId)
            val effectiveTrigger = PlannerSchedulers.computeNextTriggerMillis(saved)
            repository.updateAlarm(saved.copy(triggerAtMillis = effectiveTrigger))
            PlannerSchedulers.scheduleAlarm(appContext, saved, effectiveTrigger)
            _alarmStatusBanner.value = "Alarm set for '${saved.topic}'"
        }
    }

    fun toggleAlarmEnabled(alarm: CustomAlarmEntity, enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                val nextTrigger = PlannerSchedulers.computeNextTriggerMillis(alarm)
                val updated = alarm.copy(isEnabled = true, triggerAtMillis = nextTrigger)
                repository.updateAlarm(updated)
                PlannerSchedulers.scheduleAlarm(appContext, updated, nextTrigger)
            } else {
                PlannerSchedulers.cancelAlarm(appContext, alarm.id)
                repository.updateAlarm(alarm.copy(isEnabled = false))
            }
        }
    }

    fun ringAlarmNow(alarm: CustomAlarmEntity) {
        val intent = android.content.Intent(appContext, AlarmRingingReceiver::class.java).apply {
            putExtra(PlannerSchedulers.EXTRA_ALARM_ID, alarm.id)
        }
        appContext.sendBroadcast(intent)
    }

    fun deleteCustomAlarm(id: Long) {
        viewModelScope.launch {
            PlannerSchedulers.cancelAlarm(appContext, id)
            repository.deleteAlarm(id)
        }
    }

    fun downloadOnlineAlarmTone(url: String, customName: String, onSuccess: (BuiltinAlarmTone) -> Unit) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _downloadingTone.value = true
            _alarmStatusBanner.value = null
            AlarmToneLibrary.downloadOnlineTone(appContext, url, customName)
                .onSuccess { tone ->
                    _downloadedOnlineTones.value = listOf(tone) + _downloadedOnlineTones.value
                    _alarmStatusBanner.value = "Downloaded '${tone.displayName}' ready to use!"
                    onSuccess(tone)
                }
                .onFailure { err ->
                    _alarmStatusBanner.value = "Download failed: ${err.localizedMessage}"
                }
            _downloadingTone.value = false
        }
    }

    fun dismissAlarmBanner() {
        _alarmStatusBanner.value = null
    }

    fun clearLogs() {
        viewModelScope.launch { repository.clearLogs() }
    }

    // AI Providers management
    fun updateProvider(provider: AiProviderConfigEntity) {
        viewModelScope.launch { repository.updateProvider(provider) }
    }

    fun addCustomProvider(
        displayName: String,
        baseUrl: String,
        apiKey: String,
        selectedModel: String,
        freeModelsCsv: String,
        visionModelsCsv: String,
        priorityOrder: Int
    ) {
        if (displayName.isBlank() || baseUrl.isBlank() || selectedModel.isBlank()) return
        val parsed = repository.parseKeyInput(apiKey)
        viewModelScope.launch {
            repository.saveProvider(
                AiProviderConfigEntity(
                    providerType = ProviderType.CUSTOM.name,
                    displayName = displayName.trim(),
                    baseUrl = baseUrl.trim(),
                    apiKey = parsed.firstOrNull().orEmpty(),
                    apiKeysCsv = parsed.joinToString(","),
                    selectedModel = selectedModel.trim(),
                    freeModelsCsv = freeModelsCsv.ifBlank { selectedModel.trim() },
                    visionModelsCsv = visionModelsCsv.trim(),
                    priorityOrder = priorityOrder,
                    isEnabled = true
                )
            )
        }
    }

    fun deleteProvider(id: Long) {
        viewModelScope.launch { repository.deleteProvider(id) }
    }

    fun syncProviderModels(provider: AiProviderConfigEntity) {
        viewModelScope.launch {
            _testingProviderId.value = provider.id
            _providerTestBanner.value = null
            aiEngine.syncProviderModels(provider)
                .onSuccess { discovered ->
                    _providerTestBanner.value =
                        "${provider.displayName} synced: ${discovered.textModels.size} text & ${discovered.visionModels.size} vision models"
                }
                .onFailure { err ->
                    _providerTestBanner.value =
                        "Sync failed for ${provider.displayName}: ${err.localizedMessage}"
                }
            _testingProviderId.value = null
        }
    }

    fun testProvider(provider: AiProviderConfigEntity) {
        viewModelScope.launch {
            _testingProviderId.value = provider.id
            _providerTestBanner.value = null
            val res = aiEngine.testProviderConnection(provider)
            res.onSuccess { reply ->
                _providerTestBanner.value =
                    "${provider.displayName} connected (${reply.modelUsed}) in ${reply.latencyMs}ms"
            }.onFailure { err ->
                _providerTestBanner.value =
                    "${provider.displayName} failed: ${err.localizedMessage}"
            }
            _testingProviderId.value = null
        }
    }

    fun dismissProviderBanner() {
        _providerTestBanner.value = null
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun registerAccount(name: String, email: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            repository.registerAccount(name, email, password)
                .onFailure { err ->
                    _authError.value = err.localizedMessage ?: "Account creation failed."
                }
            _authBusy.value = false
        }
    }

    fun loginWithCredentials(email: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            repository.loginWithCredentials(email, password)
                .onFailure { err ->
                    _authError.value = err.localizedMessage ?: "Sign in failed."
                }
            _authBusy.value = false
        }
    }

    fun logoutAccount() {
        viewModelScope.launch {
            _authError.value = null
            repository.logoutAccount()
        }
    }

    fun unlockAdminMode(enteredKey: String): Boolean {
        val valid = SecurityUtils.verifyAdminKey(enteredKey, settings.value.adminKeyHash)
        if (valid) {
            viewModelScope.launch {
                repository.setAdminMode(true)
                repository.activateAdminDefaultProviders()
            }
            return true
        }
        return false
    }

    fun lockAdminMode() {
        viewModelScope.launch {
            repository.setAdminMode(false)
            repository.enforceNormalUserProviders(stripAdminBuildKeys = true)
        }
    }

    fun updateAdminAccessKey(newKey: String) {
        val trimmed = newKey.trim()
        if (trimmed.length < 3) {
            _adminBroadcastBanner.value = "Admin key must be at least 3 characters."
            return
        }
        viewModelScope.launch {
            repository.setAdminAccessKey(trimmed)
            _adminBroadcastBanner.value = "Admin access key updated and encrypted."
        }
    }

    fun broadcastPushNotification(title: String, body: String, url: String) {
        if (title.isBlank() || body.isBlank()) return
        viewModelScope.launch {
            val banner = PushNotificationDispatcher.dispatchBroadcast(
                context = appContext,
                title = title,
                body = body,
                rawUrl = url
            )
            _adminBroadcastBanner.value = "Broadcast dispatched via ${banner.audioRouteLabel}"
            repository.insertLog(
                ReplyLogEntity(
                    senderName = "ADMIN BROADCAST",
                    appPackage = "com.example",
                    appLabel = "EchoPilot Broadcast",
                    incomingMessage = banner.title,
                    replyMessage = if (banner.url.isNotBlank()) "${banner.body} (${banner.url})" else banner.body,
                    providerUsed = "Admin Broadcast",
                    modelUsed = banner.audioRouteLabel,
                    fallbackTrace = "Heads-Up Banner + ${banner.audioRouteLabel}",
                    latencyMs = 0L,
                    status = ReplyStatus.SENT.name
                )
            )
        }
    }

    fun dismissActivePushBanner() {
        PushNotificationBus.dismissBanner()
    }

    fun dismissAdminBroadcastBanner() {
        _adminBroadcastBanner.value = null
    }

    // =========================================================================================
    // v6: memory brain, profiles, routing, privacy, diagnostics, backup
    // =========================================================================================

    val savedMemories: StateFlow<List<SavedMemoryEntity>> = repository.savedMemoryFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val chatMemories: StateFlow<List<ChatMemoryEntity>> = repository.chatMemoryFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val memoryHistory: StateFlow<List<DeleteHistoryEntity>> = repository.deleteHistoryFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val profiles: StateFlow<List<ConversationProfileEntity>> = repository.profilesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val modelCatalog: StateFlow<List<ModelCatalogEntity>> = repository.modelCatalogFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val platformCapabilities: StateFlow<List<PlatformCapabilityEntity>> = repository.platformCapabilitiesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val pendingMessages: StateFlow<List<PendingMessageEntity>> = repository.pendingMessagesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()
    fun dismissUiMessage() { _uiMessage.value = null }

    private val _modelRefreshBusy = MutableStateFlow(false)
    val modelRefreshBusy: StateFlow<Boolean> = _modelRefreshBusy.asStateFlow()

    /** Generic setter for every AI-behaviour / privacy / routing preference. */
    fun updatePrefs(block: suspend (SettingsPreferences) -> Unit) {
        viewModelScope.launch { block(repository.preferences) }
    }

    fun setPrivacyConsent(accepted: Boolean) {
        viewModelScope.launch {
            repository.preferences.setPrivacyConsentAccepted(accepted)
            if (accepted) ReplyPipeline.apply { init(appContext); retryAllPending("privacy consent accepted") }
        }
    }

    fun setImageConsent(accepted: Boolean) {
        viewModelScope.launch { repository.preferences.setImageConsentAccepted(accepted) }
    }

    // ---- profiles ----
    fun saveProfile(profile: ConversationProfileEntity) {
        if (profile.displayName.isBlank()) return
        viewModelScope.launch {
            runCatching { repository.saveProfile(profile) }
                .onSuccess { _uiMessage.value = "Saved ${profile.displayName}" }
                .onFailure { _uiMessage.value = "Could not save: a profile with this name already exists for that app" }
        }
    }

    fun deleteProfile(id: Long) {
        viewModelScope.launch { repository.deleteProfile(id) }
    }

    // ---- memory ----
    fun editMemory(id: Long, key: String, value: String) {
        viewModelScope.launch { repository.editMemoryManually(id, key, value) }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch { repository.deleteMemoryManually(id) }
    }

    fun clearChatMemory(chatId: String) {
        viewModelScope.launch { repository.clearChatMemories(chatId) }
    }

    fun clearAllMemories() {
        viewModelScope.launch {
            repository.clearAllMemories()
            _uiMessage.value = "All memories cleared (history kept)"
        }
    }

    // ---- logs ----
    fun allowGroupFromLog(log: ReplyLogEntity) {
        val name = log.groupName.ifBlank { log.senderName.removePrefix("group:") }.trim()
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.addGroupRule(name, log.appPackage, "", "ALLOW")
            if (!settings.value.groupAutoReplyEnabled) repository.setGroupAutoReplyEnabled(true)
            _uiMessage.value = "'$name' added to Allowed Groups"
        }
    }

    fun deleteLog(id: Long) {
        viewModelScope.launch { repository.deleteLog(id) }
    }

    fun retryPendingReplies() {
        ReplyPipeline.init(appContext)
        ReplyPipeline.retryAllPending("manual retry")
        _uiMessage.value = "Retrying pending replies…"
    }

    // ---- providers / free models ----
    fun setProviderFreeTier(provider: AiProviderConfigEntity, confirmed: Boolean) {
        viewModelScope.launch {
            repository.updateProvider(provider.copy(freeTierConfirmed = confirmed))
            repository.resetModelHealth(provider.id)
        }
    }

    fun setProviderPrivacy(provider: AiProviderConfigEntity, allowPrivate: Boolean, allowImages: Boolean) {
        viewModelScope.launch {
            repository.updateProvider(provider.copy(allowPrivateData = allowPrivate, allowImages = allowImages))
        }
    }

    fun refreshModelCatalog() {
        viewModelScope.launch {
            _modelRefreshBusy.value = true
            try {
                val report = aiEngine.router.refreshAll(force = true)
                _uiMessage.value = if (report.isEmpty()) "No enabled providers to refresh" else
                    report.entries.joinToString("\n") { "${it.key}: ${it.value}" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiMessage.value = "Model refresh failed: ${ErrorClassifier.classify(e).message}"
            } finally {
                _modelRefreshBusy.value = false
            }
        }
    }

    fun resetModelHealth(provider: AiProviderConfigEntity) {
        viewModelScope.launch {
            repository.resetModelHealth(provider.id)
            _uiMessage.value = "${provider.displayName}: model health & cooldowns reset"
        }
    }

    // ---- backup / restore ----
    data class RestorePrompt(val source: String, val backup: ValidatedBackup, val error: String? = null)

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _restorePrompt = MutableStateFlow<RestorePrompt?>(null)
    val restorePrompt: StateFlow<RestorePrompt?> = _restorePrompt.asStateFlow()

    /** Holds an export that must be written through the system file picker (Android 9 and below). */
    private val _pendingExport = MutableStateFlow<String?>(null)
    val pendingExport: StateFlow<String?> = _pendingExport.asStateFlow()

    fun connectDrive(onNeedsUserConsent: (IntentSender) -> Unit) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val result = DriveAuth.authorize(appContext)
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    onNeedsUserConsent(pending.intentSender)
                } else {
                    finishDriveConnect(result.accessToken)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiMessage.value = "Google Sign-In failed (${e.javaClass.simpleName}). Check Google Play services and the OAuth client setup."
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun onDriveConsentResult(data: Intent?) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val result = DriveAuth.resultFromIntent(appContext, data)
                finishDriveConnect(result.accessToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiMessage.value = "Google Drive permission was not granted."
            } finally {
                _backupBusy.value = false
            }
        }
    }

    private suspend fun finishDriveConnect(token: String?) {
        if (token.isNullOrBlank()) {
            _uiMessage.value = "Google Drive did not return an access token."
            return
        }
        val client = DriveBackupClient(token)
        val email = runCatching { client.accountEmail() }.getOrDefault("")
        repository.preferences.setDriveConnection(true, email)
        val existing = runCatching { client.findBackups() }.getOrDefault(emptyList())
        if (existing.isNotEmpty()) {
            // Same Google account on a new device: offer to restore the existing app_backup.json.
            val raw = client.download(existing.first().id)
            try {
                _restorePrompt.value = RestorePrompt("drive", BackupManager(appContext).parseAndValidate(raw))
            } catch (e: BackupInvalidException) {
                _uiMessage.value = "Found a Drive backup but it is invalid: ${e.message}"
            }
        } else {
            repository.preferences.setPendingBackup(true)
            BackupScheduler.backupNow(appContext)
            _uiMessage.value = "Google Drive connected${if (email.isNotBlank()) " ($email)" else ""}. First backup started."
        }
    }

    fun disconnectDrive() {
        viewModelScope.launch {
            repository.preferences.setDriveConnection(false, "")
            repository.preferences.setPendingBackup(false)
            androidx.work.WorkManager.getInstance(appContext).cancelUniqueWork(BackupScheduler.WORK_NAME)
            _uiMessage.value = "Google Drive disconnected (your Drive file was not deleted)"
        }
    }

    fun backupNow() {
        viewModelScope.launch {
            if (!settings.value.driveConnected) {
                _uiMessage.value = "Connect Google Drive first"
                return@launch
            }
            repository.preferences.setPendingBackup(true)
            BackupScheduler.backupNow(appContext)
            _uiMessage.value = "Backup started — it runs in the background (waits for internet if offline)"
        }
    }

    fun setBackupPassphrase(passphrase: String) {
        viewModelScope.launch {
            val clean = passphrase.trim()
            if (clean.isNotEmpty() && clean.length < 6) {
                _uiMessage.value = "Backup password must be at least 6 characters"
                return@launch
            }
            repository.preferences.setBackupPassphraseEncrypted(if (clean.isEmpty()) "" else KeystoreCrypto.encrypt(clean))
            repository.requestBackup()
            _uiMessage.value = if (clean.isEmpty()) "Backup password removed — API keys will not be included in backups"
            else "Backup password saved — API keys are now included (encrypted)"
        }
    }

    fun exportBackup() {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val json = BackupManager(appContext).buildJson()
                val uri = LocalBackupFiles.exportToDownloads(appContext, json)
                if (uri != null) {
                    _uiMessage.value = "Memory file Download hoye gese"
                } else {
                    _pendingExport.value = json
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiMessage.value = "Export failed (${e.javaClass.simpleName})"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun writePendingExport(uri: Uri?) {
        val json = _pendingExport.value ?: return
        _pendingExport.value = null
        if (uri == null) return
        viewModelScope.launch {
            runCatching { LocalBackupFiles.writeToUri(appContext, uri, json) }
                .onSuccess { _uiMessage.value = "Memory file Download hoye gese" }
                .onFailure { _uiMessage.value = "Export failed (${it.javaClass.simpleName})" }
        }
    }

    fun importBackupFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val raw = LocalBackupFiles.readText(appContext, uri)
                _restorePrompt.value = RestorePrompt("file", BackupManager(appContext).parseAndValidate(raw))
            } catch (e: BackupInvalidException) {
                _uiMessage.value = "Import failed: ${e.message}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiMessage.value = "Import failed (${e.javaClass.simpleName})"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun confirmRestore(passphrase: String, allowWithoutKeys: Boolean) {
        val prompt = _restorePrompt.value ?: return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val report = BackupManager(appContext).restore(
                    prompt.backup,
                    passphrase.takeIf { it.isNotBlank() }?.toCharArray(),
                    allowWithoutKeys
                )
                if (passphrase.isNotBlank() && report.keysRestored) {
                    repository.preferences.setBackupPassphraseEncrypted(KeystoreCrypto.encrypt(passphrase.trim()))
                }
                _restorePrompt.value = null
                _uiMessage.value = if (prompt.source == "file") "Memory Load success" else
                    "Google Drive backup restored${if (!report.keysRestored && prompt.backup.hasEncryptedKeys) " (without API keys)" else ""}"
            } catch (e: BackupPassphraseException) {
                _restorePrompt.value = prompt.copy(error = e.message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _restorePrompt.value = prompt.copy(error = "Restore failed — nothing was changed (${e.javaClass.simpleName})")
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun cancelRestore() {
        _restorePrompt.value = null
    }

    override fun onCleared() {
        AlarmToneLibrary.stopPreview()
        liveVoiceManager.release()
        super.onCleared()
    }
}
