package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.example.data.local.EchoSettings
import com.example.ui.components.GradientHeader
import com.example.ui.components.StatusPill
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import androidx.compose.material.icons.filled.PlayArrow

data class GuideItem(
    val titleEn: String,
    val titleBn: String,
    val badgeEn: String,
    val badgeBn: String,
    val icon: ImageVector,
    val accent: Color,
    val pointsEn: List<String>,
    val pointsBn: List<String>
)

object AppGuideCatalog {
    val sections: List<GuideItem> = listOf(
        GuideItem(
            titleEn = "A. Command Tab — Auto-Reply & Guard Setup",
            titleBn = "A. কমান্ড ট্যাব — অটো-রিপ্লাই ও গার্ড সেটআপ",
            badgeEn = "Start Here",
            badgeBn = "প্রথম ধাপ",
            icon = Icons.Filled.Bolt,
            accent = EmeraldSignal,
            pointsEn = listOf(
                "1. Master Switch (Screen-Off Guard): Turn ON to auto-reply across WhatsApp, Messenger, Instagram, Telegram, SMS & more even when screen is off.",
                "2. Background Permissions: Grant 'Notification Listener Access', 'Battery Optimization OFF', and 'SMS Permission' so Android never kills JimPilot.",
                "3. 3 Core Switches: Control Auto-Reply ON/OFF, 'Pause While Using Phone/Online' (24/7 vs idle-only), and 'Skip Currently Open App' + Natural Reply Delay (0–10s).",
                "4. Offline Secretary: Set your Boss Name and optional Manual Offline SMS (Exact mode sends exact text on first DM; OFF lets AI chat naturally).",
                "5. Messaging Platforms & Logged-In Skip: Enable/disable individual apps, enable Auto-Detect for any chat app, or mark apps as 'Logged-In' to skip.",
                "6. Group Rules & Sandbox Simulator: Whitelist/allow groups with topic focus and test Text or Image/Vision AI replies live in the Sandbox before going live."
            ),
            pointsBn = listOf(
                "১. মাস্টার সুইচ (স্ক্রিন-অফ গার্ড): এটি ON করলে স্ক্রিন অফ থাকলেও WhatsApp, Messenger, Instagram, Telegram, SMS ইত্যাদিতে অটো-রিপ্লাই চালু থাকবে।",
                "২. ব্যাকগ্রাউন্ড পারমিশন: 'Notification Listener Access', 'Battery Optimization OFF' এবং 'SMS Permission' অনুমতি দিন যাতে ফোন অ্যাপটি বন্ধ না করে।",
                "৩. ৩টি মূল সুইচ: Auto-Reply ON/OFF, 'ফোন ব্যবহারের সময় পজ' (২৪/৭ বনাম শুধু অফলাইনে), এবং 'বর্তমানে খোলা অ্যাপ স্কিপ' + ন্যাচারাল ডিলে (০–১০ সেকেন্ড) সেট করুন।",
                "৪. অফলাইন সেক্রেটারি: আপনার নাম (Boss Name) ও ম্যানুয়াল অফলাইন SMS সেট করুন (Exact ON থাকলে প্রথম মেসেজে হুবহু টেক্সট পাঠাবে, OFF থাকলে AI স্বাভাবিকভাবে কথা বলবে)।",
                "৫. মেসেজিং প্ল্যাটফর্ম ও Logged-In স্কিপ: প্রতিটি অ্যাপ আলাদা করে ON/OFF করুন, Auto-Detect দিয়ে সব চ্যাট অ্যাপ ধরুন অথবা 'Logged-In' দিয়ে নির্দিষ্ট অ্যাপ স্কিপ করুন।",
                "৬. গ্রুপ রুল ও স্যান্ডবক্স সিমুলেটর: নির্দিষ্ট গ্রুপ Allow করুন এবং লাইভ চ্যাটের আগে Sandbox-এ টেক্সট বা ছবি দিয়ে AI রিপ্লাই টেস্ট করুন।"
            )
        ),
        GuideItem(
            titleEn = "B. Voice AI Tab — Hands-Free Co-Pilot & Wake Word",
            titleBn = "B. ভয়েস এআই ট্যাব — হ্যান্ডস-ফ্রি কমান্ড ও ওয়েক ওয়ার্ড",
            badgeEn = "Voice & Device",
            badgeBn = "ভয়েস কন্ট্রোল",
            icon = Icons.Filled.GraphicEq,
            accent = ElectricCyan,
            pointsEn = listOf(
                "• Hands-Free Voice Chat: Talk continuously without the microphone shutting off.",
                "• Quick Command & Gemini 4 Live: Tap Quick Command for a single voice instruction, or Gemini 4 Live for real-time audio conversation.",
                "• Background Wake-Word Assistant: Works even outside the app! Set your wake name (e.g., 'Jim') and say 'Jim <command>'.",
                "• Phone Control & Settings Presets: Say or type commands like 'Open Wi-Fi settings', 'Turn on flashlight', 'yt te song search kore de', or save your current setup as a named preset (e.g. 'Study Mode') to trigger anytime."
            ),
            pointsBn = listOf(
                "• হ্যান্ডস-ফ্রি ভয়েস চ্যাট: মাইক্রোফোন বন্ধ না হয়েই একটানা কথা বলুন ও AI-এর সাথে কাজ করুন।",
                "• কুইক কমান্ড ও Gemini 4 Live: একক কমান্ডের জন্য Quick Command এবং রিয়েল-টাইম কথাবার্তার জন্য Gemini 4 Live ব্যবহার করুন।",
                "• ব্যাকগ্রাউন্ড ওয়েক-ওয়ার্ড অ্যাসিস্ট্যান্ট: অ্যাপের বাইরে থাকলেও কাজ করে! ওয়েক নাম (যেমন 'Jim') সেট করে বলুন 'Jim <কমান্ড>'।",
                "• ফোন কন্ট্রোল ও প্রিসেট সেভ: 'Open Wi-Fi settings', 'Turn on flashlight', 'yt te song search kore de' বলুন অথবা বর্তমান সেটিংসকে 'Study Mode' নামে সেভ করে এক ক্লিকে/ভয়েসে চালান।"
            )
        ),
        GuideItem(
            titleEn = "C. Planner Tab — Scheduled SMS & Topic Alarms",
            titleBn = "C. প্ল্যানার ট্যাব — শিডিউল SMS ও টপিক অ্যালার্ম",
            badgeEn = "Automation",
            badgeBn = "অটোমেশন",
            icon = Icons.Filled.Alarm,
            accent = AmberFallback,
            pointsEn = listOf(
                "• Pending / Scheduled SMS & Chats: Enter phone number or @username, pick Carrier SMS or WhatsApp/Telegram/Messenger, choose exact Date & Time — JimPilot sends automatically.",
                "• All-in-One Topic Alarms: Set an alarm with a Topic & Spoken Notes, Daily Repeat option, TTS Voice reading your topic aloud when ringing, plus built-in studio tones, phone audio files, or online MP3 ringtones."
            ),
            pointsBn = listOf(
                "• পেন্ডিং / শিডিউল SMS ও চ্যাট: ফোন নম্বর বা @username দিয়ে Carrier SMS অথবা WhatsApp/Telegram/Messenger বেছে নিন এবং নির্দিষ্ট তারিখ ও সময় দিলে অটো-সেন্ড হয়ে যাবে।",
                "• অল-ইন-ওয়ান টপিক অ্যালার্ম: টপিক ও নোট লিখে অ্যালার্ম সেট করুন — প্রতিদিন রিপিট, TTS ভয়েসে টপিক পড়ে শোনানো এবং ফোনের বা অনলাইন MP3 রিংটোন যোগ করা যায়।"
            )
        ),
        GuideItem(
            titleEn = "D. Memory Tab — Contacts, Groups, Offline Topics & Notes",
            titleBn = "D. মেমোরি ট্যাব — কন্ট্যাক্ট, গ্রুপ, অফলাইন টপিক ও নোটস",
            badgeEn = "Per-Chat Brain",
            badgeBn = "পার্সোনালাইজড",
            icon = Icons.Filled.Memory,
            accent = EmeraldSignal,
            pointsEn = listOf(
                "• My Memory: Strictly isolated memory per contact and per group. Saying 'mone rakho' / 'save it' saves facts; 'vuila jao' forgets. You can view, edit, or delete entries with full change history.",
                "• Contacts: Set relationship (Best friend, Partner, Parent, Teacher, Colleague), address form (তুমি / আপনি / তুই / Custom), language, AI character, tone levels, and personal context.",
                "• Groups: Define Group Purpose, add Group Members with Nicknames & Preferred Calling Names, choose Reply Frequency ('Smart Filter', 'Reply to every batch', 'Only when mentioned'), Allowed Senders, and Whitelist/Block status.",
                "• Offline Topics, Notes, Tasks & Blocklist: Missed urgent messages appear in Offline Topics; Personal Notes share your schedule/info with AI; Blocklist stops replies for 'OTP', 'Bank', or specific contacts."
            ),
            pointsBn = listOf(
                "• মাই মেমোরি: প্রতিটি কন্ট্যাক্ট ও গ্রুপের মেমোরি সম্পূর্ণ আলাদা। চ্যাটে 'মনে রাখো' / 'save it' বললে তথ্য সেভ হয় এবং 'ভুইলা যাও' বললে মুছে যায়। সব এডিট/ডিলিট হিস্ট্রি দেখা যায়।",
                "• কন্ট্যাক্ট ডিটেইলস: সম্পর্ক (বন্ধু, পার্টনার, মা-বাবা, স্যার, সহকর্মী), সম্বোধন (তুমি / আপনি / তুই / কাস্টম), ভাষা, AI ক্যারেক্টার এবং টোন স্লাইডার আলাদাভাবে সেট করুন।",
                "• গ্রুপ ডিটেইলস: গ্রুপের উদ্দেশ্য, মেম্বারদের আসল নাম ও ডাকার নাম, রিপ্লাই ফ্রিকোয়েন্সি ('Smart Filter', 'প্রতিটি ব্যাচে রিপ্লাই', 'শুধু মেনশন করলে'), অনুমোদিত সেন্ডার ও হোয়াইটলিস্ট সেট করুন।",
                "• অফলাইন টপিক, নোটস, টাস্ক ও ব্লকলিস্ট: অফলাইনে থাকা গুরুত্বপূর্ণ মেসেজ Offline Topics-এ জমা হয়; Notes-এ নিজের তথ্য দিন; Block-এ 'OTP', 'Bank' বা নির্দিষ্ট কন্ট্যাক্ট ব্লক করুন।"
            )
        ),
        GuideItem(
            titleEn = "E. Control Tab — AI Engine, Behavior, Logs & Language",
            titleBn = "E. কন্ট্রোল ট্যাব — AI ইঞ্জিন, ব্যবহার, লগ ও ভাষা",
            badgeEn = "AI & Settings",
            badgeBn = "AI সেটিংস",
            icon = Icons.Filled.Tune,
            accent = ElectricCyan,
            pointsEn = listOf(
                "• Reply Logs: Inspect SENT, FAILED, SKIPPED, PENDING, and EMERGENCY replies with exact HTTP status, latency, and model used. Retry queued items or allow groups directly from logs.",
                "• AI Engine (Providers & Free Models): 4-tier auto-fallback chain (Gemini, Groq, OpenRouter, xKiro, Custom). Add multiple API keys per provider for auto-rotation on 429 limits, enforce Free-Models-Only, and enable Privacy-First Mode.",
                "• AI Behavior: Pick Reply Identity (As Me vs Assistant), Response Length, Adaptive/Fixed Character (including Poetic/Guru-gombhir Bangla & Use Slang), Language Match Mode, Message Batching Window, Vision Image Analysis, Reactions, and Emergency Alert Volume Boost.",
                "• Account & Admin: Switch App Language between English and বাংলা (Bangla), manage Google Drive sync, unlock Admin tools, or access this How to Use guide anytime."
            ),
            pointsBn = listOf(
                "• রিপ্লাই লগস: SENT, FAILED, SKIPPED, PENDING এবং EMERGENCY রিপ্লাইয়ের বিস্তারিত স্ট্যাটাস, মডেল ও সময় দেখুন। পেন্ডিং মেসেজ রিট্রাই বা লগ থেকেই গ্রুপ Allow করুন।",
                "• AI ইঞ্জিন (প্রোভাইডার ও ফ্রি মডেল): ৪-ধাপের অটো-ফলব্যাক (Gemini, Groq, OpenRouter, xKiro, কাস্টম)। লিমিট (429) এড়াতে একাধিক API Key যোগ করুন এবং ফ্রি-মডেল ও প্রাইভেসি গার্ড চালু রাখুন।",
                "• AI বিহেভিয়ার: নিজের ভয়েস বা অ্যাসিস্ট্যান্ট মোড, উত্তরের দৈর্ঘ্য, ক্যারেক্টার মোড (যেমন সাহিত্যিক/গুরুগম্ভীর বাংলা বা Use Slang), ভাষা ম্যাচিং, মেসেজ ব্যাচিং, ইমেজ ভিশন, অটো-রিঅ্যাকশন এবং ইমার্জেন্সি ভলিউম বুস্ট নিয়ন্ত্রণ করুন।",
                "• অ্যাকাউন্ট ও অ্যাডমিন: অ্যাপের ভাষা English ও বাংলা (Bangla) পরিবর্তন করুন, Google Drive সিঙ্ক, অ্যাডমিন কন্ট্রোল এবং এই ব্যবহারবিধি যেকোনো সময় দেখুন।"
            )
        ),
        GuideItem(
            titleEn = "F. Backup, Restore & Fixing Google Drive Error 403",
            titleBn = "F. ব্যাকআপ, রিস্টোর ও Google Drive Error 403 সমাধান",
            badgeEn = "Backup Guide",
            badgeBn = "ব্যাকআপ গাইড",
            icon = Icons.Filled.CloudDone,
            accent = AmberFallback,
            pointsEn = listOf(
                "• Offline JSON Backup (100% Always Works): Go to Memory → Backup → 'Download Backup File' to save My_Memory_Backup_DD-MMM-YYYY.json into your Downloads folder. Use 'Import Backup File' on any phone to restore everything.",
                "• Optional Backup Password: Set a 6+ char password to encrypt your API keys with AES-256 inside the backup file.",
                "• Fixing Google Drive Error 403 (access_denied): Google blocks Drive login if your Gmail is not listed as an OAuth Test User while the Google Cloud app is in 'Testing' mode. Open Google Cloud Console → APIs & Services → OAuth consent screen → Test users → Add your Gmail (or Publish App). Until then, use Offline JSON Backup seamlessly!"
            ),
            pointsBn = listOf(
                "• অফলাইন JSON ব্যাকআপ (১০০% কাজ করে): Memory → Backup → 'Download Backup File' চাপলে ফোনের Downloads ফোল্ডারে My_Memory_Backup_DD-MMM-YYYY.json সেভ হবে। যেকোনো ফোনে 'Import Backup File' দিয়ে সব তথ্য ফিরিয়ে আনতে পারবেন।",
                "• ব্যাকআপ পাসওয়ার্ড (ঐচ্ছিক): ৬+ অক্ষরের পাসওয়ার্ড সেট করলে আপনার API Key গুলোও AES-256 এনক্রিপ্টেড অবস্থায় ব্যাকআপে সেভ থাকবে।",
                "• Google Drive Error 403 সমাধান: Google Cloud-এ অ্যাপটি 'Testing' মোডে থাকায় অনুমোদিত Test User ছাড়া অন্য Gmail ব্লক করে দেয়। Google Cloud Console → APIs & Services → OAuth consent screen → Test users-এ আপনার Gmail যোগ করুন (অথবা অ্যাপ Publish করুন)। ততক্ষণ অফলাইন JSON ব্যাকআপ/ইমপোর্ট সম্পূর্ণ নিরাপদ ও কার্যকর!"
            )
        )
    )
}

