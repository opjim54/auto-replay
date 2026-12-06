package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ErrorCategory
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.service.BroadcastNotificationBanner
import com.example.ui.components.SectionCard
import com.example.ui.components.StatTile
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Live numbers shown in the Admin Control Center. */
data class AdminStats(
    val logs: List<ReplyLogEntity>,
    val providers: List<AiProviderConfigEntity>,
    val savedMemoryCount: Int,
    val chatCount: Int,
    val profileCount: Int,
    val pendingCount: Int,
    val listenerConnected: Boolean
)

@Composable
fun AccountAdminTab(
    settings: EchoSettings,
    stats: AdminStats,
    adminBroadcastBanner: String?,
    pushHistory: List<BroadcastNotificationBanner>,
    onLogoutAccount: () -> Unit,
    onUnlockAdmin: (String) -> Boolean,
    onLockAdmin: () -> Unit,
    onUpdateAdminKey: (String) -> Unit,
    onBroadcastNotification: (String, String, String) -> Unit,
    onDismissBroadcastBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showSecurityUnlock by remember { mutableStateOf(false) }
    var adminKeyInput by remember { mutableStateOf("") }
    var adminKeyError by remember { mutableStateOf(false) }
    var newAdminKeyInput by remember { mutableStateOf("") }
    var broadcastTitle by remember { mutableStateOf("") }
    var broadcastBody by remember { mutableStateOf("") }
    var broadcastUrl by remember { mutableStateOf("") }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!adminBroadcastBanner.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(adminBroadcastBanner, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismissBroadcastBanner) { Text("OK") }
                    }
                }
            }

            ProfileHeroCard(settings = settings, onLogout = onLogoutAccount)

            // ---- Security & access ----
            SectionCard(
                title = "Security & System Access",
                icon = if (settings.isAdminMode) Icons.Filled.AdminPanelSettings else Icons.Filled.Security,
                subtitle = if (settings.isAdminMode) "Authorized administrator session" else "Restricted access settings",
                accent = if (settings.isAdminMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                trailing = {
                    if (!settings.isAdminMode) {
                        Icon(
                            if (showSecurityUnlock) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = "Toggle security access",
                            modifier = Modifier.clickable { showSecurityUnlock = !showSecurityUnlock }.testTag("secret_admin_toggle")
                        )
                    } else {
                        OutlinedButton(onClick = onLockAdmin, modifier = Modifier.testTag("lock_admin_button")) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Lock")
                        }
                    }
                }
            ) {
                AnimatedVisibility(visible = showSecurityUnlock && !settings.isAdminMode) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = adminKeyInput,
                            onValueChange = { adminKeyInput = it; adminKeyError = false },
                            label = { Text("Access Key") },
                            leadingIcon = { Icon(Icons.Filled.VpnKey, contentDescription = null) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            isError = adminKeyError,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().testTag("admin_key_input")
                        )
                        if (adminKeyError) Text("Access denied. Invalid key.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = {
                                if (onUnlockAdmin(adminKeyInput)) {
                                    adminKeyInput = ""
                                    showSecurityUnlock = false
                                } else adminKeyError = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("unlock_admin_button")
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify Access")
                        }
                    }
                }
                if (!settings.isAdminMode && !showSecurityUnlock) {
                    Text("Administrator tools are locked.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (settings.isAdminMode) {
                AdminControlCenter(
                    settings = settings,
                    stats = stats,
                    broadcastTitle = broadcastTitle,
                    broadcastBody = broadcastBody,
                    broadcastUrl = broadcastUrl,
                    onBroadcastTitle = { broadcastTitle = it },
                    onBroadcastBody = { broadcastBody = it },
                    onBroadcastUrl = { broadcastUrl = it },
                    onSendBroadcast = {
                        onBroadcastNotification(broadcastTitle, broadcastBody, broadcastUrl)
                        broadcastTitle = ""; broadcastBody = ""; broadcastUrl = ""
                    },
                    newAdminKey = newAdminKeyInput,
                    onNewAdminKey = { newAdminKeyInput = it },
                    onSaveAdminKey = { onUpdateAdminKey(newAdminKeyInput); newAdminKeyInput = "" }
                )
            }

            if (pushHistory.isNotEmpty()) {
                SectionCard(title = "Recent Announcements (${pushHistory.size})", icon = Icons.Filled.NotificationsActive) {
                    pushHistory.take(5).forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = item.url.isNotBlank()) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                                }
                            }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text(SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(item.timestampMs)), style = MaterialTheme.typography.labelSmall)
                                }
                                Text(item.body, style = MaterialTheme.typography.bodyMedium)
                                if (item.url.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                        Text(item.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ProfileHeroCard(settings: EchoSettings, onLogout: () -> Unit) {
    val name = settings.accountName.ifBlank { "EchoPilot Member" }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        if (settings.isAdminMode) listOf(Color(0xFF4A148C), Color(0xFF00838F)) else listOf(Color(0xFF004D5A), Color(0xFF1B2434))
                    )
                )
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier.size(56.dp).background(Color.White.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                        Text(settings.accountEmail.ifBlank { "Signed in" }, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                    }
                    StatusPill(if (settings.isAdminMode) "ADMIN" else "MEMBER", if (settings.isAdminMode) Color(0xFFFFD54F) else EmeraldSignal)
                }
                Text(
                    if (settings.isAdminMode) "Admin access is unlocked. Default AI providers are auto-connected."
                    else "Configure your own API keys in Control → AI Engine to enable auto-replies.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f)
                )
                OutlinedButton(
                    onClick = onLogout,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().testTag("logout_account_button")
                ) {
                    Icon(Icons.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out")
                }
            }
        }
    }
}

