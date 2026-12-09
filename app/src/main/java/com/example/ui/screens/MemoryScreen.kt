package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.backup.LocalBackupFiles
import com.example.data.local.BlacklistContactEntity
import com.example.data.local.ChatMemoryEntity
import com.example.data.local.ChatType
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.EchoSettings
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.OfflineTopicEntity
import com.example.data.local.SavedMemoryEntity
import com.example.engine.ChatIdentity
import com.example.ui.EchoPilotViewModel
import com.example.data.local.TrainedTaskEntity
import com.example.data.local.UserNoteEntity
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

@Composable
private fun memoryTabLabels(): List<String> = listOf(
    tr("My Memory", "আমার মেমোরি"),
    tr("Contacts", "কন্টাক্টস"),
    tr("Groups", "গ্রুপ"),
    tr("Offline Topics", "অফলাইন টপিক"),
    tr("Notes", "নোটস"),
    tr("Tasks", "টাস্ক"),
    tr("Block", "ব্লক"),
    tr("Backup", "ব্যাকআপ")
)

@Composable
fun MemoryScreen(
    settings: EchoSettings,
    savedMemories: List<SavedMemoryEntity>,
    chatMemories: List<ChatMemoryEntity>,
    memoryHistory: List<DeleteHistoryEntity>,
    profiles: List<ConversationProfileEntity>,
    allGroupMembers: List<GroupMemberEntity> = emptyList(),
    offlineTopics: List<OfflineTopicEntity> = emptyList(),
    groupRules: List<GroupChatRuleEntity>,
    notes: List<UserNoteEntity>,
    trainedTasks: List<TrainedTaskEntity>,
    blacklist: List<BlacklistContactEntity>,
    backupBusy: Boolean,
    restorePrompt: EchoPilotViewModel.RestorePrompt?,
    pendingExport: String?,
    onEditMemory: (Long, String, String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onClearChatMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    onSaveProfile: (ConversationProfileEntity) -> Unit,
    onSaveProfileWithMembers: ((ConversationProfileEntity, List<GroupMemberEntity>) -> Unit)? = null,
    onDeleteProfile: (Long) -> Unit,
    onResolveOfflineTopic: (Long, Boolean) -> Unit = { _, _ -> },
    onDeleteOfflineTopic: (Long) -> Unit = {},
    onClearResolvedOfflineTopics: () -> Unit = {},
    onSetGroupList: (String, String, String?) -> Unit,
    onAddNote: (String, String, String) -> Unit,
    onToggleNoteActive: (UserNoteEntity, Boolean) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onSaveTask: (String, String, String) -> Unit,
    onRunTask: (TrainedTaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onAddBlacklist: (String) -> Unit,
    onDeleteBlacklist: (Long) -> Unit,
    onConnectDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit = {},
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onSetAutoRestoreOnConnect: (Boolean) -> Unit = {},
    onSetPassphrase: (String) -> Unit,
    onExport: () -> Unit,
    onWritePendingExport: (Uri?) -> Unit,
    onImport: (Uri?) -> Unit,
    onConfirmRestore: (String, Boolean) -> Unit,
    onCancelRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<ConversationProfileEntity?>(null) }
    var deletingProfile by remember { mutableStateOf<ConversationProfileEntity?>(null) }
    var openChat by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }

    val createDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        onWritePendingExport(uri)
    }
    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> onImport(uri) }
    LaunchedEffect(pendingExport) {
        if (pendingExport != null) createDocLauncher.launch(LocalBackupFiles.exportFileName())
    }

    val summaries = remember(savedMemories, chatMemories, query) {
        val all = buildMemorySummaries(savedMemories, chatMemories)
        if (query.isBlank()) all else all.filter { s ->
            s.chatName.contains(query, true) || s.saved.any { it.key.contains(query, true) || it.value.contains(query, true) }
        }
    }
    val contactProfiles = profiles.filter { it.chatType == ChatType.DIRECT }
    val groupProfiles = profiles.filter { it.chatType == ChatType.GROUP }

    val isBn = LocalIsBn.current
    val memoryTabs = memoryTabLabels()

    fun whitelistStatus(p: ConversationProfileEntity): String? {
        if (p.chatType != ChatType.GROUP) return null
        val rule = groupRules.filter { it.isEnabled }.firstOrNull { ChatIdentity.namesMatch(it.groupName, p.displayName) }
        return when (rule?.listType) { "ALLOW" -> "Allowed"; "BLOCK" -> "Blocked"; else -> "Not in whitelist" }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val unresolvedTopicsCount = remember(offlineTopics) { offlineTopics.count { !it.isResolved } }
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                memoryTabs.forEachIndexed { idx, label ->
                    val displayLabel = if (idx == 3 && unresolvedTopicsCount > 0) "$label ($unresolvedTopicsCount)" else label
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(displayLabel, maxLines = 1) },
                        modifier = Modifier.testTag("memory_tab_$idx")
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = 96.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedTab) {
                    0 -> myMemoryItems(
                        summaries = summaries,
                        totalSaved = savedMemories.size,
                        query = query,
                        isBn = isBn,
                        onQuery = { query = it },
                        onOpen = { openChat = it.chatId },
                        onClearAll = { confirmClearAll = true }
                    )
                    1 -> {
                        item {
                            EmptyMemoryHint(
                                icon = Icons.Filled.Favorite,
                                message = tr(
                                    "Contact Details: relationship, form of address (তুমি/আপনি/তুই), language, character, interests and special instructions — strictly isolated per contact.",
                                    "কন্টাক্ট ডিটেইলস: সম্পর্ক, সম্বোধন (তুমি/আপনি/তুই), ভাষা, AI ক্যারেক্টার, পছন্দ ও বিশেষ নির্দেশনা — প্রতিটি কন্টাক্টের জন্য আলাদাভাবে কাজ করে।"
                                )
                            )
                        }
                        items(contactProfiles, key = { it.id }) { p ->
                            ProfileCard(
                                profile = p,
                                whitelistStatus = null,
                                onEdit = { editingProfile = p },
                                onToggleActive = { onSaveProfile(p.copy(isActive = it)) },
                                onDelete = { deletingProfile = p }
                            )
                        }
                    }
                    2 -> {
                        item {
                            EmptyMemoryHint(
                                icon = Icons.Filled.Memory,
                                message = tr(
                                    "Group Details: purpose, individual members & preferred calling names, inside jokes and reply frequency. Active groups auto-activate for group chat.",
                                    "গ্রুপ ডিটেইলস: গ্রুপের উদ্দেশ্য, মেম্বারদের নাম ও ডাকনাম, ইনসাইড জোকস এবং রিপ্লাই ফ্রিকোয়েন্সি। সক্রিয় গ্রুপ অটোমেটিক গ্রুপ চ্যাটে চালু হয়ে যায়।"
                                )
                            )
                        }
                        items(groupProfiles, key = { it.id }) { p ->
                            val memberCount = allGroupMembers.count { it.groupProfileId == p.id }
                            ProfileCard(
                                profile = p,
                                whitelistStatus = whitelistStatus(p),
                                groupMemberCount = memberCount,
                                onEdit = { editingProfile = p },
                                onToggleActive = { onSaveProfile(p.copy(isActive = it)) },
                                onDelete = { deletingProfile = p }
                            )
                        }
                    }
                    3 -> {
                        if (offlineTopics.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.MarkChatUnread,
                                    message = tr(
                                        "Important messages received while you are offline are saved here automatically with sender details and context for your review.",
                                        "আপনি অফলাইনে থাকা অবস্থায় আসা জরুরি মেসেজগুলো প্রেরকের তথ্য ও কনটেক্সটসহ এখানে অটোমেটিক সংরক্ষিত হয়।"
                                    )
                                )
                            }
                        } else {
                            val hasResolved = offlineTopics.any { it.isResolved }
                            if (hasResolved) {
                                item {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = onClearResolvedOfflineTopics) {
                                            Text(tr("Clear Resolved", "সমাধানকৃত মুছুন"), color = CoralAlert)
                                        }
                                    }
                                }
                            }
                            items(offlineTopics, key = { it.id }) { topic ->
                                OfflineTopicCard(
                                    topic = topic,
                                    onToggleResolved = { onResolveOfflineTopic(topic.id, !topic.isResolved) },
                                    onDelete = { onDeleteOfflineTopic(topic.id) }
                                )
                            }
                        }
                    }
                    4 -> {
                        if (notes.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.NoteAlt,
                                    message = tr(
                                        "Add personal notes (e.g., your schedule, college hours, payment info, or reply tone) so the AI uses them naturally when replying.",
                                        "ব্যক্তিগত নোট যোগ করুন (যেমন: আপনার রুটিন, কলেজ/অফিস সময়, পেমেন্ট তথ্য বা উত্তর দেওয়ার ধরন) — AI রিপ্লাইয়ে এগুলো স্বাভাবিকভাবে ব্যবহার করবে।"
                                    )
                                )
                            }
                        } else {
                            items(notes, key = { it.id }) { note ->
                                NoteCard(note = note, onToggleActive = { onToggleNoteActive(note, it) }, onDelete = { onDeleteNote(note.id) })
                            }
                        }
                    }
                    5 -> {
                        if (trainedTasks.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.Memory,
                                    message = tr(
                                        "Train EchoPilot with named task sequences or saved settings presets. Just say the preset name in Voice AI to apply it automatically.",
                                        "নামের মাধ্যমে টাস্ক সিকোয়েন্স বা সেটিংস প্রিসেট ট্রেইন করুন। ভয়েস এআই-এ শুধু প্রিসেটের নাম বললেই তা অটোমেটিক চালু হবে।"
                                    )
                                )
                            }
                        } else {
                            items(trainedTasks, key = { it.id }) { task ->
                                TrainedTaskCard(task = task, onRun = { onRunTask(task) }, onDelete = { onDeleteTask(task.id) })
                            }
                        }
                    }
                    6 -> {
                        if (blacklist.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.Block,
                                    message = tr(
                                        "Add contact names or keywords (like 'OTP', 'Bank', or a specific person) that EchoPilot should never auto-reply to.",
                                        "যেকোনো কন্টাক্টের নাম বা শব্দ (যেমন 'OTP', 'Bank' বা নির্দিষ্ট কোনো ব্যক্তি) যোগ করুন — এদেরকে কখনো অটো-রিপ্লাই দেওয়া হবে না।"
                                    )
                                )
                            }
                        } else {
                            items(blacklist, key = { it.id }) { item ->
                                BlacklistCard(item = item, onDelete = { onDeleteBlacklist(item.id) })
                            }
                        }
                    }
                    else -> item {
                        BackupSection(
                            settings = settings,
                            busy = backupBusy,
                            onConnectDrive = onConnectDrive,
                            onDisconnectDrive = onDisconnectDrive,
                            onBackupNow = onBackupNow,
                            onRestoreFromDrive = onRestoreFromDrive,
                            onSetAutoRestoreOnConnect = onSetAutoRestoreOnConnect,
                            onSetPassphrase = onSetPassphrase,
                            onExport = onExport,
                            onImport = { openDocLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
                        )
                    }
                }
            }
        }

        if (selectedTab in listOf(1, 2, 4, 5, 6)) {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .testTag("memory_add_fab"),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Filled.Add, contentDescription = tr("Add entry", "নতুন যোগ করুন"))
            }
        }
    }

    if (showAddDialog) {
        when (selectedTab) {
            1, 2 -> ProfileEditorDialog(
                initial = null,
                chatType = if (selectedTab == 1) ChatType.DIRECT else ChatType.GROUP,
                groupRules = groupRules,
                initialMembers = emptyList(),
                onDismiss = { showAddDialog = false },
                onSave = { onSaveProfile(it); showAddDialog = false },
                onSaveWithMembers = { profile, members ->
                    onSaveProfileWithMembers?.invoke(profile, members) ?: onSaveProfile(profile)
                    showAddDialog = false
                },
                onSetGroupList = onSetGroupList
            )
            4 -> AddNoteDialog(
                onDismiss = { showAddDialog = false },
                onSave = { title, content, cat ->
                    onAddNote(title, content, cat)
                    showAddDialog = false
                }
            )
            5 -> AddTrainedTaskDialog(
                onDismiss = { showAddDialog = false },
                onSave = { name, desc, cmds ->
                    onSaveTask(name, desc, cmds)
                    showAddDialog = false
                }
            )
            6 -> AddBlacklistDialog(
                onDismiss = { showAddDialog = false },
                onSave = { term ->
                    onAddBlacklist(term)
                    showAddDialog = false
                }
            )
            else -> showAddDialog = false
        }
    }

    editingProfile?.let { p ->
        val existingMembers = remember(p.id, allGroupMembers) {
            allGroupMembers.filter { it.groupProfileId == p.id }
        }
        ProfileEditorDialog(
            initial = p,
            chatType = p.chatType,
            groupRules = groupRules,
            initialMembers = existingMembers,
            onDismiss = { editingProfile = null },
            onSave = { onSaveProfile(it); editingProfile = null },
            onSaveWithMembers = { profile, members ->
                onSaveProfileWithMembers?.invoke(profile, members) ?: onSaveProfile(profile)
                editingProfile = null
            },
            onSetGroupList = onSetGroupList
        )
    }
    deletingProfile?.let { p ->
        ConfirmDeleteDialog(
            title = tr("Delete ${p.displayName}?", "${p.displayName} মুছবেন?"),
            text = tr(
                "Their personalization settings will be removed. Saved chat memories are kept in My Memory.",
                "তাদের ব্যক্তিগত সেটিংস মুছে ফেলা হবে। সংরক্ষিত চ্যাট মেমোরি 'আমার মেমোরি'-তে থেকে যাবে।"
            ),
            onConfirm = { onDeleteProfile(p.id) },
            onDismiss = { deletingProfile = null }
        )
    }
    openChat?.let { id ->
        val summary = buildMemorySummaries(savedMemories, chatMemories).firstOrNull { it.chatId == id }
        if (summary == null) {
            openChat = null
        } else {
            MemoryChatDetailDialog(
                summary = summary,
                history = memoryHistory,
                onDismiss = { openChat = null },
                onEdit = { m, k, v -> onEditMemory(m.id, k, v) },
                onDelete = { m -> onDeleteMemory(m.id) },
                onClearChat = { onClearChatMemory(id) }
            )
        }
    }
    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(tr("Clear ALL memories?", "সব মেমোরি মুছবেন?")) },
            text = {
                Text(
                    tr(
                        "Every saved memory and recent-message window in every chat and group will be erased. A record of what was cleared stays in history and the change is synced to Google Drive.",
                        "সব চ্যাট ও গ্রুপের সংরক্ষিত মেমোরি এবং সাম্প্রতিক মেসেজ মুছে যাবে। কী মুছে ফেলা হয়েছে তার ইতিহাস থাকবে এবং পরিবর্তনটি Google Drive-এ সিঙ্ক হবে।"
                    )
                )
            },
            confirmButton = { TextButton(onClick = { onClearAllMemories(); confirmClearAll = false }) { Text(tr("Clear all", "সব মুছুন"), color = CoralAlert) } },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text(tr("Cancel", "বাতিল")) } }
        )
    }
}

