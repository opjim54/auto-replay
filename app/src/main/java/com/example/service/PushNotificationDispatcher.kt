package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "PushNotificationDispatch"
private const val BROADCAST_CHANNEL_ID = "echopilot_premium_broadcast_v2"
const val PUSH_NOTIFICATION_TTL_MS = 24L * 60 * 60 * 1000L

data class BroadcastNotificationBanner(
    val id: Long,
    val title: String,
    val body: String,
    val url: String,
    val audioRouteLabel: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = timestampMs + PUSH_NOTIFICATION_TTL_MS
)

object PushNotificationBus {
    private val _activeBanner = MutableStateFlow<BroadcastNotificationBanner?>(null)
    val activeBanner: StateFlow<BroadcastNotificationBanner?> = _activeBanner.asStateFlow()

    private val _history = MutableStateFlow<List<BroadcastNotificationBanner>>(emptyList())
    val history: StateFlow<List<BroadcastNotificationBanner>> = _history.asStateFlow()

    fun emit(banner: BroadcastNotificationBanner) {
        _activeBanner.value = banner
        _history.value = (listOf(banner) + _history.value.filterNot { it.id == banner.id }).take(50)
    }

    fun syncActive(active: List<BroadcastNotificationBanner>) {
        _history.value = active
        val current = _activeBanner.value
        if (current != null && active.none { it.id == current.id }) {
            _activeBanner.value = null
        }
    }

    fun removeIds(ids: Set<Long>) {
        if (ids.isEmpty()) return
        if (_activeBanner.value?.id in ids) {
            _activeBanner.value = null
        }
        _history.value = _history.value.filterNot { it.id in ids }
    }

    fun dismissBanner() {
        _activeBanner.value = null
    }
}

object PushNotificationDispatcher {

    fun systemNotificationId(bannerId: Long): Int =
        ((bannerId % Int.MAX_VALUE).toInt()).coerceAtLeast(9100)

    fun cancelSystemNotifications(context: Context, bannerIds: List<Long>) {
        if (bannerIds.isEmpty()) return
        runCatching {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return
            bannerIds.forEach { nm.cancel(systemNotificationId(it)) }
        }
    }

    fun normalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun dispatchBroadcast(
        context: Context,
        title: String,
        body: String,
        rawUrl: String
    ): BroadcastNotificationBanner {
        val appCtx = context.applicationContext
        val cleanTitle = title.trim().ifBlank { "EchoPilot Announcement" }
        val cleanBody = body.trim()
        val cleanUrl = normalizeUrl(rawUrl)

        val audioRouteLabel = playAlertUsingLoudestMediaOrAlarmStream(appCtx)
        triggerHapticAlert(appCtx)

        val now = System.currentTimeMillis()
        val banner = BroadcastNotificationBanner(
            id = now,
            title = cleanTitle,
            body = cleanBody,
            url = cleanUrl,
            audioRouteLabel = audioRouteLabel,
            timestampMs = now,
            expiresAtMs = now + PUSH_NOTIFICATION_TTL_MS
        )
        PushNotificationBus.emit(banner)

        postSystemHeadsUpNotification(appCtx, banner)
        return banner
    }

    /** Admin broadcast received from the cloud backend (shown once per device, no alarm sound). */
    fun showCloudBroadcast(context: Context, banner: BroadcastNotificationBanner) {
        PushNotificationBus.emit(banner)
        postSystemHeadsUpNotification(context.applicationContext, banner)
    }

