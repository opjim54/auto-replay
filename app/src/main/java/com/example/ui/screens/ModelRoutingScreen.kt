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
import com.example.ui.i18n.LocalIsBn
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun privacyNoteFor(type: String): String = when (type) {
    ProviderType.GEMINI_FIREBASE.name -> tr(
        "Gemini free tier: Google may use submitted content to improve its products. Use a key from a project WITHOUT billing to guarantee zero cost.",
        "Gemini ফ্রি টিয়ার: Google প্রোডাক্ট উন্নয়নের জন্য পাঠানো ডেটা ব্যবহার করতে পারে। সম্পূর্ণ ফ্রি নিশ্চিত করতে বিলিং ছাড়া প্রজেক্টের কী ব্যবহার করুন।"
    )
    ProviderType.OPENROUTER.name -> tr(
        "Some OpenRouter free endpoints prohibit personal/confidential data (faces, voices, private chats) and may log prompts. Private chats are blocked here unless you allow them after reviewing OpenRouter's policy.",
        "OpenRouter-এর কিছু ফ্রি এন্ডপয়েন্ট ব্যক্তিগত/গোপন তথ্য (মুখের ছবি, কণ্ঠ, ব্যক্তিগত চ্যাট) নিষিদ্ধ করে ও প্রম্পট লগ করতে পারে। নীতিমালা দেখে অনুমতি না দেওয়া পর্যন্ত ব্যক্তিগত চ্যাট এখানে বন্ধ থাকে।"
    )
    ProviderType.GROQ_XAI.name -> tr(
        "Groq: priced models are NOT assumed free. Confirm only if your account is on the free plan with no payment method (requests then fail with 429 instead of being charged).",
        "Groq: পেইড মডেলগুলোকে ফ্রি ধরা হয় না। আপনার অ্যাকাউন্টে পেমেন্ট মেথড না থাকলে ও ফ্রি প্ল্যানে থাকলে কেবল তখনই নিশ্চিত করুন (তখন চার্জ না হয়ে 429 দেখাবে)।"
    )
    ProviderType.KIRO.name -> tr(
        "xKiro: ':free' model variants are treated as free; other models need your free-plan confirmation.",
        "xKiro: ':free' মডেলগুলো ফ্রি হিসেবে ধরা হয়; অন্য মডেলের জন্য আপনার ফ্রি প্ল্যান সম্মতি প্রয়োজন।"
    )
    else -> tr(
        "Custom provider: confirm free status only if the key cannot be charged.",
        "কাস্টম প্রোভাইডার: কী-তে কোনো চার্জ কাটার ঝুঁকি না থাকলেই ফ্রি নিশ্চিত করুন।"
    )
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
    val isBn = LocalIsBn.current

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionCard(
                    title = tr("Free Model Manager", "ফ্রি মডেল ম্যানেজার"),
                    icon = Icons.Filled.Hub,
                    subtitle = tr("Models are discovered from each provider's official catalog and verified at runtime", "প্রতিটি প্রোভাইডারের অফিশিয়াল ক্যাটালগ থেকে মডেল খুঁজে রানটাইমে যাচাই করা হয়"),
                    accent = EmeraldSignal,
                    trailing = {
                        if (refreshBusy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else TextButton(onClick = onRefresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(tr(" Refresh", " রিফ্রেশ"))
                        }
                    }
                ) {
                    SettingSwitchRow(
                        tr("ONLY FREE MODELS", "শুধুমাত্র ফ্রি মডেল"),
                        tr("Never uses a model whose zero cost can't be verified. If every free model is exhausted the reply stays PENDING.", "ফ্রি নিশ্চিত না হলে কোনো মডেল ব্যবহার করে না। সব ফ্রি মডেল শেষ হলে রিপ্লাই PENDING থাকবে।"),
                        settings.freeModelsOnly
                    ) { v -> onUpdate { it.setFreeModelsOnly(v) } }
                    SettingSwitchRow(
                        tr("Allow paid models", "পেইড মডেলের অনুমতি"),
                        if (settings.allowPaidModels) tr("⚠ Paid models may create charges on your API accounts.", "⚠ পেইড মডেল ব্যবহার করলে আপনার API অ্যাকাউন্টে চার্জ হতে পারে।")
                        else tr("Disabled — requires explicit confirmation.", "বন্ধ — চালু করতে নিশ্চিতকরণ প্রয়োজন।"),
                        settings.allowPaidModels,
                        enabled = !settings.freeModelsOnly || settings.allowPaidModels
                    ) { v -> if (v) confirmPaid = true else onUpdate { it.setAllowPaidModels(false) } }
                    Text(tr("Model priority", "মডেল অগ্রাধিকার"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(
                        options = listOf("BALANCED", "QUALITY_FIRST", "SPEED_FIRST"),
                        selected = settings.modelPriorityMode,
                        label = {
                            when (it) {
                                "QUALITY_FIRST" -> tr(isBn, "Quality first", "মান আগে (Quality)")
                                "SPEED_FIRST" -> tr(isBn, "Speed first", "গতি আগে (Speed)")
                                else -> tr(isBn, "Balanced", "ভারসাম্যপূর্ণ")
                            }
                        },
                        onSelect = { v -> onUpdate { it.setModelPriorityMode(v) } }
                    )
                    Text(
                        tr(
                            "Routing lanes: fast model for greetings • stronger reasoning model for complex chats • vision model for photos • automatic fallback with Retry-After, backoff and circuit breakers.",
                            "রাউটিং: সাধারণ কথার জন্য দ্রুত মডেল • জটিল চ্যাটের জন্য শক্তিশালী রিজনিং মডেল • ছবির জন্য ভিশন মডেল • Retry-After ও অটো-ফলব্যাক সহ।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val last = if (settings.lastModelDiscoveryAt > 0) SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(settings.lastModelDiscoveryAt))
                    else tr("never (runs automatically on first reply)", "এখনো হয়নি (প্রথম রিপ্লাইয়ের সময় অটো চলবে)")
                    Text("${tr("Last full refresh", "সর্বশেষ রিফ্রেশ")}: $last", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            item {
                Surface(shape = RoundedCornerShape(16.dp), color = ElectricCyan.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Insights, contentDescription = null, tint = ElectricCyan)
                        Column {
                            Text(tr("Model that processed the latest request", "সর্বশেষ রিকোয়েস্ট যে মডেল প্রসেস করেছে"), style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            Text("${settings.activeProviderName} • ${settings.activeModelName}", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }

            item {
                SectionCard(title = tr("Privacy controls", "প্রাইভেসি নিয়ন্ত্রণ"), icon = Icons.Filled.Shield, subtitle = tr("You decide which provider receives your data", "কোন প্রোভাইডার আপনার ডেটা পাবে তা আপনিই নির্ধারণ করুন"), accent = AmberFallback) {
                    SettingSwitchRow(
                        tr("I consent to sending incoming chat messages to the AI providers I enabled", "সক্রিয় AI প্রোভাইডারগুলোতে আগত চ্যাট মেসেজ পাঠাতে সম্মতি দিচ্ছি"),
                        tr("Required for auto-replies. Only the minimum context (recent window + relevant memory) is sent.", "অটো-রিপ্লাইয়ের জন্য আবশ্যক। শুধু ন্যূনতম কনটেক্সট (সাম্প্রতিক মেসেজ + প্রাসঙ্গিক মেমোরি) পাঠানো হয়।"),
                        settings.privacyConsentAccepted,
                        onCheckedChange = onPrivacyConsent
                    )
                    SettingSwitchRow(
                        tr("Share contact & group notes with AI", "AI-কে কন্টাক্ট ও গ্রুপ নোট শেয়ার"),
                        tr("Interests, context and notes you write in Contact/Group Details. Relationship & form of address are always used.", "কন্টাক্ট/গ্রুপ ডিটেইলসে লেখা পছন্দ, পটভূমি ও নোট। সম্পর্ক ও সম্বোধন সবসময় ব্যবহৃত হয়।"),
                        settings.shareContactNotesWithAi
                    ) { v -> onUpdate { it.setShareContactNotesWithAi(v) } }
                    SettingSwitchRow(
                        tr("Privacy-first mode", "প্রাইভেসি-ফার্স্ট মোড"),
                        tr("Excludes providers flagged as restricting personal data and sends only the last 4 messages as context.", "ব্যক্তিগত ডেটা সীমাবদ্ধকারী প্রোভাইডার বাদ দেয় এবং শুধু শেষ ৪টি মেসেজ কনটেক্সট হিসেবে পাঠায়।"),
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
            title = { Text(tr("Allow paid models?", "পেইড মডেলের অনুমতি দেবেন?")) },
            text = {
                Text(
                    tr(
                        "Paid models can create real charges on your Gemini / Groq / OpenRouter / xKiro accounts once free allowances are used. " +
                            "EchoPilot will still prefer free models, but may fall back to paid ones. Turn OFF \"ONLY FREE MODELS\" too for this to take effect.",
                        "ফ্রি সীমা শেষ হলে পেইড মডেলগুলো আপনার Gemini / Groq / OpenRouter / xKiro অ্যাকাউন্টে চার্জ করতে পারে। এটি কার্যকর করতে \"শুধুমাত্র ফ্রি মডেল\" সুইচও বন্ধ করতে হবে।"
                    )
                )
            },
            confirmButton = {
                Button(onClick = { onUpdate { it.setAllowPaidModels(true) }; confirmPaid = false }) { Text(tr("I understand the cost", "খরচের বিষয়টি বুঝেছি")) }
            },
            dismissButton = { TextButton(onClick = { confirmPaid = false }) { Text(tr("Cancel", "বাতিল")) } }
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
        subtitle = if (provider.isEnabled) tr("Priority ${provider.priorityOrder} • ${models.size} models in catalog", "অগ্রাধিকার ${provider.priorityOrder} • ক্যাটালগে ${models.size}টি মডেল")
        else tr("Disabled (add a key in Providers)", "বন্ধ (প্রোভাইডারস-এ API Key যোগ করুন)"),
        accent = statusColor,
        trailing = { StatusPill(provider.lastStatus, statusColor) }
    ) {
        if (provider.quotaInfo.isNotBlank()) Text("${tr("Quota", "কোটা")}: ${provider.quotaInfo}", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
        if (provider.cooldownUntil > now) {
            Text(tr("Cooling down for ${(provider.cooldownUntil - now) / 1000}s (rate limit / quota)", "${(provider.cooldownUntil - now) / 1000} সেকেন্ড কুলডাউন (রেট লিমিট / কোটা)"), style = MaterialTheme.typography.labelMedium, color = AmberFallback)
        }
        Text(privacyNoteFor(provider.providerType), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!isOpenRouter) {
            SettingSwitchRow(
                tr("My key is on a free / no-billing plan", "আমার কী ফ্রি / বিলিং-মুক্ত প্ল্যানে আছে"),
                tr("Only then are this provider's models treated as zero-cost.", "তবেই এই প্রোভাইডারের মডেলগুলো ফ্রি হিসেবে গণ্য হবে।"),
                provider.freeTierConfirmed,
                onCheckedChange = onSetFreeTier
            )
        } else {
            Text(tr("Free status is verified from OpenRouter's catalog pricing (0 cost) and ':free' variants.", "OpenRouter ক্যাটালগের ০ খরচ ও ':free' ভ্যারিয়েন্ট থেকে ফ্রি স্ট্যাটাস যাচাই হয়।"), style = MaterialTheme.typography.bodySmall, color = EmeraldSignal)
        }
        SettingSwitchRow(tr("Allow private chats", "ব্যক্তিগত চ্যাটের অনুমতি"), tr("Send auto-reply conversations to this provider", "অটো-রিপ্লাই কথোপকথন এই প্রোভাইডারে পাঠান"), provider.allowPrivateData) { onSetPrivacy(it, provider.allowImages) }
        SettingSwitchRow(tr("Allow images", "ছবি পাঠানোর অনুমতি"), tr("Send received photos to this provider's vision models", "প্রাপ্ত ছবি এই প্রোভাইডারের ভিশন মডেলে পাঠান"), provider.allowImages) { onSetPrivacy(provider.allowPrivateData, it) }

        HorizontalDivider()
        if (models.isEmpty()) {
            Text(tr("No catalog yet — tap Refresh above (needs an API key).", "এখনো কোনো ক্যাটালগ নেই — উপরে রিফ্রেশ চাপুন (API Key লাগবে)।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) tr("Show less", "কম দেখান") else tr("Show all ${sorted.size}", "সব ${sorted.size}টি দেখান")) }
            }
            OutlinedButton(onClick = onResetHealth) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(tr(" Reset health", " হেলথ রিসেট"))
            }
        }
    }
}
