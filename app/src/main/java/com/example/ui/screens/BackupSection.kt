package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.collectAsState
import com.example.backup.BackupProgressBus
import com.example.backup.BackupStage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.ui.EchoPilotViewModel
import com.example.ui.components.SectionCard
import com.example.ui.components.SettingSwitchRow
import com.example.ui.components.StatusPill
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSection(
    settings: EchoSettings,
    busy: Boolean,
    onConnectDrive: () -> Unit,
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onSetAutoRestoreOnConnect: (Boolean) -> Unit,
    onSetPassphrase: (String) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val isBn = LocalIsBn.current
    var passphrase by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionCard(
            title = tr("Google Drive backup", "Google Drive ব্যাকআপ"),
            icon = if (settings.driveConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
            subtitle = tr("Hidden appDataFolder • single app_backup.json", "লুকানো appDataFolder • একক app_backup.json"),
            accent = if (settings.driveConnected) EmeraldSignal else ElectricCyan,
            trailing = { if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp) }
        ) {
            if (settings.driveConnected) {
                Text(
                    tr(
                        "Connected Gmail: ${settings.driveAccountEmail.ifBlank { "Google Account" }}",
                        "সংযুক্ত Gmail: ${settings.driveAccountEmail.ifBlank { "Google অ্যাকাউন্ট" }}"
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusPill(tr("Connected", "সংযুক্ত"), EmeraldSignal)
                    if (settings.pendingBackup) {
                        StatusPill(tr("Backup pending", "ব্যাকআপ বাকি"), AmberFallback)
                    } else {
                        StatusPill(tr("Synced", "সিঙ্ক হয়েছে"), EmeraldSignal)
                    }
                    if (!settings.hasBackupPassphrase) {
                        StatusPill(tr("API keys not included", "API Key যুক্ত নেই"), AmberFallback)
                    }
                }
                BackupProgressIndicator()
                val neverText = tr("Never", "কখনোই না")
                val lastBackup = if (settings.lastBackupAt > 0) {
                    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(settings.lastBackupAt))
                } else neverText
                val lastRestore = if (settings.lastRestoreAt > 0) {
                    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(settings.lastRestoreAt))
                } else neverText
                Text(tr("Last backup: $lastBackup", "সর্বশেষ ব্যাকআপ: $lastBackup"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.lastBackupStatus.isNotBlank()) {
                    Text(settings.lastBackupStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(tr("Last restore: $lastRestore", "সর্বশেষ রিস্টোর: $lastRestore"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.lastRestoreStatus.isNotBlank()) {
                    Text(settings.lastRestoreStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingSwitchRow(
                    title = tr("Auto-restore on new device", "নতুন ডিভাইসে অটো-রিস্টোর"),
                    description = tr(
                        "Automatically restore unencrypted backups on fresh installs when Drive connects",
                        "নতুন ইনস্টলে Drive কানেক্ট হলে এনক্রিপ্টবিহীন ব্যাকআপ অটো-রিস্টোর করবে"
                    ),
                    checked = settings.autoRestoreOnConnect,
                    onCheckedChange = onSetAutoRestoreOnConnect
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onBackupNow, enabled = !busy, modifier = Modifier.testTag("backup_now_button")) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(tr(" Backup Now", " এখনই ব্যাকআপ"))
                    }
                    OutlinedButton(onClick = onRestoreFromDrive, enabled = !busy, modifier = Modifier.testTag("restore_drive_button")) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(tr(" Restore Data", " ডাটা রিস্টোর"))
                    }
                    OutlinedButton(onClick = onConnectDrive, enabled = !busy, modifier = Modifier.testTag("switch_drive_button")) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(tr(" Switch Account", " অ্যাকাউন্ট বদলান"))
                    }
                    TextButton(onClick = onDisconnectDrive, enabled = !busy, modifier = Modifier.testTag("disconnect_drive_button")) {
                        Text(tr("Disconnect", "বিচ্ছিন্ন করুন"), color = CoralAlert)
                    }
                }
            } else {
                Text(
                    tr(
                        "Backs up all settings, profiles, group members, memories, offline topics, scheduled SMS, and alarms automatically whenever you make changes. " +
                            "Offline changes queue cleanly and sync automatically once internet returns.",
                        "আপনি কোনো পরিবর্তন করলেই সব সেটিংস, প্রোফাইল, গ্রুপ মেম্বার, মেমোরি, অফলাইন টপিক, শিডিউল SMS এবং অ্যালার্ম অটো ব্যাকআপ হয়। ইন্টারনেট না থাকলে পরে অটো সিঙ্ক হয়ে যায়।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onConnectDrive,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("connect_drive_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(tr(" Connect Google Drive Account", " Google Drive অ্যাকাউন্ট যুক্ত করুন"))
                }
                Text(
                    tr(
                        "Error 403 (Access blocked) Fix: Google Cloud Console → OAuth consent screen → Test users → add your Gmail (or Publish App). Meanwhile, use Download / Import Backup File below instantly without Google Drive.",
                        "Error 403 সমাধান: Google Cloud Console → OAuth consent screen → Test users-এ আপনার Gmail যোগ করুন (অথবা অ্যাপ Publish করুন)। ততক্ষণ নিচের Download / Import Backup File দিয়ে সাথে সাথেই ব্যাকআপ নিতে পারবেন।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberFallback
                )
            }
        }

        SectionCard(
            title = tr("Backup password", "ব্যাকআপ পাসওয়ার্ড"),
            icon = Icons.Filled.Key,
            subtitle = if (settings.hasBackupPassphrase) {
                tr("Set — API keys are included, encrypted (AES-256)", "সেট করা আছে — API Key গুলো AES-256 এনক্রিপ্টেড থাকবে")
            } else {
                tr("Not set — API keys are left out of backups", "সেট করা নেই — ব্যাকআপে API Key বাদ থাকবে")
            },
            accent = if (settings.hasBackupPassphrase) EmeraldSignal else AmberFallback
        ) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = {
                    Text(
                        if (settings.hasBackupPassphrase) tr("New backup password", "নতুন ব্যাকআপ পাসওয়ার্ড")
                        else tr("Backup password (min 6 chars)", "ব্যাকআপ পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)")
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onSetPassphrase(passphrase); passphrase = "" }, enabled = passphrase.length >= 6) {
                    Text(tr("Save password", "পাসওয়ার্ড সেভ"))
                }
                if (settings.hasBackupPassphrase) {
                    TextButton(onClick = { onSetPassphrase("") }) { Text(tr("Remove", "মুছে ফেলুন")) }
                }
            }
            Text(
                tr(
                    "API keys are never stored in plaintext — encrypted with Android Keystore locally and PBKDF2/AES-GCM inside backups.",
                    "API Key কখনো সাধারণ টেক্সট হিসেবে রাখা হয় না — ফোনে Android Keystore এবং ব্যাকআপে AES-GCM দিয়ে এনক্রিপ্টেড থাকে।"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionCard(
            title = tr("Backup file (offline)", "ব্যাকআপ ফাইল (অফলাইন)"),
            icon = Icons.Filled.Download,
            subtitle = tr("Export or import without Google Drive", "Google Drive ছাড়াই এক্সপোর্ট বা ইমপোর্ট করুন")
        ) {
            OutlinedButton(onClick = onExport, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("download_backup_button")) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(tr(" Download Backup File", " ব্যাকআপ ফাইল ডাউনলোড"))
            }
            OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("import_backup_button")) {
                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(tr(" Import Backup File", " ব্যাকআপ ফাইল ইমপোর্ট"))
            }
            Text(
                tr(
                    "Saved as My_Memory_Backup_DD-MMM-YYYY.json in your Download folder (complete settings, memory, contacts & groups).",
                    "আপনার Download ফোল্ডারে My_Memory_Backup_DD-MMM-YYYY.json নামে সেভ হবে (সব সেটিংস, মেমোরি, কন্ট্যাক্ট ও গ্রুপসহ)।"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun RestoreConfirmDialog(
    prompt: EchoPilotViewModel.RestorePrompt,
    busy: Boolean,
    onConfirm: (passphrase: String, allowWithoutKeys: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    val b = prompt.backup
    val created = if (b.createdAt > 0) SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(b.createdAt)) else tr("unknown date", "অজানা তারিখ")
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = {
            Text(
                if (prompt.source == "drive") tr("Restore Google Drive Backup?", "Google Drive ব্যাকআপ রিস্টোর করবেন?")
                else tr("Import Backup File?", "ব্যাকআপ ফাইল ইমপোর্ট করবেন?")
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(
                        "Your existing settings and data on this phone may be overwritten by this backup. If anything fails, your current data is rolled back automatically.",
                        "এই ব্যাকআপ দিয়ে ফোনের বর্তমান সেটিংস ও ডাটা ওভাররাইট হতে পারে। কোনো সমস্যা হলে বর্তমান ডাটা স্বয়ংক্রিয়ভাবে আগের অবস্থায় ফিরে যাবে।"
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = AmberFallback
                )
                Text(
                    tr(
                        "Backup${if (b.revision > 0) " #${b.revision}" else ""} from $created (app ${b.appVersion}). Integrity verified.",
                        "ব্যাকআপের সময়: $created (অ্যাপ ${b.appVersion})। ফাইল যাচাই সফল।"
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    b.counts.entries.joinToString(" • ") { "${it.key.replace('_', ' ')}: ${it.value}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (b.hasEncryptedKeys) {
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text(tr("Backup password (to restore API keys)", "ব্যাকআপ পাসওয়ার্ড (API Key রিস্টোর করতে)")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                prompt.error?.let { Text(it, color = CoralAlert, style = MaterialTheme.typography.bodySmall) }
                if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        },
        confirmButton = {
            Column {
                Button(onClick = { onConfirm(passphrase, !b.hasEncryptedKeys) }, enabled = !busy) {
                    Text(tr("Restore Data", "ডাটা রিস্টোর"))
                }
                if (b.hasEncryptedKeys && prompt.error != null) {
                    TextButton(onClick = { onConfirm("", true) }, enabled = !busy) {
                        Text(tr("Restore without API keys", "API Key ছাড়াই রিস্টোর"))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text(tr("Cancel", "বাতিল")) } }
    )
}


/**
 * Real backup progress (build → authorize → upload → verify) for both the "Backup Now" button and
 * automatic background backups. Hidden when idle.
 */
@Composable
fun BackupProgressIndicator(modifier: Modifier = Modifier) {
    val progress by BackupProgressBus.state.collectAsState()
    if (progress.stage == BackupStage.IDLE) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val color = when (progress.stage) {
            BackupStage.FAILED -> CoralAlert
            BackupStage.QUEUED -> AmberFallback
            BackupStage.DONE -> EmeraldSignal
            else -> MaterialTheme.colorScheme.primary
        }
        if (progress.running) {
            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                color = color,
                modifier = Modifier.fillMaxWidth().testTag("backup_progress_bar")
            )
        }
        Text(
            (if (progress.running) "${progress.percent}% • " else "") + progress.message,
            style = MaterialTheme.typography.labelMedium,
            color = color
        )
    }
}
