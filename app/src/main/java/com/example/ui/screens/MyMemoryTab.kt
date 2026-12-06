package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ChatMemoryEntity
import com.example.data.local.ChatType
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.SavedMemoryEntity
import com.example.data.local.SupportedMessagingApps
import com.example.ui.components.GradientHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One chat/group as shown in My Memory. */
data class MemoryChatSummary(
    val chatId: String,
    val chatName: String,
    val isGroup: Boolean,
    val appLabel: String,
    val saved: List<SavedMemoryEntity>,
    val window: List<ChatMemoryEntity>,
    val lastActivity: Long
)

private val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())

fun buildMemorySummaries(saved: List<SavedMemoryEntity>, chat: List<ChatMemoryEntity>): List<MemoryChatSummary> {
    val ids = (saved.map { it.chatId } + chat.map { it.chatId }).distinct()
    return ids.map { id ->
        val s = saved.filter { it.chatId == id }.sortedByDescending { it.updatedAt }
        val w = chat.filter { it.chatId == id }.sortedBy { it.timestamp }
        val pkg = id.removePrefix("sandbox|").substringBefore('|')
        val isGroup = s.firstOrNull()?.chatType == ChatType.GROUP || w.firstOrNull()?.chatType == ChatType.GROUP || id.contains("|g|")
        MemoryChatSummary(
            chatId = id,
            chatName = s.firstOrNull()?.chatName?.ifBlank { null } ?: w.lastOrNull()?.chatName ?: id.substringAfterLast('|'),
            isGroup = isGroup,
            appLabel = when {
                id.startsWith("sandbox|") -> "Sandbox test"
                pkg == "sms" -> "Direct SMS"
                else -> SupportedMessagingApps.labelFor(pkg)
            },
            saved = s,
            window = w,
            lastActivity = maxOf(s.maxOfOrNull { it.updatedAt } ?: 0L, w.maxOfOrNull { it.timestamp } ?: 0L)
        )
    }.sortedWith(compareByDescending<MemoryChatSummary> { it.saved.size }.thenByDescending { it.lastActivity })
}

/** Rendered inside the Memory screen's LazyColumn. */
fun LazyListScope.myMemoryItems(
    summaries: List<MemoryChatSummary>,
    totalSaved: Int,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (MemoryChatSummary) -> Unit,
    onClearAll: () -> Unit
) {
    item {
        GradientHeader(
            title = "My Memory • $totalSaved saved",
            subtitle = "${summaries.size} chats & groups, each with its own memory. Say \"mone rakho\" / \"save it\" in any chat to add, \"vuila jao\" to forget.",
            colors = listOf(Color(0xFF00897B), Color(0xFF006B7D), Color(0xFF1B2434)),
            trailing = { Icon(Icons.Filled.Psychology, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp)) }
        )
    }
    item {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search memories, keys, chats…") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClearAll, enabled = totalSaved > 0 || summaries.isNotEmpty()) {
                Icon(Icons.Filled.DeleteForever, contentDescription = "Clear all", tint = CoralAlert)
            }
        }
    }
    if (summaries.isEmpty()) {
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (query.isBlank()) "No memories yet. When someone writes e.g. \"tumar nam ami Nehal disi, mone rakhba\", EchoPilot saves just the fact (assistant_name = Nehal) for that chat and answers later when they ask."
                    else "Nothing matches \"$query\".",
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    items(summaries, key = { it.chatId }) { s -> MemoryChatCard(s, onClick = { onOpen(s) }) }
}

@Composable
private fun MemoryChatCard(s: MemoryChatSummary, onClick: () -> Unit) {
    val accent = if (s.isGroup) ElectricCyan else EmeraldSignal
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(modifier = Modifier.size(44.dp).background(accent.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (s.isGroup) Icons.Filled.Groups else Icons.Filled.Person, contentDescription = null, tint = accent)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.chatName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${s.appLabel} • ${if (s.isGroup) "Group" else "Inbox"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.saved.firstOrNull()?.let {
                    Text("${it.key} = ${it.value}", style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill("${s.saved.size} saved", accent)
                StatusPill("${s.window.size}/10 recent", MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
fun MemoryChatDetailDialog(
    summary: MemoryChatSummary,
    history: List<DeleteHistoryEntity>,
    onDismiss: () -> Unit,
    onEdit: (SavedMemoryEntity, String, String) -> Unit,
    onDelete: (SavedMemoryEntity) -> Unit,
    onClearChat: () -> Unit
) {
    var editing by remember { mutableStateOf<SavedMemoryEntity?>(null) }
    var deleting by remember { mutableStateOf<SavedMemoryEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(summary.chatName, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            Text("${summary.appLabel} • ${summary.saved.size} saved memories", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { confirmClear = true }) { Text("Clear chat", color = CoralAlert) }
                    }
                }
                item { Text("Saved memories", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                if (summary.saved.isEmpty()) {
                    item { Text("Nothing saved in this chat yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(summary.saved, key = { it.id }) { m ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Key: ${m.key}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace, color = EmeraldSignal)
                                Text("Value: ${m.value}", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${dateFmt.format(Date(m.updatedAt))}${if (m.savedBy.isNotBlank()) " • by ${m.savedBy}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { editing = m }) { Icon(Icons.Filled.Edit, contentDescription = "Edit") }
                            IconButton(onClick = { deleting = m }) { Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CoralAlert) }
                        }
                    }
                }
                item {
                    HorizontalDivider()
                    Text("Short-term memory (latest ${summary.window.size} messages)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                items(summary.window, key = { "w${it.id}" }) { w ->
                    Text(
                        "${if (w.isOutgoing) "You" else w.sender}: ${w.messageText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (w.isOutgoing) ElectricCyan else MaterialTheme.colorScheme.onSurface
                    )
                }
                item {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.History, contentDescription = null, tint = AmberFallback, modifier = Modifier.size(18.dp))
                        Text("Change & delete history", style = MaterialTheme.typography.titleSmall, color = AmberFallback)
                    }
                }
                val chatHistory = history.filter { it.chatId == summary.chatId }
                if (chatHistory.isEmpty()) {
                    item { Text("No changes yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(chatHistory, key = { "h${it.id}" }) { h ->
                    Text(
                        "${dateFmt.format(Date(h.timestamp))} • ${h.action} ${h.key}: \"${h.previousValue}\"" +
                            (if (h.newValue.isNotBlank()) " → \"${h.newValue}\"" else "") + " (${h.changedBy}${if (h.reason.isNotBlank()) ", ${h.reason}" else ""})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }

    editing?.let { m ->
        var key by remember(m.id) { mutableStateOf(m.key) }
        var value by remember(m.id) { mutableStateOf(m.value) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Key") }, singleLine = true)
                    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("Value") }, minLines = 2)
                    Text("The previous value is kept in the history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { onEdit(m, key, value); editing = null }, enabled = value.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
    deleting?.let { m ->
        ConfirmDeleteDialog(
            title = "Delete '${m.key}'?",
            text = "\"${m.value}\" will be removed from memory. The deletion is recorded in history.",
            onConfirm = { onDelete(m) },
            onDismiss = { deleting = null }
        )
    }
    if (confirmClear) {
        ConfirmDeleteDialog(
            title = "Clear this chat's memory?",
            text = "All saved memories and the recent-message window for ${summary.chatName} will be removed (history is kept).",
            onConfirm = { onClearChat(); onDismiss() },
            onDismiss = { confirmClear = false }
        )
    }
}
