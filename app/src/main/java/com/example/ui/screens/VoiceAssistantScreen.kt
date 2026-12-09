package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ai.VoiceLiveState
import com.example.ai.VoiceSessionMode
import com.example.ai.VoiceTurnResult
import com.example.data.local.TrainedTaskEntity
import com.example.ui.i18n.tr
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal

@Composable
fun VoiceAssistantScreen(
    liveState: VoiceLiveState,
    voiceBusy: Boolean,
    wakeWordName: String,
    backgroundVoiceEnabled: Boolean,
    wakeServiceStatus: String,
    wakeServiceActive: Boolean,
    wakeLastHeard: String,
    wakeLastExecuted: String,
    history: List<VoiceTurnResult>,
    trainedTasks: List<TrainedTaskEntity>,
    onToggleVoiceChat: () -> Unit,
    onStartVoiceCommand: () -> Unit,
    onStopVoiceCommand: () -> Unit,
    onToggleGeminiLive: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onSaveWakeWordName: (String) -> Unit,
    onToggleBackgroundVoice: (Boolean) -> Unit,
    onSubmitTextCommand: (String) -> Unit,
    onSaveCurrentSettingsPreset: (String) -> Unit,
    onRunTrainedTask: (TrainedTaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var commandInput by remember { mutableStateOf("") }
    var wakeNameInput by remember(wakeWordName) { mutableStateOf(wakeWordName) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSaveSettingsDialog by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingAction?.invoke()
        }
        pendingAction = null
    }

    fun withMicPermission(action: () -> Unit) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            action()
        } else {
            pendingAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val isVoiceChat = liveState.mode == VoiceSessionMode.VOICE_CHAT
    val isLive = liveState.mode == VoiceSessionMode.LIVE_CONVERSATION
    val isListening = liveState.mode == VoiceSessionMode.LISTENING_COMMAND
    val activeVoice = isVoiceChat || isLive || isListening

    val pulseTransition = rememberInfiniteTransition(label = "orbPulse")
    val orbScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (activeVoice) 1.09f else 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (activeVoice) 650 else 1800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Voice Co-Pilot Hero Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(
                        1.5.dp,
                        if (isVoiceChat || isLive) EmeraldSignal
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    ),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(124.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_voice_orb),
                                contentDescription = "EchoPilot Acoustic Voice Orb",
                                modifier = Modifier
                                    .size(116.dp)
                                    .scale(orbScale)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (activeVoice) EmeraldSignal.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = liveState.statusText,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (activeVoice) EmeraldSignal else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        if (liveState.liveTranscriptUser.isNotBlank() || liveState.liveTranscriptAi.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (liveState.liveTranscriptUser.isNotBlank()) {
                                        Text(
                                            text = tr("You: ", "আপনি: ") + liveState.liveTranscriptUser,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (liveState.liveTranscriptAi.isNotBlank()) {
                                        Text(
                                            text = "JimPilot: ${liveState.liveTranscriptAi}",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }

                        if (!liveState.errorText.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CoralAlert.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = liveState.errorText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CoralAlert,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = onDismissVoiceError,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = tr("Dismiss error", "এরর বন্ধ করুন"), tint = CoralAlert, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        // Primary Continuous Voice Chat button
                        Button(
                            onClick = { withMicPermission { onToggleVoiceChat() } },
                            modifier = Modifier.fillMaxWidth().testTag("voice_chat_toggle_btn"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isVoiceChat) CoralAlert else EmeraldSignal,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = if (isVoiceChat) Icons.Filled.Stop else Icons.Filled.RecordVoiceOver,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (isVoiceChat) tr("End Voice Chat", "ভয়েস চ্যাট বন্ধ করুন") else tr("Start Hands-Free Voice Chat", "হ্যান্ডস-ফ্রি ভয়েস চ্যাট শুরু করুন"))
                        }

                        // Secondary quick command & Gemini Live buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (isListening) {
                                        onStopVoiceCommand()
                                    } else {
                                        withMicPermission { onStartVoiceCommand() }
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("voice_command_btn"),
                                border = BorderStroke(
                                    1.dp,
                                    if (isListening) CoralAlert else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = null,
                                    tint = if (isListening) CoralAlert else MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isListening) tr("Stop", "থামান") else tr("Quick Command", "দ্রুত কমান্ড"))
                            }

                            OutlinedButton(
                                onClick = { withMicPermission { onToggleGeminiLive() } },
                                modifier = Modifier.weight(1f).testTag("gemini_live_btn"),
                                border = BorderStroke(
                                    1.dp,
                                    if (isLive) EmeraldSignal else MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Icon(
                                    imageVector = if (isLive) Icons.Filled.Stop else Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = if (isLive) EmeraldSignal else MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isLive) tr("End Live", "লাইভ বন্ধ") else tr("Gemini Live", "Gemini লাইভ"))
                            }
                        }
                    }
                }
            }

            // Background Wake-Word Guard (Works outside app)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.dp,
                        if (backgroundVoiceEnabled) EmeraldSignal.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Hearing,
                                    contentDescription = null,
                                    tint = if (backgroundVoiceEnabled) EmeraldSignal else MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = tr("Background Wake-Word Assistant", "ব্যাকগ্রাউন্ড ওয়েক-ওয়ার্ড অ্যাসিস্ট্যান্ট"),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = tr("Works outside app. Say '$wakeWordName <command>'.", "অ্যাপের বাইরেও কাজ করে। '$wakeWordName <কমান্ড>' বলুন।"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = backgroundVoiceEnabled,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        withMicPermission { onToggleBackgroundVoice(true) }
                                    } else {
                                        onToggleBackgroundVoice(false)
                                    }
                                },
                                modifier = Modifier.testTag("background_wake_switch")
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (wakeServiceActive) EmeraldSignal.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = tr("Status: ", "অবস্থা: ") + wakeServiceStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (wakeServiceActive) EmeraldSignal else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = wakeNameInput,
                                onValueChange = { wakeNameInput = it },
                                label = { Text(tr("Assistant Wake Name (e.g. Jim)", "অ্যাসিস্ট্যান্টের ডাক নাম (যেমন: Jim)")) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("wake_name_input")
                            )
                            Button(
                                onClick = { onSaveWakeWordName(wakeNameInput) },
                                enabled = wakeNameInput.isNotBlank(),
                                modifier = Modifier.testTag("save_wake_name_btn")
                            ) {
                                Text(tr("Set Name", "নাম সেট করুন"))
                            }
                        }

                        if (wakeLastHeard.isNotBlank() || wakeLastExecuted.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (wakeLastHeard.isNotBlank()) {
                                        Text(
                                            text = tr("Last Heard: ", "সর্বশেষ শুনেছে: ") + "\"$wakeLastHeard\"",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (wakeLastExecuted.isNotBlank()) {
                                        Text(
                                            text = tr("Action: ", "কাজ: ") + wakeLastExecuted,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldSignal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Text Command + Save Current Settings to Memory
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            label = { Text(tr("Speak or type any command / setting to save", "যেকোনো কমান্ড বলুন বা লিখুন")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("voice_text_input")
                        )
                        IconButton(
                            onClick = {
                                if (commandInput.isNotBlank()) {
                                    onSubmitTextCommand(commandInput)
                                    commandInput = ""
                                }
                            },
                            enabled = !voiceBusy && commandInput.isNotBlank(),
                            modifier = Modifier.size(48.dp).testTag("voice_send_btn")
                        ) {
                            if (voiceBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = tr("Send command", "কমান্ড পাঠান"),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showSaveSettingsDialog = true },
                        modifier = Modifier.fillMaxWidth().testTag("save_current_settings_btn")
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Save Current Settings to Memory Preset", "বর্তমান সেটিংস মেমোরি প্রিসেটে সেভ করুন"))
                    }
                }
            }

            // Saved Settings Memory & Quick Phone Controls
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = tr("Saved Settings Presets & Quick Controls", "সেভ করা সেটিংস প্রিসেট ও কুইক কন্ট্রোল"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        trainedTasks.forEach { task ->
                            AssistChip(
                                onClick = { onRunTrainedTask(task) },
                                label = { Text("${task.taskName} (${task.usageCount})") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = EmeraldSignal
                                    )
                                }
                            )
                        }
                        listOf(
                            "$wakeWordName yt te trending song search kore de",
                            "Save current settings as Work Mode",
                            "Turn on pause while using phone",
                            "Open Wi-Fi settings",
                            "Turn on flashlight"
                        ).forEach { quickCmd ->
                            AssistChip(
                                onClick = { onSubmitTextCommand(quickCmd) },
                                label = { Text(quickCmd) }
                            )
                        }
                    }
                }
            }

            // Voice & Action History
            if (history.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tr(
                                "Tap 'Start Hands-Free Voice Chat' to talk continuously without the mic shutting off. Say things like: \"Auto reply ON kor ar pause while using phone ON kore eta memory te Study Mode name save rakh\".",
                                "মাইক বন্ধ হওয়া ছাড়াই একটানা কথা বলতে 'হ্যান্ডস-ফ্রি ভয়েস চ্যাট' চাপুন। যেমন বলতে পারেন: \"অটো রিপ্লাই চালু কর আর Study Mode নামে মেমোরিতে সেভ রাখ\"।"
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(history) { turn ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = tr("You: ", "আপনি: ") + turn.userText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = turn.assistantText,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (turn.executedActions.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = EmeraldSignal.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = tr("Executed: ", "সম্পন্ন: ") + turn.executedActions,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldSignal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (!turn.savedWorkflowName.isNullOrBlank()) {
                                Text(
                                    text = tr("Saved to Memory: ", "মেমোরিতে সেভ: ") + "'${turn.savedWorkflowName}'",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Text(
                                text = tr("Engine: ", "ইঞ্জিন: ") + turn.providerUsed,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveSettingsDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveSettingsDialog = false },
            title = { Text(tr("Save Settings to Memory", "সেটিংস মেমোরিতে সেভ করুন")) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text(tr("Preset Name (e.g. Office Mode, Sleep Guard)", "প্রিসেটের নাম (যেমন: Office Mode)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCurrentSettingsPreset(presetName)
                        showSaveSettingsDialog = false
                    },
                    enabled = presetName.isNotBlank()
                ) { Text(tr("Save", "সেভ")) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveSettingsDialog = false }) { Text(tr("Cancel", "বাতিল")) }
            }
        )
    }
}
