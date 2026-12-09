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
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.localizedDescription
import com.example.ui.i18n.localizedLabel
import com.example.ui.i18n.tr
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
                IconButton(onClick = { onSave(text) }) { Icon(Icons.Filled.Check, contentDescription = tr("Save", "সেভ")) }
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
    val isBn = LocalIsBn.current
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionCard(
                    title = tr("Reply voice & length", "রিপ্লাই ভয়েস ও দৈর্ঘ্য"),
                    icon = Icons.Filled.RecordVoiceOver,
                    subtitle = tr("Short, natural replies by default — no long unrelated paragraphs", "ডিফল্টভাবে ছোট ও স্বাভাবিক উত্তর — অপ্রয়োজনীয় বড় প্যারাগ্রাফ নয়")
                ) {
                    Text(tr("Who is speaking", "কে কথা বলছে"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("OWNER", "ASSISTANT"),
                        selected = settings.replyIdentity,
                        label = { if (it == "OWNER") tr(isBn, "As me (my voice)", "আমি নিজে হিসেবে") else tr(isBn, "As my assistant", "আমার অ্যাসিস্ট্যান্ট হিসেবে") },
                        onSelect = { v -> onUpdate { it.setReplyIdentity(v) } }
                    )
                    Text(tr("Response length", "উত্তরের দৈর্ঘ্য"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("AUTO") + ResponseLength.entries.map { it.name },
                        selected = settings.responseLength,
                        label = { if (it == "AUTO") tr(isBn, "Auto (short/balanced)", "অটো (ছোট ও ভারসাম্যপূর্ণ)") else ResponseLength.parse(it)?.localizedLabel(isBn) ?: it },
                        onSelect = { v -> onUpdate { it.setResponseLength(v) } }
                    )
                }
            }

            item {
                SectionCard(
                    title = tr("AI character", "AI ক্যারেক্টার"),
                    icon = Icons.Filled.Psychology,
                    subtitle = tr("Default for every chat — each contact/group can override it in Memory → Contacts / Groups", "প্রতিটি চ্যাটের ডিফল্ট — মেমোরি → কন্টাক্টস / গ্রুপ থেকে আলাদাভাবে বদলানো যাবে"),
                    accent = ElectricCyan
                ) {
                    ChoiceChips(
                        options = listOf("ADAPTIVE", "FIXED"),
                        selected = settings.characterMode,
                        label = { if (it == "ADAPTIVE") tr(isBn, "Mixed / Adaptive", "মিশ্র / অ্যাডাপ্টিভ") else tr(isBn, "Fixed character", "নির্দিষ্ট ক্যারেক্টার (Fixed)") },
                        onSelect = { v -> onUpdate { it.setCharacterMode(v) } }
                    )
                    Text(
                        if (settings.characterMode == "ADAPTIVE") {
                            tr(
                                "Adaptive keeps your chosen character below as the main voice, blending or switching only for emotional support or formal/professional contexts.",
                                "অ্যাডাপ্টিভ মোড নিচের নির্বাচিত ক্যারেক্টারটি প্রধান হিসেবে রাখে, শুধু আবেগঘন বা অফিসিয়াল পরিস্থিতিতে প্রয়োজনমতো পরিবর্তন করে।"
                            )
                        } else {
                            tr(
                                "Fixed character strictly stays inside your chosen character for every reply unless overridden per chat in Memory.",
                                "নির্দিষ্ট ক্যারেক্টার মোডে প্রতিটি রিপ্লাই একদম আপনার নির্বাচিত ক্যারেক্টার অনুযায়ী হবে (যদি না নির্দিষ্ট চ্যাটে আলাদা সেট করা থাকে)।"
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (settings.characterMode == "FIXED") tr("Fixed character", "নির্দিষ্ট ক্যারেক্টার")
                        else tr("Preferred / fallback character", "পছন্দের / প্রধান ক্যারেক্টার"),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Personality.entries.forEach { p ->
                            FilterChip(
                                selected = settings.defaultPersonality == p.name,
                                onClick = { onUpdate { it.setDefaultPersonality(p.name) } },
                                label = { Text("${p.emoji} ${p.localizedLabel()}") }
                            )
                        }
                    }
                    Personality.parse(settings.defaultPersonality)?.let { selectedChar ->
                        Text(
                            "${selectedChar.emoji} ${selectedChar.localizedLabel()}: ${selectedChar.localizedDescription()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricCyan
                        )
                    }
                    if (settings.characterMode == "ADAPTIVE") {
                        Text(tr("Characters the adaptive mode may use", "অ্যাডাপ্টিভ মোডে যে ক্যারেক্টারগুলো ব্যবহার করা যাবে"), style = MaterialTheme.typography.labelLarge)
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
                                    label = { Text("${p.emoji} ${p.localizedLabel()}") }
                                )
                            }
                        }
                    }
                    Text(tr("Gender presentation", "কথার ধরন (জেন্ডার স্টাইল)"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = GenderPresentation.entries.map { it.name },
                        selected = settings.genderPresentation,
                        label = { GenderPresentation.parse(it).localizedLabel(isBn) },
                        onSelect = { v -> onUpdate { it.setGenderPresentation(v) } }
                    )
                    Text(
                        tr(
                            "Controls conversational style only — it never impersonates a real person.",
                            "শুধুমাত্র কথা বলার ভঙ্গি নিয়ন্ত্রণ করে — কোনো বাস্তব মানুষের অনুকরণ করে না।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LevelSlider(
                        tr("Personality intensity", "ক্যারেক্টারের তীব্রতা"), settings.personalityIntensity, 1..5,
                        listOf(tr("Very subtle", "খুব হালকা"), tr("Light", "হালকা"), tr("Moderate", "মাঝারি"), tr("Strong", "শক্তিশালী"), tr("Very strong", "খুবই শক্তিশালী"))
                    ) { v -> onUpdate { it.setPersonalityIntensity(v) } }
                    LevelSlider(
                        tr("Formality", "ফর্মালিটি"), settings.formality, 0..4,
                        listOf(tr("Very casual", "খুবই ঘরোয়া"), tr("Casual", "সহজ"), tr("Neutral", "নিরপেক্ষ"), tr("Polite", "ভদ্র"), tr("Formal", "ফর্মাল"))
                    ) { v -> onUpdate { it.setFormality(v) } }
                    LevelSlider(
                        tr("Humor", "রসবোধ"), settings.humorLevel, 0..4,
                        listOf(tr("None", "একদমই না"), tr("Rare", "কদাচিৎ"), tr("Light", "হালকা"), tr("Frequent", "প্রায়ই"), tr("Very playful", "খুবই মজার"))
                    ) { v -> onUpdate { it.setHumorLevel(v) } }
                    LevelSlider(
                        tr("Romantic tone (partners only)", "রোমান্টিক ভাব (শুধু কাছের সম্পর্কে)"), settings.romanticTone, 0..4,
                        listOf(tr("None", "নেই"), tr("Subtle", "হালকা"), tr("Warm", "আন্তরিক"), tr("Affectionate", "স্নেহশীল"), tr("Very affectionate", "খুবই আবেগী"))
                    ) { v -> onUpdate { it.setRomanticTone(v) } }
                    LevelSlider(
                        tr("Emoji frequency", "ইমোজির পরিমাণ"), settings.emojiLevel, 0..4,
                        listOf(tr("None", "নেই"), tr("Rare", "কম"), "0–1", "1–2", tr("Expressive", "প্রচুর"))
                    ) { v -> onUpdate { it.setEmojiLevel(v) } }
                    SettingSwitchRow(
                        tr("Poetic / Guru-gombhir language", "কাব্যিক / গুরুগম্ভীর বাংলা"),
                        tr(
                            "Uses classical literary Bangla ('কর্ণদ্বয় ব্যাকুল হয়ে আছে' instead of casual 'কান ছটফট করছে')",
                            "উচ্চমার্গীয় গুরুগম্ভীর সাধু/সাহিত্যিক বাংলা ব্যবহার করে ('আমার কর্ণদ্বয় ব্যাকুল হয়ে আছে' — সাধারণ 'কান ছটফট করছে' নয়)"
                        ),
                        settings.poeticLanguage
                    ) { v -> onUpdate { it.setPoeticLanguage(v) } }
                    SettingSwitchRow(
                        tr("Use slang", "স্ল্যাং / ঘরোয়া আড্ডার ভাষা"),
                        tr(
                            "Casual friendly slang (bro, mama, chill, pera nai, joss) — never vulgar; auto-disabled for আপনি, elders & poetic mode",
                            "বন্ধুসুলভ ঘরোয়া ভাষা (bro, mama, chill, pera nai, joss) — কখনোই অশালীন নয়; আপনি, বড়দের বা সাহিত্যিক মোডে অটো বন্ধ থাকে"
                        ),
                        settings.useSlang
                    ) { v -> onUpdate { it.setUseSlang(v) } }
                    SavableField(
                        label = tr("Custom character instructions (optional)", "কাস্টম ক্যারেক্টার নির্দেশনা (ঐচ্ছিক)"),
                        initial = settings.customPersonalityText,
                        placeholder = tr("e.g. Always calm, never uses English words, ends with a smile", "যেমন: সবসময় শান্ত থাকবে, ইংরেজি শব্দ বলবে না, হাসিমুখে শেষ করবে"),
                        minLines = 2
                    ) { v -> onUpdate { it.setCustomPersonalityText(v) } }
                }
            }

            item {
                SectionCard(
                    title = tr("Language & writing style", "ভাষা ও লেখার ধরন"),
                    icon = Icons.Filled.Translate,
                    subtitle = tr("Banglish stays Banglish, বাংলা stays বাংলা, English stays English", "Banglish-এ Banglish, বাংলায় বাংলা, আর English-এ English উত্তর দেয়")
                ) {
                    Text(
                        tr(
                            "Should AI reply using the same language and writing style as incoming messages?",
                            "AI কি আগত মেসেজের ভাষা ও লেখার ধরন অনুযায়ী রিপ্লাই দেবে?"
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    ChoiceChips(
                        options = listOf("MATCH", "PREFERRED", "ASK"),
                        selected = settings.languageMatchMode,
                        label = {
                            when (it) {
                                "MATCH" -> tr(isBn, "Yes, match automatically", "হ্যাঁ, অটোমেটিক ম্যাচ করবে")
                                "PREFERRED" -> tr(isBn, "No, always my language", "না, সবসময় আমার ভাষা")
                                else -> tr(isBn, "Ask per contact/group", "কন্টাক্ট/গ্রুপ অনুযায়ী আলাদা")
                            }
                        },
                        onSelect = { v -> onUpdate { it.setLanguageMatchMode(v) } }
                    )
                    Text(tr("Preferred language", "পছন্দের ভাষা"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("Banglish", "Bangla", "English"),
                        selected = settings.preferredLanguage,
                        label = { if (it == "Bangla") tr(isBn, "Bangla", "বাংলা") else it },
                        onSelect = { v -> onUpdate { it.setPreferredLanguage(v) } }
                    )
                    if (settings.languageMatchMode == "ASK") {
                        Text(
                            tr(
                                "Set Language mode inside each contact/group profile. Chats without a choice use automatic matching.",
                                "প্রতিটি কন্টাক্ট বা গ্রুপ প্রোফাইলে ভাষা মোড সেট করুন। আলাদা সেট করা না থাকলে অটোমেটিক ম্যাচ ব্যবহার হবে।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberFallback
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = tr("Multiple messages", "একাধিক মেসেজ ব্যাচিং"),
                    icon = Icons.Filled.Schedule,
                    subtitle = tr("\"Hi\" + \"Kemon acho?\" + \"Kalke college jaba?\" → ONE coherent reply", "\"Hi\" + \"Kemon acho?\" + \"Kalke college jaba?\" → একত্রে একটি গুছানো রিপ্লাই")
                ) {
                    LevelSlider(
                        tr("Wait for more messages", "আরও মেসেজের জন্য অপেক্ষা"), settings.aggregationWindowMs / 500, 2..24,
                        (2..24).map { "${it * 0.5}s" }
                    ) { v -> onUpdate { it.setAggregationWindowMs(v * 500) } }
                    LevelSlider(
                        tr("Maximum wait per batch", "প্রতি ব্যাচে সর্বোচ্চ অপেক্ষা"), settings.aggregationMaxWaitMs / 1000, 4..45,
                        (4..45).map { "${it}s" }
                    ) { v -> onUpdate { it.setAggregationMaxWaitMs(v * 1000) } }
                    Text(
                        tr(
                            "Different chats and groups are handled in parallel; one slow chat never blocks the others.",
                            "আলাদা চ্যাট ও গ্রুপ সমান্তরালে প্রসেস হয়; একটি চ্যাটের দেরি অন্য চ্যাটকে আটকায় না।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(
                    title = tr("Memory brain", "মেমোরি ব্রেন"),
                    icon = Icons.Filled.Memory,
                    subtitle = tr("Every chat & group has its own memory (\"mone rakho\", \"save it\", \"vuila jao\")", "প্রতিটি চ্যাট ও গ্রুপের নিজস্ব মেমোরি (\"mone rakho\", \"save it\", \"vuila jao\")"),
                    accent = EmeraldSignal
                ) {
                    SettingSwitchRow(tr("Memory system", "মেমোরি সিস্টেম"), tr("Short-term window + saved facts per chat", "প্রতি চ্যাটের সাম্প্রতিক মেসেজ ও সংরক্ষিত তথ্য"), settings.memoryEnabled) { v -> onUpdate { it.setMemoryEnabled(v) } }
                    LevelSlider(tr("Short-term window (messages per chat)", "শর্ট-টার্ম উইন্ডো (প্রতি চ্যাটে মেসেজ সংখ্যা)"), settings.shortTermWindow, 4..30, (4..30).map { "$it" }) { v -> onUpdate { it.setShortTermWindow(v) } }
                    Text(
                        tr(
                            "Long-term memories are only loaded when someone asks a memory question (e.g. \"Amar nam ki?\"), saving tokens and time.",
                            "লং-টার্ম মেমোরি শুধু মেমোরি সংক্রান্ত প্রশ্ন করলে (যেমন: \"Amar nam ki?\") লোড হয় — এতে টোকেন ও সময় বাঁচে।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(
                    title = tr("Image understanding (vision)", "ছবি বিশ্লেষণ (ভিশন)"),
                    icon = Icons.Filled.Image,
                    subtitle = tr("Photos are analyzed by free vision models only", "ছবি শুধুমাত্র ফ্রি ভিশন মডেল দিয়ে বিশ্লেষণ করা হয়")
                ) {
                    SettingSwitchRow(tr("Analyze incoming images", "আগত ছবি বিশ্লেষণ করুন"), tr("Off = images are never sent to any AI provider", "বন্ধ থাকলে কখনো কোনো ছবি AI প্রোভাইডারে পাঠানো হবে না"), settings.imageAnalysisEnabled) { v -> onUpdate { it.setImageAnalysisEnabled(v) } }
                    SettingSwitchRow(
                        tr("I consent to sending received photos to the AI providers I enabled", "সক্রিয় AI প্রোভাইডারগুলোতে প্রাপ্ত ছবি পাঠাতে সম্মতি দিচ্ছি"),
                        tr("Required before any image leaves this phone. Providers marked 'no images' in Privacy are always skipped.", "ফোন থেকে কোনো ছবি পাঠাতে এটি চালু থাকা বাধ্যতামূলক। প্রাইভেসিতে ছবি বন্ধ থাকা প্রোভাইডার বাদ থাকে।"),
                        settings.imageConsentAccepted,
                        onCheckedChange = onImageConsent
                    )
                    Text(
                        tr(
                            "Many apps (e.g. WhatsApp, Messenger) only show \"📷 Photo\" in notifications — such images can't be accessed, and the AI will say so instead of guessing.",
                            "অনেক অ্যাপ (যেমন WhatsApp, Messenger) নোটিফিকেশনে শুধু \"📷 Photo\" দেখায় — ওই ছবি পড়া যায় না, এবং AI অনুমান না করে তা সরাসরি জানিয়ে দেয়।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionCard(
                    title = tr("Automatic reactions", "অটোমেটিক রিঅ্যাকশন"),
                    icon = Icons.Filled.EmojiEmotions,
                    subtitle = tr("Only where the app exposes an official reaction action", "শুধু যে অ্যাপ অফিশিয়ালি রিঅ্যাকশন বাটন সাপোর্ট করে")
                ) {
                    SettingSwitchRow(tr("Enable reactions", "রিঅ্যাকশন চালু করুন"), tr("Never faked: unsupported apps are logged as 'not sent'", "অসমর্থিত অ্যাপে ভুয়া রিঅ্যাকশন দেখানো হয় না"), settings.reactionsEnabled) { v -> onUpdate { it.setReactionsEnabled(v) } }
                    ChoiceChips(
                        options = listOf("LOW", "MEDIUM", "HIGH"),
                        selected = settings.reactionFrequency,
                        label = {
                            when (it) {
                                "LOW" -> tr(isBn, "Low", "কম")
                                "MEDIUM" -> tr(isBn, "Medium", "মাঝারি")
                                else -> tr(isBn, "High", "বেশি")
                            }
                        },
                        onSelect = { v -> onUpdate { it.setReactionFrequency(v) } }
                    )
                    SavableField(tr("Allowed reactions", "অনুমোদিত রিঅ্যাকশন"), settings.allowedReactions, "😍,❤️,😊,😂,🥺,😮,👍") { v -> onUpdate { it.setAllowedReactions(v) } }
                }
            }

            item {
                SectionCard(
                    title = tr("Foreground alert volume", "ফোরগ্রাউন্ড অ্যালার্ট ভলিউম"),
                    icon = Icons.Filled.VolumeUp,
                    subtitle = tr("Temporarily raises volume for important AI alerts, then restores it", "জরুরি AI অ্যালার্টের জন্য সাময়িকভাবে ভলিউম বাড়িয়ে পরে আগের অবস্থায় ফিরিয়ে দেয়"),
                    accent = CoralAlert
                ) {
                    SettingSwitchRow(tr("Enable alert volume control", "অ্যালার্ট ভলিউম নিয়ন্ত্রণ চালু"), tr("Off by default. Respects Do Not Disturb.", "ডিফল্টভাবে বন্ধ। Do Not Disturb মেনে চলে।"), settings.alertVolumeEnabled) { v -> onUpdate { it.setAlertVolumeEnabled(v) } }
                    Text(tr("Volume stream", "ভলিউম স্ট্রিম"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("ALARM", "MEDIA"),
                        selected = settings.alertStream,
                        label = { if (it == "ALARM") tr(isBn, "Alarm volume", "অ্যালার্ম ভলিউম") else tr(isBn, "Media volume", "মিডিয়া ভলিউম") },
                        onSelect = { v -> onUpdate { it.setAlertStream(v) } }
                    )
                    Text(tr("Trigger", "ট্রিগার"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("EMERGENCY", "KEYWORDS", "EVERY_REPLY"),
                        selected = settings.alertTrigger,
                        label = {
                            when (it) {
                                "EMERGENCY" -> tr(isBn, "Emergency messages", "জরুরি মেসেজ")
                                "KEYWORDS" -> tr(isBn, "My keywords", "আমার শব্দসমূহ")
                                else -> tr(isBn, "Every AI reply", "প্রতিটি AI রিপ্লাই")
                            }
                        },
                        onSelect = { v -> onUpdate { it.setAlertTrigger(v) } }
                    )
                    if (settings.alertTrigger == "KEYWORDS") {
                        SavableField(tr("Keywords (comma separated)", "শব্দসমূহ (কমা দিয়ে লিখুন)"), settings.alertKeywords, "ammu, hospital, urgent") { v -> onUpdate { it.setAlertKeywords(v) } }
                    }
                    LevelSlider(tr("Alert duration", "অ্যালার্টের স্থায়িত্ব"), settings.alertDurationSec, 3..60, (3..60).map { "${it}s" }) { v -> onUpdate { it.setAlertDurationSec(v) } }
                }
            }
        }
    }
}
