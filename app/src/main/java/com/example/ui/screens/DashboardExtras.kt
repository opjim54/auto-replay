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
        title = "AI data-sharing consent",
        icon = Icons.Filled.Shield,
        subtitle = "Required before any chat is sent to an AI provider",
        accent = AmberFallback
    ) {
        Text(
            "To auto-reply, EchoPilot sends the new messages, a short recent-message window and only the relevant saved memory of that chat " +
                "to the AI providers YOU enabled. Gemini's free tier may use content to improve Google products; some OpenRouter free endpoints " +
                "prohibit personal data (they're blocked for private chats unless you allow them). API keys never leave this phone in plaintext.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingSwitchRow(
            "Allow sending images to vision models",
            "Optional — photos are analyzed only with this consent",
            settings.imageConsentAccepted,
            onCheckedChange = onImageConsent
        )
        Button(onClick = { onPrivacyConsent(true) }, modifier = Modifier.fillMaxWidth()) {
            Text("I understand — allow AI replies")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlatformCompatibilityCard(capabilities: List<PlatformCapabilityEntity>) {
    SectionCard(
        title = "Platform compatibility",
        icon = Icons.Filled.Apps,
        subtitle = "What each app actually exposes through Android notifications (detected live)"
    ) {
        if (capabilities.isEmpty()) {
            Text(
                "No chat notifications seen yet. Capabilities appear here automatically after each app's first incoming message.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        capabilities.take(20).forEach { c ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.appLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${c.notificationsSeen} seen", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Cap("Incoming", c.notificationsSeen > 0)
                    Cap("Sender", c.senderIdentified)
                    Cap("Groups", c.groupIdentified)
                    Cap("Content", c.contentAccess)
                    Cap("Images", c.imageAccess)
                    Cap("Send reply", c.replyAction)
                    Cap("Reactions", c.reactionAction)
                    StatusPill("Quote-reply ✗ (Android limit)", CoralAlert)
                }
                if (c.lastNote.isNotBlank()) {
                    Text(c.lastNote, style = MaterialTheme.typography.labelSmall, color = AmberFallback)
                }
            }
        }
        Text(
            "EchoPilot never uses Accessibility automation or bypasses app security. Apps that don't expose a capability show ✗ — nothing is faked.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Cap(label: String, ok: Boolean) {
    StatusPill("$label ${if (ok) "✓" else "✗"}", if (ok) EmeraldSignal else MaterialTheme.colorScheme.outline)
}
