package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.SupportedMessagingApps
import com.example.ui.theme.EmeraldSignal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatRulesCard(
    settings: EchoSettings,
    groupRules: List<GroupChatRuleEntity>,
    onToggleGroupAutoReply: (Boolean) -> Unit,
    onToggleGroupWhitelistOnly: (Boolean) -> Unit,
    onAddGroupRule: (groupName: String, platformPackage: String, topicFocus: String) -> Unit,
    onToggleGroupRule: (GroupChatRuleEntity, Boolean) -> Unit,
    onDeleteGroupRule: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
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
                    imageVector = Icons.Filled.Groups,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Group Chat Auto-Reply & Topic AI",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Analyzes ongoing group topic in Messenger, WhatsApp, Telegram, Discord, etc.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Reply Inside Group Chats",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (settings.groupAutoReplyEnabled) {
                            "ON — Reads thread context & replies on-topic in group chats"
                        } else {
                            "OFF — Skips all group conversations (1-on-1 DMs only)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.groupAutoReplyEnabled,
                    onCheckedChange = onToggleGroupAutoReply,
                    modifier = Modifier.testTag("group_autoreply_switch")
                )
            }

            if (settings.groupAutoReplyEnabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Only Allowed Group Names",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (settings.groupWhitelistOnly) {
                                "ON — Replies ONLY in specific groups you add below"
                            } else {
                                "OFF — Can reply in any active social group chat"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.groupWhitelistOnly,
                        onCheckedChange = onToggleGroupWhitelistOnly,
                        modifier = Modifier.testTag("group_whitelist_only_switch")
                    )
                }

                OutlinedButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("add_allowed_group_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Specific Group Name & Topic Focus")
                }

                if (groupRules.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (settings.groupWhitelistOnly) {
                                "No groups whitelisted yet. Add a Messenger/WhatsApp/Telegram group name above so AI can join."
                            } else {
                                "Optional: Add group names to give AI special topic instructions per group."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        groupRules.forEach { rule ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    if (rule.isEnabled) EmeraldSignal.copy(alpha = 0.35f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = rule.groupName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val platLabel = if (rule.platformPackage.isBlank()) {
                                            "All Apps"
                                        } else {
                                            SupportedMessagingApps.labelFor(rule.platformPackage)
                                        }
                                        Text(
                                            text = buildString {
                                                append(platLabel)
                                                if (rule.topicFocus.isNotBlank()) {
                                                    append(" • Topic: ${rule.topicFocus}")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = rule.isEnabled,
                                            onCheckedChange = { onToggleGroupRule(rule, it) }
                                        )
                                        IconButton(onClick = { onDeleteGroupRule(rule.id) }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete group rule")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var groupName by remember { mutableStateOf("") }
        var topicFocus by remember { mutableStateOf("") }
        var selectedPkg by remember { mutableStateOf("") }
        var dropdownExpanded by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Allowed Group Chat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text("Exact or Partial Group Name") },
                        placeholder = { Text("e.g. CSE Batch 24 / Friends Adda") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dialog_group_name_input")
                    )
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = if (selectedPkg.isBlank()) "All Platforms" else SupportedMessagingApps.labelFor(selectedPkg),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Platform") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Platforms") },
                                onClick = {
                                    selectedPkg = ""
                                    dropdownExpanded = false
                                }
                            )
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
                    OutlinedTextField(
                        value = topicFocus,
                        onValueChange = { topicFocus = it },
                        label = { Text("Topic / Vibe Focus (Optional)") },
                        placeholder = { Text("e.g. Study updates, jokes & cricket talk") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("dialog_group_topic_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (groupName.isNotBlank()) {
                            onAddGroupRule(groupName, selectedPkg, topicFocus)
                            showAddDialog = false
                        }
                    },
                    enabled = groupName.isNotBlank(),
                    modifier = Modifier.testTag("dialog_save_group_btn")
                ) {
                    Text("Save Group")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}
