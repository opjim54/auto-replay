package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.ScheduledSmsEntity
import com.example.data.local.SupportedMessagingApps
import com.example.device.DeviceGuardSnapshot
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val DIRECT_SMS_PACKAGE = "android.provider.Telephony.SMS"

private data class SendPlatformOption(
    val packageName: String,
    val label: String
)

private val SEND_PLATFORMS = listOf(
    SendPlatformOption(DIRECT_SMS_PACKAGE, "Direct Carrier SMS (Phone Number)")
) + SupportedMessagingApps.ALL.map { SendPlatformOption(it.packageName, it.label) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingSmsTab(
    scheduledSms: List<ScheduledSmsEntity>,
    guardSnapshot: DeviceGuardSnapshot,
    onScheduleSms: (recipient: String, pkg: String, label: String, message: String, scheduledAtMillis: Long) -> Unit,
    onSendNow: (ScheduledSmsEntity) -> Unit,
    onDeleteSms: (Long) -> Unit,
    onRefreshGuard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var recipient by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf(SEND_PLATFORMS.first()) }
    var platformExpanded by remember { mutableStateOf(false) }

    val defaultCal = remember {
        Calendar.getInstance().apply { add(Calendar.MINUTE, 10) }
    }
    var selectedDateMillis by remember { mutableLongStateOf(defaultCal.timeInMillis) }
    var selectedHour by remember { mutableIntStateOf(defaultCal.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember { mutableIntStateOf(defaultCal.get(Calendar.MINUTE)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshGuard() }

    val combinedMillis = remember(selectedDateMillis, selectedHour, selectedMinute) {
        val dateCal = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
        Calendar.getInstance().apply {
            set(Calendar.YEAR, dateCal.get(Calendar.YEAR))
            set(Calendar.MONTH, dateCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, dateCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, selectedHour)
            set(Calendar.MINUTE, selectedMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val dateStr = remember(combinedMillis) {
        SimpleDateFormat("EEE, MMM dd, yyyy", Locale.getDefault()).format(Date(combinedMillis))
    }
    val timeStr = remember(combinedMillis) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(combinedMillis))
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!guardSnapshot.hasExactAlarmPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item {
                ExactAlarmPermissionBanner(
                    onGrantClick = {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    }
                )
            }
        }

        if (selectedPlatform.packageName == DIRECT_SMS_PACKAGE && !guardSnapshot.hasSmsPermission) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AmberFallback.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AmberFallback.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberFallback)
                            Text(
                                text = "Allow SMS permission for automatic background carrier SMS delivery.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                smsPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
                                )
                            }
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.ScheduleSend, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Schedule Pending SMS / Chat", style = MaterialTheme.typography.titleMedium)
                    }

                    OutlinedTextField(
                        value = recipient,
                        onValueChange = { recipient = it },
                        label = { Text("Recipient ID / Username / Phone Number") },
                        placeholder = {
                            Text(
                                when {
                                    selectedPlatform.packageName == DIRECT_SMS_PACKAGE -> "e.g. +8801712345678"
                                    "whatsapp" in selectedPlatform.packageName -> "e.g. +8801712345678 or Contact Name"
                                    "telegram" in selectedPlatform.packageName -> "e.g. @username or +88017..."
                                    "orca" in selectedPlatform.packageName -> "e.g. messenger.username or Name"
                                    else -> "e.g. @username, Contact, or Group Name"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pending_sms_recipient_input")
                    )

                    Text(
                        text = when {
                            selectedPlatform.packageName == DIRECT_SMS_PACKAGE ->
                                "Carrier SMS: Enter full phone number (+88017...). Sends automatically in background."
                            "whatsapp" in selectedPlatform.packageName ->
                                "WhatsApp: Auto-sends via live chat notification OR opens that exact phone/chat with prefilled text."
                            "telegram" in selectedPlatform.packageName ||
                                "orca" in selectedPlatform.packageName ||
                                "instagram" in selectedPlatform.packageName ->
                                "Social ID: Auto-sends via active notification hook OR opens @username/ID chat directly."
                            else ->
                                "Matches active chat notification for auto-send, or opens app directly with copied message."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ExposedDropdownMenuBox(
                        expanded = platformExpanded,
                        onExpandedChange = { platformExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = selectedPlatform.label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Send Platform") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = platformExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = platformExpanded,
                            onDismissRequest = { platformExpanded = false }
                        ) {
                            SEND_PLATFORMS.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = {
                                        selectedPlatform = option
                                        platformExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Message to Send Automatically") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("pending_sms_message_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.weight(1f).testTag("pending_sms_date_btn")
                        ) {
                            Icon(Icons.Filled.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(dateStr, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showTimePicker = true },
                            modifier = Modifier.weight(1f).testTag("pending_sms_time_btn")
                        ) {
                            Icon(Icons.Filled.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(timeStr, maxLines = 1)
                        }
                    }

                    Button(
                        onClick = {
                            onScheduleSms(
                                recipient,
                                selectedPlatform.packageName,
                                selectedPlatform.label,
                                message,
                                combinedMillis
                            )
                            recipient = ""
                            message = ""
                        },
                        enabled = recipient.isNotBlank() && message.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("schedule_sms_submit_btn")
                    ) {
                        Icon(Icons.Filled.ScheduleSend, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Schedule Exact Auto-Send")
                    }
                }
            }
        }

        if (scheduledSms.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No pending SMS scheduled yet. Direct Carrier SMS delivers silently at the exact minute; social apps deliver automatically when an active thread notification hook is live (or notify you with 1-tap open).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(scheduledSms, key = { it.id }) { item ->
                ScheduledSmsCard(
                    item = item,
                    onSendNow = { onSendNow(item) },
                    onDelete = { onDeleteSms(item.id) }
                )
            }
        }
    }

    if (showDatePicker) {
        val dateState = rememberDatePickerState(initialSelectedDateMillis = selectedDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { selectedDateMillis = it }
                        showDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Select Exact Send Time") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        selectedHour = timeState.hour
                        selectedMinute = timeState.minute
                        showTimePicker = false
                    }
                ) { Text("Set Time") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ScheduledSmsCard(
    item: ScheduledSmsEntity,
    onSendNow: () -> Unit,
    onDelete: () -> Unit
) {
    val scheduledFormatted = remember(item.scheduledAtMillis) {
        SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(item.scheduledAtMillis))
    }
    val statusColor = when (item.status) {
        "SENT" -> EmeraldSignal
        "FAILED" -> CoralAlert
        "READY_TO_SEND" -> MaterialTheme.colorScheme.primary
        else -> AmberFallback
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "To: ${item.recipientNameOrNumber}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${item.platformLabel} • $scheduledFormatted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = item.status,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(text = item.messageText, style = MaterialTheme.typography.bodyLarge)

            if (item.statusDetail.isNotBlank()) {
                Text(
                    text = item.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.status != "SENT") {
                    OutlinedButton(onClick = onSendNow) {
                        Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send Now")
                    }
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete scheduled SMS")
                }
            }
        }
    }
}

@Composable
fun ExactAlarmPermissionBanner(onGrantClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AmberFallback.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, AmberFallback.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberFallback)
                Text(
                    text = "Allow 'Alarms & Reminders' permission so exact timers & alarms fire right on the second.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = onGrantClick) {
                Text("Allow")
            }
        }
    }
}
