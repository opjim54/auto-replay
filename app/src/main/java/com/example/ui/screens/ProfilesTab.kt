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
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ChatType
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.SupportedMessagingApps
import com.example.engine.AddressForm
import com.example.engine.ChatIdentity
import com.example.engine.GenderPresentation
import com.example.engine.GroupMemberMatcher
import com.example.engine.Personality
import com.example.engine.ResponseLength
import com.example.ui.components.ChoiceChips
import com.example.ui.components.LevelSlider
import com.example.ui.components.SettingSwitchRow
import com.example.ui.components.StatusPill
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.localizedDescription
import com.example.ui.i18n.localizedLabel
import com.example.ui.i18n.localizedRelationship
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

private val CONTACT_RELATIONSHIPS = listOf(
    "Best friend", "Friend", "Girlfriend", "Boyfriend", "Partner / Spouse", "Close person", "Classmate",
    "Parent", "Sibling", "Elder relative", "Relative", "Teacher", "Colleague", "Professional contact", "Other"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileCard(
    profile: ConversationProfileEntity,
    whitelistStatus: String?,
    groupMemberCount: Int = 0,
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
                            profile.relationship.ifBlank { null }?.let { localizedRelationship(it) },
                            profile.nickname.takeIf { it.isNotBlank() }?.let { "“$it”" },
                            if (profile.appPackage.isBlank()) tr("All apps", "সব অ্যাপ") else SupportedMessagingApps.labelFor(profile.appPackage)
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = profile.isActive, onCheckedChange = onToggleActive)
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "মুছুন"), tint = CoralAlert)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(AddressForm.parse(profile.addressForm).localizedLabel(), EmeraldSignal)
                StatusPill(
                    Personality.parse(profile.personality)?.let { "${it.emoji} ${it.localizedLabel()}" }
                        ?: if (profile.characterMode == "ADAPTIVE") tr("Adaptive", "অ্যাডাপ্টিভ") else tr("Default character", "ডিফল্ট ক্যারেক্টার"),
                    ElectricCyan
                )
                if (profile.languageMode != "DEFAULT") {
                    StatusPill(
                        if (profile.languageMode == "MATCH") tr("Match language", "ভাষা ম্যাচ")
                        else profile.preferredLanguage.ifBlank { tr("Preferred lang", "পছন্দের ভাষা") },
                        ElectricCyan
                    )
                }
                if (isGroup) {
                    val freqLabel = when (profile.replyFrequency) {
                        "ALWAYS" -> tr("Every batch", "প্রতিটি ব্যাচে")
                        "MENTIONS_ONLY" -> tr("Mentions only", "শুধু মেনশনে")
                        else -> tr("Smart", "স্মার্ট")
                    }
                    StatusPill("${tr("Reply", "রিপ্লাই")}: $freqLabel", AmberFallback)
                }
                if (isGroup && groupMemberCount > 0) StatusPill(tr("$groupMemberCount member(s)", "$groupMemberCount মেম্বার"), EmeraldSignal)
                whitelistStatus?.let {
                    val localizedRule = when (it) {
                        "Allowed" -> tr("Allowed", "অনুমোদিত")
                        "Blocked" -> tr("Blocked", "ব্লকড")
                        else -> tr("Not in whitelist", "হোয়াইটলিস্টে নেই")
                    }
                    StatusPill(localizedRule, if (it == "Allowed") EmeraldSignal else if (it == "Blocked") CoralAlert else AmberFallback)
                }
                if (!profile.autoReplyEnabled) StatusPill(tr("Auto-reply OFF", "অটো-রিপ্লাই বন্ধ"), CoralAlert)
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
    initialMembers: List<GroupMemberEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (ConversationProfileEntity) -> Unit,
    onSaveWithMembers: ((ConversationProfileEntity, List<GroupMemberEntity>) -> Unit)? = null,
    onSetGroupList: (name: String, pkg: String, listType: String?) -> Unit
) {
    val isGroup = chatType == ChatType.GROUP
    val isBn = LocalIsBn.current
    var draft by remember {
        mutableStateOf(initial ?: ConversationProfileEntity(chatType = chatType, displayName = "", matchKey = ""))
    }
    var membersList by remember(initial?.id) {
        mutableStateOf(
            initialMembers.ifEmpty {
                if (isGroup && !initial?.members.isNullOrBlank()) {
                    GroupMemberMatcher.parseLegacyMembersText(initial?.id ?: 0L, initial!!.members)
                } else {
                    emptyList()
                }
            }
        )
    }
    var showMemberDialog by remember { mutableStateOf(false) }
    var editingMemberIdx by remember { mutableStateOf<Int?>(null) }
    var customLevels by remember { mutableStateOf((initial?.formality ?: -1) >= 0) }
    val currentRule = groupRules.filter { it.isEnabled }
        .firstOrNull { draft.displayName.isNotBlank() && ChatIdentity.namesMatch(it.groupName, draft.displayName) &&
            (it.platformPackage.isBlank() || draft.appPackage.isBlank() || it.platformPackage == draft.appPackage) }
    val listStatus = when (currentRule?.listType) { "ALLOW" -> "ALLOW"; "BLOCK" -> "BLOCK"; else -> "NONE" }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = tr("Close", "বন্ধ করুন")) }
                    Text(
                        if (isGroup) {
                            if (initial == null) tr("New Group Details", "নতুন গ্রুপ ডিটেইলস") else tr("Edit Group Details", "গ্রুপ ডিটেইলস এডিট")
                        } else {
                            if (initial == null) tr("New Contact Details", "নতুন কন্টাক্ট ডিটেইলস") else tr("Edit Contact Details", "কন্টাক্ট ডিটেইলস এডিট")
                        },
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (isGroup && onSaveWithMembers != null) {
                                onSaveWithMembers(draft, membersList)
                            } else {
                                onSave(draft)
                            }
                        },
                        enabled = draft.displayName.isNotBlank(),
                        modifier = Modifier.testTag("profile_save_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(tr(" Save", " সেভ"))
                    }
                }
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionTitle(tr("Identity", "পরিচয়"))
                    Field(
                        if (isGroup) tr("Group name (exactly as shown in the app)", "গ্রুপের নাম (অ্যাপে যেমন দেখায়)")
                        else tr("Contact name (as shown in notifications)", "কন্টাক্টের নাম (নোটিফিকেশনে যেমন দেখায়)"),
                        draft.displayName,
                        if (isGroup) "DEPARTMENT OF BANGLA (ADDA GROUP)" else "Hafsa"
                    ) { draft = draft.copy(displayName = it) }
                    if (!isGroup) Field(tr("Nickname (optional)", "ডাকনাম (ঐচ্ছিক)"), draft.nickname, tr("e.g. Hafu", "যেমন: হাফু")) { draft = draft.copy(nickname = it) }
                    Text(tr("Platform", "প্ল্যাটফর্ম"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("") + SupportedMessagingApps.ALL.map { it.packageName },
                        selected = draft.appPackage,
                        label = { if (it.isBlank()) tr(isBn, "All apps", "সব অ্যাপ") else SupportedMessagingApps.labelFor(it) },
                        onSelect = { draft = draft.copy(appPackage = it) }
                    )

                    if (!isGroup) {
                        SectionTitle(tr("Relationship & form of address", "সম্পর্ক ও সম্বোধন"))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CONTACT_RELATIONSHIPS.forEach { rel ->
                                FilterChip(selected = draft.relationship == rel, onClick = { draft = draft.copy(relationship = rel) }, label = { Text(localizedRelationship(rel)) })
                            }
                        }
                    } else {
                        SectionTitle(tr("Form of address in this group", "এই গ্রুপে সম্বোধনের ধরন"))
                    }
                    ChoiceChips(
                        options = AddressForm.entries.toList(),
                        selected = AddressForm.parse(draft.addressForm),
                        label = { if (it == AddressForm.AUTO) tr(isBn, "Auto (relationship based)", "অটো (সম্পর্ক অনুযায়ী)") else it.localizedLabel(isBn) },
                        onSelect = { draft = draft.copy(addressForm = it.name) }
                    )
                    Text(
                        tr(
                            "Auto: friends / best friends / partners / close people → তুমি, professionals → আপনি. তুই is used ONLY if you pick it here.",
                            "অটো: বন্ধু / কাছের মানুষ → তুমি, প্রফেশনাল / বয়োজ্যেষ্ঠ → আপনি। শুধু এখানে বেছে নিলেই 'তুই' ব্যবহার হবে।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (draft.addressForm == AddressForm.CUSTOM.name) {
                        Field(tr("Custom form of address", "কাস্টম সম্বোধন"), draft.customAddress, tr("e.g. call her 'Apu' and use apni", "যেমন: তাকে 'আপু' বলে আপনি করে বলবে")) { draft = draft.copy(customAddress = it) }
                    }

                    SectionTitle(tr("Language & writing style", "ভাষা ও লেখার ধরন"))
                    ChoiceChips(
                        options = listOf("DEFAULT", "MATCH", "PREFERRED"),
                        selected = draft.languageMode,
                        label = {
                            when (it) {
                                "MATCH" -> tr(isBn, "Match their language & style", "তাদের ভাষা ও স্টাইল ম্যাচ")
                                "PREFERRED" -> tr(isBn, "Always my language", "সবসময় আমার ভাষা")
                                else -> tr(isBn, "Use global setting", "গ্লোবাল সেটিংস ব্যবহার")
                            }
                        },
                        onSelect = { draft = draft.copy(languageMode = it) }
                    )
                    ChoiceChips(
                        options = listOf("", "Banglish", "Bangla", "English"),
                        selected = draft.preferredLanguage,
                        label = {
                            when (it) {
                                "" -> tr(isBn, "Default language", "ডিফল্ট ভাষা")
                                "Bangla" -> tr(isBn, "Bangla", "বাংলা")
                                else -> it
                            }
                        },
                        onSelect = { draft = draft.copy(preferredLanguage = it) }
                    )
                    Field(tr("Preferred writing style (optional)", "পছন্দের লেখার ধরন (ঐচ্ছিক)"), draft.writingStyle, tr("e.g. short lowercase Banglish, no full stops", "যেমন: ছোট Banglish বা খাঁটি বাংলা")) { draft = draft.copy(writingStyle = it) }

                    SectionTitle(tr("AI character", "AI ক্যারেক্টার"))
                    ChoiceChips(
                        options = listOf("DEFAULT", "FIXED", "ADAPTIVE"),
                        selected = draft.characterMode,
                        label = {
                            when (it) {
                                "FIXED" -> tr(isBn, "Fixed", "নির্দিষ্ট (Fixed)")
                                "ADAPTIVE" -> tr(isBn, "Mixed / Adaptive", "মিশ্র / অ্যাডাপ্টিভ")
                                else -> tr(isBn, "Global default", "গ্লোবাল ডিফল্ট")
                            }
                        },
                        onSelect = { draft = draft.copy(characterMode = it) }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = draft.personality.isBlank(), onClick = { draft = draft.copy(personality = "") }, label = { Text(tr("Default", "ডিফল্ট")) })
                        Personality.entries.forEach { p ->
                            FilterChip(selected = draft.personality == p.name, onClick = { draft = draft.copy(personality = p.name) }, label = { Text("${p.emoji} ${p.localizedLabel()}") })
                        }
                    }
                    ChoiceChips(
                        options = listOf("DEFAULT") + GenderPresentation.entries.map { it.name },
                        selected = draft.gender,
                        label = { if (it == "DEFAULT") tr(isBn, "Default gender style", "ডিফল্ট জেন্ডার স্টাইল") else GenderPresentation.parse(it).localizedLabel(isBn) },
                        onSelect = { draft = draft.copy(gender = it) }
                    )
                    ChoiceChips(
                        options = listOf("DEFAULT") + ResponseLength.entries.map { it.name },
                        selected = draft.replyLength,
                        label = { if (it == "DEFAULT") tr(isBn, "Default length", "ডিফল্ট দৈর্ঘ্য") else ResponseLength.parse(it)?.localizedLabel(isBn) ?: it },
                        onSelect = { draft = draft.copy(replyLength = it) }
                    )
                    SettingSwitchRow(
                        tr("Custom tone levels", "কাস্টম টোন লেভেল"),
                        tr("Override intensity, formality, humor, romance and emoji for this chat", "এই চ্যাটের জন্য তীব্রতা, ফর্মালিটি, হাস্যরস, রোমান্স ও ইমোজি আলাদা করুন"),
                        customLevels
                    ) { on ->
                        customLevels = on
                        draft = if (on) draft.copy(personalityIntensity = 3, formality = 2, romanticTone = 1, humorLevel = 2, emojiLevel = 2)
                        else draft.copy(personalityIntensity = -1, formality = -1, romanticTone = -1, humorLevel = -1, emojiLevel = -1)
                    }
                    if (customLevels) {
                        LevelSlider(
                            tr("Intensity", "তীব্রতা"), draft.personalityIntensity.coerceIn(1, 5), 1..5,
                            listOf(tr("Very subtle", "খুব হালকা"), tr("Light", "হালকা"), tr("Moderate", "মাঝারি"), tr("Strong", "শক্তিশালী"), tr("Very strong", "খুবই শক্তিশালী"))
                        ) { draft = draft.copy(personalityIntensity = it) }
                        LevelSlider(
                            tr("Formality", "ফর্মালিটি"), draft.formality.coerceIn(0, 4), 0..4,
                            listOf(tr("Very casual", "খুবই ঘরোয়া"), tr("Casual", "সহজ"), tr("Neutral", "নিরপেক্ষ"), tr("Polite", "ভদ্র"), tr("Formal", "ফর্মাল"))
                        ) { draft = draft.copy(formality = it) }
                        LevelSlider(
                            tr("Humor", "রসবোধ"), draft.humorLevel.coerceIn(0, 4), 0..4,
                            listOf(tr("None", "একদমই না"), tr("Rare", "কদাচিৎ"), tr("Light", "হালকা"), tr("Frequent", "প্রায়ই"), tr("Very playful", "খুবই মজার"))
                        ) { draft = draft.copy(humorLevel = it) }
                        LevelSlider(
                            tr("Romantic tone", "রোমান্টিক ভাব"), draft.romanticTone.coerceIn(0, 4), 0..4,
                            listOf(tr("None", "নেই"), tr("Subtle", "হালকা"), tr("Warm", "আন্তরিক"), tr("Affectionate", "স্নেহশীল"), tr("Very affectionate", "খুবই আবেগী"))
                        ) { draft = draft.copy(romanticTone = it) }
                        LevelSlider(
                            tr("Emoji", "ইমোজি"), draft.emojiLevel.coerceIn(0, 4), 0..4,
                            listOf(tr("None", "নেই"), tr("Rare", "কম"), "0–1", "1–2", tr("Expressive", "প্রচুর"))
                        ) { draft = draft.copy(emojiLevel = it) }
                    }
                    SettingSwitchRow(
                        tr("Poetic / Guru-gombhir language", "কাব্যিক / গুরুগম্ভীর বাংলা"),
                        tr(
                            "Classical literary Bangla ('কর্ণদ্বয় ব্যাকুল হয়ে আছে' instead of casual 'কান ছটফট করছে')",
                            "উচ্চমার্গীয় গুরুগম্ভীর সাধু/সাহিত্যিক বাংলা (সাধারণ চলিত ভাষার বদলে 'আমার কর্ণদ্বয় ব্যাকুল হয়ে আছে')"
                        ),
                        draft.poeticLanguage
                    ) { draft = draft.copy(poeticLanguage = it) }
                    SettingSwitchRow(
                        tr("Use slang", "স্ল্যাং / ঘরোয়া আড্ডার ভাষা"),
                        tr(
                            "Friendly casual slang (bro, mama, chill, pera nai) — auto-disabled for আপনি, elders & poetic mode",
                            "বন্ধুসুলভ ঘরোয়া ভাষা (bro, mama, chill, pera nai) — আপনি, বড়দের বা সাহিত্যিক মোডে অটো বন্ধ থাকে"
                        ),
                        draft.useSlang
                    ) { draft = draft.copy(useSlang = it) }
                    Field(tr("Custom character instructions", "কাস্টম ক্যারেক্টার নির্দেশনা"), draft.customPersonality, tr("Your own instructions for this chat", "এই চ্যাটের জন্য আপনার নিজস্ব নির্দেশনা"), 2) { draft = draft.copy(customPersonality = it) }

                    if (isGroup) {
                        SectionTitle(tr("Group context & members", "গ্রুপ কনটেক্সট ও মেম্বার"))
                        Field(tr("Group purpose", "গ্রুপের উদ্দেশ্য"), draft.groupPurpose, tr("e.g. Bangla department friends' adda", "যেমন: বাংলা বিভাগের বন্ধুদের আড্ডা")) { draft = draft.copy(groupPurpose = it) }
                        Field(tr("Group background / important context", "গ্রুপের পটভূমি / জরুরি তথ্য"), draft.context, "", 2) { draft = draft.copy(context = it) }
                        Text(
                            tr("Group Members & Preferred Calling Names (${membersList.size})", "গ্রুপ মেম্বার ও ডাকনাম (${membersList.size})"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            tr(
                                "Add each member's real name, nickname, and what the AI should call them inside this group (isolated per group).",
                                "প্রতিটি মেম্বারের আসল নাম, ডাকনাম এবং গ্রুপে AI কী বলে ডাকবে তা যোগ করুন (প্রতি গ্রুপের জন্য আলাদা)।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        membersList.forEachIndexed { idx, member ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "${member.actualName} -> \"${member.effectiveCallingName()}\"",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val meta = listOfNotNull(
                                            member.relationship.takeIf { it.isNotBlank() },
                                            member.groupRole.takeIf { it.isNotBlank() },
                                            member.nickname.takeIf { it.isNotBlank() }?.let { "${tr("Nick", "ডাকনাম")}: $it" }
                                        ).joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (member.personalDetails.isNotBlank()) {
                                            Text(member.personalDetails, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    IconButton(
                                        onClick = { editingMemberIdx = idx; showMemberDialog = true },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = tr("Edit group member", "মেম্বার এডিট"), tint = ElectricCyan)
                                    }
                                    IconButton(
                                        onClick = { membersList = membersList.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Delete, contentDescription = tr("Remove group member", "মেম্বার সরান"), tint = CoralAlert)
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { editingMemberIdx = null; showMemberDialog = true },
                            modifier = Modifier.fillMaxWidth().testTag("add_group_member_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(tr(" Add Group Member", " গ্রুপ মেম্বার যোগ করুন"))
                        }
                        Field(tr("Inside jokes", "গ্রুপের মজার কথা / ইনসাইড জোকস"), draft.insideJokes, "", 2) { draft = draft.copy(insideJokes = it) }
                        Field(tr("Additional group notes", "অতিরিক্ত গ্রুপ নোট"), draft.notes, tr("e.g. Never talk about exams here", "যেমন: এখানে পরীক্ষার কথা তুলবে না"), 2) { draft = draft.copy(notes = it) }
                        Text(tr("Reply frequency", "রিপ্লাই ফ্রিকোয়েন্সি"), style = MaterialTheme.typography.labelLarge)
                        ChoiceChips(
                            options = listOf("SMART", "ALWAYS", "MENTIONS_ONLY"),
                            selected = draft.replyFrequency,
                            label = {
                                when (it) {
                                    "ALWAYS" -> tr(isBn, "Reply to every batch", "প্রতিটি ব্যাচে রিপ্লাই")
                                    "MENTIONS_ONLY" -> tr(isBn, "Only when I'm mentioned", "শুধু আমাকে মেনশন করলে")
                                    else -> tr(isBn, "Smart (Relevant only)", "স্মার্ট (শুধু দরকারি কথায়)")
                                }
                            },
                            onSelect = { draft = draft.copy(replyFrequency = it) }
                        )
                        Text(
                            when (draft.replyFrequency) {
                                "ALWAYS" -> tr(
                                    "Replies to every permitted incoming message batch in this group.",
                                    "এই গ্রুপে অনুমোদিত প্রতিটি মেসেজ ব্যাচের উত্তর দেবে।"
                                )
                                "MENTIONS_ONLY" -> tr(
                                    "Replies ONLY when your name, nickname, wake word, or @assistant is directly mentioned.",
                                    "শুধুমাত্র আপনার নাম, ডাকনাম, ওয়েক-ওয়ার্ড বা @assistant সরাসরি মেনশন করলেই উত্তর দেবে।"
                                )
                                else -> tr(
                                    "Smart Filter skips trivial reactions (ok, haha, hm), random chatter, and side-talk between other members — replies only to mentions, real questions, or group topics.",
                                    "স্মার্ট ফিল্টার অপ্রয়োজনীয় কথা (ok, haha, hm), এলোমেলো আড্ডা ও অন্যদের ব্যক্তিগত কথা এড়িয়ে শুধু মেনশন, আসল প্রশ্ন বা গুরুত্বপূর্ণ বিষয়েই রিপ্লাই দেবে।"
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Field(tr("Allowed senders (optional, comma separated)", "অনুমোদিত প্রেরক (ঐচ্ছিক, কমা দিয়ে)"), draft.allowedSenders, tr("Only reply when these members write", "শুধু এই মেম্বাররা লিখলে রিপ্লাই দেবে")) { draft = draft.copy(allowedSenders = it) }
                        Text(tr("Whitelist status", "হোয়াইটলিস্ট স্ট্যাটাস"), style = MaterialTheme.typography.labelLarge)
                        ChoiceChips(
                            options = listOf("ALLOW", "BLOCK", "NONE"),
                            selected = listStatus,
                            label = {
                                when (it) {
                                    "ALLOW" -> tr(isBn, "Allowed group", "অনুমোদিত গ্রুপ")
                                    "BLOCK" -> tr(isBn, "Blocked group", "ব্লকড গ্রুপ")
                                    else -> tr(isBn, "Not listed", "তালিকায় নেই")
                                }
                            },
                            onSelect = { choice ->
                                if (draft.displayName.isNotBlank()) onSetGroupList(draft.displayName, draft.appPackage, if (choice == "NONE") null else choice)
                            }
                        )
                        Text(
                            tr(
                                "Saving an active group automatically registers & activates it for AI group chat — no manual Command setup needed.",
                                "সক্রিয় গ্রুপ সেভ করলেই তা অটোমেটিক গ্রুপ চ্যাটের জন্য চালু হয়ে যায় — আলাদা কমান্ড সেটআপ লাগে না।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldSignal
                        )
                    } else {
                        SectionTitle(tr("About this person (used only when relevant)", "এই ব্যক্তির তথ্য (প্রয়োজন হলেই ব্যবহৃত হবে)"))
                        Field(tr("Shared interests", "পছন্দ / আগ্রহের বিষয়"), draft.interests, tr("cricket, Humayun Ahmed novels", "ক্রিকেট, হুমায়ূন আহমেদের বই")) { draft = draft.copy(interests = it) }
                        Field(tr("Important personal context", "গুরুত্বপূর্ণ ব্যক্তিগত তথ্য"), draft.context, tr("e.g. studies at DU, exam next week", "যেমন: ঢাকা বিশ্ববিদ্যালয়ে পড়ে, সামনে পরীক্ষা"), 2) { draft = draft.copy(context = it) }
                        Field(tr("Conversation preferences", "কথা বলার পছন্দ"), draft.preferences, tr("e.g. likes short replies, hates voice notes", "যেমন: ছোট রিপ্লাই পছন্দ করে")) { draft = draft.copy(preferences = it) }
                        Field(tr("Additional notes", "অতিরিক্ত নোট"), draft.notes, "", 2) { draft = draft.copy(notes = it) }
                    }
                    Field(tr("Topics to avoid", "এড়িয়ে চলার বিষয়"), draft.topicsToAvoid, tr("politics, exam results", "রাজনীতি, পরীক্ষার রেজাল্ট")) { draft = draft.copy(topicsToAvoid = it) }
                    Field(tr("Special instructions", "বিশেষ নির্দেশনা"), draft.specialInstructions, "", 2) { draft = draft.copy(specialInstructions = it) }

                    SectionTitle(tr("Behaviour", "আচরণ ও নিয়ন্ত্রণ"))
                    SettingSwitchRow(tr("Auto-reply enabled", "অটো-রিপ্লাই চালু"), tr("Turn off to never auto-reply in this chat", "বন্ধ করলে এই চ্যাটে কখনো অটো-রিপ্লাই যাবে না"), draft.autoReplyEnabled) { draft = draft.copy(autoReplyEnabled = it) }
                    SettingSwitchRow(tr("Reactions", "রিঅ্যাকশন"), tr("Allow automatic reactions here (if the app supports them)", "এই চ্যাটে অটো রিঅ্যাকশনের অনুমতি দিন (যদি অ্যাপ সাপোর্ট করে)"), draft.reactionsEnabled) { draft = draft.copy(reactionsEnabled = it) }
                    SettingSwitchRow(tr("Share notes with AI", "AI-কে নোট শেয়ার"), tr("Requires the global 'Share contact & group notes' consent too", "গ্লোবাল 'কন্টাক্ট ও গ্রুপ নোট শেয়ার' সম্মতিও চালু থাকতে হবে"), draft.shareWithAi) { draft = draft.copy(shareWithAi = it) }
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }

    if (showMemberDialog) {
        val currentMember = editingMemberIdx?.let { membersList.getOrNull(it) }
        GroupMemberEditorDialog(
            initial = currentMember,
            groupProfileId = draft.id,
            onDismiss = { showMemberDialog = false; editingMemberIdx = null },
            onSave = { savedMember ->
                val idx = editingMemberIdx
                membersList = if (idx != null && idx in membersList.indices) {
                    membersList.mapIndexed { i, existing -> if (i == idx) savedMember else existing }
                } else {
                    membersList + savedMember
                }
                showMemberDialog = false
                editingMemberIdx = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupMemberEditorDialog(
    initial: GroupMemberEntity?,
    groupProfileId: Long,
    onDismiss: () -> Unit,
    onSave: (GroupMemberEntity) -> Unit
) {
    var actualName by remember { mutableStateOf(initial?.actualName.orEmpty()) }
    var nickname by remember { mutableStateOf(initial?.nickname.orEmpty()) }
    var callingName by remember { mutableStateOf(initial?.preferredCallingName.orEmpty()) }
    var relationship by remember { mutableStateOf(initial?.relationship.orEmpty()) }
    var groupRole by remember { mutableStateOf(initial?.groupRole.orEmpty()) }
    var personalDetails by remember { mutableStateOf(initial?.personalDetails.orEmpty()) }
    var specialInstructions by remember { mutableStateOf(initial?.specialInstructions.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var genderPresentation by remember { mutableStateOf(initial?.genderPresentation ?: "DEFAULT") }
    var pronouns by remember { mutableStateOf(initial?.pronouns.orEmpty()) }
    var communicationStyle by remember { mutableStateOf(initial?.communicationStyle.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) tr("Add Group Member", "গ্রুপ মেম্বার যোগ করুন") else tr("Edit Group Member", "মেম্বার এডিট করুন")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = actualName,
                    onValueChange = { actualName = it },
                    label = { Text(tr("Actual Name *", "আসল নাম *")) },
                    placeholder = { Text(tr("e.g. Rahim", "যেমন: রহিম")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("member_actual_name_input")
                )
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text(tr("Nickname", "ডাকনাম")) },
                    placeholder = { Text(tr("e.g. Raju", "যেমন: রাজু")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("member_nickname_input")
                )
                OutlinedTextField(
                    value = callingName,
                    onValueChange = { callingName = it },
                    label = { Text(tr("Call As (Preferred Calling Name)", "কী নামে ডাকবে")) },
                    placeholder = { Text(tr("What the AI calls them, e.g. Raju", "AI তাকে কী বলে ডাকবে, যেমন: রাজু")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("member_calling_name_input")
                )
                OutlinedTextField(
                    value = relationship,
                    onValueChange = { relationship = it },
                    label = { Text(tr("Relationship", "সম্পর্ক")) },
                    placeholder = { Text(tr("Best friend, classmate, senior...", "বেস্ট ফ্রেন্ড, সহপাঠী, বড় ভাই...")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(tr("Gender presentation (for correct wording)", "লিঙ্গ উপস্থাপন (সঠিক শব্দের জন্য)"), style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "DEFAULT" to tr("Not set", "নির্ধারিত নয়"),
                        "MALE" to tr("Male", "পুরুষ"),
                        "FEMALE" to tr("Female", "নারী"),
                        "NEUTRAL" to tr("Neutral", "নিরপেক্ষ")
                    ).forEach { (value, label) ->
                        androidx.compose.material3.FilterChip(
                            selected = genderPresentation == value,
                            onClick = { genderPresentation = value },
                            label = { Text(label) },
                            modifier = Modifier.testTag("member_gender_$value")
                        )
                    }
                }
                OutlinedTextField(
                    value = pronouns,
                    onValueChange = { pronouns = it },
                    label = { Text(tr("Preferred pronouns", "পছন্দের সর্বনাম")) },
                    placeholder = { Text(tr("he/him, she/her, they/them, উনি…", "সে/তিনি/উনি, he/him…")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("member_pronouns_input")
                )
                OutlinedTextField(
                    value = communicationStyle,
                    onValueChange = { communicationStyle = it },
                    label = { Text(tr("Personality / how to talk to them", "ব্যক্তিত্ব / কীভাবে কথা বলবে")) },
                    placeholder = { Text(tr("Short replies, loves cricket jokes, very formal…", "ছোট উত্তর, ক্রিকেট নিয়ে মজা পছন্দ, খুব ফর্মাল…")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("member_comm_style_input")
                )
                OutlinedTextField(
                    value = groupRole,
                    onValueChange = { groupRole = it },
                    label = { Text(tr("Group Role", "গ্রুপে ভূমিকা")) },
                    placeholder = { Text(tr("Admin, organizer, joker...", "অ্যাডমিন, আয়োজক, রসিক...")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = personalDetails,
                    onValueChange = { personalDetails = it },
                    label = { Text(tr("Personal Details", "ব্যক্তিগত তথ্য")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = specialInstructions,
                    onValueChange = { specialInstructions = it },
                    label = { Text(tr("Special Instructions", "বিশেষ নির্দেশনা")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(tr("Notes", "নোটস")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        GroupMemberEntity(
                            id = initial?.id ?: 0L,
                            groupProfileId = groupProfileId,
                            actualName = actualName.trim(),
                            nickname = nickname.trim(),
                            preferredCallingName = callingName.trim(),
                            relationship = relationship.trim(),
                            groupRole = groupRole.trim(),
                            personalDetails = personalDetails.trim(),
                            specialInstructions = specialInstructions.trim(),
                            notes = notes.trim(),
                            genderPresentation = genderPresentation,
                            pronouns = pronouns.trim(),
                            communicationStyle = communicationStyle.trim()
                        )
                    )
                },
                enabled = actualName.isNotBlank(),
                modifier = Modifier.testTag("member_save_button")
            ) { Text(tr("Save Member", "মেম্বার সেভ")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}

@Composable
fun ConfirmDeleteDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(tr("Delete", "মুছুন"), color = CoralAlert) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}
