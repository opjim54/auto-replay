package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.example.core.configureAppCheck
import com.example.ui.EchoPilotViewModel
import com.example.ui.components.ForceUpdateOverlay
import com.example.ui.components.HowToUseDialog
import com.example.ui.components.PushNotificationBannerOverlay
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.tr
import com.example.ui.screens.AdminStats
import com.example.ui.screens.AuthGateScreen
import com.example.ui.screens.ControlHubScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HowToUseScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.PlannerScreen
import com.example.ui.screens.RestoreConfirmDialog
import com.example.ui.screens.VoiceAssistantScreen
import com.example.ui.theme.EchoPilotTheme

object NavRoutes {
    const val DASHBOARD = "dashboard"
    const val VOICE = "voice"
    const val PLANNER = "planner"
    const val MEMORY = "memory"
    const val CONTROL = "control"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val labelBn: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_TABS = listOf(
    NavTab(NavRoutes.DASHBOARD, R.string.nav_dashboard, "কমান্ড", Icons.Filled.Bolt, Icons.Outlined.Bolt, "nav_dashboard"),
    NavTab(NavRoutes.VOICE, R.string.nav_voice, "ভয়েস এআই", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, "nav_voice"),
    NavTab(NavRoutes.PLANNER, R.string.nav_planner, "প্ল্যানার", Icons.Filled.Alarm, Icons.Outlined.Alarm, "nav_planner"),
    NavTab(NavRoutes.MEMORY, R.string.nav_notes, "মেমোরি", Icons.Filled.Memory, Icons.Outlined.Memory, "nav_memory"),
    NavTab(NavRoutes.CONTROL, R.string.nav_control, "কন্ট্রোল", Icons.Filled.Tune, Icons.Outlined.Tune, "nav_control")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            EchoPilotTheme {
                EchoPilotApp()
            }
        }
    }
}

