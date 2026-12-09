package com.example

import android.app.Application
import com.example.data.EchoRepository
import com.example.data.local.EchoSettings
import com.example.service.AlertVolumeController
import com.example.service.PushNotificationCleanupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * App-wide hooks:
 *  - "Whenever any setting changes → silent background backup" (memory/profile changes are
 *    reported by the repository itself).
 *  - Restores the alert volume if the process died while an alert was playing.
 *  - Purges >24h admin push notifications & ensures reliable background cleanup scheduling.
 */
class EchoPilotApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AlertVolumeController.restoreIfNeeded(this)
        val repository = EchoRepository.getInstance(this)
        PushNotificationCleanupWorker.schedulePeriodic(this)
        appScope.launch {
            // A backup that was pending when the app/phone was closed resumes automatically.
            runCatching {
                val s = repository.getSettingsOnce()
                if (s.driveConnected && s.pendingBackup) com.example.backup.BackupScheduler.enqueue(this@EchoPilotApplication, 5L)
            }
            // Premium entitlement refresh (server-verified; harmless when not signed in).
            runCatching { com.example.premium.PremiumSync.syncQuietly(this@EchoPilotApplication) }
        }
        appScope.launch {
            runCatching { repository.cleanupExpiredPushNotifications() }
            repository.settingsFlow
                .map { portableSignature(it) }
                .distinctUntilChanged()
                .drop(1)
                .collect { repository.requestBackup() }
        }
    }

    /** Ignores bookkeeping/telemetry fields so backups don't trigger themselves in a loop. */
    private fun portableSignature(s: EchoSettings): EchoSettings = s.copy(
        activeProviderName = "",
        activeModelName = "",
        lastModelDiscoveryAt = 0L,
        driveConnected = false,
        driveAccountEmail = "",
        pendingBackup = false,
        lastBackupAt = 0L,
        lastBackupStatus = "",
        isLoggedIn = false,
        isAdminMode = false,
        lastRestoreAt = 0L,
        lastRestoreStatus = "",
        configUpdatedAt = 0L,
        backupRevision = 0L,
        premiumBadge = false,
        premiumAccountEmail = "",
        premiumSyncedAt = 0L,
        premiumStatus = "",
        cloudAdmin = false,
        premiumBackendUrl = ""
    )
}