    private fun postSystemHeadsUpNotification(
        context: Context,
        banner: BroadcastNotificationBanner
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureHighPriorityChannel(nm)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS not granted; showed in-app banner & loudest audio alert.")
                return
            }
        }

        val notifId = systemNotificationId(banner.id)
        val targetIntent = if (banner.url.isNotBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(banner.url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val expandedBody = if (banner.url.isNotBlank()) {
            "${banner.body}\n\n🔗 Tap to open: ${banner.url}"
        } else {
            banner.body
        }

        val builder = NotificationCompat.Builder(context, BROADCAST_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(banner.title)
            .setContentText(banner.body)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(banner.title)
                    .bigText(expandedBody)
                    .setSummaryText("EchoPilot Alert • ${banner.audioRouteLabel}")
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setSilent(true) // Audio played explicitly on louder of STREAM_ALARM / STREAM_MUSIC
            .setContentIntent(pendingIntent)

        if (banner.url.isNotBlank()) {
            builder.addAction(0, "Open Link", pendingIntent)
        }

        runCatching {
            nm.notify(notifId, builder.build())
        }.onFailure { err ->
            Log.e(TAG, "Failed to post system heads-up notification", err)
        }
    }

    fun notifyOfflineTopic(
        context: Context,
        topicId: Long,
        senderName: String,
        chatName: String,
        topicTitle: String,
        summary: String
    ) {
        val appCtx = context.applicationContext
        val cleanTitle = "Offline Note: $topicTitle"
        val cleanBody = buildString {
            append(senderName.ifBlank { "Contact" })
            if (chatName.isNotBlank() && !chatName.equals(senderName, ignoreCase = true)) {
                append(" ($chatName)")
            }
            append(": ")
            append(summary.take(160))
        }
        val banner = BroadcastNotificationBanner(
            id = 50_000_000L + topicId,
            title = cleanTitle,
            body = cleanBody,
            url = "",
            audioRouteLabel = "Offline Topic Captured"
        )
        PushNotificationBus.emit(banner)
        postSystemHeadsUpNotification(appCtx, banner)
    }

    private fun ensureHighPriorityChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                BROADCAST_CHANNEL_ID,
                "EchoPilot Priority Broadcasts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Heads-up broadcast banners and urgent updates."
                enableLights(true)
                enableVibration(true)
                setShowBadge(true)
                setSound(null, null) // Custom loudest-stream engine handles sound playback
            }
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * Compares current Media vs Alarm volume ratios on the user's device and routes the
     * notification chime through whichever stream currently has the higher volume level.
     */
    private fun playAlertUsingLoudestMediaOrAlarmStream(context: Context): String {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return "Default Alert"
        val mediaVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val mediaMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val alarmVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        val alarmMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)

        val mediaRatio = mediaVol.toFloat() / mediaMax.toFloat()
        val alarmRatio = alarmVol.toFloat() / alarmMax.toFloat()

        val useAlarmStream = when {
            alarmVol == 0 && mediaVol == 0 -> true
            alarmRatio >= mediaRatio -> true
            else -> false
        }

        val chosenUsage = if (useAlarmStream) {
            AudioAttributes.USAGE_ALARM
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        val legacyStream = if (useAlarmStream) {
            AudioManager.STREAM_ALARM
        } else {
            AudioManager.STREAM_MUSIC
        }
        val pct = ((if (useAlarmStream) alarmRatio else mediaRatio) * 100f).toInt().coerceIn(0, 100)
        val routeLabel = if (useAlarmStream) "Alarm Stream ($pct%)" else "Media Stream ($pct%)"

        val handler = Handler(Looper.getMainLooper())
        val toneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

        var startedMediaPlayer = false
        if (toneUri != null) {
            runCatching {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(chosenUsage)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(context, toneUri)
                    isLooping = false
                    setOnCompletionListener { mp ->
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        runCatching { mp.release() }
                        true
                    }
                    prepare()
                    start()
                }
                handler.postDelayed({
                    runCatching {
                        if (player.isPlaying) player.stop()
                        player.release()
                    }
                }, 2600L)
                startedMediaPlayer = true
            }.onFailure { err ->
                Log.w(TAG, "MediaPlayer chime fallback triggered: ${err.message}")
            }
        }

        if (!startedMediaPlayer) {
            runCatching {
                val tg = ToneGenerator(legacyStream, 95)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 600)
                handler.postDelayed({ runCatching { tg.release() } }, 900L)
            }
        }

        return routeLabel
    }

    private fun triggerHapticAlert(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0L, 140L, 80L, 180L), -1)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(250L)
                }
            }
        }
    }
}