@Composable
private fun AdminControlCenter(
    settings: EchoSettings,
    stats: AdminStats,
    broadcastTitle: String,
    broadcastBody: String,
    broadcastUrl: String,
    onBroadcastTitle: (String) -> Unit,
    onBroadcastBody: (String) -> Unit,
    onBroadcastUrl: (String) -> Unit,
    onSendBroadcast: () -> Unit,
    newAdminKey: String,
    onNewAdminKey: (String) -> Unit,
    onSaveAdminKey: () -> Unit
) {
    val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    val recent = stats.logs.filter { it.timestamp >= dayAgo }
    val sent = recent.count { it.status == ReplyStatus.SENT.name }
    val failed = recent.count { it.status == ReplyStatus.FAILED.name }
    val skipped = recent.count { it.status.startsWith("SKIPPED") }
    val successRate = if (sent + failed == 0) "—" else "${(sent * 100) / (sent + failed)}%"
    val avgLatency = recent.filter { it.latencyMs > 0 }.map { it.latencyMs }.average().let { if (it.isNaN()) "—" else "${it.toLong()} ms" }
    val activeProviders = stats.providers.count { it.isEnabled }
    val topFailures = stats.logs.filter { it.status == ReplyStatus.FAILED.name || it.status == ReplyStatus.PENDING.name }
        .groupBy { it.errorCategory.ifBlank { "UNKNOWN" } }
        .mapValues { it.value.size }
        .entries.sortedByDescending { it.value }.take(4)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Text("Admin Control Center", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Users", settings.registeredUserCount.toString(), ElectricCyan, Modifier.weight(1f), Icons.Filled.Group)
            StatTile("Sent 24h", sent.toString(), EmeraldSignal, Modifier.weight(1f), Icons.Filled.Send)
            StatTile("Failed 24h", failed.toString(), CoralAlert, Modifier.weight(1f), Icons.Filled.ErrorOutline)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Success", successRate, EmeraldSignal, Modifier.weight(1f), Icons.Filled.Insights)
            StatTile("Avg AI", avgLatency, AmberFallback, Modifier.weight(1f), Icons.Filled.Schedule)
            StatTile("Skipped", skipped.toString(), AmberFallback, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Memories", stats.savedMemoryCount.toString(), EmeraldSignal, Modifier.weight(1f), Icons.Filled.Psychology)
            StatTile("Chats", stats.chatCount.toString(), ElectricCyan, Modifier.weight(1f))
            StatTile("Queue", stats.pendingCount.toString(), if (stats.pendingCount > 0) AmberFallback else EmeraldSignal, Modifier.weight(1f))
        }

        SectionCard(title = "System health", icon = Icons.Filled.MonitorHeart, accent = EmeraldSignal) {
            HealthRow("Notification listener", if (stats.listenerConnected) "Connected" else "Disconnected", stats.listenerConnected)
            HealthRow("Master auto-reply", if (settings.autoReplyEnabled) "ON" else "OFF", settings.autoReplyEnabled)
            HealthRow("AI data-sharing consent", if (settings.privacyConsentAccepted) "Accepted" else "Missing", settings.privacyConsentAccepted)
            HealthRow("Free-only routing", if (settings.freeModelsOnly) "Strict" else "Paid allowed", settings.freeModelsOnly)
            HealthRow("Google Drive backup", if (settings.driveConnected) (if (settings.pendingBackup) "Pending" else "Synced") else "Not connected", settings.driveConnected && !settings.pendingBackup)
            HealthRow("Active engine", "${settings.activeProviderName} • ${settings.activeModelName}", true)
        }

        SectionCard(title = "Providers ($activeProviders active)", icon = Icons.Filled.Hub, accent = ElectricCyan) {
            stats.providers.forEach { p ->
                val color = when (p.lastStatus) {
                    "ACTIVE", "READY" -> EmeraldSignal
                    "RATE_LIMITED" -> AmberFallback
                    "NEEDS_KEY" -> MaterialTheme.colorScheme.outline
                    else -> CoralAlert
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "${p.allConfiguredKeys().size} key(s) • ${if (p.lastLatencyMs > 0) "${p.lastLatencyMs} ms" else "no latency yet"}" +
                                if (p.lastError.isNotBlank()) " • ${p.lastError.take(50)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(if (p.isEnabled) p.lastStatus else "OFF", color)
                }
            }
        }

        if (topFailures.isNotEmpty()) {
            SectionCard(title = "Top failure causes", icon = Icons.Filled.ErrorOutline, accent = CoralAlert) {
                topFailures.forEach { (cat, count) ->
                    val label = ErrorCategory.entries.firstOrNull { it.name == cat }?.label ?: cat
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        StatusPill("$count", CoralAlert)
                    }
                }
            }
        }

        SectionCard(title = "Push notification broadcast", icon = Icons.Filled.Campaign, accent = MaterialTheme.colorScheme.tertiary,
            subtitle = "High-priority banner + sound on the louder of Media/Alarm. Tap opens the URL.") {
            OutlinedTextField(broadcastTitle, onBroadcastTitle, label = { Text("Notification Title") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_title_input"))
            OutlinedTextField(broadcastBody, onBroadcastBody, label = { Text("Notification Message") }, minLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_body_input"))
            OutlinedTextField(broadcastUrl, onBroadcastUrl, label = { Text("Redirect URL on Tap (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_url_input"))
            Button(
                onClick = onSendBroadcast,
                enabled = broadcastTitle.isNotBlank() && broadcastBody.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth().testTag("send_broadcast_button")
            ) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Broadcast Push Notification")
            }
        }

        SectionCard(title = "Admin access key", icon = Icons.Filled.VpnKey, accent = AmberFallback, subtitle = "Stored only as a salted SHA-256 hash") {
            OutlinedTextField(
                value = newAdminKey,
                onValueChange = onNewAdminKey,
                label = { Text("Enter New Secret Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("new_admin_key_input")
            )
            OutlinedButton(onClick = onSaveAdminKey, enabled = newAdminKey.trim().length >= 3,
                modifier = Modifier.fillMaxWidth().testTag("save_admin_key_button")) {
                Text("Update Admin Key")
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun HealthRow(label: String, value: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        StatusPill(value.take(40), if (ok) EmeraldSignal else AmberFallback)
    }
}
