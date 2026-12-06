package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.ui.EchoPilotViewModel
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupSection(
    settings: EchoSettings,
    busy: Boolean,
    onConnectDrive: () -> Unit,
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onSetPassphrase: (String) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionCard(
            title = "Google Drive backup",
            icon = if (settings.driveConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
            subtitle = "Hidden appDataFolder • one app_backup.json, always overwritten",
            accent = if (settings.driveConnected) EmeraldSignal else ElectricCyan,
            trailing = { if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp) }
        ) {
            if (settings.driveConnected) {
                Text("Connected${if (settings.driveAccountEmail.isNotBlank()) ": ${settings.driveAccountEmail}" else ""}", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.pendingBackup) StatusPill("Backup pending", AmberFallback) else StatusPill("Up to date", EmeraldSignal)
                    if (!settings.hasBackupPassphrase) StatusPill("API keys not included", AmberFallback)
                }
                val last = if (settings.lastBackupAt > 0) SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(settings.lastBackupAt)) else "never"
                Text("Last backup: $last", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.lastBackupStatus.isNotBlank()) {
                    Text(settings.lastBackupStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onBackupNow, enabled = !busy) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Backup now")
                    }
                    TextButton(onClick = onDisconnectDrive) { Text("Disconnect", color = CoralAlert) }
                }
            } else {
                Text(
                    "Backs up all settings and the complete memory (chat_memory, saved_memory, delete_history) silently whenever something changes. " +
                        "Offline? It waits and retries automatically (up to 30 times). On a new phone, connect the same Google account to restore everything.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onConnectDrive, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Connect Google Drive")
                }
            }
        }

        SectionCard(
            title = "Backup password",
            icon = Icons.Filled.Key,
            subtitle = if (settings.hasBackupPassphrase) "Set — API keys are included, encrypted (AES-256)" else "Not set — API keys are left out of backups",
            accent = if (settings.hasBackupPassphrase) EmeraldSignal else AmberFallback
        ) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text(if (settings.hasBackupPassphrase) "New backup password" else "Backup password (min 6 chars)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onSetPassphrase(passphrase); passphrase = "" }, enabled = passphrase.length >= 6) { Text("Save password") }
                if (settings.hasBackupPassphrase) TextButton(onClick = { onSetPassphrase("") }) { Text("Remove") }
            }
            Text(
                "API keys are never stored in plaintext — not on this phone (Android Keystore) and not in backups. You need this password to restore keys on a new device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionCard(title = "Memory file (offline)", icon = Icons.Filled.Download, subtitle = "Works without Google Drive") {
            OutlinedButton(onClick = onExport, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Download Memory File / Export Backup")
            }
            OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Import Memory File / Manual Load")
            }
            Text(
                "Saved as My_Memory_Backup_DD-MMM-YYYY.json in your Download folder (complete memory + all settings).",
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
    val created = if (b.createdAt > 0) SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(b.createdAt)) else "unknown date"
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(if (prompt.source == "drive") "Backup found on Google Drive" else "Import memory file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("current settings overwrite , are you sure?", style = MaterialTheme.typography.titleSmall, color = AmberFallback)
                Text("Backup from $created (app ${b.appVersion}). Validated ✓", style = MaterialTheme.typography.bodySmall)
                Text(
                    b.counts.entries.joinToString(" • ") { "${it.key.replace('_', ' ')}: ${it.value}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (b.hasEncryptedKeys) {
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Backup password (to restore API keys)") },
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
                Button(onClick = { onConfirm(passphrase, !b.hasEncryptedKeys) }, enabled = !busy) { Text("Yes, restore") }
                if (b.hasEncryptedKeys && prompt.error != null) {
                    TextButton(onClick = { onConfirm("", true) }, enabled = !busy) { Text("Restore without API keys") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") } }
    )
}
