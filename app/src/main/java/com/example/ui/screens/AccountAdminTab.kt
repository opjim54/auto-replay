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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.IconButton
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
import com.example.data.local.PushNotificationAuditEntity
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.service.BroadcastNotificationBanner
import com.example.ui.components.SectionCard
import com.example.ui.components.StatTile
import com.example.ui.components.StatusPill
import com.example.ui.i18n.tr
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountAdminTab(
    settings: EchoSettings,
    stats: AdminStats,
    backupBusy: Boolean,
    adminBroadcastBanner: String?,
    pushHistory: List<BroadcastNotificationBanner>,
    pushAuditHistory: List<PushNotificationAuditEntity>,
    onLogoutAccount: () -> Unit,
    onConnectDrive: () -> Unit,
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onUnlockAdmin: (String) -> Boolean,
    onLockAdmin: () -> Unit,
    onUpdateAdminKey: (String) -> Unit,
    onBroadcastNotification: (String, String, String) -> Unit,
    onDeletePushNotification: (Long) -> Unit,
    onDismissBroadcastBanner: () -> Unit,
    onSetAppLanguage: (String) -> Unit,
    onSetUpdateCheckUrl: (String) -> Unit,
    onSetDefaultUpdateApkUrl: (String) -> Unit,
    onUpdateTutorialVideo: (String, String) -> Unit = { _, _ -> },
    onOpenHowToUse: () -> Unit = {},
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
                        TextButton(onClick = onDismissBroadcastBanner) { Text(tr("OK", "ঠিক আছে")) }
                    }
                }
            }

            ProfileHeroCard(settings = settings, onLogout = onLogoutAccount)

            PremiumAccessSection()

            SectionCard(
                title = tr("How to Use App (A to Z Guide)", "অ্যাপ ব্যবহারের নিয়ম (A to Z গাইড)"),
                icon = Icons.AutoMirrored.Filled.MenuBook,
                subtitle = tr("Full instructions for every tab, AI character, memory & backup", "প্রতিটি ট্যাব, AI ক্যারেক্টার, মেমোরি ও ব্যাকআপের সম্পূর্ণ নির্দেশিকা"),
                accent = ElectricCyan
            ) {
                OutlinedButton(
                    onClick = onOpenHowToUse,
                    modifier = Modifier.fillMaxWidth().testTag("account_open_how_to_use_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Open How to Use Section", "ব্যবহারবিধি সেকশন খুলুন"))
                }
            }

            SectionCard(
                title = tr("Google Drive Account & Backup", "Google Drive অ্যাকাউন্ট ও ব্যাকআপ"),
                icon = if (settings.driveConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                subtitle = if (settings.driveConnected) {
                    tr("Connected: ${settings.driveAccountEmail.ifBlank { "Google Account" }}", "সংযুক্ত: ${settings.driveAccountEmail.ifBlank { "Google অ্যাকাউন্ট" }}")
                } else {
                    tr("Auto-backup & cross-device restore", "অটো-ব্যাকআপ ও নতুন ফোনে রিস্টোর")
                },
                accent = if (settings.driveConnected) EmeraldSignal else ElectricCyan
            ) {
                if (settings.driveConnected) {
                    val neverTxt = tr("Never", "কখনোই না")
                    val lastB = if (settings.lastBackupAt > 0) {
                        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(settings.lastBackupAt))
                    } else neverTxt
                    val lastR = if (settings.lastRestoreAt > 0) {
                        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(settings.lastRestoreAt))
                    } else neverTxt
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusPill(tr("Connected", "সংযুক্ত"), EmeraldSignal)
                        StatusPill(
                            if (settings.pendingBackup) tr("Sync pending", "সিঙ্ক বাকি") else tr("Synced", "সিঙ্ক হয়েছে"),
                            if (settings.pendingBackup) AmberFallback else EmeraldSignal
                        )
                    }
                    BackupProgressIndicator()
                    if (settings.lastBackupStatus.isNotBlank()) {
                        Text(settings.lastBackupStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        tr("Last backup: $lastB • Last restore: $lastR", "সর্বশেষ ব্যাকআপ: $lastB • সর্বশেষ রিস্টোর: $lastR"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = onBackupNow, enabled = !backupBusy, modifier = Modifier.testTag("settings_backup_now_button")) {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Backup Now", "এখনই ব্যাকআপ"))
                        }
                        OutlinedButton(onClick = onRestoreFromDrive, enabled = !backupBusy, modifier = Modifier.testTag("settings_restore_drive_button")) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Restore Data", "ডাটা রিস্টোর"))
                        }
                        OutlinedButton(onClick = onConnectDrive, enabled = !backupBusy) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Change", "পরিবর্তন"))
                        }
                        TextButton(onClick = onDisconnectDrive, enabled = !backupBusy) {
                            Text(tr("Disconnect", "বিচ্ছিন্ন করুন"), color = CoralAlert)
                        }
                    }
                } else {
                    Text(
                        tr(
                            "Connect your Google Drive account to back up all settings, profiles, group members, and memories automatically.",
                            "সব সেটিংস, প্রোফাইল, গ্রুপ মেম্বার ও মেমোরি অটো ব্যাকআপ রাখতে Google Drive যুক্ত করুন।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onConnectDrive,
                        enabled = !backupBusy,
                        modifier = Modifier.fillMaxWidth().testTag("settings_connect_drive_button")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Connect Google Drive Account", "Google Drive অ্যাকাউন্ট যুক্ত করুন"))
                    }
                    Text(
                        tr(
                            "If Google shows Error 403, add your Gmail as a Test User in Google Cloud Console (or use Offline JSON Backup in Memory → Backup).",
                            "Error 403 দেখালে Google Cloud Console-এর Test Users-এ আপনার Gmail যোগ করুন (অথবা Memory → Backup থেকে অফলাইন JSON ব্যাকআপ নিন)।"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberFallback
                    )
                }
            }

            SectionCard(
                title = tr("App Language / অ্যাপ ভাষা", "অ্যাপ ভাষা / App Language"),
                icon = Icons.Filled.Translate,
                subtitle = tr("Switch app language between English and Bangla (বাংলা)", "অ্যাপের ভাষা English এবং বাংলা-র মধ্যে পরিবর্তন করুন")
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSetAppLanguage("en") },
                        colors = ButtonDefaults.buttonColors(containerColor = if (settings.appLanguage == "en") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("English", color = if (settings.appLanguage == "en") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = { onSetAppLanguage("bn") },
                        colors = ButtonDefaults.buttonColors(containerColor = if (settings.appLanguage == "bn") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("বাংলা (Bangla)", color = if (settings.appLanguage == "bn") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // ---- Security & access ----
            SectionCard(
                title = tr("Security & System Access", "সিকিউরিটি ও সিস্টেম অ্যাক্সেস"),
                icon = if (settings.isAdminMode) Icons.Filled.AdminPanelSettings else Icons.Filled.Security,
                subtitle = if (settings.isAdminMode) tr("Authorized administrator session", "অনুমোদিত অ্যাডমিন সেশন") else tr("Restricted access settings", "সীমিত অ্যাক্সেস সেটিংস"),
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
                            Text(tr(" Lock", " লক"))
                        }
                    }
                }
            ) {
                AnimatedVisibility(visible = showSecurityUnlock && !settings.isAdminMode) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = adminKeyInput,
                            onValueChange = { adminKeyInput = it; adminKeyError = false },
                            label = { Text(tr("Access Key", "অ্যাক্সেস কী")) },
                            leadingIcon = { Icon(Icons.Filled.VpnKey, contentDescription = null) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            isError = adminKeyError,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().testTag("admin_key_input")
                        )
                        if (adminKeyError) Text(tr("Access denied. Invalid key.", "অ্যাক্সেস ব্যর্থ। ভুল কী।"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
                            Text(tr("Verify Access", "অ্যাক্সেস যাচাই"))
                        }
                    }
                }
                if (!settings.isAdminMode && !showSecurityUnlock) {
                    Text(tr("Administrator tools are locked.", "অ্যাডমিনিস্ট্রেটর টুলস লক করা আছে।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    pushAuditHistory = pushAuditHistory,
                    newAdminKey = newAdminKeyInput,
                    onNewAdminKey = { newAdminKeyInput = it },
                    onSaveAdminKey = { onUpdateAdminKey(newAdminKeyInput); newAdminKeyInput = "" },
                    onSetUpdateCheckUrl = onSetUpdateCheckUrl,
                    onSetDefaultUpdateApkUrl = onSetDefaultUpdateApkUrl,
                    onUpdateTutorialVideo = onUpdateTutorialVideo
                )
            }

            if (pushHistory.isNotEmpty()) {
                SectionCard(
                    title = tr("Active Announcements (${pushHistory.size})", "সক্রিয় ঘোষণা (${pushHistory.size})"),
                    icon = Icons.Filled.NotificationsActive,
                    subtitle = tr("Automatically deleted after 24 hours", "২৪ ঘণ্টা পর অটোমেটিক মুছে যাবে")
                ) {
                    pushHistory.take(10).forEach { item ->
                        val remMs = (item.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        val remH = remMs / (60 * 60 * 1000L)
                        val remM = (remMs % (60 * 60 * 1000L)) / (60 * 1000L)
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(item.timestampMs))} • Auto-deletes in ${remH}h ${remM}m",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (settings.isAdminMode) {
                                        IconButton(
                                            onClick = { onDeletePushNotification(item.id) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete push notification", tint = CoralAlert)
                                        }
                                    }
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
    val name = settings.accountName.ifBlank { "JimPilot Member" }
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
                        Text(settings.accountEmail.ifBlank { tr("Signed in", "সাইন ইন করা") }, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Badges are independent: Premium (from an access key) never implies Admin.
                        if (settings.premiumBadge) StatusPill(tr("★ PREMIUM", "★ প্রিমিয়াম"), Color(0xFFFFD54F))
                        if (settings.isAdminMode || settings.cloudAdmin) StatusPill(tr("ADMIN", "অ্যাডমিন"), Color(0xFFFF8A80))
                        if (!settings.premiumBadge && !settings.isAdminMode && !settings.cloudAdmin) StatusPill(tr("MEMBER", "মেম্বার"), EmeraldSignal)
                    }
                }
                Text(
                    when {
                        settings.isAdminMode -> tr("Local admin tools are unlocked on this device.", "এই ডিভাইসে লোকাল অ্যাডমিন টুলস চালু।")
                        settings.premiumBadge -> tr("Premium AI providers are connected securely through the server.", "প্রিমিয়াম AI প্রোভাইডার সার্ভারের মাধ্যমে নিরাপদে যুক্ত।")
                        else -> tr("Add your own API keys in Control → AI Engine, or activate Premium with an access key below.", "Control → AI Engine-এ নিজের API Key দিন, অথবা নিচে অ্যাক্সেস কী দিয়ে প্রিমিয়াম চালু করুন।")
                    },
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
                    Text(tr("Sign Out", "সাইন আউট"))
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
    pushAuditHistory: List<PushNotificationAuditEntity>,
    newAdminKey: String,
    onNewAdminKey: (String) -> Unit,
    onSaveAdminKey: () -> Unit,
    onSetUpdateCheckUrl: (String) -> Unit,
    onSetDefaultUpdateApkUrl: (String) -> Unit,
    onUpdateTutorialVideo: (String, String) -> Unit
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

    var tutorialTitleInput by remember(settings.tutorialVideoTitle) { mutableStateOf(settings.tutorialVideoTitle) }
    var tutorialUrlInput by remember(settings.tutorialVideoUrl) { mutableStateOf(settings.tutorialVideoUrl) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Text(tr("Admin Control Center", "অ্যাডমিন কন্ট্রোল সেন্টার"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(tr("Users", "ইউজার"), settings.registeredUserCount.toString(), ElectricCyan, Modifier.weight(1f), Icons.Filled.Group)
            StatTile(tr("Sent 24h", "প্রেরিত ২৪ঘ"), sent.toString(), EmeraldSignal, Modifier.weight(1f), Icons.Filled.Send)
            StatTile(tr("Failed 24h", "ব্যর্থ ২৪ঘ"), failed.toString(), CoralAlert, Modifier.weight(1f), Icons.Filled.ErrorOutline)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(tr("Success", "সাফল্য"), successRate, EmeraldSignal, Modifier.weight(1f), Icons.Filled.Insights)
            StatTile(tr("Avg AI", "গড় সময়"), avgLatency, AmberFallback, Modifier.weight(1f), Icons.Filled.Schedule)
            StatTile(tr("Skipped", "বাদ"), skipped.toString(), AmberFallback, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(tr("Memories", "মেমোরি"), stats.savedMemoryCount.toString(), EmeraldSignal, Modifier.weight(1f), Icons.Filled.Psychology)
            StatTile(tr("Chats", "চ্যাট"), stats.chatCount.toString(), ElectricCyan, Modifier.weight(1f))
            StatTile(tr("Queue", "কিউ"), stats.pendingCount.toString(), if (stats.pendingCount > 0) AmberFallback else EmeraldSignal, Modifier.weight(1f))
        }

        SectionCard(title = tr("System health", "সিস্টেম হেলথ"), icon = Icons.Filled.MonitorHeart, accent = EmeraldSignal) {
            HealthRow(tr("Notification listener", "নোটিফিকেশন লিসেনার"), if (stats.listenerConnected) tr("Connected", "সংযুক্ত") else tr("Disconnected", "বিচ্ছিন্ন"), stats.listenerConnected)
            HealthRow(tr("Master auto-reply", "মাস্টার অটো-রিপ্লাই"), if (settings.autoReplyEnabled) tr("ON", "চালু") else tr("OFF", "বন্ধ"), settings.autoReplyEnabled)
            HealthRow(tr("AI data-sharing consent", "AI ডেটা শেয়ারিং সম্মতি"), if (settings.privacyConsentAccepted) tr("Accepted", "গৃহীত") else tr("Missing", "অনুপস্থিত"), settings.privacyConsentAccepted)
            HealthRow(tr("Free-only routing", "ফ্রি-অনলি রাউটিং"), if (settings.freeModelsOnly) tr("Strict", "কঠোর") else tr("Paid allowed", "পেইড অনুমোদিত"), settings.freeModelsOnly)
            HealthRow(tr("Google Drive backup", "Google Drive ব্যাকআপ"), if (settings.driveConnected) (if (settings.pendingBackup) tr("Pending", "অপেক্ষমাণ") else tr("Synced", "সিঙ্কড")) else tr("Not connected", "সংযুক্ত নয়"), settings.driveConnected && !settings.pendingBackup)
            HealthRow(tr("Active engine", "সক্রিয় ইঞ্জিন"), "${settings.activeProviderName} • ${settings.activeModelName}", true)
        }

        SectionCard(title = tr("Providers ($activeProviders active)", "প্রোভাইডারস ($activeProviders টি সক্রিয়)"), icon = Icons.Filled.Hub, accent = ElectricCyan) {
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
                            "${p.allConfiguredKeys().size} ${tr("key(s)", "কী")} • ${if (p.lastLatencyMs > 0) "${p.lastLatencyMs} ms" else tr("no latency yet", "লেটেন্সি নেই")}" +
                                if (p.lastError.isNotBlank()) " • ${p.lastError.take(50)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(if (p.isEnabled) p.lastStatus else tr("OFF", "বন্ধ"), color)
                }
            }
        }

        if (topFailures.isNotEmpty()) {
            SectionCard(title = tr("Top failure causes", "প্রধান ব্যর্থতার কারণ"), icon = Icons.Filled.ErrorOutline, accent = CoralAlert) {
                topFailures.forEach { (cat, count) ->
                    val label = ErrorCategory.entries.firstOrNull { it.name == cat }?.label ?: cat
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        StatusPill("$count", CoralAlert)
                    }
                }
            }
        }

        SectionCard(
            title = tr("Tutorial Video Management", "টিউটোরিয়াল ভিডিও ম্যানেজমেন্ট"),
            icon = Icons.Filled.PlayArrow,
            accent = ElectricCyan,
            subtitle = tr("Publish a YouTube tutorial video that appears automatically in the How-to-Use section of all app users.", "সকল ইউজারের How-to-Use সেকশনে স্বয়ংক্রিয়ভাবে প্রদর্শনের জন্য একটি ইউটিউব টিউটোরিয়াল ভিডিও প্রকাশ করুন।")
        ) {
            OutlinedTextField(
                value = tutorialTitleInput,
                onValueChange = { tutorialTitleInput = it },
                label = { Text(tr("Video Title (e.g. JimPilot Full Setup Guide)", "ভিডিওর শিরোনাম (যেমন: JimPilot ফুল সেটআপ গাইড)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("admin_tutorial_title_input")
            )
            OutlinedTextField(
                value = tutorialUrlInput,
                onValueChange = { tutorialUrlInput = it },
                label = { Text(tr("YouTube Video URL or Link", "ইউটিউব ভিডিও URL বা লিংক")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("admin_tutorial_url_input")
            )
            Button(
                onClick = { onUpdateTutorialVideo(tutorialTitleInput, tutorialUrlInput) },
                modifier = Modifier.fillMaxWidth().testTag("admin_save_tutorial_btn")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Publish Tutorial Video for All Users", "সকলের জন্য টিউটোরিয়াল ভিডিও পাবলিশ করুন"))
            }
        }

        SectionCard(
            title = tr("Push notification broadcast", "পুশ নোটিফিকেশন ব্রডকাস্ট"),
            icon = Icons.Filled.Campaign,
            accent = MaterialTheme.colorScheme.tertiary,
            subtitle = tr("High-priority banner + sound on the louder of Media/Alarm. Kept for 24 hours, then automatically deleted.", "উচ্চ-অগ্রাধিকারের ব্যানার ও সাউন্ড। ২৪ ঘণ্টা পর অটোমেটিক মুছে যায়।")
        ) {
            OutlinedTextField(broadcastTitle, onBroadcastTitle, label = { Text(tr("Notification Title", "নোটিফিকেশনের শিরোনাম")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_title_input"))
            OutlinedTextField(broadcastBody, onBroadcastBody, label = { Text(tr("Notification Message", "নোটিফিকেশন মেসেজ")) }, minLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_body_input"))
            OutlinedTextField(broadcastUrl, onBroadcastUrl, label = { Text(tr("Redirect URL on Tap (optional)", "ট্যাপ করলে খোলার URL (ঐচ্ছিক)")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("broadcast_url_input"))
            Button(
                onClick = onSendBroadcast,
                enabled = broadcastTitle.isNotBlank() && broadcastBody.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth().testTag("send_broadcast_button")
            ) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Broadcast Push Notification", "পুশ নোটিফিকেশন পাঠান"))
            }
        }

        if (pushAuditHistory.isNotEmpty()) {
            var showAudit by remember { mutableStateOf(false) }
            SectionCard(
                title = tr("Push Delivery & Deletion History (${pushAuditHistory.size})", "পুশ ডেলিভারি ও মুছে ফেলার ইতিহাস (${pushAuditHistory.size})"),
                icon = Icons.Filled.History,
                subtitle = tr("Tracks every broadcast dispatch, 24h auto-expiration, and manual removal", "প্রতিটি ব্রডকাস্ট পাঠানো, ২৪ ঘণ্টা মেয়াদ ও মুছে ফেলার হিসাব রাখে"),
                trailing = {
                    IconButton(onClick = { showAudit = !showAudit }, modifier = Modifier.size(48.dp)) {
                        Icon(if (showAudit) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = tr("Toggle push audit history", "পুশ ইতিহাস দেখুন"))
                    }
                }
            ) {
                if (showAudit) {
                    pushAuditHistory.take(15).forEach { entry ->
                        val color = when (entry.action) {
                            "SENT" -> EmeraldSignal
                            "EXPIRED_24H" -> AmberFallback
                            else -> CoralAlert
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(entry.eventAt))} • ${entry.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(entry.action, color)
                        }
                    }
                } else {
                    val sentCount = pushAuditHistory.count { it.action == "SENT" }
                    val expiredCount = pushAuditHistory.count { it.action == "EXPIRED_24H" }
                    Text(
                        tr(
                            "Recorded $sentCount delivered, $expiredCount auto-deleted after 24h. Tap arrow to inspect.",
                            "${sentCount}টি পাঠানো হয়েছে, ${expiredCount}টি ২৪ ঘণ্টা পর অটো-মুছে গেছে। বিস্তারিত দেখতে তীরে ট্যাপ করুন।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        SectionCard(title = tr("In-App Update URLs", "ইন-অ্যাপ আপডেট URL"), icon = Icons.Filled.Settings, subtitle = tr("Dynamically update version check JSON URL and APK download URL", "ভার্সন চেক JSON URL এবং APK ডাউনলোড URL পরিবর্তন করুন")) {
            var checkUrl by remember(settings.updateCheckUrl) { mutableStateOf(settings.updateCheckUrl) }
            var apkUrl by remember(settings.defaultUpdateApkUrl) { mutableStateOf(settings.defaultUpdateApkUrl) }
            OutlinedTextField(
                value = checkUrl,
                onValueChange = { checkUrl = it },
                label = { Text(tr("Version Check URL", "ভার্সন চেক URL")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = apkUrl,
                onValueChange = { apkUrl = it },
                label = { Text(tr("Default APK Download URL", "ডিফল্ট APK ডাউনলোড URL")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    onSetUpdateCheckUrl(checkUrl)
                    onSetDefaultUpdateApkUrl(apkUrl)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(tr("Save Update URLs", "আপডেট URL সেভ করুন"))
            }
        }

        SectionCard(title = tr("Admin access key", "অ্যাডমিন অ্যাক্সেস কী"), icon = Icons.Filled.VpnKey, accent = AmberFallback, subtitle = tr("Stored only as a salted SHA-256 hash", "শুধুমাত্র সল্টেড SHA-256 হ্যাশ হিসেবে সংরক্ষিত থাকে")) {
            OutlinedTextField(
                value = newAdminKey,
                onValueChange = onNewAdminKey,
                label = { Text(tr("Enter New Secret Key", "নতুন সিক্রেট কী লিখুন")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("new_admin_key_input")
            )
            OutlinedButton(onClick = onSaveAdminKey, enabled = newAdminKey.trim().length >= 3,
                modifier = Modifier.fillMaxWidth().testTag("save_admin_key_button")) {
                Text(tr("Update Admin Key", "অ্যাডমিন কী আপডেট করুন"))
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
