package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.EchoPilotViewModel
import com.example.ui.components.StatusPill
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PROVIDERS = listOf("gemini", "xkiro", "groq", "openrouter")

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun Any?.asArray(): JSONArray? = this as? JSONArray
private fun Any?.asObject(): JSONObject? = this as? JSONObject
private fun when_(ms: Long): String = if (ms <= 0) "—" else SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(ms))
private fun JSONArray?.csv(): String = if (this == null) "" else (0 until length()).joinToString(", ") { optString(it) }
private fun csvToJson(text: String): JSONArray = JSONArray(text.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() })

/**
 * Cloud Admin Panel. Shown only when the server says this account carries the `admin` custom
 * claim, and every action is re-authorized by the server — the UI holds no authority of its own.
 */
@Composable
fun CloudAdminPanel(viewModel: EchoPilotViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        tr("Users", "ইউজার"), tr("Access Keys", "অ্যাক্সেস কী"), tr("Providers & Keys", "প্রোভাইডার ও কী"),
        tr("Usage", "ব্যবহার"), tr("Errors & Audit", "ত্রুটি ও অডিট"), tr("Broadcast", "ব্রডকাস্ট"), tr("Settings", "সেটিংস")
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            tabs.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }, modifier = Modifier.testTag("cloud_admin_tab_$i"))
            }
        }
        when (tab) {
            0 -> UsersTab(viewModel)
            1 -> AccessKeysTab(viewModel)
            2 -> ProvidersTab(viewModel)
            3 -> UsageTab(viewModel)
            4 -> LogsTab(viewModel)
            5 -> BroadcastTab(viewModel)
            else -> BackendSettingsTab(viewModel)
        }
    }
}

