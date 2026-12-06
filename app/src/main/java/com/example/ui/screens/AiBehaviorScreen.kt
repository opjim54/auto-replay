package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.data.local.SettingsPreferences
import com.example.engine.GenderPresentation
import com.example.engine.Personality
import com.example.engine.ResponseLength
import com.example.ui.components.ChoiceChips
import com.example.ui.components.LevelSlider
import com.example.ui.components.SectionCard
import com.example.ui.components.SettingSwitchRow
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

typealias PrefsUpdate = (suspend (SettingsPreferences) -> Unit) -> Unit

@Composable
private fun SavableField(label: String, initial: String, placeholder: String, minLines: Int = 1, onSave: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            if (text != initial) {
                IconButton(onClick = { onSave(text) }) { Icon(Icons.Filled.Check, contentDescription = "Save") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiBehaviorScreen(
    settings: EchoSettings,
    onUpdate: PrefsUpdate,
    onImageConsent: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionCard(
                    title = "Reply voice & length",
                    icon = Icons.Filled.RecordVoiceOver,
                    subtitle = "Short, natural replies by default — no long unrelated paragraphs"
                ) {
                    Text("Who is speaking", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("OWNER", "ASSISTANT"),
                        selected = settings.replyIdentity,
                        label = { if (it == "OWNER") "As me (my voice)" else "As my assistant" },
                        onSelect = { v -> onUpdate { it.setReplyIdentity(v) } }
                    )
                    Text("Response length", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("AUTO") + ResponseLength.entries.map { it.name },
                        selected = settings.responseLength,
                        label = { if (it == "AUTO") "Auto (short/balanced)" else ResponseLength.parse(it)?.label ?: it },
                        onSelect = { v -> onUpdate { it.setResponseLength(v) } }
                    )
                }
            }

            item {
                SectionCard(
                    title = "AI character",
                    icon = Icons.Filled.Psychology,
                    subtitle = "Default for every chat — each contact/group can override it in Memory → Contacts / Groups",
                    accent = ElectricCyan
                ) {
                    ChoiceChips(
                        options = listOf("ADAPTIVE", "FIXED"),
                        selected = settings.characterMode,
                        label = { if (it == "ADAPTIVE") "Mixed / Adaptive" else "Fixed character" },
                        onSelect = { v -> onUpdate { it.setCharacterMode(v) } }
                    )
                    Text(
                        if (settings.characterMode == "ADAPTIVE")
                            "Adaptive reads meaning, mood and relationship of every message and picks the most suitable enabled character (never random, never romantic for non-partners). Manual per-contact choices always win."
                        else "The fixed character below is always used.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(if (settings.characterMode == "FIXED") "Fixed character" else "Fallback character", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Personality.entries.forEach { p ->
                            FilterChip(
                                selected = settings.defaultPersonality == p.name,
                                onClick = { onUpdate { it.setDefaultPersonality(p.name) } },
                                label = { Text("${p.emoji} ${p.label}") }
                            )
                        }
                    }
                    if (settings.characterMode == "ADAPTIVE") {
                        Text("Characters the adaptive mode may use", style = MaterialTheme.typography.labelLarge)
                        val enabled = settings.enabledPersonalities.ifEmpty { Personality.entries.map { it.name }.toSet() }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Personality.entries.forEach { p ->
                                val on = p.name in enabled
                                FilterChip(
                                    selected = on,
                                    onClick = {
                                        val next = if (on) enabled - p.name else enabled + p.name
                                        if (next.isNotEmpty()) onUpdate { it.setEnabledPersonalities(next) }
                                    },
                                    label = { Text("${p.emoji} ${p.label}") }
                                )
                            }
                        }
                    }
                    Text("Gender presentation", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = GenderPresentation.entries.map { it.name },
                        selected = settings.genderPresentation,
                        label = { GenderPresentation.parse(it).label },
                        onSelect = { v -> onUpdate { it.setGenderPresentation(v) } }
                    )
                    Text(
                        "Controls conversational style only — it never impersonates a real person.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LevelSlider("Personality intensity", settings.personalityIntensity, 1..5,
                        listOf("Very subtle", "Light", "Moderate", "Strong", "Very strong")) { v -> onUpdate { it.setPersonalityIntensity(v) } }
                    LevelSlider("Formality", settings.formality, 0..4,
                        listOf("Very casual", "Casual", "Neutral", "Polite", "Formal")) { v -> onUpdate { it.setFormality(v) } }
                    LevelSlider("Humor", settings.humorLevel, 0..4,
                        listOf("None", "Rare", "Light", "Frequent", "Very playful")) { v -> onUpdate { it.setHumorLevel(v) } }
                    LevelSlider("Romantic tone (partners only)", settings.romanticTone, 0..4,
                        listOf("None", "Subtle", "Warm", "Affectionate", "Very affectionate")) { v -> onUpdate { it.setRomanticTone(v) } }
                    LevelSlider("Emoji frequency", settings.emojiLevel, 0..4,
                        listOf("None", "Rare", "0–1", "1–2", "Expressive")) { v -> onUpdate { it.setEmojiLevel(v) } }
                    SettingSwitchRow("Poetic / literary language", "Allow rhythmic, literary phrasing when it fits", settings.poeticLanguage) { v -> onUpdate { it.setPoeticLanguage(v) } }
                    SettingSwitchRow("Use slang", "Natural everyday slang", settings.useSlang) { v -> onUpdate { it.setUseSlang(v) } }
                    SavableField(
                        label = "Custom character instructions (optional)",
                        initial = settings.customPersonalityText,
                        placeholder = "e.g. Always calm, never uses English words, ends with a smile",
                        minLines = 2
                    ) { v -> onUpdate { it.setCustomPersonalityText(v) } }
                }
            }

            item {
                SectionCard(
                    title = "Language & writing style",
                    icon = Icons.Filled.Translate,
                    subtitle = "Banglish stays Banglish, বাংলা stays বাংলা, English stays English"
                ) {
                    Text("Should AI reply using the same language and writing style as incoming messages?", style = MaterialTheme.typography.bodyMedium)
                    ChoiceChips(
                        options = listOf("MATCH", "PREFERRED", "ASK"),
                        selected = settings.languageMatchMode,
                        label = {
                            when (it) {
                                "MATCH" -> "Yes, match automatically"
                                "PREFERRED" -> "No, always my language"
                                else -> "Ask per contact/group"
                            }
                        },
                        onSelect = { v -> onUpdate { it.setLanguageMatchMode(v) } }
                    )
                    Text("Preferred language", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("Banglish", "Bangla", "English"),
                        selected = settings.preferredLanguage,
                        label = { it },
                        onSelect = { v -> onUpdate { it.setPreferredLanguage(v) } }
                    )
                    if (settings.languageMatchMode == "ASK") {
                        Text(
                            "Set Language mode inside each contact/group profile. Chats without a choice use automatic matching.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberFallback
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "Multiple messages",
                    icon = Icons.Filled.Schedule,
                    subtitle = "\"Hi\" + \"Kemon acho?\" + \"Kalke college jaba?\" → ONE coherent reply"
                ) {
                    LevelSlider(
                        "Wait for more messages", settings.aggregationWindowMs / 500, 2..24,
                        (2..24).map { "${it * 0.5}s" }
                    ) { v -> onUpdate { it.setAggregationWindowMs(v * 500) } }
                    LevelSlider(
                        "Maximum wait per batch", settings.aggregationMaxWaitMs / 1000, 4..45,
                        (4..45).map { "${it}s" }
                    ) { v -> onUpdate { it.setAggregationMaxWaitMs(v * 1000) } }
                    Text(
                        "Different chats and groups are handled in parallel; one slow chat never blocks the others.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(
                    title = "Memory brain",
                    icon = Icons.Filled.Memory,
                    subtitle = "Every chat & group has its own memory (\"mone rakho\", \"save it\", \"vuila jao\")",
                    accent = EmeraldSignal
                ) {
                    SettingSwitchRow("Memory system", "Short-term window + saved facts per chat", settings.memoryEnabled) { v -> onUpdate { it.setMemoryEnabled(v) } }
                    LevelSlider("Short-term window (messages per chat)", settings.shortTermWindow, 4..30, (4..30).map { "$it" }) { v -> onUpdate { it.setShortTermWindow(v) } }
                    Text(
                        "Long-term memories are only loaded when someone asks a memory question (e.g. \"Amar nam ki?\"), saving tokens and time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(title = "Image understanding (vision)", icon = Icons.Filled.Image, subtitle = "Photos are analyzed by free vision models only") {
                    SettingSwitchRow("Analyze incoming images", "Off = images are never sent to any AI provider", settings.imageAnalysisEnabled) { v -> onUpdate { it.setImageAnalysisEnabled(v) } }
                    SettingSwitchRow(
                        "I consent to sending received photos to the AI providers I enabled",
                        "Required before any image leaves this phone. Providers marked 'no images' in Privacy are always skipped.",
                        settings.imageConsentAccepted,
                        onCheckedChange = onImageConsent
                    )
                    Text(
                        "Many apps (e.g. WhatsApp, Messenger) only show \"📷 Photo\" in notifications — such images can't be accessed, and the AI will say so instead of guessing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(title = "Automatic reactions", icon = Icons.Filled.EmojiEmotions, subtitle = "Only where the app exposes an official reaction action") {
                    SettingSwitchRow("Enable reactions", "Never faked: unsupported apps are logged as 'not sent'", settings.reactionsEnabled) { v -> onUpdate { it.setReactionsEnabled(v) } }
                    ChoiceChips(
                        options = listOf("LOW", "MEDIUM", "HIGH"),
                        selected = settings.reactionFrequency,
                        label = { it.lowercase().replaceFirstChar { c -> c.uppercase() } },
                        onSelect = { v -> onUpdate { it.setReactionFrequency(v) } }
                    )
                    SavableField("Allowed reactions", settings.allowedReactions, "😍,❤️,😊,😂,🥺,😮,👍") { v -> onUpdate { it.setAllowedReactions(v) } }
                }
            }

            item {
                SectionCard(
                    title = "Foreground alert volume",
                    icon = Icons.Filled.VolumeUp,
                    subtitle = "Temporarily raises volume for important AI alerts, then restores it",
                    accent = CoralAlert
                ) {
                    SettingSwitchRow("Enable alert volume control", "Off by default. Respects Do Not Disturb.", settings.alertVolumeEnabled) { v -> onUpdate { it.setAlertVolumeEnabled(v) } }
                    Text("Volume stream", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("ALARM", "MEDIA"),
                        selected = settings.alertStream,
                        label = { if (it == "ALARM") "Alarm volume" else "Media volume" },
                        onSelect = { v -> onUpdate { it.setAlertStream(v) } }
                    )
                    Text("Trigger", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("EMERGENCY", "KEYWORDS", "EVERY_REPLY"),
                        selected = settings.alertTrigger,
                        label = {
                            when (it) {
                                "EMERGENCY" -> "Emergency messages"
                                "KEYWORDS" -> "My keywords"
                                else -> "Every AI reply"
                            }
                        },
                        onSelect = { v -> onUpdate { it.setAlertTrigger(v) } }
                    )
                    if (settings.alertTrigger == "KEYWORDS") {
                        SavableField("Keywords (comma separated)", settings.alertKeywords, "ammu, hospital, urgent") { v -> onUpdate { it.setAlertKeywords(v) } }
                    }
                    LevelSlider("Alert duration", settings.alertDurationSec, 3..60, (3..60).map { "${it}s" }) { v -> onUpdate { it.setAlertDurationSec(v) } }
                }
            }
        }
    }
}
