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
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.EchoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AutoReplyForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildStatusNotification(
            title = "EchoPilot Guard Active",
            body = "Ready for screen-off auto-replies"
        )
        // Android 14+: "specialUse" (no daily runtime cap). Android 10–13: dataSync (no cap there).
        // Android 15 limits dataSync services to 6h/day, which silently killed the guard before.
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            else -> startForeground(NOTIFICATION_ID, notification)
        }
        // If a previous alert was interrupted (crash / kill), put the user's volume back.
        AlertVolumeController.restoreIfNeeded(applicationContext)
        ReplyPipeline.init(applicationContext)

        val repo = EchoRepository.getInstance(applicationContext)
        serviceScope.launch {
            repo.settingsFlow.collectLatest { settings ->
                if (!settings.autoReplyEnabled) {
                    stopSelf()
                } else {
                    val modeText = if (settings.alwaysReplyMode) "Always Reply" else "Smart Idle Guard"
                    val updated = buildStatusNotification(
                        title = "EchoPilot Active • $modeText",
                        body = "Engine: ${settings.activeProviderName} (${settings.activeModelName})"
                    )
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, updated)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ALERT -> {
                val reason = intent.getStringExtra(EXTRA_REASON).orEmpty().ifBlank { "AI alert" }
                serviceScope.launch {
                    val settings = EchoRepository.getInstance(applicationContext).getSettingsOnce()
                    val status = AlertVolumeController.trigger(applicationContext, settings, reason)
                    ReplyListenerBus.recordEvent(status)
                }
            }
        }
        return START_STICKY
    }

    /** Android 15+: a time-limited FGS type hit its limit — stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AlertVolumeController.restore(applicationContext)
        stopSelf()
    }

    override fun onDestroy() {
        AlertVolumeController.restore(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.foreground_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.foreground_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildStatusNotification(title: String, body: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "echopilot_guard_channel"
        private const val NOTIFICATION_ID = 4092
        private const val ACTION_STOP = "com.example.action.STOP_GUARD"
        private const val ACTION_ALERT = "com.example.action.AI_ALERT"
        private const val EXTRA_REASON = "reason"

        /** Routes an alert through the running foreground service (falls back to the caller on failure). */
        fun requestAlert(context: Context, reason: String) {
            val intent = Intent(context, AutoReplyForegroundService::class.java).apply {
                action = ACTION_ALERT
                putExtra(EXTRA_REASON, reason)
            }
            context.startService(intent)
        }

        fun start(context: Context) {
            val intent = Intent(context, AutoReplyForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AutoReplyForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
