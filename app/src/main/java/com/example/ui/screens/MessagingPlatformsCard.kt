package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import com.example.data.local.EchoSettings
import com.example.data.local.SupportedMessagingApps
import com.example.ui.i18n.tr
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.EmeraldSignal

@Composable
internal fun MessagingPlatformsCard(
    settings: EchoSettings,
    onToggleAppEnabled: (String, Boolean) -> Unit,
    onSetAllAppsEnabled: (Boolean) -> Unit,
    onToggleAutoDetectOtherApps: (Boolean) -> Unit,
    onToggleLoggedInExclusion: (String, Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showAllApps by remember { mutableStateOf(false) }

    val filteredApps = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            SupportedMessagingApps.ALL
        } else {
            SupportedMessagingApps.ALL.filter {
                it.label.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true) ||
                    it.shortCode.contains(q, ignoreCase = true)
            }
        }
    }
    val displayedApps = remember(filteredApps, showAllApps, searchQuery) {
        if (searchQuery.isNotBlank() || showAllApps) filteredApps else filteredApps.take(8)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("All Social & Messaging Platforms", "সব সোশ্যাল ও মেসেজিং প্ল্যাটফর্ম"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = EmeraldSignal.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = tr(
                            "${settings.enabledPackages.size}/${SupportedMessagingApps.ALL.size} armed",
                            "${settings.enabledPackages.size}/${SupportedMessagingApps.ALL.size} চালু"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldSignal,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = tr(
                    "All major social media & chat apps are supported. Toggle auto-reply per app or mark Logged-In so EchoPilot skips that platform.",
                    "সব প্রধান সোশ্যাল ও চ্যাট অ্যাপ সাপোর্টেড। প্রতি অ্যাপে আলাদা অটো-রিপ্লাই চালু/বন্ধ করুন অথবা 'Logged-In' দিলে সেই অ্যাপ স্কিপ করবে।"
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Auto-detect toggle for any other reply-capable social/chat app
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                    ) {
                        Text(
                            text = tr("Auto-Detect All Other Social/Chat Apps", "অন্যান্য সব চ্যাট অ্যাপ অটো-ডিটেক্ট করুন"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = tr(
                                "Automatically reply to any other installed app that sends replyable chat notifications.",
                                "ফোনে থাকা অন্য যেকোনো অ্যাপে রিপ্লাইযোগ্য নোটিফিকেশন এলে অটো-রিপ্লাই করবে।"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.autoDetectOtherReplyApps,
                        onCheckedChange = onToggleAutoDetectOtherApps,
                        modifier = Modifier.testTag("auto_detect_other_apps_switch")
                    )
                }
            }

            // Search bar & All On / All Off quick actions
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(tr("Search WhatsApp, Instagram, TikTok, Discord, X...", "WhatsApp, Instagram, Messenger, Telegram খুঁজুন...")) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = tr("Clear search", "সার্চ মুছুন"))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("platforms_search_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onSetAllAppsEnabled(true) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("platforms_all_on_btn"),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Text(
                        tr("All On (${SupportedMessagingApps.ALL.size})", "সব চালু (${SupportedMessagingApps.ALL.size})"),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(
                    onClick = { onSetAllAppsEnabled(false) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("platforms_all_off_btn"),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Text(tr("All Off", "সব বন্ধ"), style = MaterialTheme.typography.labelMedium)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            if (displayedApps.isEmpty()) {
                Text(
                    text = tr(
                        "No listed app matched \"$searchQuery\". If Auto-Detect is ON, any reply-capable app will still work automatically.",
                        "\"$searchQuery\" নামে কোনো অ্যাপ পাওয়া যায়নি। অটো-ডিটেক্ট চালু থাকলে যেকোনো চ্যাট অ্যাপেই কাজ করবে।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                displayedApps.forEach { app ->
                    val enabled = app.packageName in settings.enabledPackages
                    val excludedAsLoggedIn = app.packageName in settings.excludedLoggedInPackages
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (excludedAsLoggedIn) tr("Logged-in (Skipped)", "লগ-ইন করা (স্কিপ হবে)")
                                    else if (enabled) tr("Auto-Reply Armed", "অটো-রিপ্লাই চালু")
                                    else tr("Disabled", "বন্ধ"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        excludedAsLoggedIn -> AmberFallback
                                        enabled -> EmeraldSignal
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = excludedAsLoggedIn,
                                    onClick = { onToggleLoggedInExclusion(app.packageName, !excludedAsLoggedIn) },
                                    label = { Text(tr("Logged-In", "লগ-ইন করা"), style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AmberFallback.copy(alpha = 0.22f),
                                        selectedLabelColor = AmberFallback
                                    )
                                )
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { onToggleAppEnabled(app.packageName, it) }
                                )
                            }
                        }
                    }
                }
            }

            if (searchQuery.isBlank() && SupportedMessagingApps.ALL.size > 8) {
                TextButton(
                    onClick = { showAllApps = !showAllApps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("platforms_expand_toggle_btn")
                ) {
                    Icon(
                        imageVector = if (showAllApps) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (showAllApps) tr("Show Top 8", "শীর্ষ ৮টি দেখান") else tr("Show All (${SupportedMessagingApps.ALL.size} Platforms)", "সব দেখুন (${SupportedMessagingApps.ALL.size}টি অ্যাপ)"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
