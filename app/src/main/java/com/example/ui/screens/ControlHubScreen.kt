package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ModelCatalogEntity
import com.example.data.local.PendingMessageEntity
import com.example.data.local.ReplyLogEntity
import com.example.service.BroadcastNotificationBanner

/**
 * Control tab, reorganized:
 *   Reply Logs | AI Engine (Providers • Free Models & Privacy) | AI Behavior | Account & Admin
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlHubScreen(
    settings: EchoSettings,
    logs: List<ReplyLogEntity>,
    pending: List<PendingMessageEntity>,
    providers: List<AiProviderConfigEntity>,
    catalog: List<ModelCatalogEntity>,
    adminStats: AdminStats,
    testingProviderId: Long?,
    testBanner: String?,
    modelRefreshBusy: Boolean,
    adminBroadcastBanner: String?,
    pushHistory: List<BroadcastNotificationBanner>,
    onClearLogs: () -> Unit,
    onAllowGroupFromLog: (ReplyLogEntity) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onRetryPending: () -> Unit,
    onDismissBanner: () -> Unit,
    onOwnerNameSave: (String) -> Unit,
    onToggleSearchGrounding: (Boolean) -> Unit,
    onUpdateProvider: (AiProviderConfigEntity) -> Unit,
    onAddKeys: (AiProviderConfigEntity, String) -> Unit,
    onRemoveKey: (AiProviderConfigEntity, String) -> Unit,
    onAddCustomProvider: (String, String, String, String, String, String, Int) -> Unit,
    onDeleteProvider: (Long) -> Unit,
    onSyncProviderModels: (AiProviderConfigEntity) -> Unit,
    onTestProvider: (AiProviderConfigEntity) -> Unit,
    onUpdatePrefs: PrefsUpdate,
    onImageConsent: (Boolean) -> Unit,
    onPrivacyConsent: (Boolean) -> Unit,
    onRefreshModels: () -> Unit,
    onSetFreeTier: (AiProviderConfigEntity, Boolean) -> Unit,
    onSetProviderPrivacy: (AiProviderConfigEntity, Boolean, Boolean) -> Unit,
    onResetModelHealth: (AiProviderConfigEntity) -> Unit,
    onLogoutAccount: () -> Unit,
    onUnlockAdmin: (String) -> Boolean,
    onLockAdmin: () -> Unit,
    onUpdateAdminKey: (String) -> Unit,
    onBroadcastNotification: (String, String, String) -> Unit,
    onDismissBroadcastBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    var engineTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Reply Logs (${logs.size})", "AI Engine (${providers.size})", "AI Behavior", "Account & Admin")

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedSubTab,
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedSubTab == idx,
                        onClick = { selectedSubTab = idx },
                        text = { Text(label, maxLines = 1) },
                        modifier = Modifier.testTag(
                            when (idx) {
                                0 -> "control_tab_logs"
                                1 -> "control_tab_providers"
                                2 -> "control_tab_behavior"
                                else -> "control_tab_settings"
                            }
                        )
                    )
                }
            }

            when (selectedSubTab) {
                0 -> LogsScreen(
                    settings = settings,
                    logs = logs,
                    pending = pending,
                    onClearLogs = onClearLogs,
                    onAllowGroup = onAllowGroupFromLog,
                    onDeleteLog = onDeleteLog,
                    onRetryPending = onRetryPending,
                    modifier = Modifier.weight(1f)
                )
                1 -> Column(modifier = Modifier.weight(1f)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        listOf("Providers & Keys", "Free Models & Privacy").forEachIndexed { idx, label ->
                            SegmentedButton(
                                selected = engineTab == idx,
                                onClick = { engineTab = idx },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2)
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                    if (engineTab == 0) {
                        ProvidersSettingsScreen(
                            settings = settings,
                            providers = providers,
                            testingProviderId = testingProviderId,
                            testBanner = testBanner,
                            onDismissBanner = onDismissBanner,
                            onOwnerNameSave = onOwnerNameSave,
                            onToggleSearchGrounding = onToggleSearchGrounding,
                            onUpdateProvider = onUpdateProvider,
                            onAddKeys = onAddKeys,
                            onRemoveKey = onRemoveKey,
                            onAddCustomProvider = onAddCustomProvider,
                            onDeleteProvider = onDeleteProvider,
                            onSyncProviderModels = onSyncProviderModels,
                            onTestProvider = onTestProvider,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        ModelRoutingScreen(
                            settings = settings,
                            providers = providers,
                            catalog = catalog,
                            refreshBusy = modelRefreshBusy,
                            onUpdate = onUpdatePrefs,
                            onRefresh = onRefreshModels,
                            onSetFreeTier = onSetFreeTier,
                            onSetPrivacy = onSetProviderPrivacy,
                            onResetHealth = onResetModelHealth,
                            onPrivacyConsent = onPrivacyConsent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                2 -> AiBehaviorScreen(
                    settings = settings,
                    onUpdate = onUpdatePrefs,
                    onImageConsent = onImageConsent,
                    modifier = Modifier.weight(1f)
                )
                else -> AccountAdminTab(
                    settings = settings,
                    stats = adminStats,
                    adminBroadcastBanner = adminBroadcastBanner,
                    pushHistory = pushHistory,
                    onLogoutAccount = onLogoutAccount,
                    onUnlockAdmin = onUnlockAdmin,
                    onLockAdmin = onLockAdmin,
                    onUpdateAdminKey = onUpdateAdminKey,
                    onBroadcastNotification = onBroadcastNotification,
                    onDismissBroadcastBanner = onDismissBroadcastBanner,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
