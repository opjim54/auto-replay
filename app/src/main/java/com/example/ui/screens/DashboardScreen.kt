package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.EchoSettings
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.PlatformCapabilityEntity
import com.example.data.local.SupportedMessagingApps
import com.example.device.DeviceGuardSnapshot
import com.example.ui.SandboxState
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    settings: EchoSettings,
    guardSnapshot: DeviceGuardSnapshot,
    sandboxState: SandboxState,
    listenerConnected: Boolean,
    lastListenerEvent: String,
    groupRules: List<GroupChatRuleEntity>,
    platformCapabilities: List<PlatformCapabilityEntity>,
    onPrivacyConsent: (Boolean) -> Unit,
    onImageConsent: (Boolean) -> Unit,
    onRefreshGuard: () -> Unit,
    onReconnectListener: () -> Unit,
    onOwnerNameSave: (String) -> Unit,
    onCustomOfflineMessageSave: (String) -> Unit,
    onToggleExactCustomOffline: (Boolean) -> Unit,
    onToggleAutoReply: (Boolean) -> Unit,
    onToggleAlwaysReply: (Boolean) -> Unit,
    onToggleSkipActiveApp: (Boolean) -> Unit,
    onDelayChanged: (Int) -> Unit,
    onToggleAppEnabled: (String, Boolean) -> Unit,
    onSetAllAppsEnabled: (Boolean) -> Unit,
    onToggleAutoDetectOtherApps: (Boolean) -> Unit,
    onToggleLoggedInExclusion: (String, Boolean) -> Unit,
    onToggleGroupAutoReply: (Boolean) -> Unit,
    onToggleGroupWhitelistOnly: (Boolean) -> Unit,
    onAddGroupRule: (String, String, String) -> Unit,
    onToggleGroupRule: (GroupChatRuleEntity, Boolean) -> Unit,
    onDeleteGroupRule: (Long) -> Unit,
    onSimulateReply: (String, String, String, Uri?, Boolean, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshGuard()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshGuard()
    }

    val smsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshGuard()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Command Banner
            item {
                HeroCommandCard(
                    settings = settings,
                    onToggleAutoReply = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        onToggleAutoReply(enabled)
                    }
                )
            }

            // Required disclosure / consent before chats are sent to AI providers
            if (!settings.privacyConsentAccepted) {
                item {
                    SetupConsentCard(
                        settings = settings,
                        onPrivacyConsent = onPrivacyConsent,
                        onImageConsent = onImageConsent
                    )
                }
            }

            // Permissions & Screen-Off Survival
            item {
                PermissionsReadinessCard(
                    context = context,
                    guardSnapshot = guardSnapshot,
                    onRequestPostNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onRequestSmsPermissions = {
                        smsPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.RECEIVE_SMS,
                                Manifest.permission.SEND_SMS
                            )
                        )
                    }
                )
            }

            // Smart Behavior & Delay Controls (3 core auto-reply switches)
            item {
                SmartGuardSettingsCard(
                    context = context,
                    settings = settings,
                    guardSnapshot = guardSnapshot,
                    onToggleAutoReply = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        onToggleAutoReply(enabled)
                    },
                    onToggleAlwaysReply = onToggleAlwaysReply,
                    onToggleSkipActiveApp = onToggleSkipActiveApp,
                    onDelayChanged = onDelayChanged
                )
            }

            // Offline Secretary Boss Name & Live Listener Diagnostics
            item {
                OfflinePersonaCard(
                    settings = settings,
                    guardSnapshot = guardSnapshot,
                    listenerConnected = listenerConnected,
                    lastListenerEvent = lastListenerEvent,
                    onOwnerNameSave = onOwnerNameSave,
                    onCustomOfflineMessageSave = onCustomOfflineMessageSave,
                    onToggleExactCustomOffline = onToggleExactCustomOffline,
                    onReconnectListener = onReconnectListener
                )
            }

            // Per-App Toggles & Logged-in Platform Exclusions
            item {
                MessagingPlatformsCard(
                    settings = settings,
                    onToggleAppEnabled = onToggleAppEnabled,
                    onSetAllAppsEnabled = onSetAllAppsEnabled,
                    onToggleAutoDetectOtherApps = onToggleAutoDetectOtherApps,
                    onToggleLoggedInExclusion = onToggleLoggedInExclusion
                )
            }

            // Group Chat Topic AI & Specific Group Whitelist
            item {
                GroupChatRulesCard(
                    settings = settings,
                    groupRules = groupRules,
                    onToggleGroupAutoReply = onToggleGroupAutoReply,
                    onToggleGroupWhitelistOnly = onToggleGroupWhitelistOnly,
                    onAddGroupRule = onAddGroupRule,
                    onToggleGroupRule = onToggleGroupRule,
                    onDeleteGroupRule = onDeleteGroupRule
                )
            }

            // What each messaging app really exposes (detected live)
            item {
                PlatformCompatibilityCard(capabilities = platformCapabilities)
            }

            // Live AI Sandbox Simulator
            item {
                AutoReplySandboxCard(
                    sandboxState = sandboxState,
                    onSimulateReply = onSimulateReply
                )
            }
        }
    }
}

