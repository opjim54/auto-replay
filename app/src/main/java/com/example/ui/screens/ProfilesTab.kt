package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ChatType
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.SupportedMessagingApps
import com.example.engine.AddressForm
import com.example.engine.ChatIdentity
import com.example.engine.GenderPresentation
import com.example.engine.Personality
import com.example.engine.ResponseLength
import com.example.ui.components.ChoiceChips
import com.example.ui.components.LevelSlider
import com.example.ui.components.SettingSwitchRow
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

private val CONTACT_RELATIONSHIPS = listOf(
    "Best friend", "Friend", "Girlfriend", "Boyfriend", "Partner / Spouse", "Close person", "Classmate",
    "Parent", "Sibling", "Elder relative", "Relative", "Teacher", "Colleague", "Professional contact", "Other"
)

@Composable
fun ProfileCard(
    profile: ConversationProfileEntity,
    whitelistStatus: String?,
    onEdit: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val isGroup = profile.chatType == ChatType.GROUP
    val accent = if (profile.isActive) (if (isGroup) ElectricCyan else EmeraldSignal) else MaterialTheme.colorScheme.outline
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(40.dp).background(accent.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (isGroup) Icons.Filled.Groups else Icons.Filled.Person, contentDescription = null, tint = accent)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(profile.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(
                            profile.relationship.ifBlank { null },
                            profile.nickname.takeIf { it.isNotBlank() }?.let { "“$it”" },
                            if (profile.appPackage.isBlank()) "All apps" else SupportedMessagingApps.labelFor(profile.appPackage)
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = profile.isActive, onCheckedChange = onToggleActive)
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CoralAlert) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(AddressForm.parse(profile.addressForm).label, EmeraldSignal)
                StatusPill(
                    Personality.parse(profile.personality)?.let { "${it.emoji} ${it.label}" }
                        ?: if (profile.characterMode == "ADAPTIVE") "Adaptive" else "Default character",
                    ElectricCyan
                )
                if (profile.languageMode != "DEFAULT") StatusPill(if (profile.languageMode == "MATCH") "Match language" else profile.preferredLanguage.ifBlank { "Preferred lang" }, ElectricCyan)
                if (isGroup) StatusPill("Reply: ${profile.replyFrequency.lowercase().replace('_', ' ')}", AmberFallback)
                whitelistStatus?.let { StatusPill(it, if (it == "Allowed") EmeraldSignal else if (it == "Blocked") CoralAlert else AmberFallback) }
                if (!profile.autoReplyEnabled) StatusPill("Auto-reply OFF", CoralAlert)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, placeholder: String = "", minLines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotBlank()) Text(placeholder) },
        minLines = minLines,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(4.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
}

