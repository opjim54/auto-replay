package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.data.local.ErrorCategory
import com.example.data.local.PendingMessageEntity
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FILTERS = listOf("ALL", "SENT", "FAILED", "SKIPPED", "PENDING", "RETRYING", "UNSUPPORTED", "SUMMARIES", "EMERGENCY")

@Composable
fun LogsScreen(
    settings: EchoSettings,
    logs: List<ReplyLogEntity>,
    pending: List<PendingMessageEntity>,
    onClearLogs: () -> Unit,
    onAllowGroup: (ReplyLogEntity) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onRetryPending: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf("ALL") }
    var confirmClear by remember { mutableStateOf(false) }
    val filteredLogs = remember(logs, filter) {
        when (filter) {
            "ALL" -> logs
            "SUMMARIES" -> logs.filter { it.isSummary }
            "EMERGENCY" -> logs.filter { it.isEmergency }
            else -> logs.filter { ReplyStatus.bucketOf(it.status) == filter }
        }
    }
    val sent = logs.count { it.status == ReplyStatus.SENT.name }
    val failed = logs.count { it.status == ReplyStatus.FAILED.name }
    val skipped = logs.count { it.status.startsWith("SKIPPED") }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("ACTIVE ENGINE TELEMETRY (last successful request)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${settings.activeProviderName} • ${settings.activeModelName}", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(onClick = { confirmClear = true }, enabled = logs.isNotEmpty(), modifier = Modifier.testTag("clear_logs_btn")) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear logs")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("SENT $sent", EmeraldSignal)
                        StatusPill("FAILED $failed", CoralAlert)
                        StatusPill("SKIPPED $skipped", AmberFallback)
                        if (pending.isNotEmpty()) StatusPill("QUEUED ${pending.size}", ElectricCyan)
                    }
                    if (pending.isNotEmpty()) {
                        OutlinedButton(onClick = onRetryPending) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("  Retry ${pending.size} pending message(s) now")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FILTERS.forEach { key ->
                    FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(key) })
                }
            }

            if (filteredLogs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "No reply logs here yet. Every incoming batch shows its status, the exact error category, HTTP status, provider/model and timing.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredLogs, key = { it.id }) { log ->
                        LogItemCard(log, onAllowGroup = { onAllowGroup(log) }, onDelete = { onDeleteLog(log.id) })
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all reply logs?") },
            text = { Text("This only removes the diagnostic history. Memories and settings are not affected.") },
            confirmButton = { TextButton(onClick = { onClearLogs(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

private fun statusLabel(log: ReplyLogEntity): String = when {
    log.isEmergency && log.status == ReplyStatus.SENT.name -> "EMERGENCY SENT"
    log.status == ReplyStatus.SENT.name -> "SENT"
    log.status.startsWith("SKIPPED") -> "SKIPPED"
    else -> log.status
}

private fun skipReason(status: String): String = when (status) {
    ReplyStatus.SKIPPED_PHONE_ACTIVE.name -> "Phone in use"
    ReplyStatus.SKIPPED_LOGGED_IN_APP.name -> "You're active in this app"
    ReplyStatus.SKIPPED_BLACKLIST.name -> "Blacklisted"
    ReplyStatus.SKIPPED_APP_DISABLED.name -> "App disabled"
    ReplyStatus.SKIPPED_GROUP_DISABLED.name -> "Group replies off"
    ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED.name -> "Group not allowed"
    ReplyStatus.SKIPPED_DUPLICATE.name -> "Duplicate notification"
    ReplyStatus.SKIPPED_NO_REPLY_NEEDED.name -> "No reply needed"
    ReplyStatus.SKIPPED_USER_REPLIED.name -> "You handled it"
    ReplyStatus.SKIPPED_CONTACT_DISABLED.name -> "Disabled for this contact"
    else -> ""
}

@Composable
private fun LogItemCard(log: ReplyLogEntity, onAllowGroup: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val timeStr = remember(log.timestamp) {
        SimpleDateFormat("MMM dd, hh:mm:ss a", Locale.getDefault()).format(Date(log.timestamp))
    }
    val statusColor = when (ReplyStatus.bucketOf(log.status)) {
        "SENT" -> if (log.isEmergency) CoralAlert else EmeraldSignal
        "FAILED" -> CoralAlert
        "PENDING", "RETRYING" -> ElectricCyan
        else -> AmberFallback
    }
    val category = ErrorCategory.entries.firstOrNull { it.name == log.errorCategory }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${log.appLabel} • ${log.senderName}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(statusLabel(log), statusColor)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (log.messageCount > 1) StatusPill("${log.messageCount} msgs combined", ElectricCyan)
                skipReason(log.status).takeIf { it.isNotBlank() }?.let { StatusPill(it, AmberFallback) }
                if (log.isSummary) StatusPill("SUMMARY", ElectricCyan)
            }

            Text(
                text = "In: ${log.incomingMessage}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4
            )
            if (log.replyMessage.isNotBlank()) {
                Text("Reply: ${log.replyMessage}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "${log.providerUsed} (${log.modelUsed})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(timeStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (category != null && category != ErrorCategory.NONE) {
                        Text(
                            text = "Cause: ${category.label}${if (log.httpStatus > 0) " • HTTP ${log.httpStatus}" else ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    val timing = buildList {
                        if (log.latencyMs > 0) add("AI ${log.latencyMs} ms")
                        if (log.processingMs > 0) add("total ${log.processingMs} ms")
                    }.joinToString(" • ")
                    if (timing.isNotBlank()) {
                        Text(timing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (log.fallbackTrace.isNotBlank()) {
                        Text(
                            text = log.fallbackTrace,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 3
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded || log.status == ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED.name) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (log.status == ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED.name) {
                        OutlinedButton(onClick = onAllowGroup, modifier = Modifier.testTag("allow_group_from_log")) {
                            Icon(Icons.Filled.GroupAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("  Allow this group")
                        }
                    }
                    if (expanded) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Delete entry")
                        }
                    }
                }
            }
        }
    }
}