@Composable
private fun HeroCommandCard(
    settings: EchoSettings,
    onToggleAutoReply: (Boolean) -> Unit
) {
    val activeColor = if (settings.autoReplyEnabled) EmeraldSignal else MaterialTheme.colorScheme.outline
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.5.dp, activeColor.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_copilot_hero),
                contentDescription = "EchoPilot command neural wave banner",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.42f
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(
                                    if (settings.autoReplyEnabled) EmeraldSignal
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                        )
                        Text(
                            text = if (settings.autoReplyEnabled) "SCREEN-OFF GUARD ARMED" else "GUARD STANDBY",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.autoReplyEnabled) EmeraldSignal else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.autoReplyEnabled,
                        onCheckedChange = onToggleAutoReply,
                        modifier = Modifier.testTag("master_autoreply_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                            checkedTrackColor = EmeraldSignal
                        )
                    )
                }

                Text(
                    text = "EchoPilot Co-Pilot",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${settings.activeProviderName} • ${settings.activeModelName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${settings.replyDelaySeconds}s delay",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartGuardSettingsCard(
    context: Context,
    settings: EchoSettings,
    guardSnapshot: DeviceGuardSnapshot,
    onToggleAutoReply: (Boolean) -> Unit,
    onToggleAlwaysReply: (Boolean) -> Unit,
    onToggleSkipActiveApp: (Boolean) -> Unit,
    onDelayChanged: (Int) -> Unit
) {
    val pauseWhenUsingPhone = !settings.alwaysReplyMode
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Auto-Reply Rules (3 Core Switches)",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Switch 1: Master Auto-Reply ON / OFF
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "1. Auto-Reply Enabled",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (settings.autoReplyEnabled) {
                            "ON — Automatically replies to incoming messages (works with screen OFF)."
                        } else {
                            "OFF — Auto-reply is completely turned off."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.autoReplyEnabled,
                    onCheckedChange = onToggleAutoReply,
                    modifier = Modifier.testTag("core_autoreply_switch")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Switch 2: Pause When User is Online / Using Phone
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "2. Pause While Using Phone / Online",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (pauseWhenUsingPhone) {
                            "ON — Will NOT auto-reply while your phone is unlocked or in use. Replies only when phone is idle/screen OFF."
                        } else {
                            "OFF — Always Auto-Reply 24/7 even while you are scrolling or using the phone."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = pauseWhenUsingPhone,
                    onCheckedChange = { pause -> onToggleAlwaysReply(!pause) },
                    modifier = Modifier.testTag("always_reply_switch")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Switch 3: Skip App Currently Open by User
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "3. Skip Currently Open App",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (settings.skipActiveForegroundApp) {
                                "ON — If you are inside an app (e.g. WhatsApp), skips auto-reply there and replies only on other apps."
                            } else {
                                "OFF — Can still auto-reply for the app currently open on screen."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.skipActiveForegroundApp,
                        onCheckedChange = onToggleSkipActiveApp,
                        modifier = Modifier.testTag("skip_active_app_switch")
                    )
                }

                if (settings.skipActiveForegroundApp && !guardSnapshot.hasUsageStatsAccess) {
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = AmberFallback,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Usage Access to detect which app you are in")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Minimum natural delay 0-10s (message aggregation runs in parallel)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Minimum Natural Delay",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${settings.replyDelaySeconds} sec",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.replyDelaySeconds.toFloat(),
                    onValueChange = { onDelayChanged(it.roundToInt().coerceIn(0, 10)) },
                    valueRange = 0f..10f,
                    steps = 9,
                    modifier = Modifier.testTag("reply_delay_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                val fgLabel = guardSnapshot.foregroundPackage?.let { SupportedMessagingApps.labelFor(it) }
                Text(
                    text = if (guardSnapshot.isActivelyUsed) {
                        val openAppInfo = if (!fgLabel.isNullOrBlank()) " • Open app: $fgLabel" else ""
                        "Live Device State: Screen Active / Unlocked$openAppInfo"
                    } else {
                        "Live Device State: Idle / Screen Off (Ready to auto-reply)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun PermissionsReadinessCard(
    context: Context,
    guardSnapshot: DeviceGuardSnapshot,
    onRequestPostNotifications: () -> Unit,
    onRequestSmsPermissions: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "Background & Screen-Off Permissions",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            PermissionActionRow(
                icon = Icons.Filled.NotificationsActive,
                title = "Notification Listener Access",
                subtitle = "Reads incoming alerts from all social media, chat & SMS apps",
                granted = guardSnapshot.hasNotificationAccess,
                buttonLabel = if (guardSnapshot.hasNotificationAccess) "Granted" else "Enable",
                testTag = "perm_notification_listener_btn",
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )

            PermissionActionRow(
                icon = Icons.Filled.Sms,
                title = "Direct Carrier SMS Backup",
                subtitle = "Replies directly via SMS even if your SMS app hides notification quick-reply",
                granted = guardSnapshot.hasSmsPermission,
                buttonLabel = if (guardSnapshot.hasSmsPermission) "Granted" else "Allow",
                testTag = "perm_sms_backup_btn",
                onClick = onRequestSmsPermissions
            )

            PermissionActionRow(
                icon = Icons.Filled.BatteryChargingFull,
                title = "Battery Optimization OFF",
                subtitle = "Prevents OS from killing EchoPilot when screen is off",
                granted = guardSnapshot.isBatteryOptimizationIgnored,
                buttonLabel = if (guardSnapshot.isBatteryOptimizationIgnored) "Unrestricted" else "Allow",
                testTag = "perm_battery_opt_btn",
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }.onFailure {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )

            PermissionActionRow(
                icon = Icons.Filled.Visibility,
                title = "Usage Access (Active App & Scroll Guard)",
                subtitle = "Detects active foreground platform & scrolling automatically",
                granted = guardSnapshot.hasUsageStatsAccess,
                buttonLabel = if (guardSnapshot.hasUsageStatsAccess) "Granted" else "Grant",
                testTag = "perm_usage_stats_btn",
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                OutlinedButton(
                    onClick = onRequestPostNotifications,
                    modifier = Modifier.fillMaxWidth().testTag("perm_post_notifications_btn")
                ) {
                    Text("Request Foreground Notification Permission")
                }
            }
        }
    }
}

@Composable
private fun PermissionActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) EmeraldSignal else AmberFallback,
                modifier = Modifier.size(22.dp)
            )
            Column {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Button(
            onClick = onClick,
            modifier = Modifier.testTag(testTag),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (granted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
                contentColor = if (granted) EmeraldSignal else MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(text = buttonLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplySandboxCard(
    sandboxState: SandboxState,
    onSimulateReply: (String, String, String, Uri?, Boolean, String) -> Unit
) {
    var senderName by remember { mutableStateOf("Rafi") }
    var selectedPkg by remember { mutableStateOf(SupportedMessagingApps.ALL.first().packageName) }
    var messageInput by remember { mutableStateOf("Ki obostha bro? Aaj bikele adda dibi naki?") }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var attachedImageUri by remember { mutableStateOf<Uri?>(null) }
    var isGroupMode by remember { mutableStateOf(false) }
    var groupNameInput by remember { mutableStateOf("Friends Adda") }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        attachedImageUri = uri
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Test AI Reply & Vision/Text Router",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Text messages route to Text Free models; attaching an image auto-routes across ALL providers' Vision models.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Simulate Group Chat Topic Mode",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = isGroupMode,
                    onCheckedChange = { isGroupMode = it },
                    modifier = Modifier.testTag("sandbox_group_mode_switch")
                )
            }

            if (isGroupMode) {
                OutlinedTextField(
                    value = groupNameInput,
                    onValueChange = { groupNameInput = it },
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sandbox_group_name_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = senderName,
                    onValueChange = { senderName = it },
                    label = { Text("Sender") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("sandbox_sender_input")
                )
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { dropdownExpanded = it },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = SupportedMessagingApps.labelFor(selectedPkg),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("App") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        SupportedMessagingApps.ALL.forEach { app ->
                            DropdownMenuItem(
                                text = { Text(app.label) },
                                onClick = {
                                    selectedPkg = app.packageName
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = messageInput,
                onValueChange = { messageInput = it },
                label = { Text(if (isGroupMode) "Group Messages (e.g. Rafi: Kothay shobai?)" else "Incoming Message / Image Caption") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("sandbox_message_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        imagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("sandbox_attach_image_btn")
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (attachedImageUri != null) "Image Attached (Vision Mode)" else "Attach Image (Test Vision)")
                }
                if (attachedImageUri != null) {
                    OutlinedButton(
                        onClick = { attachedImageUri = null },
                        modifier = Modifier.testTag("sandbox_clear_image_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove image", modifier = Modifier.size(18.dp))
                    }
                }
            }

            Button(
                onClick = {
                    val formattedIncoming = if (isGroupMode && !messageInput.contains(":")) {
                        "${senderName.ifBlank { "Friend" }}: $messageInput"
                    } else {
                        messageInput
                    }
                    onSimulateReply(senderName, selectedPkg, formattedIncoming, attachedImageUri, isGroupMode, groupNameInput)
                },
                enabled = sandboxState !is SandboxState.Loading && (messageInput.isNotBlank() || attachedImageUri != null),
                modifier = Modifier.fillMaxWidth().testTag("sandbox_simulate_btn")
            ) {
                if (sandboxState is SandboxState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running AI Fallback Chain...")
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (attachedImageUri != null) "Simulate Vision Auto-Reply" else if (isGroupMode) "Simulate Group Reply" else "Simulate Text Auto-Reply")
                }
            }

            AnimatedVisibility(visible = sandboxState is SandboxState.Success || sandboxState is SandboxState.Error) {
                when (sandboxState) {
                    is SandboxState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = EmeraldSignal.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.4f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Reply: ${sandboxState.result.replyText}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "[${sandboxState.result.modality.name}] ${sandboxState.result.providerName} (${sandboxState.result.modelUsed}) • ${sandboxState.result.latencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSignal
                                )
                                if (sandboxState.result.fallbackTrace.isNotBlank()) {
                                    Text(
                                        text = "Trace: ${sandboxState.result.fallbackTrace}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    is SandboxState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CoralAlert.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Warning, contentDescription = null, tint = CoralAlert)
                                Text(
                                    text = sandboxState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CoralAlert
                                )
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}