/**
 * Full-screen editor for Contact Details / Group Details (sections 2–6 of the spec): relationship,
 * form of address, language matching, character, gender, tone levels, context notes and — for
 * groups — purpose, members, inside jokes, reply frequency, sender restrictions and whitelist.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditorDialog(
    initial: ConversationProfileEntity?,
    chatType: String,
    groupRules: List<GroupChatRuleEntity>,
    onDismiss: () -> Unit,
    onSave: (ConversationProfileEntity) -> Unit,
    onSetGroupList: (name: String, pkg: String, listType: String?) -> Unit
) {
    val isGroup = chatType == ChatType.GROUP
    var draft by remember {
        mutableStateOf(initial ?: ConversationProfileEntity(chatType = chatType, displayName = "", matchKey = ""))
    }
    var customLevels by remember { mutableStateOf((initial?.formality ?: -1) >= 0) }
    val currentRule = groupRules.filter { it.isEnabled }
        .firstOrNull { draft.displayName.isNotBlank() && ChatIdentity.namesMatch(it.groupName, draft.displayName) &&
            (it.platformPackage.isBlank() || draft.appPackage.isBlank() || it.platformPackage == draft.appPackage) }
    val listStatus = when (currentRule?.listType) { "ALLOW" -> "ALLOW"; "BLOCK" -> "BLOCK"; else -> "NONE" }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                    Text(
                        (if (initial == null) "New " else "Edit ") + if (isGroup) "Group Details" else "Contact Details",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onSave(draft) }, enabled = draft.displayName.isNotBlank()) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Save")
                    }
                }
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionTitle("Identity")
                    Field(if (isGroup) "Group name (exactly as shown in the app)" else "Contact name (as shown in notifications)", draft.displayName,
                        if (isGroup) "DEPARTMENT OF BANGLA (ADDA GROUP)" else "Hafsa") { draft = draft.copy(displayName = it) }
                    if (!isGroup) Field("Nickname (optional)", draft.nickname, "e.g. Hafu") { draft = draft.copy(nickname = it) }
                    Text("Platform", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("") + SupportedMessagingApps.ALL.map { it.packageName },
                        selected = draft.appPackage,
                        label = { if (it.isBlank()) "All apps" else SupportedMessagingApps.labelFor(it) },
                        onSelect = { draft = draft.copy(appPackage = it) }
                    )

                    if (!isGroup) {
                        SectionTitle("Relationship & form of address")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CONTACT_RELATIONSHIPS.forEach { rel ->
                                FilterChip(selected = draft.relationship == rel, onClick = { draft = draft.copy(relationship = rel) }, label = { Text(rel) })
                            }
                        }
                    } else {
                        SectionTitle("Form of address in this group")
                    }
                    ChoiceChips(
                        options = AddressForm.entries.toList(),
                        selected = AddressForm.parse(draft.addressForm),
                        label = { if (it == AddressForm.AUTO) "Auto (relationship based)" else it.label },
                        onSelect = { draft = draft.copy(addressForm = it.name) }
                    )
                    Text(
                        "Auto: friends / best friends / partners / close people → তুমি, professionals → আপনি. তুই is used ONLY if you pick it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (draft.addressForm == AddressForm.CUSTOM.name) {
                        Field("Custom form of address", draft.customAddress, "e.g. call her 'Apu' and use apni") { draft = draft.copy(customAddress = it) }
                    }

                    SectionTitle("Language & writing style")
                    ChoiceChips(
                        options = listOf("DEFAULT", "MATCH", "PREFERRED"),
                        selected = draft.languageMode,
                        label = { when (it) { "MATCH" -> "Match their language & style"; "PREFERRED" -> "Always my language"; else -> "Use global setting" } },
                        onSelect = { draft = draft.copy(languageMode = it) }
                    )
                    ChoiceChips(
                        options = listOf("", "Banglish", "Bangla", "English"),
                        selected = draft.preferredLanguage,
                        label = { it.ifBlank { "Default language" } },
                        onSelect = { draft = draft.copy(preferredLanguage = it) }
                    )
                    Field("Preferred writing style (optional)", draft.writingStyle, "e.g. short lowercase Banglish, no full stops") { draft = draft.copy(writingStyle = it) }

                    SectionTitle("AI character")
                    ChoiceChips(
                        options = listOf("DEFAULT", "FIXED", "ADAPTIVE"),
                        selected = draft.characterMode,
                        label = { when (it) { "FIXED" -> "Fixed"; "ADAPTIVE" -> "Mixed / Adaptive"; else -> "Global default" } },
                        onSelect = { draft = draft.copy(characterMode = it) }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = draft.personality.isBlank(), onClick = { draft = draft.copy(personality = "") }, label = { Text("Default") })
                        Personality.entries.forEach { p ->
                            FilterChip(selected = draft.personality == p.name, onClick = { draft = draft.copy(personality = p.name) }, label = { Text("${p.emoji} ${p.label}") })
                        }
                    }
                    ChoiceChips(
                        options = listOf("DEFAULT") + GenderPresentation.entries.map { it.name },
                        selected = draft.gender,
                        label = { if (it == "DEFAULT") "Default gender style" else GenderPresentation.parse(it).label },
                        onSelect = { draft = draft.copy(gender = it) }
                    )
                    ChoiceChips(
                        options = listOf("DEFAULT") + ResponseLength.entries.map { it.name },
                        selected = draft.replyLength,
                        label = { if (it == "DEFAULT") "Default length" else ResponseLength.parse(it)?.label ?: it },
                        onSelect = { draft = draft.copy(replyLength = it) }
                    )
                    SettingSwitchRow("Custom tone levels", "Override intensity, formality, humor, romance and emoji for this chat", customLevels) { on ->
                        customLevels = on
                        draft = if (on) draft.copy(personalityIntensity = 3, formality = 2, romanticTone = 1, humorLevel = 2, emojiLevel = 2)
                        else draft.copy(personalityIntensity = -1, formality = -1, romanticTone = -1, humorLevel = -1, emojiLevel = -1)
                    }
                    if (customLevels) {
                        LevelSlider("Intensity", draft.personalityIntensity.coerceIn(1, 5), 1..5, listOf("Very subtle", "Light", "Moderate", "Strong", "Very strong")) { draft = draft.copy(personalityIntensity = it) }
                        LevelSlider("Formality", draft.formality.coerceIn(0, 4), 0..4, listOf("Very casual", "Casual", "Neutral", "Polite", "Formal")) { draft = draft.copy(formality = it) }
                        LevelSlider("Humor", draft.humorLevel.coerceIn(0, 4), 0..4, listOf("None", "Rare", "Light", "Frequent", "Very playful")) { draft = draft.copy(humorLevel = it) }
                        LevelSlider("Romantic tone", draft.romanticTone.coerceIn(0, 4), 0..4, listOf("None", "Subtle", "Warm", "Affectionate", "Very affectionate")) { draft = draft.copy(romanticTone = it) }
                        LevelSlider("Emoji", draft.emojiLevel.coerceIn(0, 4), 0..4, listOf("None", "Rare", "0–1", "1–2", "Expressive")) { draft = draft.copy(emojiLevel = it) }
                    }
                    SettingSwitchRow("Poetic language", null, draft.poeticLanguage) { draft = draft.copy(poeticLanguage = it) }
                    SettingSwitchRow("Use slang", null, draft.useSlang) { draft = draft.copy(useSlang = it) }
                    Field("Custom character instructions", draft.customPersonality, "Your own instructions for this chat", 2) { draft = draft.copy(customPersonality = it) }

                    if (isGroup) {
                        SectionTitle("Group context")
                        Field("Group purpose", draft.groupPurpose, "e.g. Bangla department friends' adda") { draft = draft.copy(groupPurpose = it) }
                        Field("Group background / important context", draft.context, "", 2) { draft = draft.copy(context = it) }
                        Field("Members (one per line: Name – relationship – nickname)", draft.members, "Rafi – best friend – Rafu", 3) { draft = draft.copy(members = it) }
                        Field("Inside jokes", draft.insideJokes, "", 2) { draft = draft.copy(insideJokes = it) }
                        Text("Reply frequency", style = MaterialTheme.typography.labelLarge)
                        ChoiceChips(
                            options = listOf("SMART", "ALWAYS", "MENTIONS_ONLY"),
                            selected = draft.replyFrequency,
                            label = { when (it) { "ALWAYS" -> "Reply to every batch"; "MENTIONS_ONLY" -> "Only when I'm mentioned"; else -> "Smart (AI decides)" } },
                            onSelect = { draft = draft.copy(replyFrequency = it) }
                        )
                        Field("Allowed senders (optional, comma separated)", draft.allowedSenders, "Only reply when these members write") { draft = draft.copy(allowedSenders = it) }
                        Text("Whitelist status", style = MaterialTheme.typography.labelLarge)
                        ChoiceChips(
                            options = listOf("ALLOW", "BLOCK", "NONE"),
                            selected = listStatus,
                            label = { when (it) { "ALLOW" -> "Allowed group"; "BLOCK" -> "Blocked group"; else -> "Not listed" } },
                            onSelect = { choice ->
                                if (draft.displayName.isNotBlank()) onSetGroupList(draft.displayName, draft.appPackage, if (choice == "NONE") null else choice)
                            }
                        )
                    } else {
                        SectionTitle("About this person (used only when relevant)")
                        Field("Shared interests", draft.interests, "cricket, Humayun Ahmed novels") { draft = draft.copy(interests = it) }
                        Field("Important personal context", draft.context, "e.g. studies at DU, exam next week", 2) { draft = draft.copy(context = it) }
                        Field("Conversation preferences", draft.preferences, "e.g. likes short replies, hates voice notes") { draft = draft.copy(preferences = it) }
                        Field("Additional notes", draft.notes, "", 2) { draft = draft.copy(notes = it) }
                    }
                    Field("Topics to avoid", draft.topicsToAvoid, "politics, exam results") { draft = draft.copy(topicsToAvoid = it) }
                    Field("Special instructions", draft.specialInstructions, "", 2) { draft = draft.copy(specialInstructions = it) }

                    SectionTitle("Behaviour")
                    SettingSwitchRow("Auto-reply enabled", "Turn off to never auto-reply in this chat", draft.autoReplyEnabled) { draft = draft.copy(autoReplyEnabled = it) }
                    SettingSwitchRow("Reactions", "Allow automatic reactions here (if the app supports them)", draft.reactionsEnabled) { draft = draft.copy(reactionsEnabled = it) }
                    SettingSwitchRow("Share notes with AI", "Requires the global 'Share contact & group notes' consent too", draft.shareWithAi) { draft = draft.copy(shareWithAi = it) }
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}

@Composable
fun ConfirmDeleteDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text("Delete", color = CoralAlert) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
