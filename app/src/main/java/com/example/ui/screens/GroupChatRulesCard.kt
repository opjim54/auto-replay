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
import com.example.ui.i18n.tr
import com.example.ui.i18n.tr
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
                        text = tr("Group Chat Auto-Reply & Topic AI", "গ্রুপ চ্যাট অটো-রিপ্লাই ও টপিক AI"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = tr(
                            "Analyzes ongoing group topic in Messenger, WhatsApp, Telegram, Discord, etc.",
                            "Messenger, WhatsApp, Telegram, Discord ইত্যাদি গ্রুপের চলমান টপিক বুঝে উত্তর দেয়।"
                        ),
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
                        text = tr("Reply Inside Group Chats", "গ্রুপ চ্যাটে রিপ্লাই দিন"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (settings.groupAutoReplyEnabled) {
                            tr(
                                "ON — Reads thread context & replies on-topic in group chats",
                                "চালু — গ্রুপের আগের মেসেজ বুঝে প্রাসঙ্গিক রিপ্লাই দেয়"
                            )
                        } else {
                            tr(
                                "OFF — Skips all group conversations (1-on-1 DMs only)",
                                "বন্ধ — সব গ্রুপ মেসেজ বাদ দেবে (শুধু ব্যক্তিগত ইনবক্সে রিপ্লাই দেবে)"
                            )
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
                            text = tr("Only Allowed Group Names", "শুধু অনুমোদিত গ্রুপে"),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (settings.groupWhitelistOnly) {
                                tr(
                                    "ON — Replies ONLY in specific groups you add below",
                                    "চালু — শুধুমাত্র নিচে যোগ করা নির্দিষ্ট গ্রুপগুলোতে রিপ্লাই দেবে"
                                )
                            } else {
                                tr(
                                    "OFF — Can reply in any active social group chat",
                                    "বন্ধ — যেকোনো সক্রিয় গ্রুপ চ্যাটে রিপ্লাই দিতে পারবে"
                                )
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
                    Text(tr("Add Specific Group Name & Topic Focus", "নির্দিষ্ট গ্রুপ ও টপিক নির্দেশনা যোগ করুন"))
                }

                if (groupRules.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (settings.groupWhitelistOnly) {
                                tr(
                                    "No groups whitelisted yet. Add a Messenger/WhatsApp/Telegram group name above so AI can join.",
                                    "এখনো কোনো গ্রুপ অনুমোদিত হয়নি। উপরে Messenger/WhatsApp/Telegram গ্রুপের নাম যোগ করুন।"
                                )
                            } else {
                                tr(
                                    "Optional: Add group names to give AI special topic instructions per group.",
                                    "ঐচ্ছিক: প্রতিটি গ্রুপের জন্য আলাদা টপিক বা নিয়ম দিতে গ্রুপের নাম যোগ করুন।"
                                )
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
                                            tr("All Apps", "সব অ্যাপ")
                                        } else {
                                            SupportedMessagingApps.labelFor(rule.platformPackage)
                                        }
                                        Text(
                                            text = buildString {
                                                append(platLabel)
                                                if (rule.topicFocus.isNotBlank()) {
                                                    append(" • ${tr("Topic", "টপিক")}: ${rule.topicFocus}")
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
                                            Icon(Icons.Filled.Delete, contentDescription = tr("Delete group rule", "গ্রুপ রুল মুছুন"))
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
            title = { Text(tr("Add Allowed Group Chat", "অনুমোদিত গ্রুপ চ্যাট যোগ করুন")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text(tr("Exact or Partial Group Name", "গ্রুপের নাম (পূর্ণ বা আংশিক)")) },
                        placeholder = { Text("e.g. CSE Batch 24 / Friends Adda") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dialog_group_name_input")
                    )
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = if (selectedPkg.isBlank()) tr("All Platforms", "সব প্ল্যাটফর্ম") else SupportedMessagingApps.labelFor(selectedPkg),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(tr("Platform", "প্ল্যাটফর্ম")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(tr("All Platforms", "সব প্ল্যাটফর্ম")) },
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
                        label = { Text(tr("Topic / Vibe Focus (Optional)", "টপিক / ধরন (ঐচ্ছিক)")) },
                        placeholder = { Text(tr("e.g. Study updates, jokes & cricket talk", "যেমন: পড়াশোনার আপডেট, মজা ও আড্ডা")) },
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
                    Text(tr("Save Group", "গ্রুপ সেভ করুন"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text(tr("Cancel", "বাতিল")) }
            }
        )
    }
}