@Composable
fun EchoPilotApp(viewModel: EchoPilotViewModel = viewModel()) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val guardSnapshot by viewModel.guardSnapshot.collectAsStateWithLifecycle()
    val sandboxState by viewModel.sandboxState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val trainedTasks by viewModel.trainedTasks.collectAsStateWithLifecycle()
    val blacklist by viewModel.blacklist.collectAsStateWithLifecycle()
    val savedMemories by viewModel.savedMemories.collectAsStateWithLifecycle()
    val chatMemories by viewModel.chatMemories.collectAsStateWithLifecycle()
    val memoryHistory by viewModel.memoryHistory.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val allGroupMembers by viewModel.allGroupMembers.collectAsStateWithLifecycle()
    val offlineTopics by viewModel.offlineTopics.collectAsStateWithLifecycle()
    val modelCatalog by viewModel.modelCatalog.collectAsStateWithLifecycle()
    val platformCapabilities by viewModel.platformCapabilities.collectAsStateWithLifecycle()
    val pendingMessages by viewModel.pendingMessages.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()
    val modelRefreshBusy by viewModel.modelRefreshBusy.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val restorePrompt by viewModel.restorePrompt.collectAsStateWithLifecycle()
    val pendingExport by viewModel.pendingExport.collectAsStateWithLifecycle()
    val scheduledSms by viewModel.scheduledSms.collectAsStateWithLifecycle()
    val groupRules by viewModel.groupRules.collectAsStateWithLifecycle()
    val customAlarms by viewModel.customAlarms.collectAsStateWithLifecycle()
    val onlineTones by viewModel.downloadedOnlineTones.collectAsStateWithLifecycle()
    val downloadingTone by viewModel.downloadingTone.collectAsStateWithLifecycle()
    val alarmBanner by viewModel.alarmStatusBanner.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val liveVoiceState by viewModel.liveVoiceState.collectAsStateWithLifecycle()
    val wakeLastHeard by viewModel.wakeLastHeard.collectAsStateWithLifecycle()
    val wakeLastExecuted by viewModel.wakeLastExecuted.collectAsStateWithLifecycle()
    val wakeServiceStatus by viewModel.wakeServiceStatus.collectAsStateWithLifecycle()
    val wakeServiceActive by viewModel.wakeServiceActive.collectAsStateWithLifecycle()
    val listenerConnected by viewModel.listenerConnected.collectAsStateWithLifecycle()
    val lastListenerEvent by viewModel.lastListenerEvent.collectAsStateWithLifecycle()
    val voiceHistory by viewModel.voiceHistory.collectAsStateWithLifecycle()
    val voiceBusy by viewModel.voiceBusy.collectAsStateWithLifecycle()
    val testingProviderId by viewModel.testingProviderId.collectAsStateWithLifecycle()
    val providerBanner by viewModel.providerTestBanner.collectAsStateWithLifecycle()
    val adminBroadcastBanner by viewModel.adminBroadcastBanner.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val authBusy by viewModel.authBusy.collectAsStateWithLifecycle()
    val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()
    val activePushBanner by viewModel.activePushBanner.collectAsStateWithLifecycle()
    val pushHistory by viewModel.pushHistory.collectAsStateWithLifecycle()
    val pushAuditHistory by viewModel.pushAuditHistory.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()

    val activityContext = LocalContext.current
    val globalDriveConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onDriveConsentResult(result.resultCode, result.data)
    }

    fun launchDriveConnect() {
        viewModel.connectDrive(activityContext) { intent ->
            globalDriveConsentLauncher.launch(intent)
        }
    }

    fun launchDriveRestore() {
        viewModel.restoreFromDrive(activityContext) { intent ->
            globalDriveConsentLauncher.launch(intent)
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    var howToUsePopupDismissedForSession by rememberSaveable { mutableStateOf(false) }
    var showPreLoginGuide by rememberSaveable { mutableStateOf(false) }
    var controlSubTab by rememberSaveable { mutableIntStateOf(0) }

    fun openHowToUseGuide() {
        if (settings.isLoggedIn) {
            controlSubTab = 4
            navigateToTab(NavRoutes.CONTROL)
        } else {
            showPreLoginGuide = true
        }
    }

    CompositionLocalProvider(LocalIsBn provides (settings.appLanguage == "bn")) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (!settingsLoaded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            )
        } else if (!settings.isLoggedIn) {
            AuthGateScreen(
                authError = authError,
                authBusy = authBusy,
                hasExistingUsers = settings.registeredUserCount > 0,
                driveConnected = settings.driveConnected,
                driveEmail = settings.driveAccountEmail,
                backupBusy = backupBusy,
                onCreateAccount = viewModel::registerAccount,
                onSignIn = viewModel::loginWithCredentials,
                onClearError = viewModel::clearAuthError,
                onConnectDrive = ::launchDriveConnect,
                onRestoreDrive = ::launchDriveRestore,
                onDisconnectDrive = viewModel::disconnectDrive
            )
        } else {

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            val tabLabel = if (settings.appLanguage == "bn") tab.labelBn else stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tabLabel
                                    )
                                },
                                label = { Text(tabLabel) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            val tabLabel = if (settings.appLanguage == "bn") tab.labelBn else stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tabLabel
                                    )
                                },
                                label = { Text(tabLabel) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = NavRoutes.DASHBOARD,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(NavRoutes.DASHBOARD) {
                        DashboardScreen(
                            settings = settings,
                            guardSnapshot = guardSnapshot,
                            sandboxState = sandboxState,
                            listenerConnected = listenerConnected,
                            lastListenerEvent = lastListenerEvent,
                            groupRules = groupRules,
                            platformCapabilities = platformCapabilities,
                            onPrivacyConsent = viewModel::setPrivacyConsent,
                            onImageConsent = viewModel::setImageConsent,
                            onRefreshGuard = viewModel::refreshDeviceGuard,
                            onReconnectListener = viewModel::rebindNotificationListener,
                            onOwnerNameSave = viewModel::setOwnerName,
                            onCustomOfflineMessageSave = viewModel::setCustomOfflineMessage,
                            onToggleExactCustomOffline = viewModel::setUseExactCustomOfflineMessage,
                            onToggleAutoReply = viewModel::setAutoReplyEnabled,
                            onToggleAlwaysReply = viewModel::setAlwaysReplyMode,
                            onToggleSkipActiveApp = viewModel::setSkipActiveForegroundApp,
                            onDelayChanged = viewModel::setReplyDelaySeconds,
                            onToggleAppEnabled = viewModel::toggleAppEnabled,
                            onSetAllAppsEnabled = viewModel::setAllAppsEnabled,
                            onToggleAutoDetectOtherApps = viewModel::setAutoDetectOtherReplyApps,
                            onToggleLoggedInExclusion = viewModel::toggleLoggedInExclusion,
                            onToggleGroupAutoReply = viewModel::setGroupAutoReplyEnabled,
                            onToggleGroupWhitelistOnly = viewModel::setGroupWhitelistOnly,
                            onAddGroupRule = viewModel::addGroupRule,
                            onToggleGroupRule = viewModel::toggleGroupRule,
                            onDeleteGroupRule = viewModel::deleteGroupRule,
                            onSimulateReply = { sender, pkg, msg, uri, isGroup, gName ->
                                viewModel.runSandboxReplyTest(sender, pkg, msg, uri, isGroup, gName)
                            },
                            onOpenHowToUse = ::openHowToUseGuide
                        )
                    }
                    composable(NavRoutes.VOICE) {
                        VoiceAssistantScreen(
                            liveState = liveVoiceState,
                            voiceBusy = voiceBusy,
                            wakeWordName = settings.wakeWordName,
                            backgroundVoiceEnabled = settings.backgroundVoiceEnabled,
                            wakeServiceStatus = wakeServiceStatus,
                            wakeServiceActive = wakeServiceActive,
                            wakeLastHeard = wakeLastHeard,
                            wakeLastExecuted = wakeLastExecuted,
                            history = voiceHistory,
                            trainedTasks = trainedTasks,
                            onToggleVoiceChat = viewModel::toggleContinuousVoiceChat,
                            onStartVoiceCommand = viewModel::startVoiceCommandListening,
                            onStopVoiceCommand = viewModel::stopVoiceCommandListening,
                            onToggleGeminiLive = viewModel::toggleLiveAudioConversation,
                            onDismissVoiceError = viewModel::dismissVoiceError,
                            onSaveWakeWordName = viewModel::setWakeWordName,
                            onToggleBackgroundVoice = viewModel::setBackgroundVoiceEnabled,
                            onSubmitTextCommand = { viewModel.submitVoiceOrTextCommand(it, speakResponse = true) },
                            onSaveCurrentSettingsPreset = viewModel::saveCurrentSettingsPreset,
                            onRunTrainedTask = viewModel::runTrainedTask
                        )
                    }
                    composable(NavRoutes.PLANNER) {
                        PlannerScreen(
                            scheduledSms = scheduledSms,
                            alarms = customAlarms,
                            onlineTones = onlineTones,
                            downloadingTone = downloadingTone,
                            alarmBanner = alarmBanner,
                            guardSnapshot = guardSnapshot,
                            onRefreshGuard = viewModel::refreshDeviceGuard,
                            onScheduleSms = viewModel::scheduleSms,
                            onSendSmsNow = viewModel::sendScheduledSmsNow,
                            onDeleteSms = viewModel::deleteScheduledSms,
                            onDismissAlarmBanner = viewModel::dismissAlarmBanner,
                            onScheduleAlarm = viewModel::scheduleCustomAlarm,
                            onToggleAlarmEnabled = viewModel::toggleAlarmEnabled,
                            onRingAlarmNow = viewModel::ringAlarmNow,
                            onDeleteAlarm = viewModel::deleteCustomAlarm,
                            onDownloadOnlineTone = viewModel::downloadOnlineAlarmTone
                        )
                    }
                    composable(NavRoutes.MEMORY) {
                        MemoryScreen(
                            settings = settings,
                            savedMemories = savedMemories,
                            chatMemories = chatMemories,
                            memoryHistory = memoryHistory,
                            profiles = profiles,
                            allGroupMembers = allGroupMembers,
                            offlineTopics = offlineTopics,
                            groupRules = groupRules,
                            notes = notes,
                            trainedTasks = trainedTasks,
                            blacklist = blacklist,
                            backupBusy = backupBusy,
                            restorePrompt = restorePrompt,
                            pendingExport = pendingExport,
                            onEditMemory = viewModel::editMemory,
                            onDeleteMemory = viewModel::deleteMemory,
                            onClearChatMemory = viewModel::clearChatMemory,
                            onClearAllMemories = viewModel::clearAllMemories,
                            onSaveProfile = viewModel::saveProfile,
                            onSaveProfileWithMembers = viewModel::saveProfileWithMembers,
                            onDeleteProfile = viewModel::deleteProfile,
                            onResolveOfflineTopic = viewModel::resolveOfflineTopic,
                            onDeleteOfflineTopic = viewModel::deleteOfflineTopic,
                            onClearResolvedOfflineTopics = viewModel::clearResolvedOfflineTopics,
                            onSetGroupList = viewModel::setGroupListStatus,
                            onAddNote = viewModel::addNote,
                            onToggleNoteActive = viewModel::toggleNoteActive,
                            onDeleteNote = viewModel::deleteNote,
                            onSaveTask = viewModel::saveManualTrainedTask,
                            onRunTask = viewModel::runTrainedTask,
                            onDeleteTask = viewModel::deleteTrainedTask,
                            onAddBlacklist = { viewModel.addBlacklist(it) },
                            onDeleteBlacklist = viewModel::deleteBlacklist,
                            onConnectDrive = ::launchDriveConnect,
                            onRestoreFromDrive = ::launchDriveRestore,
                            onDisconnectDrive = viewModel::disconnectDrive,
                            onBackupNow = viewModel::backupNow,
                            onSetAutoRestoreOnConnect = viewModel::setAutoRestoreOnConnect,
                            onSetPassphrase = viewModel::setBackupPassphrase,
                            onExport = viewModel::exportBackup,
                            onWritePendingExport = viewModel::writePendingExport,
                            onImport = viewModel::importBackupFile,
                            onConfirmRestore = viewModel::confirmRestore,
                            onCancelRestore = viewModel::cancelRestore
                        )
                    }
                    composable(NavRoutes.CONTROL) {
                        ControlHubScreen(
                            settings = settings,
                            logs = logs,
                            pending = pendingMessages,
                            providers = providers,
                            catalog = modelCatalog,
                            adminStats = AdminStats(
                                logs = logs,
                                providers = providers,
                                savedMemoryCount = savedMemories.size,
                                chatCount = (savedMemories.map { it.chatId } + chatMemories.map { it.chatId }).distinct().size,
                                profileCount = profiles.size,
                                pendingCount = pendingMessages.size,
                                listenerConnected = listenerConnected
                            ),
                            testingProviderId = testingProviderId,
                            testBanner = providerBanner,
                            modelRefreshBusy = modelRefreshBusy,
                            adminBroadcastBanner = adminBroadcastBanner,
                            pushHistory = pushHistory,
                            pushAuditHistory = pushAuditHistory,
                            onClearLogs = viewModel::clearLogs,
                            onAllowGroupFromLog = viewModel::allowGroupFromLog,
                            onDeleteLog = viewModel::deleteLog,
                            onRetryPending = viewModel::retryPendingReplies,
                            onDismissBanner = viewModel::dismissProviderBanner,
                            onOwnerNameSave = viewModel::setOwnerName,
                            onToggleSearchGrounding = viewModel::setSearchGroundingEnabled,
                            onUpdateProvider = viewModel::updateProvider,
                            onAddKeys = viewModel::addKeysToProvider,
                            onRemoveKey = viewModel::removeKeyFromProvider,
                            onAddCustomProvider = viewModel::addCustomProvider,
                            onDeleteProvider = viewModel::deleteProvider,
                            onSyncProviderModels = viewModel::syncProviderModels,
                            onTestProvider = viewModel::testProvider,
                            onUpdatePrefs = viewModel::updatePrefs,
                            onImageConsent = viewModel::setImageConsent,
                            onPrivacyConsent = viewModel::setPrivacyConsent,
                            onRefreshModels = viewModel::refreshModelCatalog,
                            onSetFreeTier = viewModel::setProviderFreeTier,
                            onSetProviderPrivacy = viewModel::setProviderPrivacy,
                            onResetModelHealth = viewModel::resetModelHealth,
                            onLogoutAccount = viewModel::logoutAccount,
                            backupBusy = backupBusy,
                            onConnectDrive = ::launchDriveConnect,
                            onDisconnectDrive = viewModel::disconnectDrive,
                            onBackupNow = viewModel::backupNow,
                            onRestoreFromDrive = ::launchDriveRestore,
                            onUnlockAdmin = viewModel::unlockAdminMode,
                            onLockAdmin = viewModel::lockAdminMode,
                            onUpdateAdminKey = viewModel::updateAdminAccessKey,
                            onBroadcastNotification = viewModel::broadcastPushNotification,
                            onDeletePushNotification = viewModel::deletePushNotification,
                            onDismissBroadcastBanner = viewModel::dismissAdminBroadcastBanner,
                            onSetAppLanguage = viewModel::setAppLanguage,
                            onSetUpdateCheckUrl = viewModel::setUpdateCheckUrl,
                            onSetDefaultUpdateApkUrl = viewModel::setDefaultUpdateApkUrl,
                            onUpdateTutorialVideo = viewModel::setTutorialVideo,
                            selectedSubTab = controlSubTab,
                            onSelectSubTab = { controlSubTab = it },
                            onResetStartupPopup = {
                                viewModel.setDismissedHowToUse(false)
                                howToUsePopupDismissedForSession = false
                            }
                        )
                    }
                }
            }
        }
        }

        restorePrompt?.let { prompt ->
            RestoreConfirmDialog(
                prompt = prompt,
                busy = backupBusy,
                onConfirm = viewModel::confirmRestore,
                onCancel = viewModel::cancelRestore
            )
        }

        PushNotificationBannerOverlay(
            banner = activePushBanner,
            onDismiss = viewModel::dismissActivePushBanner
        )

        uiMessage?.let { message ->
            LaunchedEffect(message) {
                kotlinx.coroutines.delay(4500L)
                viewModel.dismissUiMessage()
            }
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
                action = { TextButton(onClick = viewModel::dismissUiMessage) { Text(tr("OK", "ঠিক আছে")) } }
            ) { Text(message) }
        }

        if (settingsLoaded && !settings.dismissedHowToUse && !howToUsePopupDismissedForSession && !showPreLoginGuide && !appUpdateState.shouldShowModal) {
            HowToUseDialog(
                onSetAppLanguage = viewModel::setAppLanguage,
                onOpenFullGuide = { dontShow ->
                    howToUsePopupDismissedForSession = true
                    if (dontShow) viewModel.setDismissedHowToUse(true)
                    openHowToUseGuide()
                },
                onClose = { dontShow ->
                    howToUsePopupDismissedForSession = true
                    if (dontShow) viewModel.setDismissedHowToUse(true)
                }
            )
        }

        if (showPreLoginGuide && !settings.isLoggedIn) {
            Dialog(
                onDismissRequest = { showPreLoginGuide = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showPreLoginGuide = false }) {
                                Icon(Icons.Filled.Close, contentDescription = tr("Close", "বন্ধ করুন"))
                            }
                            Text(
                                text = tr("How to Use App (A to Z)", "অ্যাপ ব্যবহারবিধি (A to Z)"),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HowToUseScreen(
                            settings = settings,
                            onSetAppLanguage = viewModel::setAppLanguage,
                            onResetStartupPopup = {
                                viewModel.setDismissedHowToUse(false)
                                howToUsePopupDismissedForSession = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (appUpdateState.shouldShowModal) {
            ForceUpdateOverlay(
                state = appUpdateState,
                onUpdateNow = viewModel::startAppUpdateDownload,
                onInstallApk = viewModel::installDownloadedApk,
                onDismissLater = viewModel::dismissOptionalUpdate
            )
        }
    }
    }
}
