package com.example.service

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.data.local.EchoSettings

/**
 * Temporarily maximizes the ALARM or MEDIA stream for an incoming AI alert, plays the alert, and
 * ALWAYS restores the previous volume (also after a crash / process restart via [restoreIfNeeded]).
 * Respects Do Not Disturb and is debounced so unrelated notifications cannot re-trigger it.
 */
object AlertVolumeController {
    private const val TAG = "AlertVolume"
    private const val PREFS = "echopilot_alert_volume"
    private const val KEY_STREAM = "stream"
    private const val KEY_PREVIOUS = "previous_volume"
    private const val KEY_ACTIVE = "active"
    private const val DEBOUNCE_MS = 60_000L

    @Volatile
    private var lastTriggerAt = 0L
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    fun shouldTrigger(settings: EchoSettings, isEmergency: Boolean, text: String, replied: Boolean): Boolean {
        if (!settings.alertVolumeEnabled) return false
        return when (settings.alertTrigger) {
            "EVERY_REPLY" -> replied
            "KEYWORDS" -> settings.alertKeywords.split(",").map { it.trim().lowercase() }
                .filter { it.isNotBlank() }.any { text.lowercase().contains(it) }
            else -> isEmergency
        }
    }

    /** Returns a short status line for diagnostics. */
    fun trigger(context: Context, settings: EchoSettings, reason: String): String {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAt < DEBOUNCE_MS) return "Alert skipped (debounced)"
        val appCtx = context.applicationContext
        val stream = if (settings.alertStream == "MEDIA") AudioManager.STREAM_MUSIC else AudioManager.STREAM_ALARM
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            (filter != NotificationManager.INTERRUPTION_FILTER_ALL && stream == AudioManager.STREAM_MUSIC)
        ) {
            return "Alert skipped: Do Not Disturb is active"
        }
        lastTriggerAt = now
        val audio = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val previous = audio.getStreamVolume(stream)
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ACTIVE, false)) {
            prefs.edit().putInt(KEY_STREAM, stream).putInt(KEY_PREVIOUS, previous).putBoolean(KEY_ACTIVE, true).apply()
        }
        return try {
            audio.setStreamVolume(stream, audio.getStreamMaxVolume(stream), 0)
            play(appCtx, stream)
            handler.postDelayed({ restore(appCtx) }, settings.alertDurationSec * 1000L)
            ReplyListenerBus.recordEvent("Alert volume raised ($reason)")
            "Alert played at max volume for ${settings.alertDurationSec}s"
        } catch (e: SecurityException) {
            restore(appCtx)
            "Alert skipped: Android blocked the volume change (${e.javaClass.simpleName})"
        } catch (e: Exception) {
            restore(appCtx)
            Log.w(TAG, "Alert failed", e)
            "Alert failed: ${e.javaClass.simpleName}"
        }
    }

    private fun play(context: Context, stream: Int) {
        stopPlayer()
        val uri = RingtoneManager.getDefaultUri(
            if (stream == AudioManager.STREAM_ALARM) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        ) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
        val usage = if (stream == AudioManager.STREAM_ALARM) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            setDataSource(context, uri)
            isLooping = true
            setOnErrorListener { _, _, _ -> restore(context); true }
            prepare()
            start()
        }
    }

    private fun stopPlayer() {
        player?.let { p -> runCatching { if (p.isPlaying) p.stop() }; runCatching { p.release() } }
        player = null
    }

    /** Stops the alert and restores the saved volume. Safe to call any number of times. */
    fun restore(context: Context) {
        handler.removeCallbacksAndMessages(null)
        stopPlayer()
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return
        val stream = prefs.getInt(KEY_STREAM, AudioManager.STREAM_ALARM)
        val previous = prefs.getInt(KEY_PREVIOUS, -1)
        if (previous >= 0) {
            runCatching {
                val audio = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.setStreamVolume(stream, previous, 0)
            }
        }
        prefs.edit().putBoolean(KEY_ACTIVE, false).apply()
    }

    /** Called on service/app start: if a previous alert was interrupted, put the volume back. */
    fun restoreIfNeeded(context: Context) {
        if (player == null) restore(context)
    }
}