@Composable
private fun OfflineTopicCard(
    topic: OfflineTopicEntity,
    onToggleResolved: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = if (topic.isResolved) MaterialTheme.colorScheme.outline else AmberFallback
    Card(
        modifier = Modifier.fillMaxWidth().testTag("offline_topic_card_${topic.id}"),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(
            containerColor = if (topic.isResolved) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(topic.topic, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val timeLabel = SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(topic.createdAt))
                    Text(
                        "${topic.senderName} • ${topic.chatName} • $timeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    if (topic.isResolved) tr("Resolved", "সমাধানকৃত") else tr("Pending", "অপেক্ষমাণ"),
                    if (topic.isResolved) EmeraldSignal else AmberFallback
                )
            }
            Text(topic.summary, style = MaterialTheme.typography.bodyMedium)
            if (topic.sourceMessage.isNotBlank() && topic.sourceMessage != topic.summary) {
                Text(
                    "\"${topic.sourceMessage.take(180)}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onToggleResolved, modifier = Modifier.weight(1f)) {
                    Icon(
                        if (topic.isResolved) Icons.Filled.Refresh else Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (topic.isResolved) tr("Reopen", "পুনরায় খুলুন") else tr("Mark Resolved", "সমাধান হয়েছে"))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = tr("Delete offline topic", "অফলাইন টপিক মুছুন"), tint = CoralAlert)
                }
            }
        }
    }
}

