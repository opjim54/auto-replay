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
                            TextButton(onClick = onDismissBanner) { Text("OK") }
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
                            text = "Persona & Search Grounding",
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
                                label = { Text("Your Name / Boss Title") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { onOwnerNameSave(ownerInput) }) {
                                Text("Save")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Google Search Grounding (Gemini 4 Hydrogen)",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = "Enables live Google Search data for up-to-date answers and Voice AI.",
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
                            text = "All providers & free models are pre-configured. Add your own API key to any provider (including Google Gemini) and turn it ON to start using AI.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                Text(
                    text = "4-Tier Auto-Fallback AI Chain (Tries in Priority Order)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = "If any API hits 429 quota, timeout, or error, EchoPilot silently switches to the next provider and free model.",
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
            Icon(Icons.Filled.Add, contentDescription = "Add AI provider")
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
                            " • ${visionCount} vision" +
                            (if (!usesAdminFirebase) " • ${keysPool.size} key(s)" else " • Auto") +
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
                            contentDescription = "Expand provider settings"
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
                                text = "Admin Mode Active — Connected automatically via Firebase AI Logic & App Check (no manual API key required).",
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
                                    text = "Google Gemini requires your own API key on standard accounts. Paste a Gemini API key below and turn ON the switch.",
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
                                text = "API Key Pool (${keysPool.size} connected — auto-rotates on 429)",
                                style = MaterialTheme.typography.labelLarge
                            )
                            IconButton(onClick = { showKeys = !showKeys }) {
                                Icon(
                                    imageVector = if (showKeys) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = "Toggle key visibility"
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
                                        text = "Key #${idx + 1}: $displayKey",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveKey(key) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Remove key #${idx + 1}",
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
                                label = { Text("Paste 1 or multiple keys (comma / JSON / newline)") },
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
                                Text("+ Add")
                            }
                        }

                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Chat Completions Endpoint URL") },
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
                            label = { Text("Primary Model (Auto-rotates free models on error)") },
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
                        label = { Text("Text Free Models Pool (auto-used for text tasks)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = visionModelsCsv,
                        onValueChange = { visionModelsCsv = it },
                        label = { Text("Vision Models Pool (auto-used for image/vision tasks)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (provider.lastError.isNotBlank()) {
                        Text(
                            text = "Last error: ${provider.lastError}",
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
                            Text("Sync Free Text & Vision Models from ${provider.displayName}")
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
                            Text("Save")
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
                                Text("Test")
                            }
                        }
                        IconButton(
                            onClick = {
                                onUpdate(provider.copy(priorityOrder = (provider.priorityOrder - 1).coerceAtLeast(1)))
                            }
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Increase priority")
                        }
                        IconButton(
                            onClick = {
                                onUpdate(provider.copy(priorityOrder = provider.priorityOrder + 1))
                            }
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Decrease priority")
                        }
                        if (provider.providerType == ProviderType.CUSTOM.name) {
                            IconButton(onClick = onDelete) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete custom provider", tint = CoralAlert)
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
        title = { Text("Connect New AI Provider") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Provider Name (e.g. Together AI)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Base URL (/chat/completions)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Primary Free Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = freeCsv,
                    onValueChange = { freeCsv = it },
                    label = { Text("Additional Text Free Models (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = visionCsv,
                    onValueChange = { visionCsv = it },
                    label = { Text("Vision Models (comma-separated, optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, url, apiKey, model, freeCsv, visionCsv, nextPriority) },
                enabled = name.isNotBlank() && url.isNotBlank() && model.isNotBlank()
            ) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
