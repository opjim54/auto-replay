package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.data.EchoRepository
import com.example.device.PlannerSchedulers
import com.example.ui.AlarmRingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

private const val TAG = "AlarmRingingService"
private const val ALARM_CHANNEL_ID = "echopilot_premium_alarm_channel"
private const val ALARM_NOTIF_ID = 7744

data class RingingAlarmSnapshot(
    val alarmId: Long = -1L,
    val topic: String = "EchoPilot Alarm",
    val notes: String = "",
    val soundName: String = "Sunrise Chimes",
    val isRinging: Boolean = false
)

object ActiveAlarmBus {
    private val _ringing = MutableStateFlow(RingingAlarmSnapshot())
    val ringing: StateFlow<RingingAlarmSnapshot> = _ringing.asStateFlow()

    fun update(snapshot: RingingAlarmSnapshot) {
        _ringing.value = snapshot
    }

    fun clear() {
        _ringing.value = RingingAlarmSnapshot(isRinging = false)
    }
}

class AlarmRingingService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_START_ALARM = "com.example.action.START_ALARM"
        const val ACTION_DISMISS = "com.example.action.DISMISS_ALARM"
        const val ACTION_SNOOZE = "com.example.action.SNOOZE_ALARM"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: EchoRepository
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingTtsPhrase: String? = null
    private var currentAlarmId: Long = -1L

    override fun onCreate() {
        super.onCreate()
        repository = EchoRepository.getInstance(applicationContext)
        createNotificationChannel()
        tts = TextToSpeech(applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            ttsReady = true
            pendingTtsPhrase?.let { phrase ->
                pendingTtsPhrase = null
                speakTopic(phrase)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_ALARM
        when (action) {
            ACTION_DISMISS -> {
                handleDismiss()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val mins = intent?.getIntExtra(EXTRA_SNOOZE_MINUTES, 5) ?: 5
                handleSnooze(mins)
                return START_NOT_STICKY
            }
            else -> {
                val alarmId = intent?.getLongExtra(PlannerSchedulers.EXTRA_ALARM_ID, -1L) ?: -1L
                currentAlarmId = alarmId
                val placeholderNotif = buildAlarmNotification(
                    alarmId = alarmId,
                    topic = "EchoPilot Alarm",
                    notes = "Waking up..."
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        ALARM_NOTIF_ID,
                        placeholderNotif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(ALARM_NOTIF_ID, placeholderNotif)
                }
                startRingingForId(alarmId)
                return START_NOT_STICKY
            }
        }
    }

    private fun startRingingForId(alarmId: Long) {
        AlarmToneLibrary.stopPreview()
        serviceScope.launch {
            val alarm = if (alarmId > 0L) repository.getAlarmByIdOnce(alarmId) else null
            val topic = alarm?.topic?.ifBlank { "EchoPilot Alarm" } ?: "Scheduled Alarm"
            val notes = alarm?.notes.orEmpty()
            val soundType = alarm?.soundType ?: "BUILTIN"
            val soundName = alarm?.soundName ?: "Sunrise Chimes"
            val soundUriOrKey = alarm?.soundUriOrKey ?: "sunrise_chimes"

            ActiveAlarmBus.update(
                RingingAlarmSnapshot(
                    alarmId = alarmId,
                    topic = topic,
                    notes = notes,
                    soundName = soundName,
                    isRinging = true
                )
            )

            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(ALARM_NOTIF_ID, buildAlarmNotification(alarmId, topic, notes))

            runCatching {
                val ringIntent = Intent(applicationContext, AlarmRingActivity::class.java).apply {
                    putExtra(PlannerSchedulers.EXTRA_ALARM_ID, alarmId)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                startActivity(ringIntent)
            }

            startLoopingAudio(soundType, soundUriOrKey)
            startVibration()

            if (alarm?.speakTopicTts != false) {
                val phrase = if (notes.isNotBlank()) "Alarm: $topic. $notes" else "Alarm: $topic"
                delay(1_200L)
                if (ActiveAlarmBus.ringing.value.isRinging) {
                    if (ttsReady) speakTopic(phrase) else pendingTtsPhrase = phrase
                }
            }
        }
    }

    private fun speakTopic(phrase: String) {
        runCatching {
            tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "alarm_topic_tts")
        }
    }

    private fun startLoopingAudio(soundType: String, soundUriOrKey: String) {
        stopAudio()
        runCatching {
            val uri = AlarmToneLibrary.resolvePlaybackUri(applicationContext, soundType, soundUriOrKey)
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(applicationContext, uri)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { err ->
            Log.e(TAG, "Primary alarm audio failed, falling back to sunrise_chimes", err)
            runCatching {
                val fallbackUri = AlarmToneLibrary.resolvePlaybackUri(applicationContext, "BUILTIN", "sunrise_chimes")
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(applicationContext, fallbackUri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        }
    }

    private fun startVibration() {
        runCatching {
            val pattern = longArrayOf(0L, 650L, 450L, 650L, 900L)
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator = vib
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
        }
    }

    private fun handleDismiss() {
        val id = currentAlarmId.takeIf { it > 0L } ?: ActiveAlarmBus.ringing.value.alarmId
        ActiveAlarmBus.clear()
        stopAudioAndVibration()
        serviceScope.launch(Dispatchers.IO) {
            if (id > 0L) {
                val alarm = repository.getAlarmByIdOnce(id)
                if (alarm != null) {
                    if (alarm.repeatDaily) {
                        val nextTime = PlannerSchedulers.computeNextTriggerMillis(
                            alarm,
                            now = System.currentTimeMillis() + 60_000L
                        )
                        val updated = alarm.copy(triggerAtMillis = nextTime, isEnabled = true)
                        repository.updateAlarm(updated)
                        PlannerSchedulers.scheduleAlarm(applicationContext, updated, nextTime)
                    } else {
                        repository.updateAlarm(alarm.copy(isEnabled = false))
                    }
                }
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun handleSnooze(minutes: Int) {
        val id = currentAlarmId.takeIf { it > 0L } ?: ActiveAlarmBus.ringing.value.alarmId
        ActiveAlarmBus.clear()
        stopAudioAndVibration()
        if (id > 0L) {
            PlannerSchedulers.scheduleSnoozeAlarm(applicationContext, id, minutes)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopAudio() {
        runCatching {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        }
        mediaPlayer = null
    }

    private fun stopAudioAndVibration() {
        stopAudio()
        runCatching { vibrator?.cancel() }
        runCatching { tts?.stop() }
    }

    private fun buildAlarmNotification(alarmId: Long, topic: String, notes: String): Notification {
        val fullScreenIntent = Intent(applicationContext, AlarmRingActivity::class.java).apply {
            putExtra(PlannerSchedulers.EXTRA_ALARM_ID, alarmId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val fullScreenPi = PendingIntent.getActivity(
            applicationContext,
            8801,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(applicationContext, AlarmRingingService::class.java).apply {
            action = ACTION_DISMISS
        }
        val dismissPi = PendingIntent.getService(
            applicationContext,
            8802,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(applicationContext, AlarmRingingService::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_SNOOZE_MINUTES, 5)
        }
        val snoozePi = PendingIntent.getService(
            applicationContext,
            8803,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = if (notes.isNotBlank()) notes else "Scheduled Alarm Ringing"
        return NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Alarm: $topic")
            .setContentText(bodyText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .addAction(0, "Snooze 5m", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                ALARM_CHANNEL_ID,
                "EchoPilot Alarms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen alarms with custom sounds and spoken topics"
                setSound(null, null) // Sound played via MediaPlayer on USAGE_ALARM
                enableVibration(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        ActiveAlarmBus.clear()
        stopAudioAndVibration()
        runCatching { tts?.shutdown() }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
