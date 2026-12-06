package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.AiFallbackEngine
import com.example.ai.OpenAiCompatibleClient
import com.example.ai.VoiceCommandProcessor
import com.example.data.EchoRepository
import com.example.data.local.ProviderType
import com.example.device.PhoneController
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

private const val TAG = "VoiceWakeService"
private const val SAMPLE_RATE = 16000
private const val FRAME_SAMPLES = 320 // 20ms at 16kHz
private const val PRE_ROLL_FRAMES = 45 // ~900ms pre-roll
private const val SILENCE_END_FRAMES = 42 // ~840ms silence ends utterance
private const val MAX_SPEECH_FRAMES = 380 // ~7.6s max utterance

object VoiceWakeBus {
    private val _lastHeard = MutableStateFlow("")
    val lastHeard: StateFlow<String> = _lastHeard.asStateFlow()

    private val _lastExecuted = MutableStateFlow("")
    val lastExecuted: StateFlow<String> = _lastExecuted.asStateFlow()

    private val _serviceStatus = MutableStateFlow("Off")
    val serviceStatus: StateFlow<String> = _serviceStatus.asStateFlow()

    private val _isServiceActive = MutableStateFlow(false)
    val isServiceActive: StateFlow<Boolean> = _isServiceActive.asStateFlow()

    private val _externalMicBusy = MutableStateFlow(false)
    val externalMicBusy: StateFlow<Boolean> = _externalMicBusy.asStateFlow()

    private val _isBackgroundMicHeld = MutableStateFlow(false)
    val isBackgroundMicHeld: StateFlow<Boolean> = _isBackgroundMicHeld.asStateFlow()

    fun updateHeard(text: String) {
        _lastHeard.value = text
    }

    fun updateExecuted(text: String) {
        _lastExecuted.value = text
    }

    fun updateStatus(status: String, active: Boolean = _isServiceActive.value) {
        _serviceStatus.value = status
        _isServiceActive.value = active
    }

    fun setExternalMicBusy(busy: Boolean) {
        _externalMicBusy.value = busy
    }

    fun setBackgroundMicHeld(held: Boolean) {
        _isBackgroundMicHeld.value = held
    }

    suspend fun awaitBackgroundMicReleased(timeoutMs: Long = 800L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (_isBackgroundMicHeld.value && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
    }
}

class VoiceWakeForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: EchoRepository
    private lateinit var processor: VoiceCommandProcessor
    private val openAiClient = OpenAiCompatibleClient()

    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var isSpeakingTts = false
    @Volatile
    private var ttsSpeakStartedAt = 0L

    @Volatile
    private var currentWakeName: String = "Jim"
    @Volatile
    private var isRunning = false
    @Volatile
    private var isProcessingUtterance = false

    private var audioLoopJob: Job? = null

    private val wakeTranscribeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                maxOutputTokens = 256
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val wakeFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                maxOutputTokens = 256
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    override fun onCreate() {
        super.onCreate()

        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            VoiceWakeBus.updateStatus("Microphone permission required", active = false)
            stopSelf()
            return
        }

