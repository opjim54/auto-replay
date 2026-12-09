package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.premium.findHostActivity
import com.example.ui.EchoPilotViewModel
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusPill
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The Activity-scoped ViewModel (same instance as the rest of the app, even inside NavHost). */
@Composable
fun activityViewModel(): EchoPilotViewModel {
    val activity = LocalContext.current.findHostActivity() as ComponentActivity
    return viewModel(viewModelStoreOwner = activity)
}

/**
 * Premium Access: Google sign-in for the secure backend + the Access Key section.
 * The key is validated only by the server; a valid key grants the PREMIUM badge and access to the
 * administrator's AI providers through the proxy — never admin rights.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PremiumAccessSection(viewModel: EchoPilotViewModel = activityViewModel()) {
    val context = LocalContext.current
    val state by viewModel.premiumState.collectAsStateWithLifecycle()
    val busy by viewModel.premiumBusy.collectAsStateWithLifecycle()
    val message by viewModel.premiumMessage.collectAsStateWithLifecycle()
    var accessKey by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.premiumRefreshQuietly() }

    SectionCard(
        title = tr("Premium Access", "প্রিমিয়াম অ্যাক্সেস"),
        icon = Icons.Filled.WorkspacePremium,
        subtitle = when {
            state.isPremium -> tr("Premium badge active", "প্রিমিয়াম ব্যাজ সক্রিয়")
            state.signedIn -> tr("Signed in • enter an access key", "সাইন ইন হয়েছে • অ্যাক্সেস কী দিন")
            else -> tr("Use the administrator's AI providers securely", "অ্যাডমিনের AI প্রোভাইডার নিরাপদে ব্যবহার করুন")
        },
        accent = if (state.isPremium) AmberFallback else ElectricCyan,
        trailing = { if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp) },
        modifier = Modifier.testTag("premium_access_section")
    ) {
        if (!state.signedIn) {
            Text(
                tr(
                    "Sign in with Google to connect this app to your Premium account. Your Google account is only used to identify you to the secure server.",
                    "আপনার প্রিমিয়াম অ্যাকাউন্টে যুক্ত হতে Google দিয়ে সাইন ইন করুন। Google অ্যাকাউন্ট শুধু নিরাপদ সার্ভারে আপনাকে শনাক্ত করতে ব্যবহার হয়।"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { viewModel.premiumSignIn(context) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("premium_sign_in_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Sign in with Google", "Google দিয়ে সাইন ইন"))
            }
        } else {
            Text(state.email, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.isPremium) StatusPill(tr("★ Premium", "★ প্রিমিয়াম"), AmberFallback)
                else StatusPill(tr("Free", "ফ্রি"), MaterialTheme.colorScheme.outline)
                if (state.isAdmin) StatusPill(tr("Admin (server-verified)", "অ্যাডমিন (সার্ভার-যাচাইকৃত)"), CoralAlert)
                if (state.status == "SUSPENDED") StatusPill(tr("Suspended", "স্থগিত"), CoralAlert)
                state.providers.forEach { StatusPill(it, EmeraldSignal) }
            }
            if (state.isPremium && state.dailyLimit > 0) {
                Text(
                    tr("Today: ${state.usedToday} / ${state.dailyLimit} AI requests", "আজ: ${state.usedToday} / ${state.dailyLimit} AI রিকোয়েস্ট"),
                    style = MaterialTheme.typography.labelMedium
                )
                LinearProgressIndicator(
                    progress = { (state.usedToday.toFloat() / state.dailyLimit).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.expiresAt > 0) {
                    Text(
                        tr("Expires: ", "মেয়াদ শেষ: ") + SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(state.expiresAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (state.error.isNotBlank()) {
                Text(state.error, style = MaterialTheme.typography.labelSmall, color = CoralAlert)
            }

            // ---- Access Key ----
            Text(tr("Access Key", "অ্যাক্সেস কী"), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = accessKey,
                onValueChange = { accessKey = it },
                label = { Text(tr("Enter access key", "অ্যাক্সেস কী লিখুন")) },
                leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("premium_access_key_input")
            )
            Button(
                onClick = {
                    viewModel.redeemAccessKey(accessKey)
                    accessKey = ""
                },
                enabled = !busy && accessKey.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("premium_redeem_button")
            ) { Text(tr("Activate Premium", "প্রিমিয়াম চালু করুন")) }
            Text(
                tr(
                    "Keys are verified on the server. A key grants Premium AI access only — never administrator rights. Provider API keys stay on the server.",
                    "কী সার্ভারে যাচাই হয়। কী শুধু প্রিমিয়াম AI অ্যাক্সেস দেয় — কখনো অ্যাডমিন অধিকার নয়। প্রোভাইডারের API Key সার্ভারেই থাকে।"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { viewModel.premiumSync() }, enabled = !busy, modifier = Modifier.testTag("premium_sync_button")) {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Sync", "সিঙ্ক"))
                }
                TextButton(onClick = { viewModel.premiumSignOut() }, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp), tint = CoralAlert)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Sign out", "সাইন আউট"), color = CoralAlert)
                }
            }
        }
        message?.let { msg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).testTag("premium_message"))
                TextButton(onClick = viewModel::dismissPremiumMessage) { Text(tr("OK", "ঠিক আছে")) }
            }
        }
    }

    if (state.isAdmin) {
        SectionCard(
            title = tr("Cloud Admin Panel", "ক্লাউড অ্যাডমিন প্যানেল"),
            icon = Icons.Filled.AdminPanelSettings,
            subtitle = tr("Users, premium, access keys, provider keys, usage & errors", "ইউজার, প্রিমিয়াম, অ্যাক্সেস কী, প্রোভাইডার কী, ব্যবহার ও ত্রুটি"),
            accent = CoralAlert
        ) {
            CloudAdminPanel(viewModel)
        }
    }
}
