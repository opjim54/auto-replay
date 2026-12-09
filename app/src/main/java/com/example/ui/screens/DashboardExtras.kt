package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EchoSettings
import com.example.data.local.PlatformCapabilityEntity
import com.example.ui.components.SectionCard
import com.example.ui.components.SettingSwitchRow
import com.example.ui.components.StatusPill
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal

/** First-run disclosure + consent (shown until the user decides). */
@Composable
fun SetupConsentCard(
    settings: EchoSettings,
    onPrivacyConsent: (Boolean) -> Unit,
    onImageConsent: (Boolean) -> Unit
) {
    SectionCard(
        title = tr("AI data-sharing consent", "AI ডাটা শেয়ারিং অনুমতি"),
        icon = Icons.Filled.Shield,
        subtitle = tr("Required before any chat is sent to an AI provider", "AI প্রোভাইডারের কাছে চ্যাট পাঠানোর আগে প্রয়োজন"),
        accent = AmberFallback
    ) {
        Text(
            tr(
                "To auto-reply, EchoPilot sends the new messages, a short recent-message window and only the relevant saved memory of that chat " +
                    "to the AI providers YOU enabled. Gemini's free tier may use content to improve Google products; some OpenRouter free endpoints " +
                    "prohibit personal data (they're blocked for private chats unless you allow them). API keys never leave this phone in plaintext.",
                "অটো-রিপ্লাইয়ের জন্য JimPilot নতুন মেসেজ, সাম্প্রতিক মেসেজের ছোট অংশ ও শুধুমাত্র প্রাসঙ্গিক সেভ করা মেমোরি আপনার চালু করা AI প্রোভাইডারে পাঠায়। API Key কখনো ফোনের বাইরে যায় না।"
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingSwitchRow(
            tr("Allow sending images to vision models", "ভিশন মডেলে ছবি পাঠানোর অনুমতি"),
            tr("Optional — photos are analyzed only with this consent", "ঐচ্ছিক — এই অনুমতি থাকলেই কেবল ছবি বিশ্লেষণ হবে"),
            settings.imageConsentAccepted,
            onCheckedChange = onImageConsent
        )
        Button(onClick = { onPrivacyConsent(true) }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("I understand — allow AI replies", "বুঝেছি — AI রিপ্লাই চালু করুন"))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlatformCompatibilityCard(capabilities: List<PlatformCapabilityEntity>) {
    SectionCard(
        title = tr("Platform compatibility", "প্ল্যাটফর্ম কম্প্যাটিবিলিটি"),
        icon = Icons.Filled.Apps,
        subtitle = tr(
            "What each app actually exposes through Android notifications (detected live)",
            "প্রতিটি অ্যাপ Android নোটিফিকেশনের মাধ্যমে কী কী সুবিধা দেয় (লাইভ ডিটেক্টেড)"
        )
    ) {
        if (capabilities.isEmpty()) {
            Text(
                tr(
                    "No chat notifications seen yet. Capabilities appear here automatically after each app's first incoming message.",
                    "এখনও কোনো চ্যাট নোটিফিকেশন আসেনি। প্রতিটি অ্যাপে প্রথম মেসেজ এলেই এখানে ক্ষমতা দেখা যাবে।"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        capabilities.take(20).forEach { c ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.appLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${c.notificationsSeen} ${tr("seen", "টি দেখা হয়েছে")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Cap(tr("Incoming", "ইনকামিং"), c.notificationsSeen > 0)
                    Cap(tr("Sender", "সেন্ডার"), c.senderIdentified)
                    Cap(tr("Groups", "গ্রুপ"), c.groupIdentified)
                    Cap(tr("Content", "কনটেন্ট"), c.contentAccess)
                    Cap(tr("Images", "ছবি"), c.imageAccess)
                    Cap(tr("Send reply", "রিপ্লাই"), c.replyAction)
                    Cap(tr("Reactions", "রিঅ্যাকশন"), c.reactionAction)
                    StatusPill(tr("Quote-reply ✗ (Android limit)", "Quote-রিপ্লাই ✗ (Android সীমাবদ্ধতা)"), CoralAlert)
                }
                if (c.lastNote.isNotBlank()) {
                    Text(c.lastNote, style = MaterialTheme.typography.labelSmall, color = AmberFallback)
                }
            }
        }
        Text(
            tr(
                "EchoPilot never uses Accessibility automation or bypasses app security. Apps that don't expose a capability show ✗ — nothing is faked.",
                "JimPilot কখনো Accessibility অটোমেশন ব্যবহার করে না। যে অ্যাপে যে সুবিধা নেই সেখানে ✗ দেখায়।"
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Cap(label: String, ok: Boolean) {
    StatusPill("$label ${if (ok) "✓" else "✗"}", if (ok) EmeraldSignal else MaterialTheme.colorScheme.outline)
}
