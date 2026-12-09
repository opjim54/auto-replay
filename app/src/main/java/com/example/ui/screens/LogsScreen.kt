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
import com.example.ui.i18n.tr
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
                            Text(tr("ACTIVE ENGINE TELEMETRY (last successful request)", "সক্রিয় ইঞ্জিন টেলিমেট্রি (সর্বশেষ সফল রিকোয়েস্ট)"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${settings.activeProviderName} • ${settings.activeModelName}", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(onClick = { confirmClear = true }, enabled = logs.isNotEmpty(), modifier = Modifier.testTag("clear_logs_btn")) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = tr("Clear logs", "লগ মুছুন"))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("${tr("SENT", "প্রেরিত")} $sent", EmeraldSignal)
                        StatusPill("${tr("FAILED", "ব্যর্থ")} $failed", CoralAlert)
                        StatusPill("${tr("SKIPPED", "বাদ")} $skipped", AmberFallback)
                        if (pending.isNotEmpty()) StatusPill("${tr("QUEUED", "কিউ")} ${pending.size}", ElectricCyan)
                    }
                    if (pending.isNotEmpty()) {
                        OutlinedButton(onClick = onRetryPending) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(tr("  Retry ${pending.size} pending message(s) now", "  অপেক্ষমাণ ${pending.size}টি মেসেজ এখনই পুনরায় চেষ্টা করুন"))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FILTERS.forEach { key ->
                    val filterLabel = when (key) {
                        "ALL" -> tr("ALL", "সব")
                        "SENT" -> tr("SENT", "প্রেরিত")
                        "FAILED" -> tr("FAILED", "ব্যর্থ")
                        "SKIPPED" -> tr("SKIPPED", "বাদ")
                        "PENDING" -> tr("PENDING", "অপেক্ষমাণ")
                        "RETRYING" -> tr("RETRYING", "পুনঃচেষ্টা")
                        "UNSUPPORTED" -> tr("UNSUPPORTED", "অসমর্থিত")
                        "SUMMARIES" -> tr("SUMMARIES", "সারাংশ")
                        "EMERGENCY" -> tr("EMERGENCY", "জরুরি")
                        else -> key
                    }
                    FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(filterLabel) })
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
                            tr(
                                "No reply logs here yet. Every incoming batch shows its status, the exact error category, HTTP status, provider/model and timing.",
                                "এখানে এখনো কোনো রিপ্লাই লগ নেই। প্রতিটি আগত মেসেজ ব্যাচের স্ট্যাটাস, এরর ধরন, HTTP স্ট্যাটাস, প্রোভাইডার/মডেল ও সময় এখানে দেখাবে।"
                            ),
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
            title = { Text(tr("Clear all reply logs?", "সব রিপ্লাই লগ মুছবেন?")) },
            text = { Text(tr("This only removes the diagnostic history. Memories and settings are not affected.", "এতে শুধু ডায়াগনস্টিক ইতিহাস মুছবে। মেমোরি ও সেটিংস অক্ষুণ্ণ থাকবে।")) },
            confirmButton = { TextButton(onClick = { onClearLogs(); confirmClear = false }) { Text(tr("Clear", "মুছুন")) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(tr("Cancel", "বাতিল")) } }
        )
    }
}

@Composable
private fun statusLabel(log: ReplyLogEntity): String = when {
    log.isEmergency && log.status == ReplyStatus.SENT.name -> tr("EMERGENCY SENT", "জরুরি প্রেরিত")
    log.status == ReplyStatus.SENT.name -> tr("SENT", "প্রেরিত")
    log.status.startsWith("SKIPPED") -> tr("SKIPPED", "বাদ দেওয়া হয়েছে")
    else -> log.status
}

@Composable
private fun skipReason(status: String): String = when (status) {
    ReplyStatus.SKIPPED_PHONE_ACTIVE.name -> tr("Phone in use", "ফোন চালু ছিল")
    ReplyStatus.SKIPPED_LOGGED_IN_APP.name -> tr("You're active in this app", "আপনি অ্যাপে সক্রিয় ছিলেন")
    ReplyStatus.SKIPPED_BLACKLIST.name -> tr("Blacklisted", "ব্ল্যাকলিস্টেড")
    ReplyStatus.SKIPPED_APP_DISABLED.name -> tr("App disabled", "অ্যাপ বন্ধ")
    ReplyStatus.SKIPPED_GROUP_DISABLED.name -> tr("Group replies off", "গ্রুপ রিপ্লাই বন্ধ")
    ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED.name -> tr("Group not allowed", "গ্রুপ অনুমোদিত নয়")
    ReplyStatus.SKIPPED_DUPLICATE.name -> tr("Duplicate notification", "ডুপ্লিকেট নোটিফিকেশন")
    ReplyStatus.SKIPPED_NO_REPLY_NEEDED.name -> tr("No reply needed", "রিপ্লাই প্রয়োজন নেই")
    ReplyStatus.SKIPPED_USER_REPLIED.name -> tr("You handled it", "আপনি উত্তর দিয়েছেন")
    ReplyStatus.SKIPPED_CONTACT_DISABLED.name -> tr("Disabled for this contact", "এই কন্টাক্টের জন্য বন্ধ")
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
                if (log.messageCount > 1) StatusPill(tr("${log.messageCount} msgs combined", "${log.messageCount}টি মেসেজ একসাথে"), ElectricCyan)
                skipReason(log.status).takeIf { it.isNotBlank() }?.let { StatusPill(it, AmberFallback) }
                if (log.isSummary) StatusPill(tr("SUMMARY", "সারাংশ"), ElectricCyan)
            }

            Text(
                text = "${tr("In", "আগত")}: ${log.incomingMessage}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4
            )
            if (log.replyMessage.isNotBlank()) {
                Text("${tr("Reply", "রিপ্লাই")}: ${log.replyMessage}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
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
                            text = "${tr("Cause", "কারণ")}: ${category.label}${if (log.httpStatus > 0) " • HTTP ${log.httpStatus}" else ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    val timing = buildList {
                        if (log.latencyMs > 0) add("AI ${log.latencyMs} ms")
                        if (log.processingMs > 0) add("${tr("total", "মোট")} ${log.processingMs} ms")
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
                            Text(tr("  Allow this group", "  এই গ্রুপটি অনুমোদন করুন"))
                        }
                    }
                    if (expanded) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(tr(" Delete entry", " এন্ট্রি মুছুন"))
                        }
                    }
                }
            }
        }
    }
}
