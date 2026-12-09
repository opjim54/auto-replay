package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.i18n.tr
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldSignal
import com.example.update.AppUpdateManager
import com.example.update.AppUpdatePhase
import com.example.update.AppUpdateUiState

@Composable
fun ForceUpdateOverlay(
    state: AppUpdateUiState,
    onUpdateNow: () -> Unit,
    onInstallApk: () -> Unit,
    onDismissLater: () -> Unit
) {
    val info = state.info ?: return
    val context = LocalContext.current
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onUpdateNow()
    }

    // Completely lock hardware back button when forceUpdate is active
    BackHandler(enabled = info.forceUpdate) {
        // Locked — user must complete the update
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { /* Consume all background touches so app stays locked */ }
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
                .testTag("force_update_modal"),
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SystemUpdate,
                            contentDescription = "New Update Available",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(12.dp).size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("New Update Available", "নতুন আপডেট এসেছে"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = tr("Current", "বর্তমান") + " v${BuildConfig.VERSION_NAME} → " + tr("Latest", "নতুন") + " v${info.latestVersion}",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSignal
                        )
                    }
                }

                if (info.forceUpdate) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AmberFallback.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AmberFallback.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = AmberFallback,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = tr(
                                    "Mandatory Update: Update is required before continuing to use JimPilot.",
                                    "বাধ্যতামূলক আপডেট: JimPilot ব্যবহার চালিয়ে যেতে আপডেট করা প্রয়োজন।"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Changelog Box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tr("What's New (Changelog)", "নতুন যা যুক্ত হয়েছে"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = info.changelog,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                when (state.phase) {
                    AppUpdatePhase.DOWNLOADING -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = tr("Downloading Update...", "আপডেট ডাউনলোড হচ্ছে...") + " ${state.progressPercent}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = state.formattedSpeed(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmeraldSignal,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                LinearProgressIndicator(
                                    progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .testTag("update_download_progress_bar"),
                                    color = EmeraldSignal,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )

                                Text(
                                    text = state.formattedMbProgress(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = tr(
                                        "Continues downloading smoothly in background & notification bar.",
                                        "ব্যাকগ্রাউন্ড ও নোটিফিকেশন বারে নির্বিঘ্নে ডাউনলোড চলবে।"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    AppUpdatePhase.READY_TO_INSTALL -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = EmeraldSignal.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = tr("Download Complete", "ডাউনলোড সম্পন্ন") + " (${state.formattedMbProgress()})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmeraldSignal,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!AppUpdateManager.canRequestPackageInstalls(context)) {
                                    Text(
                                        text = tr(
                                            "Allow 'Install unknown apps' permission for JimPilot to finish installing.",
                                            "ইনস্টল সম্পন্ন করতে 'Install unknown apps' অনুমতি দিন।"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    OutlinedButton(
                                        onClick = { AppUpdateManager.openInstallPermissionSettings(context) },
                                        modifier = Modifier.fillMaxWidth().testTag("allow_install_unknown_btn")
                                    ) {
                                        Text(tr("Allow Install Unknown Apps", "ইনস্টল অনুমতি দিন"))
                                    }
                                }
                                Button(
                                    onClick = onInstallApk,
                                    modifier = Modifier.fillMaxWidth().testTag("install_apk_now_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSignal)
                                ) {
                                    Icon(Icons.Filled.InstallMobile, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(tr("Install Update Now", "এখনই ইনস্টল করুন"))
                                }
                            }
                        }
                    }

                    AppUpdatePhase.ERROR -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CoralAlert.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Warning, contentDescription = null, tint = CoralAlert)
                                Text(
                                    text = state.errorMessage ?: tr("Download interrupted — please retry.", "ডাউনলোড ব্যাহত হয়েছে — আবার চেষ্টা করুন।"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoralAlert
                                )
                            }
                        }
                    }

                    else -> {}
                }

                if (state.phase != AppUpdatePhase.DOWNLOADING && state.phase != AppUpdatePhase.READY_TO_INSTALL) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onUpdateNow()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("update_now_btn")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Update Now", "আপডেট করুন"))
                    }

                    if (!info.forceUpdate) {
                        TextButton(
                            onClick = onDismissLater,
                            modifier = Modifier.fillMaxWidth().testTag("update_later_btn")
                        ) {
                            Text(tr("Later", "পরে"))
                        }
                    }
                }
            }
        }
    }
}
