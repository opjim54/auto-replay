package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.update.AppUpdateBus
import com.example.update.AppUpdateInfo
import com.example.update.AppUpdateManager
import com.example.update.DEFAULT_UPDATE_APK_URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "AppUpdateService"
private const val UPDATE_CHANNEL_ID = "echopilot_app_update"
private const val PROGRESS_NOTIF_ID = 7071
private const val COMPLETE_NOTIF_ID = 7072

class AppUpdateService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_DOWNLOAD_URL)?.takeIf { it.isNotBlank() }
            ?: AppUpdateBus.state.value.info?.downloadUrl
            ?: DEFAULT_UPDATE_APK_URL
        val version = intent?.getStringExtra(EXTRA_LATEST_VERSION)
            ?: AppUpdateBus.state.value.info?.latestVersion
            ?: "Latest"
        val changelog = intent?.getStringExtra(EXTRA_CHANGELOG)
            ?: AppUpdateBus.state.value.info?.changelog
            ?: "Required update"
        val force = intent?.getBooleanExtra(EXTRA_FORCE_UPDATE, true)
            ?: AppUpdateBus.state.value.info?.forceUpdate
            ?: true

        val info = AppUpdateBus.state.value.info ?: AppUpdateInfo(
            latestVersion = version,
            latestVersionCode = null,
            changelog = changelog,
            forceUpdate = force,
            downloadUrl = url
        )

        val initialNotif = buildProgressNotification(
            percent = 0,
            subtitle = "Starting download..."
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIF_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(PROGRESS_NOTIF_ID, initialNotif)
        }

        if (downloadJob?.isActive != true) {
            downloadJob = serviceScope.launch {
                runApkDownload(info)
            }
        }
        return START_STICKY
    }

    private suspend fun runApkDownload(info: AppUpdateInfo) {
        val nm = getSystemService(NotificationManager::class.java)
        val finalFile = AppUpdateManager.targetApkFile(applicationContext)
        val tempFile = File(finalFile.parentFile, "${finalFile.name}.part")

        try {
            AppUpdateBus.markDownloading(info, 0, 0L, 0L, 0L)
            val request = Request.Builder()
                .url(info.downloadUrl.ifBlank { DEFAULT_UPDATE_APK_URL })
                .get()
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: throw IllegalStateException("Empty APK download response")
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                var lastSpeedCheckAt = System.currentTimeMillis()
                var bytesSinceSpeedCheck = 0L
                var currentSpeed = 0L
                var lastNotifAt = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile, false).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceSpeedCheck += read

                            val now = System.currentTimeMillis()
                            val speedElapsed = now - lastSpeedCheckAt
                            if (speedElapsed >= 500L) {
                                currentSpeed = (bytesSinceSpeedCheck * 1000L) / speedElapsed.coerceAtLeast(1L)
                                lastSpeedCheckAt = now
                                bytesSinceSpeedCheck = 0L
                            }

                            val percent = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            } else {
                                0
                            }

                            AppUpdateBus.markDownloading(
                                info = info,
                                percent = percent,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                speedBytesPerSec = currentSpeed
                            )

                            if (now - lastNotifAt >= 450L) {
                                lastNotifAt = now
                                val sub = formatNotificationProgress(downloaded, totalBytes, currentSpeed)
                                nm.notify(PROGRESS_NOTIF_ID, buildProgressNotification(percent, sub))
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            AppUpdateBus.markReadyToInstall(info, finalFile)
            stopForeground(STOP_FOREGROUND_REMOVE)
            nm.notify(COMPLETE_NOTIF_ID, buildCompleteNotification(finalFile))

            if (AppUpdateManager.canRequestPackageInstalls(applicationContext)) {
                AppUpdateManager.launchApkInstaller(applicationContext, finalFile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "APK update download failed", e)
            runCatching { tempFile.delete() }
            AppUpdateBus.markError(info, e.localizedMessage ?: "Download failed. Check internet & retry.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            nm.notify(
                COMPLETE_NOTIF_ID,
                NotificationCompat.Builder(this, UPDATE_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("Update Download Failed")
                    .setContentText(e.localizedMessage ?: "Tap to retry update inside EchoPilot")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build()
            )
        } finally {
            stopSelf()
        }
    }

    private fun formatNotificationProgress(downloaded: Long, total: Long, speedBytesPerSec: Long): String {
        val downMb = downloaded / (1024.0 * 1024.0)
        val speedStr = when {
            speedBytesPerSec <= 0L -> ""
            speedBytesPerSec >= 1024L * 1024L ->
                String.format(Locale.US, " • %.1f MB/s", speedBytesPerSec / (1024.0 * 1024.0))
            else ->
                String.format(Locale.US, " • %d KB/s", (speedBytesPerSec / 1024L).coerceAtLeast(1L))
        }
        return if (total > 0L) {
            val totalMb = total / (1024.0 * 1024.0)
            String.format(Locale.US, "%.1f MB / %.1f MB%s", downMb, totalMb, speedStr)
        } else {
            String.format(Locale.US, "%.1f MB downloaded%s", downMb, speedStr)
        }
    }

    private fun buildProgressNotification(percent: Int, subtitle: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Downloading Update... $percent%")
            .setContentText(subtitle)
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun buildCompleteNotification(apkFile: File): Notification {
        val installIntent = AppUpdateManager.buildInstallIntent(this, apkFile)
        val pi = PendingIntent.getActivity(
            this,
            7075,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Download Complete, Tap to Install")
            .setContentText("EchoPilot update APK is ready — tap to open installer.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(false)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                UPDATE_CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Background APK update download progress and installer prompt."
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        downloadJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_DOWNLOAD_URL = "extra_download_url"
        private const val EXTRA_LATEST_VERSION = "extra_latest_version"
        private const val EXTRA_CHANGELOG = "extra_changelog"
        private const val EXTRA_FORCE_UPDATE = "extra_force_update"

        fun start(context: Context, info: AppUpdateInfo) {
            val intent = Intent(context, AppUpdateService::class.java).apply {
                putExtra(EXTRA_DOWNLOAD_URL, info.downloadUrl)
                putExtra(EXTRA_LATEST_VERSION, info.latestVersion)
                putExtra(EXTRA_CHANGELOG, info.changelog)
                putExtra(EXTRA_FORCE_UPDATE, info.forceUpdate)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