@Composable
private fun EmptyMemoryHint(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoteCard(
    note: UserNoteEntity,
    onToggleActive: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = note.category.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = note.title,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = note.isActive, onCheckedChange = onToggleActive)
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = tr("Delete note", "নোট মুছুন"), tint = CoralAlert)
                    }
                }
            }
            Text(
                text = note.content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrainedTaskCard(
    task: TrainedTaskEntity,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = task.taskName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = tr("Used ${task.usageCount} times", "${task.usageCount} বার ব্যবহৃত"),
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldSignal
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = onRun,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Run", "চালান"))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = tr("Delete workflow", "টাস্ক মুছুন"), tint = CoralAlert)
                    }
                }
            }
            Text(
                text = task.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = task.actionCommandsJson,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun BlacklistCard(
    item: BlacklistContactEntity,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.contactOrKeyword,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (item.appPackage.isBlank()) tr("All Platforms", "সব প্ল্যাটফর্ম") else item.appPackage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = tr("Remove blacklist entry", "ব্ল্যাকলিস্ট থেকে সরান"), tint = CoralAlert)
            }
        }
    }
}

@Composable
private fun AddNoteDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Personal") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Add AI Context Note", "AI কনটেক্সট নোট যোগ করুন")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(tr("Title (e.g. Work Hours)", "শিরোনাম (যেমন: অফিস সময়)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("note_title_input")
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text(tr("Details AI should remember when replying", "রিপ্লাই দেওয়ার সময় AI যা মনে রাখবে")) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("note_content_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Personal", "Schedule", "Emergency", "Style").forEach { cat ->
                        val catLabel = when (cat) {
                            "Personal" -> tr("Personal", "ব্যক্তিগত")
                            "Schedule" -> tr("Schedule", "সময়সূচি")
                            "Emergency" -> tr("Emergency", "জরুরি")
                            else -> tr("Style", "স্টাইল")
                        }
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(catLabel, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, content, category) },
                enabled = title.isNotBlank() || content.isNotBlank(),
                modifier = Modifier.testTag("note_save_btn")
            ) { Text(tr("Save", "সেভ")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}

@Composable
private fun AddTrainedTaskDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var cmds by remember { mutableStateOf("SET_AUTO_REPLY:true, VOLUME_MUTE") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Train New Workflow", "নতুন ওয়ার্কফ্লো ট্রেইন করুন")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Trigger Name (e.g. Study Mode)", "ট্রিগার নাম (যেমন: Study Mode)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(tr("Description", "বিবরণ")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cmds,
                    onValueChange = { cmds = it },
                    label = { Text(tr("Comma-separated commands", "কমা দিয়ে কমান্ড লিখুন")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = tr(
                        "Commands: SET_AUTO_REPLY:true/false, SET_ALWAYS_REPLY:true/false, OPEN_APP:WhatsApp, OPEN_SETTINGS:wifi, FLASHLIGHT:on/off, VOLUME_MUTE, VOLUME_MAX",
                        "কমান্ডসমূহ: SET_AUTO_REPLY:true/false, SET_ALWAYS_REPLY:true/false, OPEN_APP:WhatsApp, OPEN_SETTINGS:wifi, FLASHLIGHT:on/off, VOLUME_MUTE, VOLUME_MAX"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, desc, cmds) },
                enabled = name.isNotBlank() && cmds.isNotBlank()
            ) { Text(tr("Save Task", "টাস্ক সেভ")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}

@Composable
private fun AddBlacklistDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var term by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Add Blacklist Contact or Keyword", "ব্ল্যাকলিস্ট কন্টাক্ট বা শব্দ যোগ করুন")) },
        text = {
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                label = { Text(tr("Contact name or keyword (e.g. OTP)", "কন্টাক্টের নাম বা শব্দ (যেমন: OTP)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(term) },
                enabled = term.isNotBlank()
            ) { Text(tr("Add", "যোগ করুন")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}