        repository = EchoRepository.getInstance(applicationContext)
        val aiEngine = AiFallbackEngine(repository)
        val phoneController = PhoneController(applicationContext, repository)
        processor = VoiceCommandProcessor(repository, aiEngine, phoneController)

        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeakingTts = true
                        ttsSpeakStartedAt = System.currentTimeMillis()
                    }

                    override fun onDone(utteranceId: String?) {
                        isSpeakingTts = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeakingTts = false
                    }
                })
                ttsReady = true
            }
        }

        createNotificationChannel()
        val notification = buildNotification("Steady Wake-Word Active • Say '$currentWakeName ...'")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enter microphone foreground mode", e)
            VoiceWakeBus.updateStatus("Foreground mic blocked: ${e.localizedMessage}", active = false)
            stopSelf()
            return
        }

        isRunning = true
        VoiceWakeBus.updateStatus("Steady Mic Active — Say '$currentWakeName <command>'", active = true)

        serviceScope.launch {
            var sawEnabled = false
            // Read once first so startup never kills itself on a stale initial emission
            val initial = repository.getSettingsOnce()
            currentWakeName = initial.wakeWordName.ifBlank { "Jim" }
            if (initial.backgroundVoiceEnabled) {
                sawEnabled = true
            }
            repository.settingsFlow.collectLatest { settings ->
                currentWakeName = settings.wakeWordName.ifBlank { "Jim" }
                if (settings.backgroundVoiceEnabled) {
                    sawEnabled = true
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(
                        NOTIFICATION_ID,
                        buildNotification("Steady Mic Active • Say '$currentWakeName <command>'")
                    )
                } else if (sawEnabled) {
                    stopSelf()
                }
            }
        }

        startContinuousAudioLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        audioLoopJob?.cancel()
        runCatching { tts?.shutdown() }
        VoiceWakeBus.updateStatus("Background Wake-Word Off", active = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Keeps a SINGLE continuous AudioRecord stream open instead of cycling SpeechRecognizer.
     * This prevents repeated mic on/off chimes, green-dot blinking, and recognizer busy errors.
     */
    @SuppressLint("MissingPermission")
    private fun startContinuousAudioLoop() {
        audioLoopJob?.cancel()
        audioLoopJob = serviceScope.launch {
            while (isActive && isRunning) {
                if (VoiceWakeBus.externalMicBusy.value) {
                    VoiceWakeBus.updateStatus("Paused while in-app voice is active", active = true)
                    delay(300L)
                    continue
                }

                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(FRAME_SAMPLES * 2 * 8)

                val recorder = createAudioRecord(minBuf)
                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    VoiceWakeBus.updateStatus("Waiting for microphone...", active = true)
                    runCatching { recorder?.release() }
                    delay(1500L)
                    continue
                }

                try {
                    VoiceWakeBus.setBackgroundMicHeld(true)
                    recorder.startRecording()
                    VoiceWakeBus.updateStatus("Steady Mic Active — Say '$currentWakeName <command>'", active = true)

                    val frameBuf = ShortArray(FRAME_SAMPLES)
                    val preRoll = ArrayDeque<ShortArray>(PRE_ROLL_FRAMES + 2)
                    val speechSamples = ByteArrayOutputStream()
                    var inSpeech = false
                    var onsetCount = 0
                    var silenceCount = 0
                    var speechFrames = 0
                    var noiseFloor = 140.0

                    while (isActive && isRunning && !VoiceWakeBus.externalMicBusy.value) {
                        val read = recorder.read(frameBuf, 0, frameBuf.size)
                        if (read <= 0) {
                            if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_DEAD_OBJECT) {
                                break
                            }
                            delay(20L)
                            continue
                        }

                        // Safety timeout for TTS speaking flag (max 15s)
                        if (isSpeakingTts && System.currentTimeMillis() - ttsSpeakStartedAt > 15_000L) {
                            isSpeakingTts = false
                        }

                        if (isSpeakingTts || isProcessingUtterance) {
                            preRoll.clear()
                            if (inSpeech) {
                                inSpeech = false
                                speechSamples.reset()
                            }
                            continue
                        }

                        val frameCopy = frameBuf.copyOf(read)
                        val rms = computeRms(frameCopy)
                        val speechThreshold = max(240.0, noiseFloor * 2.2)

                        if (!inSpeech) {
                            // Slowly adapt background noise floor during silence
                            noiseFloor = ((noiseFloor * 0.96) + (rms.coerceAtMost(500.0) * 0.04))
                                .coerceIn(60.0, 420.0)

                            if (preRoll.size >= PRE_ROLL_FRAMES) {
                                preRoll.removeFirst()
                            }
                            preRoll.addLast(frameCopy)

                            if (rms > speechThreshold) {
                                onsetCount++
                                if (onsetCount >= 2) {
                                    inSpeech = true
                                    silenceCount = 0
                                    speechFrames = 0
                                    speechSamples.reset()
                                    for (chunk in preRoll) {
                                        appendShortsLittleEndian(speechSamples, chunk)
                                    }
                                    preRoll.clear()
                                    VoiceWakeBus.updateStatus("Listening to speech...", active = true)
                                }
                            } else {
                                onsetCount = 0
                            }
                        } else {
                            appendShortsLittleEndian(speechSamples, frameCopy)
                            speechFrames++
                            if (rms < speechThreshold * 0.72) {
                                silenceCount++
                            } else {
                                silenceCount = 0
                            }

                            if (silenceCount >= SILENCE_END_FRAMES || speechFrames >= MAX_SPEECH_FRAMES) {
                                val pcmBytes = speechSamples.toByteArray()
                                inSpeech = false
                                onsetCount = 0
                                silenceCount = 0
                                speechFrames = 0
                                speechSamples.reset()

                                if (pcmBytes.size >= SAMPLE_RATE) { // >= 0.5s total audio
                                    val wavBytes = encodePcmToWav(pcmBytes, SAMPLE_RATE)
                                    isProcessingUtterance = true
                                    launch {
                                        try {
                                            processCapturedWav(wavBytes)
                                        } finally {
                                            isProcessingUtterance = false
                                            if (isRunning && !VoiceWakeBus.externalMicBusy.value) {
                                                VoiceWakeBus.updateStatus(
                                                    "Steady Mic Active — Say '$currentWakeName <command>'",
                                                    active = true
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    VoiceWakeBus.updateStatus(
                                        "Steady Mic Active — Say '$currentWakeName <command>'",
                                        active = true
                                    )
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Continuous AudioRecord loop error", e)
                } finally {
                    runCatching {
                        if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            recorder.stop()
                        }
                    }
                    runCatching { recorder.release() }
                    VoiceWakeBus.setBackgroundMicHeld(false)
                }

                if (isActive && isRunning && !VoiceWakeBus.externalMicBusy.value) {
                    delay(500L)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (src in sources) {
            val rec = runCatching {
                AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            runCatching { rec?.release() }
        }
        return null
    }

    private suspend fun processCapturedWav(wavBytes: ByteArray) {
        val wake = currentWakeName.trim().ifBlank { "Jim" }
        val wakeAnalysis = analyzeWakeWav(wavBytes, wake) ?: return
        val (wakeMatched, transcript, command) = wakeAnalysis

        if (transcript.isNotBlank()) {
            VoiceWakeBus.updateHeard(transcript)
        }
        if (!wakeMatched) return

        val cleanedCommand = command.ifBlank { stripWakePrefix(transcript, wake) }
        if (cleanedCommand.isBlank()) return

        VoiceWakeBus.updateStatus("Running: $cleanedCommand", active = true)
        try {
            val res = processor.processCommand(cleanedCommand)
            val summary = if (res.executedActions.isNotBlank()) {
                "${res.assistantText} (${res.executedActions})"
            } else {
                res.assistantText
            }
            VoiceWakeBus.updateExecuted(summary)
            if (ttsReady && res.assistantText.isNotBlank()) {
                isSpeakingTts = true
                ttsSpeakStartedAt = System.currentTimeMillis()
                tts?.speak(res.assistantText, TextToSpeech.QUEUE_FLUSH, null, "wake_tts_${System.currentTimeMillis()}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Wake command execution failed", e)
            VoiceWakeBus.updateExecuted("Error: ${e.localizedMessage}")
        }
    }

    private suspend fun analyzeWakeWav(wavBytes: ByteArray, wakeName: String): Triple<Boolean, String, String>? {
        val isAdmin = runCatching { repository.getSettingsOnce().isAdminMode }.getOrDefault(false)
        if (isAdmin) {
            val prompt = content {
                inlineData(wavBytes, "audio/wav")
                text(
                    """
                    Listen carefully to this audio clip (English, Bengali, or Banglish).
                    The assistant's wake name is "$wakeName".
                    1) Transcribe what was spoken accurately.
                    2) Set "wake": true if the speaker said "$wakeName" (including close phonetic variants like Jim/Jeem/Zim/Gem or the exact wake word).
                    3) If "wake" is true, extract the spoken command after the wake name into "command".
                    Return ONLY valid JSON: {"wake": false, "transcript": "", "command": ""}.
                    """.trimIndent()
                )
            }
            // Primary & Backup Gemini native audio wake analysis (Admin Mode)
            for (model in listOf(wakeTranscribeModel, wakeFallbackModel)) {
                try {
                    val raw = withTimeout(12_000L) {
                        model.generateContent(prompt).text.orEmpty()
                    }
                    val jsonSlice = extractJsonObject(raw)
                    if (jsonSlice != null) {
                        val obj = JSONObject(jsonSlice)
                        val transcript = obj.optString("transcript").trim()
                        val wake = obj.optBoolean("wake", false) || matchesWakePhonetic(transcript, wakeName)
                        val cmd = obj.optString("command").trim().ifBlank { stripWakePrefix(transcript, wakeName) }
                        return Triple(wake, transcript, cmd)
                    } else if (raw.isNotBlank()) {
                        val clean = raw.replace(Regex("```json|```"), "").trim()
                        val wake = matchesWakePhonetic(clean, wakeName)
                        val cmd = stripWakePrefix(clean, wakeName)
                        return Triple(wake, clean, cmd)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini audio wake check failed, trying next fallback: ${e.message}")
                }
            }
        }

        // Fallback: Groq Whisper transcription if user has Groq API key configured
        val groqKeys = runCatching {
            repository.getProvidersOnce()
                .firstOrNull { it.providerType == ProviderType.GROQ_XAI.name && it.isEnabled }
                ?.allConfiguredKeys()
                .orEmpty()
        }.getOrDefault(emptyList())

        for (key in groqKeys) {
            try {
                val transcript = openAiClient.transcribeGroqWhisperWav(key, wavBytes)
                if (transcript.isNotBlank()) {
                    val matched = matchesWakePhonetic(transcript, wakeName)
                    val cmd = stripWakePrefix(transcript, wakeName)
                    return Triple(matched, transcript, cmd)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Groq Whisper fallback failed: ${e.message}")
            }
        }
        return null
    }

    private fun matchesWakePhonetic(transcript: String, wakeName: String): Boolean {
        if (transcript.isBlank()) return false
        val wakeRegex = Regex("\\b${Regex.escape(wakeName)}\\b", RegexOption.IGNORE_CASE)
        if (wakeRegex.containsMatchIn(transcript)) return true
        // Common phonetic STT variations for default "Jim"
        if (wakeName.equals("Jim", ignoreCase = true)) {
            if (Regex("\\b(jim|jeem|zim|gem|gym|jimm)\\b", RegexOption.IGNORE_CASE).containsMatchIn(transcript)) {
                return true
            }
        }
        return false
    }

    private fun stripWakePrefix(transcript: String, wakeName: String): String {
        val wakeRegex = Regex("\\b${Regex.escape(wakeName)}\\b", RegexOption.IGNORE_CASE)
        var cleaned = transcript.replace(wakeRegex, "")
        if (wakeName.equals("Jim", ignoreCase = true)) {
            cleaned = cleaned.replace(Regex("\\b(jim|jeem|zim|gem|gym|jimm)\\b", RegexOption.IGNORE_CASE), "")
        }
        return cleaned
            .replace(Regex("^[,\\s]*(hey|hi|ok|okay|hello|yo)\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start in 0 until end) raw.substring(start, end + 1) else null
    }

    private fun computeRms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (s in samples) {
            val d = s.toDouble()
            sum += d * d
        }
        return sqrt(sum / samples.size)
    }

    private fun appendShortsLittleEndian(out: ByteArrayOutputStream, samples: ShortArray) {
        for (s in samples) {
            out.write(s.toInt() and 0xFF)
            out.write((s.toInt() shr 8) and 0xFF)
        }
    }

    private fun encodePcmToWav(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcmBytes.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(1.toShort()) // NumChannels = 1 (Mono)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort()) // BlockAlign
            putShort(16.toShort()) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes.size)
        }.array()

        return ByteArray(header.size + pcmBytes.size).apply {
            System.arraycopy(header, 0, this, 0, header.size)
            System.arraycopy(pcmBytes, 0, this, header.size, pcmBytes.size)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Wake-Word Voice Listener",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps customizable wake-word voice commands active outside the app."
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(body: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("EchoPilot Voice Wake ($currentWakeName)")
            .setContentText(body)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "echopilot_voice_wake_channel"
        private const val NOTIFICATION_ID = 4099
        private const val ACTION_STOP = "com.example.action.STOP_WAKE_VOICE"

        fun start(context: Context) {
            val intent = Intent(context, VoiceWakeForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, VoiceWakeForegroundService::class.java))
            }
        }
    }
}