@Composable
private fun Row2(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsersTab(vm: EchoPilotViewModel) {
    val data by vm.cloudAdminData.collectAsStateWithLifecycle()
    var premiumOnly by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(premiumOnly) { vm.cloudAdminLoad("listUsers", JSONObject().put("filter", if (premiumOnly) "PREMIUM" else "ALL")) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Premium only", "শুধু প্রিমিয়াম"), modifier = Modifier.weight(1f))
        Switch(checked = premiumOnly, onCheckedChange = { premiumOnly = it })
    }
    val users = data["listUsers"].asArray().objects()
    if (users.isEmpty()) Text(tr("No users yet.", "এখনো কোনো ইউজার নেই।"), style = MaterialTheme.typography.bodySmall)
    users.forEach { u ->
        Row2 {
            Text(u.optString("email").ifBlank { u.optString("uid") }, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(u.optString("badge"), if (u.optString("badge") == "PREMIUM") AmberFallback else MaterialTheme.colorScheme.outline)
                StatusPill(u.optString("status"), if (u.optString("status") == "ACTIVE") EmeraldSignal else CoralAlert)
                if (u.optBoolean("isAdmin")) StatusPill("ADMIN", CoralAlert)
            }
            val ent = u.optJSONObject("entitlement")
            Text(
                "Today: ${u.optInt("requestsToday")}" + (ent?.let { " / ${it.optInt("dailyRequestLimit")} • ${it.optJSONArray("providers").csv()}" } ?: "") +
                    " • last seen ${when_(u.optLong("lastSeenAt"))} • v${u.optString("appVersion")}",
                style = MaterialTheme.typography.labelSmall
            )
            TextButton(onClick = { editing = u }) { Text(tr("Manage", "পরিচালনা")) }
        }
    }
    editing?.let { u -> ManageUserDialog(u, vm) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManageUserDialog(u: JSONObject, vm: EchoPilotViewModel, onDismiss: () -> Unit) {
    val ent = u.optJSONObject("entitlement")
    var premium by remember { mutableStateOf(u.optString("badge") == "PREMIUM") }
    var suspended by remember { mutableStateOf(u.optString("status") == "SUSPENDED") }
    var limit by remember { mutableStateOf((ent?.optInt("dailyRequestLimit") ?: 300).toString()) }
    var providers by remember { mutableStateOf(ent?.optJSONArray("providers")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: PROVIDERS.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(u.optString("email")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(tr("Premium badge", "প্রিমিয়াম ব্যাজ"), Modifier.weight(1f)); Switch(premium, { premium = it }) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text(tr("Suspended", "স্থগিত"), Modifier.weight(1f)); Switch(suspended, { suspended = it }) }
                if (premium) {
                    OutlinedTextField(limit, { limit = it.filter(Char::isDigit) }, label = { Text(tr("Daily request limit", "দৈনিক সীমা")) }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PROVIDERS.forEach { p ->
                            FilterChip(selected = p in providers, onClick = { providers = if (p in providers) providers - p else providers + p }, label = { Text(p) })
                        }
                    }
                }
                Text(tr("Admin rights are never changed here (server custom claim only).", "এখানে অ্যাডমিন অধিকার পরিবর্তন হয় না (শুধু সার্ভার ক্লেইম)।"), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                val payload = JSONObject().put("uid", u.optString("uid")).put("status", if (suspended) "SUSPENDED" else "ACTIVE").put("premium", premium)
                if (premium) payload.put("dailyRequestLimit", limit.toIntOrNull() ?: 300).put("providers", JSONArray(providers.toList()))
                vm.cloudAdminAction("updateUser", payload, "listUsers", "User updated.")
                onDismiss()
            }) { Text(tr("Save", "সেভ")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "বাতিল")) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccessKeysTab(vm: EchoPilotViewModel) {
    val data by vm.cloudAdminData.collectAsStateWithLifecycle()
    var key by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var maxRedemptions by rememberSaveable { mutableStateOf("0") }
    var limit by rememberSaveable { mutableStateOf("300") }
    var providers by remember { mutableStateOf(PROVIDERS.toSet()) }
    LaunchedEffect(Unit) { vm.cloudAdminLoad("listAccessKeys") }
    Text(tr("Create access key", "অ্যাক্সেস কী তৈরি"), style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(key, { key = it }, label = { Text(tr("Key (e.g. jimtest)", "কী (যেমন jimtest)")) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("admin_new_access_key"))
    OutlinedTextField(label, { label = it }, label = { Text(tr("Label", "লেবেল")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(maxRedemptions, { maxRedemptions = it.filter(Char::isDigit) }, label = { Text(tr("Max uses (0 = ∞)", "সর্বোচ্চ ব্যবহার (০ = ∞)")) }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(limit, { limit = it.filter(Char::isDigit) }, label = { Text(tr("Daily limit", "দৈনিক সীমা")) }, singleLine = true, modifier = Modifier.weight(1f))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PROVIDERS.forEach { p -> FilterChip(selected = p in providers, onClick = { providers = if (p in providers) providers - p else providers + p }, label = { Text(p) }) }
    }
    Button(
        onClick = {
            vm.cloudAdminAction(
                "createAccessKey",
                JSONObject().put("key", key).put("label", label).put("maxRedemptions", maxRedemptions.toIntOrNull() ?: 0)
                    .put("dailyRequestLimit", limit.toIntOrNull() ?: 300).put("providers", JSONArray(providers.toList())),
                "listAccessKeys", "Access key created (stored on the server as a hash only)."
            )
            key = ""
        },
        enabled = key.trim().length >= 6,
        modifier = Modifier.fillMaxWidth().testTag("admin_create_access_key")
    ) { Text(tr("Create key", "কী তৈরি করুন")) }
    data["listAccessKeys"].asArray().objects().forEach { k ->
        Row2 {
            Text(k.optString("label"), fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(if (k.optBoolean("active")) "ACTIVE" else "REVOKED", if (k.optBoolean("active")) EmeraldSignal else CoralAlert)
                StatusPill("${k.optInt("redemptions")}/${if (k.optInt("maxRedemptions") == 0) "∞" else k.optInt("maxRedemptions")}", MaterialTheme.colorScheme.primary)
            }
            Text("id ${k.optString("keyId")} • ${k.optInt("dailyRequestLimit")}/day • ${k.optJSONArray("providers").csv()} • ${when_(k.optLong("createdAt"))}", style = MaterialTheme.typography.labelSmall)
            if (k.optBoolean("active")) {
                Row {
                    TextButton(onClick = { vm.cloudAdminAction("revokeAccessKey", JSONObject().put("keyId", k.optString("keyId")), "listAccessKeys", "Key revoked (existing users keep access).") }) {
                        Text(tr("Revoke", "বাতিল"), color = CoralAlert)
                    }
                    TextButton(onClick = { vm.cloudAdminAction("revokeAccessKey", JSONObject().put("keyId", k.optString("keyId")).put("revokeGrants", true), "listAccessKeys", "Key revoked and its premium grants removed.") }) {
                        Text(tr("Revoke + remove grants", "বাতিল + অ্যাক্সেস সরান"), color = CoralAlert)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProvidersTab(vm: EchoPilotViewModel) {
    val data by vm.cloudAdminData.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.cloudAdminLoad("listProviders")
        vm.cloudAdminLoad("listProviderKeys")
    }
    val keys = data["listProviderKeys"].asArray().objects()
    data["testProviderKey"].asObject()?.let { t ->
        Text(
            "Test ${t.optString("model")}: HTTP ${t.optInt("status")} in ${t.optLong("latencyMs")} ms ${t.optString("preview")}",
            style = MaterialTheme.typography.labelMedium,
            color = if (t.optBoolean("ok")) EmeraldSignal else CoralAlert
        )
    }
    data["listProviders"].asArray().objects().forEach { p -> ProviderCard(vm, p, keys.filter { it.optString("provider") == p.optString("id") }) }
}

@Composable
private fun ProviderCard(vm: EchoPilotViewModel, p: JSONObject, keys: List<JSONObject>) {
    val id = p.optString("id")
    var enabled by remember(p) { mutableStateOf(p.optBoolean("enabled")) }
    var models by remember(p) { mutableStateOf(p.optJSONArray("models").csv()) }
    var vision by remember(p) { mutableStateOf(p.optJSONArray("visionModels").csv()) }
    var defaultModel by remember(p) { mutableStateOf(p.optString("defaultModel")) }
    var baseUrl by remember(p) { mutableStateOf(p.optString("baseUrl")) }
    var newKey by remember { mutableStateOf("") }
    var rotating by remember { mutableStateOf<String?>(null) }
    Row2 {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${p.optString("displayName")} • ${p.optInt("activeKeys")} key(s)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        OutlinedTextField(models, { models = it }, label = { Text(tr("Text models (comma separated)", "টেক্সট মডেল (কমা দিয়ে)")) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(vision, { vision = it }, label = { Text(tr("Vision models", "ভিশন মডেল")) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(defaultModel, { defaultModel = it }, label = { Text(tr("Default model", "ডিফল্ট মডেল")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Endpoint (https …/chat/completions)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            vm.cloudAdminAction(
                "updateProvider",
                JSONObject().put("id", id).put("enabled", enabled).put("models", csvToJson(models)).put("visionModels", csvToJson(vision))
                    .put("defaultModel", defaultModel.trim()).put("baseUrl", baseUrl.trim()),
                "listProviders", "${p.optString("displayName")} saved. Premium users get it on their next sync."
            )
        }, modifier = Modifier.testTag("admin_save_provider_$id")) { Text(tr("Save provider", "প্রোভাইডার সেভ")) }

        keys.forEach { k ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${k.optString("label")} ${k.optString("masked")}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        (if (k.optBoolean("active")) "active" else "revoked") + " • uses ${k.optInt("uses")} • failures ${k.optInt("failures")}" +
                            k.optString("lastError").let { if (it.isNotBlank()) " • $it" else "" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (k.optBoolean("active")) MaterialTheme.colorScheme.onSurfaceVariant else CoralAlert
                    )
                }
                if (k.optBoolean("active")) {
                    TextButton(onClick = { vm.cloudAdminAction("testProviderKey", JSONObject().put("id", k.optString("id")), null, "Key test finished.") }) { Text(tr("Test", "টেস্ট")) }
                    TextButton(onClick = { rotating = k.optString("id") }) { Text(tr("Rotate", "রোটেট")) }
                    TextButton(onClick = { vm.cloudAdminAction("revokeProviderKey", JSONObject().put("id", k.optString("id")), "listProviderKeys", "Key revoked.") }) {
                        Text(tr("Revoke", "বাতিল"), color = CoralAlert)
                    }
                }
            }
        }
        OutlinedTextField(
            newKey, { newKey = it }, label = { Text(tr("Add API key", "API Key যোগ করুন")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("admin_new_provider_key_$id")
        )
        OutlinedButton(onClick = {
            vm.cloudAdminAction("addProviderKey", JSONObject().put("provider", id).put("key", newKey.trim()), "listProviderKeys", "Key stored encrypted on the server.")
            newKey = ""
        }, enabled = newKey.trim().length >= 16) { Text(tr("Add key", "কী যোগ")) }
    }
    rotating?.let { keyId ->
        var replacement by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rotating = null },
            title = { Text(tr("Rotate key", "কী রোটেট")) },
            text = { OutlinedTextField(replacement, { replacement = it }, label = { Text(tr("New API key", "নতুন API Key")) }, visualTransformation = PasswordVisualTransformation()) },
            confirmButton = {
                Button(onClick = {
                    vm.cloudAdminAction("rotateProviderKey", JSONObject().put("id", keyId).put("key", replacement.trim()), "listProviderKeys", "Key rotated — the old key is revoked.")
                    rotating = null
                }, enabled = replacement.trim().length >= 16) { Text(tr("Rotate", "রোটেট")) }
            },
            dismissButton = { TextButton(onClick = { rotating = null }) { Text(tr("Cancel", "বাতিল")) } }
        )
    }
}

@Composable
private fun UsageTab(vm: EchoPilotViewModel) {
    val data by vm.cloudAdminData.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.cloudAdminLoad("usageSummary", JSONObject().put("days", 7)) }
    val summary = data["usageSummary"].asObject() ?: return
    Text(tr("Last 7 days (UTC)", "গত ৭ দিন (UTC)"), style = MaterialTheme.typography.titleSmall)
    summary.optJSONArray("daily").objects().forEach { d ->
        Text("${d.optString("day")}: ${d.optInt("requests")} req • ${d.optLong("promptTokens") + d.optLong("completionTokens")} tokens", style = MaterialTheme.typography.bodySmall)
    }
    Text(tr("Top users today", "আজ শীর্ষ ইউজার"), style = MaterialTheme.typography.titleSmall)
    summary.optJSONArray("topUsers").objects().forEach { u -> Text("${u.optString("uid").take(10)}… — ${u.optInt("requests")} req", style = MaterialTheme.typography.bodySmall) }
    val active = summary.optJSONObject("activeKeys")
    Text(tr("Active keys: ", "সক্রিয় কী: ") + PROVIDERS.joinToString(" • ") { "$it ${active?.optInt(it) ?: 0}" }, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun LogsTab(vm: EchoPilotViewModel) {
    val data by vm.cloudAdminData.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.cloudAdminLoad("listErrors")
        vm.cloudAdminLoad("listAudit")
    }
    Text(tr("Provider errors", "প্রোভাইডার ত্রুটি"), style = MaterialTheme.typography.titleSmall)
    data["listErrors"].asArray().objects().take(30).forEach { e ->
        Text("${when_(e.optLong("at"))} • ${e.optString("provider")}/${e.optString("model")} • HTTP ${e.optInt("status")} • ${e.optString("message").take(120)}", style = MaterialTheme.typography.labelSmall, color = CoralAlert)
    }
    Text(tr("Audit log", "অডিট লগ"), style = MaterialTheme.typography.titleSmall)
    data["listAudit"].asArray().objects().take(40).forEach { a ->
        Text("${when_(a.optLong("at"))} • ${a.optString("action")} • ${a.optString("target").take(24)}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun BroadcastTab(vm: EchoPilotViewModel) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    Text(
        tr("Sent to every signed-in user on their next sync (auto-deleted after 24 hours).", "সব সাইন-ইন ইউজার পরের সিঙ্কে পাবে (২৪ ঘণ্টা পর মুছে যাবে)।"),
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedTextField(title, { title = it }, label = { Text(tr("Title", "শিরোনাম")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(body, { body = it }, label = { Text(tr("Message", "বার্তা")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(url, { url = it }, label = { Text(tr("Link (optional, https)", "লিংক (ঐচ্ছিক, https)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button(onClick = {
        vm.cloudAdminAction("sendBroadcast", JSONObject().put("title", title).put("body", body).put("url", url), null, "Broadcast published.")
        title = ""; body = ""; url = ""
    }, enabled = title.isNotBlank() && body.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("admin_send_cloud_broadcast")) {
        Text(tr("Publish to all users", "সব ইউজারকে পাঠান"))
    }
}

@Composable
private fun BackendSettingsTab(vm: EchoPilotViewModel) {
    var url by rememberSaveable { mutableStateOf("") }
    Text(tr("Backend base URL override (leave empty for the built-in default).", "ব্যাকএন্ড URL (ডিফল্টের জন্য খালি রাখুন)।"), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(url, { url = it }, label = { Text("https://…cloudfunctions.net") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button(onClick = { vm.setPremiumBackendUrl(url) }) { Text(tr("Save", "সেভ")) }
}
