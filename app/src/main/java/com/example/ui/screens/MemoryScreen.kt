package com.example.ui.screens

import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.PlayArrow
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
import com.example.data.local.SavedMemoryEntity
import com.example.engine.ChatIdentity
import com.example.ui.EchoPilotViewModel
import com.example.data.local.TrainedTaskEntity
import com.example.data.local.UserNoteEntity
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal

private val MEMORY_TABS = listOf("My Memory", "Contacts", "Groups", "Notes", "Tasks", "Block", "Backup")

@Composable
fun MemoryScreen(
    settings: EchoSettings,
    savedMemories: List<SavedMemoryEntity>,
    chatMemories: List<ChatMemoryEntity>,
    memoryHistory: List<DeleteHistoryEntity>,
    profiles: List<ConversationProfileEntity>,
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
    onDeleteProfile: (Long) -> Unit,
    onSetGroupList: (String, String, String?) -> Unit,
    onAddNote: (String, String, String) -> Unit,
    onToggleNoteActive: (UserNoteEntity, Boolean) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onSaveTask: (String, String, String) -> Unit,
    onRunTask: (TrainedTaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onAddBlacklist: (String) -> Unit,
    onDeleteBlacklist: (Long) -> Unit,
    onConnectDrive: ((IntentSender) -> Unit) -> Unit,
    onDriveConsentResult: (Intent?) -> Unit,
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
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

    val driveConsentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        onDriveConsentResult(result.data)
    }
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
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                MEMORY_TABS.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label, maxLines = 1) },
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
                        onQuery = { query = it },
                        onOpen = { openChat = it.chatId },
                        onClearAll = { confirmClearAll = true }
                    )
                    1 -> {
                        item {
                            EmptyMemoryHint(
                                icon = Icons.Filled.Favorite,
                                message = "Contact Details: relationship, form of address (তুমি/আপনি/তুই), language, character and context for important people. Your explicit choice always overrides the AI."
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
                                message = "Group Details: purpose, members, nicknames, inside jokes, reply frequency, allowed senders and whitelist status for every group separately."
                            )
                        }
                        items(groupProfiles, key = { it.id }) { p ->
                            ProfileCard(
                                profile = p,
                                whitelistStatus = whitelistStatus(p),
                                onEdit = { editingProfile = p },
                                onToggleActive = { onSaveProfile(p.copy(isActive = it)) },
                                onDelete = { deletingProfile = p }
                            )
                        }
                    }
                    3 -> {
                        if (notes.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.NoteAlt,
                                    message = "Add personal notes (e.g., your schedule, college hours, payment info, or reply tone) so the AI uses them naturally when replying."
                                )
                            }
                        } else {
                            items(notes, key = { it.id }) { note ->
                                NoteCard(note = note, onToggleActive = { onToggleNoteActive(note, it) }, onDelete = { onDeleteNote(note.id) })
                            }
                        }
                    }
                    4 -> {
                        if (trainedTasks.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.Memory,
                                    message = "Train EchoPilot with named task sequences or saved settings presets. Just say the preset name in Voice AI to apply it automatically."
                                )
                            }
                        } else {
                            items(trainedTasks, key = { it.id }) { task ->
                                TrainedTaskCard(task = task, onRun = { onRunTask(task) }, onDelete = { onDeleteTask(task.id) })
                            }
                        }
                    }
                    5 -> {
                        if (blacklist.isEmpty()) {
                            item {
                                EmptyMemoryHint(
                                    icon = Icons.Filled.Block,
                                    message = "Add contact names or keywords (like 'OTP', 'Bank', or a specific person) that EchoPilot should never auto-reply to."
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
                            onConnectDrive = {
                                onConnectDrive { sender -> driveConsentLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                            },
                            onDisconnectDrive = onDisconnectDrive,
                            onBackupNow = onBackupNow,
                            onSetPassphrase = onSetPassphrase,
                            onExport = onExport,
                            onImport = { openDocLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
                        )
                    }
                }
            }
        }

        if (selectedTab in 1..5) {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .testTag("memory_add_fab"),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add entry")
            }
        }
    }

    if (showAddDialog) {
        when (selectedTab) {
            1, 2 -> ProfileEditorDialog(
                initial = null,
                chatType = if (selectedTab == 1) ChatType.DIRECT else ChatType.GROUP,
                groupRules = groupRules,
                onDismiss = { showAddDialog = false },
                onSave = { onSaveProfile(it); showAddDialog = false },
                onSetGroupList = onSetGroupList
            )
            3 -> AddNoteDialog(
                onDismiss = { showAddDialog = false },
                onSave = { title, content, cat ->
                    onAddNote(title, content, cat)
                    showAddDialog = false
                }
            )
            4 -> AddTrainedTaskDialog(
                onDismiss = { showAddDialog = false },
                onSave = { name, desc, cmds ->
                    onSaveTask(name, desc, cmds)
                    showAddDialog = false
                }
            )
            5 -> AddBlacklistDialog(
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
        ProfileEditorDialog(
            initial = p,
            chatType = p.chatType,
            groupRules = groupRules,
            onDismiss = { editingProfile = null },
            onSave = { onSaveProfile(it); editingProfile = null },
            onSetGroupList = onSetGroupList
        )
    }
    deletingProfile?.let { p ->
        ConfirmDeleteDialog(
            title = "Delete ${p.displayName}?",
            text = "Their personalization settings will be removed. Saved chat memories are kept in My Memory.",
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
            title = { Text("Clear ALL memories?") },
            text = { Text("Every saved memory and recent-message window in every chat and group will be erased. A record of what was cleared stays in history and the change is synced to Google Drive.") },
            confirmButton = { TextButton(onClick = { onClearAllMemories(); confirmClearAll = false }) { Text("Clear all", color = CoralAlert) } },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") } }
        )
    }
    restorePrompt?.let { prompt ->
        RestoreConfirmDialog(prompt = prompt, busy = backupBusy, onConfirm = onConfirmRestore, onCancel = onCancelRestore)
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
                        Icon(Icons.Filled.Delete, contentDescription = "Delete note", tint = CoralAlert)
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
                        text = "Used ${task.usageCount} times",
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
                        Text("Run")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete workflow", tint = CoralAlert)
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
                    text = if (item.appPackage.isBlank()) "All Platforms" else item.appPackage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove blacklist entry", tint = CoralAlert)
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
        title = { Text("Add AI Context Note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (e.g. Work Hours)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("note_title_input")
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Details AI should remember when replying") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("note_content_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Personal", "Schedule", "Emergency", "Style").forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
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
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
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
        title = { Text("Train New Workflow") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Trigger Name (e.g. Study Mode)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cmds,
                    onValueChange = { cmds = it },
                    label = { Text("Comma-separated commands") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Commands: SET_AUTO_REPLY:true/false, SET_ALWAYS_REPLY:true/false, OPEN_APP:WhatsApp, OPEN_SETTINGS:wifi, FLASHLIGHT:on/off, VOLUME_MUTE, VOLUME_MAX",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, desc, cmds) },
                enabled = name.isNotBlank() && cmds.isNotBlank()
            ) { Text("Save Task") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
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
        title = { Text("Add Blacklist Contact or Keyword") },
        text = {
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                label = { Text("Contact name or keyword (e.g. OTP)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(term) },
                enabled = term.isNotBlank()
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
