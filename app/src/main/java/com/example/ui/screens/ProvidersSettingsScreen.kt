package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ProviderType
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal

@Composable
fun ProvidersSettingsScreen(
    settings: EchoSettings,
    providers: List<AiProviderConfigEntity>,
    testingProviderId: Long?,
    testBanner: String?,
    onDismissBanner: () -> Unit,
    onOwnerNameSave: (String) -> Unit,
    onToggleSearchGrounding: (Boolean) -> Unit,
    onUpdateProvider: (AiProviderConfigEntity) -> Unit,
    onAddKeys: (AiProviderConfigEntity, String) -> Unit,
    onRemoveKey: (AiProviderConfigEntity, String) -> Unit,
    onAddCustomProvider: (String, String, String, String, String, String, Int) -> Unit,
    onDeleteProvider: (Long) -> Unit,
    onSyncProviderModels: (AiProviderConfigEntity) -> Unit,
    onTestProvider: (AiProviderConfigEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var ownerInput by remember(settings.ownerName) { mutableStateOf(settings.ownerName) }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!testBanner.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = testBanner,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissBanner) { Text(tr("OK", "ঠিক আছে")) }
                        }
                    }
                }
            }

            // Owner Persona & Search Grounding
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = tr("Persona & Search Grounding", "পরিচয় ও সার্চ গ্রাউন্ডিং"),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = ownerInput,
                                onValueChange = { ownerInput = it },
                                label = { Text(tr("Your Name / Boss Title", "আপনার নাম / উপাধি")) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { onOwnerNameSave(ownerInput) }) {
                                Text(tr("Save", "সেভ"))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = tr("Google Search Grounding (Gemini 4 Hydrogen)", "Google Search গ্রাউন্ডিং (Gemini 4 Hydrogen)"),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = tr("Enables live Google Search data for up-to-date answers and Voice AI.", "সাম্প্রতিক তথ্য ও ভয়েস এআই-এর জন্য লাইভ Google Search ডেটা চালু করে।"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.searchGroundingEnabled,
                                onCheckedChange = onToggleSearchGrounding
                            )
                        }
                    }
                }
            }

            item {
                if (!settings.isAdminMode) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AmberFallback.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AmberFallback.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tr(
                                "All providers & free models are pre-configured. Add your own API key to any provider (including Google Gemini) and turn it ON to start using AI.",
                                "সব প্রোভাইডার ও ফ্রি মডেল আগে থেকেই সেট করা আছে। AI ব্যবহার শুরু করতে যেকোনো প্রোভাইডারে (যেমন Google Gemini) আপনার API Key যোগ করে সুইচটি চালু করুন।"
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                Text(
                    text = tr("4-Tier Auto-Fallback AI Chain (Tries in Priority Order)", "৪-স্তরের অটো-ফলব্যাক AI চেইন (অগ্রাধিকার অনুযায়ী)"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = tr(
                        "If any API hits 429 quota, timeout, or error, EchoPilot silently switches to the next provider and free model.",
                        "কোনো API-এ 429 কোটা শেষ হলে, টাইমআউট বা এরর হলে JimPilot স্বয়ংক্রিয়ভাবে পরের প্রোভাইডার ও ফ্রি মডেলে চলে যায়।"
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(providers, key = { it.id }) { provider ->
                ProviderConfigCard(
                    provider = provider,
                    isAdminMode = settings.isAdminMode,
                    isTesting = testingProviderId == provider.id,
                    onUpdate = onUpdateProvider,
                    onAddKeys = { raw -> onAddKeys(provider, raw) },
                    onRemoveKey = { key -> onRemoveKey(provider, key) },
                    onDelete = { onDeleteProvider(provider.id) },
                    onSyncModels = { onSyncProviderModels(provider) },
                    onTest = { onTestProvider(provider) }
                )
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .testTag("add_provider_fab"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Filled.Add, contentDescription = tr("Add AI provider", "নতুন AI প্রোভাইডার যোগ করুন"))
        }
    }

    if (showAddDialog) {
        AddCustomProviderDialog(
            nextPriority = (providers.maxOfOrNull { it.priorityOrder } ?: 4) + 1,
            onDismiss = { showAddDialog = false },
            onSave = { name, url, key, model, csv, visionCsv, priority ->
                onAddCustomProvider(name, url, key, model, csv, visionCsv, priority)
                showAddDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderConfigCard(
    provider: AiProviderConfigEntity,
    isAdminMode: Boolean,
    isTesting: Boolean,
    onUpdate: (AiProviderConfigEntity) -> Unit,
    onAddKeys: (String) -> Unit,
    onRemoveKey: (String) -> Unit,
    onDelete: () -> Unit,
    onSyncModels: () -> Unit,
    onTest: () -> Unit
) {
    if (provider.providerType == ProviderType.PREMIUM_PROXY.name) {
        PremiumProviderCard(provider = provider, onUpdate = onUpdate, onTest = onTest)
        return
    }
    val isBuiltInGemini = provider.providerType == ProviderType.GEMINI_FIREBASE.name
    val usesAdminFirebase = isBuiltInGemini && isAdminMode && provider.allConfiguredKeys().isEmpty()
    var expanded by remember { mutableStateOf(false) }
    var newKeysInput by remember { mutableStateOf("") }
    var baseUrl by remember(provider.id, provider.baseUrl) { mutableStateOf(provider.baseUrl) }
    var selectedModel by remember(provider.id, provider.selectedModel) { mutableStateOf(provider.selectedModel) }
    var freeModelsCsv by remember(provider.id, provider.freeModelsCsv) { mutableStateOf(provider.freeModelsCsv) }
    var visionModelsCsv by remember(provider.id, provider.visionModelsCsv) { mutableStateOf(provider.visionModelsCsv) }
    var showKeys by remember { mutableStateOf(false) }
    var modelDropdown by remember { mutableStateOf(false) }
    val keysPool = remember(provider.apiKey, provider.apiKeysCsv) { provider.allConfiguredKeys() }

    val statusColor = when (provider.lastStatus) {
        "ACTIVE", "READY" -> EmeraldSignal
        "RATE_LIMITED", "NEEDS_KEY" -> AmberFallback
        else -> CoralAlert
    }

    val modelChoices = remember(freeModelsCsv) {
        freeModelsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "#${provider.priorityOrder}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = provider.displayName,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    val visionCount = remember(provider.visionModelsCsv) { provider.visionModelsList().size }
                    Text(
                        text = "${provider.selectedModel} • ${provider.lastStatus}" +
                            " • $visionCount ${tr("vision", "ভিশন")}" +
                            (if (!usesAdminFirebase) " • ${keysPool.size} ${tr("key(s)", "কী")}" else " • ${tr("Auto", "অটো")}") +
                            if (provider.lastLatencyMs > 0) " (${provider.lastLatencyMs}ms)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = provider.isEnabled,
                        onCheckedChange = { wantEnable ->
                            if (wantEnable && !usesAdminFirebase && keysPool.isEmpty()) {
                                expanded = true
                            } else {
                                onUpdate(provider.copy(isEnabled = wantEnable))
                            }
                        }
                    )
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = tr("Expand provider settings", "প্রোভাইডার সেটিংস খুলুন")
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (usesAdminFirebase) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldSignal.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = tr(
                                    "Admin Mode Active — Connected automatically via Firebase AI Logic & App Check (no manual API key required).",
                                    "অ্যাডমিন মোড চালু — Firebase AI Logic ও App Check দিয়ে অটোমেটিক সংযুক্ত (ম্যানুয়াল API Key লাগবে না)।"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldSignal,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        if (isBuiltInGemini && keysPool.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AmberFallback.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = tr(
                                        "Google Gemini requires your own API key on standard accounts. Paste a Gemini API key below and turn ON the switch.",
                                        "সাধারণ অ্যাকাউন্টে Google Gemini-র জন্য আপনার নিজস্ব API Key প্রয়োজন। নিচে Gemini API Key পেস্ট করে সুইচ চালু করুন।"
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AmberFallback,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("API Key Pool (${keysPool.size} connected — auto-rotates on 429)", "API Key পুল (${keysPool.size}টি যুক্ত — 429 হলে অটো পরিবর্তন হয়)"),
                                style = MaterialTheme.typography.labelLarge
                            )
                            IconButton(onClick = { showKeys = !showKeys }) {
                                Icon(
                                    imageVector = if (showKeys) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = tr("Toggle key visibility", "কী দেখানো/লুকানো")
                                )
                            }
                        }

                        keysPool.forEachIndexed { idx, key ->
                            val displayKey = if (showKeys) key else {
                                if (key.length > 12) "${key.take(7)}••••${key.takeLast(5)}" else "••••••••"
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${tr("Key", "কী")} #${idx + 1}: $displayKey",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveKey(key) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = tr("Remove key #${idx + 1}", "কী #${idx + 1} সরান"),
                                            tint = CoralAlert,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newKeysInput,
                                onValueChange = { newKeysInput = it },
                                label = { Text(tr("Paste 1 or multiple keys (comma / JSON / newline)", "১ বা একাধিক কী পেস্ট করুন (কমা / JSON / নতুন লাইন)")) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("provider_key_${provider.id}")
                            )
                            Button(
                                onClick = {
                                    onAddKeys(newKeysInput)
                                    newKeysInput = ""
                                },
                                enabled = newKeysInput.isNotBlank()
                            ) {
                                Text(tr("+ Add", "+ যোগ"))
                            }
                        }

                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text(tr("Chat Completions Endpoint URL", "চ্যাট কমপ্লিশনস এন্ডপয়েন্ট URL")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ExposedDropdownMenuBox(
                        expanded = modelDropdown,
                        onExpandedChange = { modelDropdown = it }
                    ) {
                        OutlinedTextField(
                            value = selectedModel,
                            onValueChange = { selectedModel = it },
                            label = { Text(tr("Primary Model (Auto-rotates free models on error)", "প্রধান মডেল (এরর হলে ফ্রি মডেল অটো বদলায়)")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelDropdown) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = modelDropdown,
                            onDismissRequest = { modelDropdown = false }
                        ) {
                            modelChoices.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m) },
                                    onClick = {
                                        selectedModel = m
                                        modelDropdown = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = freeModelsCsv,
                        onValueChange = { freeModelsCsv = it },
                        label = { Text(tr("Text Free Models Pool (auto-used for text tasks)", "টেক্সট ফ্রি মডেল পুল")) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = visionModelsCsv,
                        onValueChange = { visionModelsCsv = it },
                        label = { Text(tr("Vision Models Pool (auto-used for image/vision tasks)", "ভিশন মডেল পুল (ছবি বিশ্লেষণের জন্য)")) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (provider.lastError.isNotBlank()) {
                        Text(
                            text = "${tr("Last error", "সর্বশেষ এরর")}: ${provider.lastError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CoralAlert
                        )
                    }

                    if (!usesAdminFirebase) {
                        OutlinedButton(
                            onClick = onSyncModels,
                            enabled = !isTesting && keysPool.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().testTag("sync_models_${provider.id}")
                        ) {
                            Text(tr("Sync Free Text & Vision Models from ${provider.displayName}", "${provider.displayName} থেকে ফ্রি টেক্সট ও ভিশন মডেল সিঙ্ক করুন"))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                if (newKeysInput.isNotBlank()) {
                                    onAddKeys(newKeysInput)
                                    newKeysInput = ""
                                }
                                onUpdate(
                                    provider.copy(
                                        baseUrl = baseUrl.trim(),
                                        selectedModel = selectedModel.trim(),
                                        freeModelsCsv = freeModelsCsv.trim(),
                                        visionModelsCsv = visionModelsCsv.trim()
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tr("Save", "সেভ"))
                        }
                        OutlinedButton(
                            onClick = {
                                if (newKeysInput.isNotBlank()) {
                                    onAddKeys(newKeysInput)
                                    newKeysInput = ""
                                }
                                val updated = provider.copy(
                                    baseUrl = baseUrl.trim(),
                                    selectedModel = selectedModel.trim(),
                                    freeModelsCsv = freeModelsCsv.trim(),
                                    visionModelsCsv = visionModelsCsv.trim()
                                )
                                onUpdate(updated)
                                onTest()
                            },
                            enabled = !isTesting,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("Test", "টেস্ট"))
                            }
                        }
                        IconButton(
                            onClick = {
                                onUpdate(provider.copy(priorityOrder = (provider.priorityOrder - 1).coerceAtLeast(1)))
                            }
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = tr("Increase priority", "অগ্রাধিকার বাড়ান"))
                        }
                        IconButton(
                            onClick = {
                                onUpdate(provider.copy(priorityOrder = provider.priorityOrder + 1))
                            }
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = tr("Decrease priority", "অগ্রাধিকার কমান"))
                        }
                        if (provider.providerType == ProviderType.CUSTOM.name) {
                            IconButton(onClick = onDelete) {
                                Icon(Icons.Filled.Delete, contentDescription = tr("Delete custom provider", "কাস্টম প্রোভাইডার মুছুন"), tint = CoralAlert)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomProviderDialog(
    nextPriority: Int,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://api.openai.com/v1/chat/completions") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var freeCsv by remember { mutableStateOf("") }
    var visionCsv by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Connect New AI Provider", "নতুন AI প্রোভাইডার যুক্ত করুন")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Provider Name (e.g. Together AI)", "প্রোভাইডারের নাম (যেমন: Together AI)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(tr("Base URL (/chat/completions)", "বেস URL (/chat/completions)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(tr("API Key", "API Key")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text(tr("Primary Free Model ID", "প্রধান ফ্রি মডেল ID")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = freeCsv,
                    onValueChange = { freeCsv = it },
                    label = { Text(tr("Additional Text Free Models (comma-separated)", "অতিরিক্ত টেক্সট ফ্রি মডেল (কমা দিয়ে)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = visionCsv,
                    onValueChange = { visionCsv = it },
                    label = { Text(tr("Vision Models (comma-separated, optional)", "ভিশন মডেল (কমা দিয়ে, ঐচ্ছিক)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, url, apiKey, model, freeCsv, visionCsv, nextPriority) },
                enabled = name.isNotBlank() && url.isNotBlank() && model.isNotBlank()
            ) { Text(tr("Connect", "যুক্ত করুন")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}


/**
 * Admin-managed provider delivered by Premium Access. No API key exists on this device: requests go
 * through the secure server proxy with the signed-in account's token, so there is nothing to edit.
 */
@Composable
private fun PremiumProviderCard(
    provider: AiProviderConfigEntity,
    onUpdate: (AiProviderConfigEntity) -> Unit,
    onTest: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, AmberFallback.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("★ ${provider.displayName}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("Managed by Premium Access • key stays on the server", "প্রিমিয়াম অ্যাক্সেস দ্বারা পরিচালিত • কী সার্ভারে থাকে"),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberFallback
                    )
                }
                Switch(checked = provider.isEnabled, onCheckedChange = { onUpdate(provider.copy(isEnabled = it)) })
            }
            Text(
                (provider.textModelsList() + provider.visionModelsList()).distinct().joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (provider.lastError.isNotBlank()) {
                Text(provider.lastError, style = MaterialTheme.typography.labelSmall, color = CoralAlert)
            }
            OutlinedButton(onClick = onTest) { Text(tr("Test connection", "সংযোগ পরীক্ষা")) }
        }
    }
}