@Composable
fun HowToUseScreen(
    settings: EchoSettings,
    onSetAppLanguage: (String) -> Unit,
    onResetStartupPopup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBn = settings.appLanguage == "bn"
    var expandedIndex by remember { mutableStateOf(0) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GradientHeader(
                    title = tr("How to Use JimPilot (A to Z)", "JimPilot ব্যবহারের নিয়ম (A to Z)"),
                    subtitle = tr(
                        "Complete guide to every section, AI feature, memory, voice command & backup.",
                        "অ্যাপের প্রতিটি সেকশন, AI ফিচার, মেমোরি, ভয়েস কমান্ড ও ব্যাকআপের সম্পূর্ণ নির্দেশিকা।"
                    ),
                    colors = listOf(Color(0xFF005B6A), Color(0xFF00796B), Color(0xFF1B2434)),
                    trailing = {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                )
            }

            // Quick language switcher + Startup popup toggle
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Translate, contentDescription = null, tint = ElectricCyan)
                            Text(
                                tr("Guide & App Language", "গাইড ও অ্যাপের ভাষা"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSetAppLanguage("en") },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (!isBn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.weight(1f).testTag("guide_lang_en")
                            ) {
                                Text("English", color = if (!isBn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(
                                onClick = { onSetAppLanguage("bn") },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isBn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.weight(1f).testTag("guide_lang_bn")
                            ) {
                                Text("বাংলা (Bangla)", color = if (isBn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (settings.dismissedHowToUse) {
                            OutlinedButton(
                                onClick = onResetStartupPopup,
                                modifier = Modifier.fillMaxWidth().testTag("re_enable_startup_popup_btn")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Show startup popup again on next launch", "অ্যাপ ওপেনে পপ-আপটি আবার দেখান"))
                            }
                        }
                    }
                }
            }

            itemsIndexed(AppGuideCatalog.sections) { idx, section ->
                val expanded = expandedIndex == idx
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expandedIndex = if (expanded) -1 else idx }
                        .testTag("guide_section_card_$idx"),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, section.accent.copy(alpha = if (expanded) 0.55f else 0.25f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = section.accent.copy(alpha = 0.14f)
                            ) {
                                Icon(
                                    imageVector = section.icon,
                                    contentDescription = null,
                                    tint = section.accent,
                                    modifier = Modifier.padding(8.dp).size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr(section.titleEn, section.titleBn),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                StatusPill(tr(section.badgeEn, section.badgeBn), section.accent)
                            }
                            Icon(
                                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = tr("Expand guide section", "বিস্তারিত দেখুন")
                            )
                        }

                        AnimatedVisibility(visible = expanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val points = if (isBn) section.pointsBn else section.pointsEn
                                points.forEach { pt ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = pt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
