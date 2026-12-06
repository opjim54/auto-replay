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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.ModelRouter
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ModelCatalogEntity
import com.example.data.local.ProviderType
import com.example.ui.components.ChoiceChips
import com.example.ui.components.SectionCard
import com.example.ui.components.SettingSwitchRow
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun privacyNoteFor(type: String): String = when (type) {
    ProviderType.GEMINI_FIREBASE.name ->
        "Gemini free tier: Google may use submitted content to improve its products. Use a key from a project WITHOUT billing to guarantee zero cost."
    ProviderType.OPENROUTER.name ->
        "Some OpenRouter free endpoints prohibit personal/confidential data (faces, voices, private chats) and may log prompts. Private chats are blocked here unless you allow them after reviewing OpenRouter's policy."
    ProviderType.GROQ_XAI.name ->
        "Groq: priced models are NOT assumed free. Confirm only if your account is on the free plan with no payment method (requests then fail with 429 instead of being charged)."
    ProviderType.KIRO.name ->
        "xKiro: ':free' model variants are treated as free; other models need your free-plan confirmation."
    else -> "Custom provider: confirm free status only if the key cannot be charged."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelRoutingScreen(
    settings: EchoSettings,
    providers: List<AiProviderConfigEntity>,
    catalog: List<ModelCatalogEntity>,
    refreshBusy: Boolean,
    onUpdate: PrefsUpdate,
    onRefresh: () -> Unit,
    onSetFreeTier: (AiProviderConfigEntity, Boolean) -> Unit,
    onSetPrivacy: (AiProviderConfigEntity, Boolean, Boolean) -> Unit,
    onResetHealth: (AiProviderConfigEntity) -> Unit,
    onPrivacyConsent: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmPaid by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionCard(
                    title = "Free Model Manager",
                    icon = Icons.Filled.Hub,
                    subtitle = "Models are discovered from each provider's official catalog and verified at runtime",
                    accent = EmeraldSignal,
                    trailing = {
                        if (refreshBusy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else TextButton(onClick = onRefresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Refresh")
                        }
                    }
                ) {
                    SettingSwitchRow(
                        "ONLY FREE MODELS",
                        "Never uses a model whose zero cost can't be verified. If every free model is exhausted the reply stays PENDING.",
                        settings.freeModelsOnly
                    ) { v -> onUpdate { it.setFreeModelsOnly(v) } }
                    SettingSwitchRow(
                        "Allow paid models",
                        if (settings.allowPaidModels) "⚠ Paid models may create charges on your API accounts." else "Disabled — requires explicit confirmation.",
                        settings.allowPaidModels,
                        enabled = !settings.freeModelsOnly || settings.allowPaidModels
                    ) { v -> if (v) confirmPaid = true else onUpdate { it.setAllowPaidModels(false) } }
                    Text("Model priority", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("BALANCED", "QUALITY_FIRST", "SPEED_FIRST"),
                        selected = settings.modelPriorityMode,
                        label = { when (it) { "QUALITY_FIRST" -> "Quality first"; "SPEED_FIRST" -> "Speed first"; else -> "Balanced" } },
                        onSelect = { v -> onUpdate { it.setModelPriorityMode(v) } }
                    )
                    Text(
                        "Routing lanes: fast model for greetings • stronger reasoning model for complex chats • vision model for photos • automatic fallback with Retry-After, backoff and circuit breakers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val last = if (settings.lastModelDiscoveryAt > 0) SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(settings.lastModelDiscoveryAt)) else "never (runs automatically on first reply)"
                    Text("Last full refresh: $last", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            item {
                Surface(shape = RoundedCornerShape(16.dp), color = ElectricCyan.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Insights, contentDescription = null, tint = ElectricCyan)
                        Column {
                            Text("Model that processed the latest request", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            Text("${settings.activeProviderName} • ${settings.activeModelName}", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }

            item {
                SectionCard(title = "Privacy controls", icon = Icons.Filled.Shield, subtitle = "You decide which provider receives your data", accent = AmberFallback) {
                    SettingSwitchRow(
                        "I consent to sending incoming chat messages to the AI providers I enabled",
                        "Required for auto-replies. Only the minimum context (recent window + relevant memory) is sent.",
                        settings.privacyConsentAccepted,
                        onCheckedChange = onPrivacyConsent
                    )
                    SettingSwitchRow(
                        "Share contact & group notes with AI",
                        "Interests, context and notes you write in Contact/Group Details. Relationship & form of address are always used.",
                        settings.shareContactNotesWithAi
                    ) { v -> onUpdate { it.setShareContactNotesWithAi(v) } }
                    SettingSwitchRow(
                        "Privacy-first mode",
                        "Excludes providers flagged as restricting personal data and sends only the last 4 messages as context.",
                        settings.privacyFirstMode
                    ) { v -> onUpdate { it.setPrivacyFirstMode(v) } }
                }
            }

            items(providers, key = { it.id }) { provider ->
                ProviderRoutingCard(
                    provider = provider,
                    models = catalog.filter { it.providerId == provider.id },
                    settings = settings,
                    now = now,
                    onSetFreeTier = { onSetFreeTier(provider, it) },
                    onSetPrivacy = { priv, img -> onSetPrivacy(provider, priv, img) },
                    onResetHealth = { onResetHealth(provider) }
                )
            }
        }
    }

    if (confirmPaid) {
        AlertDialog(
            onDismissRequest = { confirmPaid = false },
            title = { Text("Allow paid models?") },
            text = {
                Text(
                    "Paid models can create real charges on your Gemini / Groq / OpenRouter / xKiro accounts once free allowances are used. " +
                        "EchoPilot will still prefer free models, but may fall back to paid ones. Turn OFF \"ONLY FREE MODELS\" too for this to take effect."
                )
            },
            confirmButton = {
                Button(onClick = { onUpdate { it.setAllowPaidModels(true) }; confirmPaid = false }) { Text("I understand the cost") }
            },
            dismissButton = { TextButton(onClick = { confirmPaid = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderRoutingCard(
    provider: AiProviderConfigEntity,
    models: List<ModelCatalogEntity>,
    settings: EchoSettings,
    now: Long,
    onSetFreeTier: (Boolean) -> Unit,
    onSetPrivacy: (Boolean, Boolean) -> Unit,
    onResetHealth: () -> Unit
) {
    var showAll by remember { mutableStateOf(false) }
    val isOpenRouter = provider.providerType == ProviderType.OPENROUTER.name
    val firebaseAdmin = settings.isAdminMode && provider.providerType == ProviderType.GEMINI_FIREBASE.name && provider.allConfiguredKeys().isEmpty()
    val statusColor = when (provider.lastStatus) {
        "ACTIVE", "READY" -> EmeraldSignal
        "RATE_LIMITED" -> AmberFallback
        "NEEDS_KEY" -> MaterialTheme.colorScheme.outline
        else -> CoralAlert
    }
    val sorted = models.sortedWith(
        compareByDescending<ModelCatalogEntity> { ModelRouter.zeroCostBasis(provider, it, firebaseAdmin) != null }
            .thenBy { if (it.health == "UNAVAILABLE") 1 else 0 }
            .thenBy { it.modelId }
    )
    val shown = if (showAll) sorted else sorted.take(8)

    SectionCard(
        title = provider.displayName,
        icon = Icons.Filled.Hub,
        subtitle = if (provider.isEnabled) "Priority ${provider.priorityOrder} • ${models.size} models in catalog" else "Disabled (add a key in Providers)",
        accent = statusColor,
        trailing = { StatusPill(provider.lastStatus, statusColor) }
    ) {
        if (provider.quotaInfo.isNotBlank()) Text("Quota: ${provider.quotaInfo}", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
        if (provider.cooldownUntil > now) {
            Text("Cooling down for ${(provider.cooldownUntil - now) / 1000}s (rate limit / quota)", style = MaterialTheme.typography.labelMedium, color = AmberFallback)
        }
        Text(privacyNoteFor(provider.providerType), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!isOpenRouter) {
            SettingSwitchRow(
                "My key is on a free / no-billing plan",
                "Only then are this provider's models treated as zero-cost.",
                provider.freeTierConfirmed,
                onCheckedChange = onSetFreeTier
            )
        } else {
            Text("Free status is verified from OpenRouter's catalog pricing (0 cost) and ':free' variants.", style = MaterialTheme.typography.bodySmall, color = EmeraldSignal)
        }
        SettingSwitchRow("Allow private chats", "Send auto-reply conversations to this provider", provider.allowPrivateData) { onSetPrivacy(it, provider.allowImages) }
        SettingSwitchRow("Allow images", "Send received photos to this provider's vision models", provider.allowImages) { onSetPrivacy(provider.allowPrivateData, it) }

        HorizontalDivider()
        if (models.isEmpty()) {
            Text("No catalog yet — tap Refresh above (needs an API key).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        shown.forEach { m ->
            val basis = ModelRouter.zeroCostBasis(provider, m, firebaseAdmin)
            val cooling = m.cooldownUntil > now
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        m.modelId,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (m.modelId == settings.activeModelName) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (m.modelId == settings.activeModelName) StatusPill("ACTIVE", ElectricCyan)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        basis != null -> StatusPill("FREE • ${basis.replace('_', ' ').lowercase()}", EmeraldSignal)
                        m.freeBasis == "PAID" -> StatusPill("PAID", CoralAlert)
                        else -> StatusPill("FREE NOT VERIFIED", AmberFallback)
                    }
                    if (m.supportsVision) StatusPill("VISION", ElectricCyan)
                    if (m.supportsReasoning) StatusPill("REASONING", ElectricCyan)
                    StatusPill(
                        if (cooling) "${m.health} (${(m.cooldownUntil - now) / 1000}s)" else m.health,
                        when (m.health) { "OK" -> EmeraldSignal; "UNTESTED" -> MaterialTheme.colorScheme.outline; "RATE_LIMITED", "QUOTA_EXHAUSTED" -> AmberFallback; else -> CoralAlert }
                    )
                    if (m.avgLatencyMs > 0) StatusPill("${m.avgLatencyMs} ms", MaterialTheme.colorScheme.outline)
                    if (m.contextWindow > 0) StatusPill("${m.contextWindow / 1000}k ctx", MaterialTheme.colorScheme.outline)
                }
                if (m.lastError.isNotBlank() && m.health != "OK") {
                    Text(m.lastError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sorted.size > 8) {
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "Show all ${sorted.size}") }
            }
            OutlinedButton(onClick = onResetHealth) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Reset health")
            }
        }
    }
}
