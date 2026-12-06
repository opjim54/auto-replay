package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.example.data.local.CustomAlarmEntity
import com.example.device.DeviceGuardSnapshot
import com.example.service.AlarmToneLibrary
import com.example.service.BuiltinAlarmTone
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmsTab(
    alarms: List<CustomAlarmEntity>,
    onlineTones: List<BuiltinAlarmTone>,
    downloadingTone: Boolean,
    alarmBanner: String?,
    guardSnapshot: DeviceGuardSnapshot,
    onDismissBanner: () -> Unit,
    onScheduleAlarm: (
        topic: String,
        notes: String,
        triggerAtMillis: Long,
        repeatDaily: Boolean,
        soundType: String,
        soundName: String,
        soundUriOrKey: String,
        speakTopicTts: Boolean
    ) -> Unit,
    onToggleAlarmEnabled: (CustomAlarmEntity, Boolean) -> Unit,
    onRingNow: (CustomAlarmEntity) -> Unit,
    onDeleteAlarm: (Long) -> Unit,
    onDownloadOnlineTone: (url: String, name: String, onSuccess: (BuiltinAlarmTone) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    DisposableEffect(Unit) {
        onDispose { AlarmToneLibrary.stopPreview() }
    }

    var topic by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var repeatDaily by remember { mutableStateOf(false) }
    var speakTopicTts by remember { mutableStateOf(true) }

    var soundType by remember { mutableStateOf("BUILTIN") }
    var soundName by remember { mutableStateOf("Sunrise Chimes") }
    var soundUriOrKey by remember { mutableStateOf("sunrise_chimes") }
    var isPreviewing by remember { mutableStateOf(false) }

    val defaultCal = remember { Calendar.getInstance().apply { add(Calendar.MINUTE, 15) } }
    var selectedDateMillis by remember { mutableLongStateOf(defaultCal.timeInMillis) }
    var selectedHour by remember { mutableIntStateOf(defaultCal.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember { mutableIntStateOf(defaultCal.get(Calendar.MINUTE)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showOnlineDialog by remember { mutableStateOf(false) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val fileName = resolveUriDisplayName(context, uri) ?: "Phone Alarm Audio"
            soundType = "PHONE_URI"
            soundName = fileName
            soundUriOrKey = uri.toString()
        }
    }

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

    val allBuiltInAndOnline = remember(onlineTones) {
        onlineTones + AlarmToneLibrary.BUILTIN_TONES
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

        if (!alarmBanner.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = EmeraldSignal.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = alarmBanner, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismissBanner) { Text("OK") }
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
                        Icon(Icons.Filled.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Create All-in-One Topic Alarm", style = MaterialTheme.typography.titleMedium)
                    }

                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("Alarm Topic / Title") },
                        placeholder = { Text("e.g. Exam Revision / Meeting / Medicine") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("alarm_topic_input")
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Alarm Details / Spoken Notes (Optional)") },
                        placeholder = { Text("e.g. Call client & check slides before 10 AM") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("alarm_notes_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            enabled = !repeatDaily,
                            modifier = Modifier.weight(1f).testTag("alarm_date_btn")
                        ) {
                            Icon(Icons.Filled.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (repeatDaily) "Every Day" else dateStr, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showTimePicker = true },
                            modifier = Modifier.weight(1f).testTag("alarm_time_btn")
                        ) {
                            Icon(Icons.Filled.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(timeStr, maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Repeat Daily", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "Ring every day at $timeStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = repeatDaily, onCheckedChange = { repeatDaily = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Speak Topic Aloud (TTS)", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "Voice reads your alarm topic & notes when it rings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = speakTopicTts, onCheckedChange = { speakTopicTts = it })
                    }

                    Text("Alarm Sound Library", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allBuiltInAndOnline.forEach { tone ->
                            val selected = soundUriOrKey == tone.key && soundType == tone.soundType
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    soundType = tone.soundType
                                    soundName = tone.displayName
                                    soundUriOrKey = tone.key
                                },
                                label = { Text(tone.displayName) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            modifier = Modifier.weight(1f).testTag("alarm_pick_phone_audio_btn")
                        ) {
                            Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Phone Sound", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showOnlineDialog = true },
                            enabled = !downloadingTone,
                            modifier = Modifier.weight(1f).testTag("alarm_online_audio_btn")
                        ) {
                            if (downloadingTone) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Online URL", maxLines = 1)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Selected Sound: $soundName", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(soundType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            OutlinedButton(
                                onClick = {
                                    if (isPreviewing) {
                                        AlarmToneLibrary.stopPreview()
                                        isPreviewing = false
                                    } else {
                                        isPreviewing = true
                                        AlarmToneLibrary.playPreview(context, soundType, soundUriOrKey) {
                                            isPreviewing = false
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("alarm_preview_sound_btn")
                            ) {
                                Icon(
                                    imageVector = if (isPreviewing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPreviewing) "Stop" else "Preview")
                            }
                        }
                    }

                    Button(
                        onClick = {
                            AlarmToneLibrary.stopPreview()
                            isPreviewing = false
                            onScheduleAlarm(
                                topic,
                                notes,
                                combinedMillis,
                                repeatDaily,
                                soundType,
                                soundName,
                                soundUriOrKey,
                                speakTopicTts
                            )
                            topic = ""
                            notes = ""
                        },
                        modifier = Modifier.fillMaxWidth().testTag("alarm_save_btn")
                    ) {
                        Icon(Icons.Filled.Alarm, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Set Exact Alarm")
                    }
                }
            }
        }

        if (alarms.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No alarms set yet. Pick any date & time, set a topic, and choose a built-in studio tone, your own phone audio file, or download an online sound.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(alarms, key = { it.id }) { alarm ->
                AlarmItemCard(
                    alarm = alarm,
                    onToggle = { onToggleAlarmEnabled(alarm, it) },
                    onTestRing = { onRingNow(alarm) },
                    onDelete = { onDeleteAlarm(alarm.id) }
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
        ) { DatePicker(state = dateState) }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Select Alarm Time") },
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

    if (showOnlineDialog) {
        var urlInput by remember { mutableStateOf("") }
        var nameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOnlineDialog = false },
            title = { Text("Download Online Alarm Sound") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Sound Name") },
                        placeholder = { Text("e.g. Morning Flute") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Direct MP3 / WAV / OGG URL") },
                        placeholder = { Text("https://example.com/alarm.mp3") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDownloadOnlineTone(urlInput, nameInput) { downloaded ->
                            soundType = downloaded.soundType
                            soundName = downloaded.displayName
                            soundUriOrKey = downloaded.key
                        }
                        showOnlineDialog = false
                    },
                    enabled = urlInput.isNotBlank()
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showOnlineDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AlarmItemCard(
    alarm: CustomAlarmEntity,
    onToggle: (Boolean) -> Unit,
    onTestRing: () -> Unit,
    onDelete: () -> Unit
) {
    val whenStr = remember(alarm.triggerAtMillis, alarm.repeatDaily) {
        val pattern = if (alarm.repeatDaily) "'Daily' • hh:mm a" else "EEE, MMM dd • hh:mm a"
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(alarm.triggerAtMillis))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (alarm.isEnabled) EmeraldSignal.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(text = whenStr, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = alarm.topic,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Switch(checked = alarm.isEnabled, onCheckedChange = onToggle)
            }

            if (alarm.notes.isNotBlank()) {
                Text(text = alarm.notes, style = MaterialTheme.typography.bodyMedium)
            }

            Text(
                text = "Sound: ${alarm.soundName}${if (alarm.speakTopicTts) " • TTS Topic On" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onTestRing) {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test Ring")
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete alarm")
                }
            }
        }
    }
}

private fun resolveUriDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
