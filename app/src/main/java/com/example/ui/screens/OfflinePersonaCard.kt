package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.device.DeviceGuardSnapshot
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal

@Composable
internal fun OfflinePersonaCard(
    settings: EchoSettings,
    guardSnapshot: DeviceGuardSnapshot,
    listenerConnected: Boolean,
    lastListenerEvent: String,
    onOwnerNameSave: (String) -> Unit,
    onCustomOfflineMessageSave: (String) -> Unit,
    onToggleExactCustomOffline: (Boolean) -> Unit,
    onReconnectListener: () -> Unit
) {
    var nameInput by remember(settings.ownerName) { mutableStateOf(settings.ownerName) }
    var customMsgInput by remember(settings.customOfflineMessage) { mutableStateOf(settings.customOfflineMessage) }
    val bossPreview = settings.resolvedBossDisplayName()

    val listenerColor = when {
        listenerConnected -> EmeraldSignal
        guardSnapshot.hasNotificationAccess -> AmberFallback
        else -> CoralAlert
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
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
                    imageVector = Icons.Filled.Badge,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Offline Secretary & Live Listener",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Your Name (Shown as '$bossPreview')") },
                    placeholder = { Text("e.g. Rafiq / Sakib") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("dashboard_owner_name_input")
                )
                Button(
                    onClick = { onOwnerNameSave(nameInput) },
                    enabled = nameInput.isNotBlank(),
                    modifier = Modifier.testTag("dashboard_save_owner_name_btn")
                ) {
                    Text("Save")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customMsgInput,
                    onValueChange = { customMsgInput = it },
                    label = { Text("Manual Offline SMS (Optional)") },
                    placeholder = { Text("e.g. $bossPreview ekhon busy/offline ase, pore reply korbo.") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.weight(1f).testTag("dashboard_custom_offline_msg_input")
                )
                Button(
                    onClick = { onCustomOfflineMessageSave(customMsgInput) },
                    modifier = Modifier.testTag("dashboard_save_custom_offline_msg_btn")
                ) {
                    Text("Save")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Send Exact Manual Offline SMS",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (settings.useExactCustomOfflineMessage) {
                            "ON — First DM sends your exact text above (Close People & Images still use AI)"
                        } else {
                            "OFF — AI chats naturally using your name & optional manual hint"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = settings.useExactCustomOfflineMessage,
                    onCheckedChange = onToggleExactCustomOffline,
                    modifier = Modifier.testTag("dashboard_exact_offline_switch")
                )
            }

            val previewText = if (settings.customOfflineMessage.isNotBlank()) {
                settings.customOfflineMessage
            } else {
                "$bossPreview ekhon offline ase. Important kichu thakle bolte paren—chaile summary kore rekhe dibo, naile normal chat korte paren!"
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Offline Preview: \"$previewText\" (Close People get warm personal addressing.)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = listenerColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, listenerColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                listenerConnected -> "Auto-Reply Listener: ACTIVE"
                                guardSnapshot.hasNotificationAccess -> "Listener Granted — Rebinding..."
                                else -> "Notification Access Required"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = listenerColor,
                            modifier = Modifier.weight(1f)
                        )
                        if (guardSnapshot.hasNotificationAccess) {
                            OutlinedButton(
                                onClick = onReconnectListener,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("reconnect_listener_btn")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reconnect", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text(
                        text = "Latest Event: $lastListenerEvent",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
