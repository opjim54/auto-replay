package com.example.ai

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.EchoRepository
import com.example.data.local.ProviderType
import com.example.device.PhoneController
import com.example.service.VoiceWakeBus
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

private const val TAG = "LiveVoiceManager"
private const val CHAT_SAMPLE_RATE = 16000
private const val CHAT_FRAME_SAMPLES = 320 // 20ms
private const val CHAT_PRE_ROLL_FRAMES = 40 // ~800ms
private const val CHAT_SILENCE_END_FRAMES = 40 // ~800ms
private const val CHAT_MAX_SPEECH_FRAMES = 450 // ~9s

enum class VoiceSessionMode {
    IDLE,
    LISTENING_COMMAND,
    VOICE_CHAT,
    LIVE_CONVERSATION,
    SPEAKING
}

data class VoiceLiveState(
    val mode: VoiceSessionMode = VoiceSessionMode.IDLE,
    val liveTranscriptUser: String = "",
    val liveTranscriptAi: String = "",
    val statusText: String = "Tap Start Voice Chat for continuous hands-free conversation",
    val errorText: String? = null,
    val isThinking: Boolean = false
)

@OptIn(PublicPreviewAPI::class)
class LiveVoiceManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: EchoRepository,
    private val phoneController: PhoneController,
    private val voiceProcessor: VoiceCommandProcessor,
    private val onChatTurnRecorded: (VoiceTurnResult) -> Unit,
    private val getRecentTurns: () -> List<VoiceTurnResult>
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val openAiClient = OpenAiCompatibleClient()

    private val _state = MutableStateFlow(VoiceLiveState())
    val state: StateFlow<VoiceLiveState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var isSpeakingTts = false
    @Volatile
    private var ttsStartedAt = 0L

    private var speechRecognizer: SpeechRecognizer? = null
    private var liveSession: LiveSession? = null
    private var voiceChatJob: Job? = null
    private var liveSessionJob: Job? = null
    private var singleTurnTimeoutJob: Job? = null

    @Volatile
    private var userRequestedStopLive = false

    private val sttModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                maxOutputTokens = 256
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val sttFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                maxOutputTokens = 256
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeakingTts = true
                        ttsStartedAt = System.currentTimeMillis()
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
    }

    fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        isSpeakingTts = true
        ttsStartedAt = System.currentTimeMillis()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "echopilot_tts_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        isSpeakingTts = false
        runCatching { tts?.stop() }
    }

    fun dismissError() {
        _state.value = _state.value.copy(errorText = null)
    }

    /**
     * Continuous hands-free Voice Chat using a single persistent AudioRecord stream + VAD + 4-tier AI fallback.
     * Never auto-turns off on silence or a single API error, and never freezes/deadlocks.
     */
    @SuppressLint("MissingPermission")
    fun toggleVoiceChat() {
        if (_state.value.mode == VoiceSessionMode.VOICE_CHAT) {
            stopVoiceChat()
            return
        }
        startVoiceChatInternal(fallbackNotice = null)
    }

    @SuppressLint("MissingPermission")
    private fun startVoiceChatInternal(
        fallbackNotice: String?,
        stopExistingLive: Boolean = true
    ) {
        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(
                mode = VoiceSessionMode.IDLE,
                errorText = "Microphone permission is required for Voice Chat."
            )
            return
        }

        VoiceWakeBus.setExternalMicBusy(true)
        stopSingleTurnListening(restoreIdle = false, releaseExternalMic = false)
        if (stopExistingLive) {
            stopLiveConversationInternal(manual = true, releaseExternalMic = false)
        } else {
            val staleSession = liveSession
            liveSession = null
            if (staleSession != null) {
                scope.launch(Dispatchers.IO) {
                    runCatching { staleSession.stopAudioConversation() }
                    runCatching { staleSession.close() }
                }
            }
        }
        stopSpeaking()
        voiceChatJob?.cancel()

        _state.value = _state.value.copy(
            mode = VoiceSessionMode.VOICE_CHAT,
            statusText = fallbackNotice ?: "Voice Chat Active — Speak naturally anytime",
            errorText = null,
            isThinking = false
        )

        voiceChatJob = scope.launch(Dispatchers.IO) {
            VoiceWakeBus.awaitBackgroundMicReleased(900L)
            try {
                while (isActive && _state.value.mode == VoiceSessionMode.VOICE_CHAT) {
                    val minBuf = AudioRecord.getMinBufferSize(
                        CHAT_SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(CHAT_FRAME_SAMPLES * 2 * 8)

                    val recorder = createAudioRecord(minBuf)
                    if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                        runCatching { recorder?.release() }
                        _state.value = _state.value.copy(
                            statusText = "Reconnecting microphone...",
                            errorText = "Microphone temporarily busy — retrying..."
                        )
                        delay(1000L)
                        continue
                    }

                    try {
                        recorder.startRecording()
                        _state.value = _state.value.copy(
                            statusText = "Voice Chat Listening — Speak naturally (stays ON)",
                            errorText = null
                        )

                        val frameBuf = ShortArray(CHAT_FRAME_SAMPLES)
                        val preRoll = ArrayDeque<ShortArray>(CHAT_PRE_ROLL_FRAMES + 2)
                        val speechSamples = ByteArrayOutputStream()
                        var inSpeech = false
                        var onsetCount = 0
                        var silenceCount = 0
                        var speechFrames = 0
                        var noiseFloor = 140.0

                        while (isActive && _state.value.mode == VoiceSessionMode.VOICE_CHAT) {
                            val read = recorder.read(frameBuf, 0, frameBuf.size)
                            if (read <= 0) {
                                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_DEAD_OBJECT) {
                                    break
                                }
                                delay(20L)
                                continue
                            }

                            if (isSpeakingTts && System.currentTimeMillis() - ttsStartedAt > 18_000L) {
                                isSpeakingTts = false
                            }

                            // While TTS is speaking or AI is thinking, pause capture so it doesn't hear itself
                            if (isSpeakingTts || _state.value.isThinking) {
                                preRoll.clear()
                                if (inSpeech) {
                                    inSpeech = false
                                    speechSamples.reset()
                                }
                                continue
                            }

                            val copy = frameBuf.copyOf(read)
                            val rms = computeRms(copy)
                            val threshold = max(220.0, noiseFloor * 2.2)

                            if (!inSpeech) {
                                noiseFloor = ((noiseFloor * 0.96) + (rms.coerceAtMost(500.0) * 0.04))
                                    .coerceIn(60.0, 420.0)
                                if (preRoll.size >= CHAT_PRE_ROLL_FRAMES) preRoll.removeFirst()
                                preRoll.addLast(copy)

                                if (rms > threshold) {
                                    onsetCount++
                                    if (onsetCount >= 2) {
                                        inSpeech = true
                                        silenceCount = 0
                                        speechFrames = 0
                                        speechSamples.reset()
                                        for (chunk in preRoll) appendShortsLittleEndian(speechSamples, chunk)
                                        preRoll.clear()
                                        _state.value = _state.value.copy(statusText = "Listening to you...")
                                    }
                                } else {
                                    onsetCount = 0
                                }
                            } else {
                                appendShortsLittleEndian(speechSamples, copy)
                                speechFrames++
                                if (rms < threshold * 0.72) silenceCount++ else silenceCount = 0

                                if (silenceCount >= CHAT_SILENCE_END_FRAMES || speechFrames >= CHAT_MAX_SPEECH_FRAMES) {
                                    val pcmBytes = speechSamples.toByteArray()
                                    inSpeech = false
                                    onsetCount = 0
                                    silenceCount = 0
                                    speechFrames = 0
                                    speechSamples.reset()

                                    if (pcmBytes.size >= CHAT_SAMPLE_RATE / 2) {
                                        val wav = encodePcmToWav(pcmBytes, CHAT_SAMPLE_RATE)
                                        handleVoiceChatUtterance(wav)
                                    }
                                    if (isActive && _state.value.mode == VoiceSessionMode.VOICE_CHAT) {
                                        _state.value = _state.value.copy(
                                            statusText = "Voice Chat Listening — Speak naturally (stays ON)",
                                            isThinking = false
                                        )
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Voice chat audio loop error", e)
                        _state.value = _state.value.copy(errorText = "Audio stream recovered: ${e.localizedMessage}")
                        delay(600L)
                    } finally {
                        runCatching {
                            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                                recorder.stop()
                            }
                        }
                        runCatching { recorder.release() }
                    }
                }
            } finally {
                if (_state.value.mode != VoiceSessionMode.LIVE_CONVERSATION &&
                    _state.value.mode != VoiceSessionMode.LISTENING_COMMAND
                ) {
                    VoiceWakeBus.setExternalMicBusy(false)
                }
            }
        }
    }

    private suspend fun handleVoiceChatUtterance(wavBytes: ByteArray) {
        _state.value = _state.value.copy(isThinking = true, statusText = "Transcribing...")
        try {
            val transcript = withTimeout(12_000L) { transcribeSpeechWav(wavBytes) }
            if (transcript.isBlank()) {
                return
            }

            _state.value = _state.value.copy(
                liveTranscriptUser = transcript,
                statusText = "Thinking & running actions..."
            )

            val turn = withTimeout(25_000L) {
                voiceProcessor.processCommand(
                    userInput = transcript,
                    recentTurns = getRecentTurns()
                )
            }
            onChatTurnRecorded(turn)

            _state.value = _state.value.copy(
                liveTranscriptAi = turn.assistantText,
                statusText = "Speaking reply...",
                errorText = null
            )

            speak(turn.assistantText)
            // Wait up to 16s for TTS to finish cleanly before reopening VAD capture
            val waitStart = System.currentTimeMillis()
            while (isSpeakingTts &&
                System.currentTimeMillis() - waitStart < 16_000L &&
                _state.value.mode == VoiceSessionMode.VOICE_CHAT
            ) {
                delay(120L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Voice chat turn failed", e)
            _state.value = _state.value.copy(
                errorText = "Turn error: ${e.localizedMessage ?: "Retry speaking"}"
            )
        } finally {
            _state.value = _state.value.copy(isThinking = false)
        }
    }

    fun stopVoiceChat(releaseExternalMic: Boolean = true) {
        voiceChatJob?.cancel()
        voiceChatJob = null
        stopSpeaking()
        if (releaseExternalMic) {
            VoiceWakeBus.setExternalMicBusy(false)
        }
        _state.value = _state.value.copy(
            mode = VoiceSessionMode.IDLE,
            isThinking = false,
            statusText = "Voice Chat paused — Tap Start Voice Chat anytime"
        )
    }

    /**
     * Quick single-turn tap command using Main-thread SpeechRecognizer with mic-release coordination & watchdog.
     */
    fun startSingleTurnListening(onRecognized: (String) -> Unit) {
        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(errorText = "Microphone permission is required.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            // Device lacks Google SpeechRecognizer -> smoothly start continuous AudioRecord Voice Chat instead
            startVoiceChatInternal("SpeechRecognizer unavailable — using steady Voice Chat")
            return
        }

        VoiceWakeBus.setExternalMicBusy(true)
        stopVoiceChat(releaseExternalMic = false)
        stopLiveConversationInternal(manual = true, releaseExternalMic = false)
        stopSpeaking()
        singleTurnTimeoutJob?.cancel()

        _state.value = _state.value.copy(
            mode = VoiceSessionMode.LISTENING_COMMAND,
            statusText = "Preparing microphone...",
            errorText = null
        )

        scope.launch {
            VoiceWakeBus.awaitBackgroundMicReleased(900L)
            withContext(Dispatchers.Main) {
                if (_state.value.mode != VoiceSessionMode.LISTENING_COMMAND) return@withContext
                runCatching { speechRecognizer?.destroy() }
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _state.value = _state.value.copy(
                                mode = VoiceSessionMode.LISTENING_COMMAND,
                                statusText = "Listening... Speak any command or setting to save",
                                errorText = null
                            )
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _state.value = _state.value.copy(statusText = "Processing voice request...")
                        }

                        override fun onError(error: Int) {
                            singleTurnTimeoutJob?.cancel()
                            VoiceWakeBus.setExternalMicBusy(false)
                            val friendly = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — tap Quick Command or use Voice Chat."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard — try Voice Chat for hands-free listening."
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic was busy — please try again."
                                else -> "Speech error ($error) — try Voice Chat button."
                            }
                            _state.value = _state.value.copy(
                                mode = VoiceSessionMode.IDLE,
                                statusText = "Tap Start Voice Chat for continuous hands-free talk",
                                errorText = friendly
                            )
                        }

                        override fun onResults(results: Bundle?) {
                            singleTurnTimeoutJob?.cancel()
                            VoiceWakeBus.setExternalMicBusy(false)
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val text = matches?.firstOrNull().orEmpty().trim()
                            _state.value = _state.value.copy(
                                mode = VoiceSessionMode.IDLE,
                                liveTranscriptUser = text,
                                statusText = if (text.isNotBlank()) "Executed command" else "No speech detected"
                            )
                            if (text.isNotBlank()) {
                                onRecognized(text)
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (!partial.isNullOrBlank()) {
                                _state.value = _state.value.copy(liveTranscriptUser = partial)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                runCatching {
                    speechRecognizer?.startListening(intent)
                }.onFailure { err ->
                    VoiceWakeBus.setExternalMicBusy(false)
                    _state.value = _state.value.copy(
                        mode = VoiceSessionMode.IDLE,
                        errorText = "Mic error: ${err.localizedMessage}"
                    )
                }
            }

            // Watchdog so SpeechRecognizer never freezes in LISTENING_COMMAND
            singleTurnTimeoutJob = scope.launch {
                delay(16_000L)
                if (_state.value.mode == VoiceSessionMode.LISTENING_COMMAND) {
                    stopSingleTurnListening(restoreIdle = true)
                }
            }
        }
    }

    fun stopSingleTurnListening(
        restoreIdle: Boolean = true,
        releaseExternalMic: Boolean = true
    ) {
        singleTurnTimeoutJob?.cancel()
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
        }
        if (restoreIdle) {
            if (releaseExternalMic) {
                VoiceWakeBus.setExternalMicBusy(false)
            }
            if (_state.value.mode == VoiceSessionMode.LISTENING_COMMAND) {
                _state.value = _state.value.copy(
                    mode = VoiceSessionMode.IDLE,
                    statusText = "Tap Start Voice Chat for continuous hands-free talk"
                )
            }
        }
    }

    /**
     * Gemini 4 Live realtime audio session with clean mic handoff, non-deadlocking tool handler,
     * and automatic fallback to steady Hands-Free Voice Chat if the Live WebSocket disconnects.
     */
    @OptIn(PublicPreviewAPI::class)
    fun startLiveConversation() {
        if (_state.value.mode == VoiceSessionMode.LIVE_CONVERSATION) {
            stopLiveConversation()
            return
        }
        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(errorText = "Microphone permission is required.")
            return
        }

        VoiceWakeBus.setExternalMicBusy(true)
        stopVoiceChat(releaseExternalMic = false)
        stopSingleTurnListening(restoreIdle = false, releaseExternalMic = false)
        stopSpeaking()
        userRequestedStopLive = false

        _state.value = _state.value.copy(
            mode = VoiceSessionMode.LIVE_CONVERSATION,
            statusText = "Connecting to Gemini 4 Live...",
            errorText = null
        )

        liveSessionJob?.cancel()
        liveSessionJob = scope.launch(Dispatchers.IO) {
            VoiceWakeBus.awaitBackgroundMicReleased(900L)
            try {
                val settings = repository.getSettingsOnce()
                if (!settings.isAdminMode) {
                    startVoiceChatInternal(
                        fallbackNotice = "Standard account — using your configured AI providers for Voice Chat",
                        stopExistingLive = false
                    )
                    return@launch
                }
                val notes = repository.getActiveNotesOnce()
                val tasks = repository.getAllTasksOnce()
                val notesCtx = notes.joinToString("; ") { "${it.title}: ${it.content}" }.ifBlank { "None" }
                val tasksCtx = tasks.joinToString("; ") { "${it.taskName} (${it.description})" }.ifBlank { "None" }

                val controlPhoneDecl = FunctionDeclaration(
                    name = "control_phone",
                    description = "Execute any EchoPilot setting toggle or Android phone control action.",
                    parameters = mapOf(
                        "command" to Schema.string(
                            "One of: SET_AUTO_REPLY:true/false, SET_PAUSE_WHEN_USING_PHONE:true/false, SET_SKIP_ACTIVE_APP:true/false, SET_REPLY_DELAY:5..10, SET_WAKE_WORD:<name>, SET_OWNER_NAME:<name>, SET_SEARCH_GROUNDING:true/false, SET_APP_AUTO_REPLY:<app>|<true/false>, SET_LOGGED_IN_SKIP:<app>|<true/false>, SAVE_CURRENT_SETTINGS:<presetName>, ADD_BLACKLIST:<contact>, OPEN_APP:<name>, OPEN_SETTINGS:<wifi|bluetooth|display|sound|battery|notification|usage|main>, FLASHLIGHT:on/off, VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE, VOLUME_MAX, WEB_SEARCH:<query>, YOUTUBE_SEARCH:<query>"
                        )
                    )
                )

                val runTaskDecl = FunctionDeclaration(
                    name = "run_saved_task",
                    description = "Execute a previously saved workflow or settings preset from EchoPilot memory.",
                    parameters = mapOf("taskName" to Schema.string("Name of the saved workflow/preset"))
                )

                val saveTaskDecl = FunctionDeclaration(
                    name = "save_trained_task",
                    description = "Save any setting preset or action sequence to EchoPilot memory for future recall.",
                    parameters = mapOf(
                        "taskName" to Schema.string("Short memorable name"),
                        "description" to Schema.string("What the settings or workflow does"),
                        "commandsCsv" to Schema.string("Comma-separated commands such as SET_AUTO_REPLY:true,SET_PAUSE_WHEN_USING_PHONE:true,SET_REPLY_DELAY:7")
                    )
                )

                val saveCurrentSettingsDecl = FunctionDeclaration(
                    name = "save_current_settings_to_memory",
                    description = "Snapshot all current EchoPilot settings (auto-reply, idle guard, active app skip, delay, wake name) into Memory.",
                    parameters = mapOf("presetName" to Schema.string("Name for this saved settings preset"))
                )

                val addNoteDecl = FunctionDeclaration(
                    name = "add_personal_note",
                    description = "Save a personal fact, reminder, or auto-reply instruction note to memory.",
                    parameters = mapOf(
                        "title" to Schema.string("Short title"),
                        "content" to Schema.string("Note content")
                    )
                )

                val liveModel = Firebase.ai.liveModel(
                    modelName = "gemini-4-live",
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                        inputAudioTranscription = AudioTranscriptionConfig()
                        outputAudioTranscription = AudioTranscriptionConfig()
                    },
                    tools = listOf(
                        Tool.functionDeclarations(
                            listOf(
                                controlPhoneDecl,
                                runTaskDecl,
                                saveTaskDecl,
                                saveCurrentSettingsDecl,
                                addNoteDecl
                            )
                        )
                    ),
                    systemInstruction = content {
                        text(
                            "You are EchoPilot, a friendly, hyper-capable Android voice co-pilot. " +
                                "Speak naturally in the user's language (English, Bengali, or Banglish). " +
                                "Current settings: AutoReply=${settings.autoReplyEnabled}, PauseWhileActive=${!settings.alwaysReplyMode}, SkipOpenApp=${settings.skipActiveForegroundApp}, Delay=${settings.replyDelaySeconds}s, WakeName=${settings.wakeWordName}. " +
                                "Use tools to control settings, save settings or workflows to memory, recall saved settings, control the phone, and save notes. " +
                                "User Notes: $notesCtx. Saved Workflows/Settings: $tasksCtx."
                        )
                    }
                )

                val session = withTimeout(15_000L) { liveModel.connect() }
                liveSession = session
                _state.value = _state.value.copy(
                    mode = VoiceSessionMode.LIVE_CONVERSATION,
                    statusText = "Gemini 4 Live Connected — Speak naturally"
                )

                session.startAudioConversation(
                    functionCallHandler = { call -> handleLiveFunctionCall(call) },
                    transcriptHandler = { inputTrans, outputTrans ->
                        val inText = inputTrans?.text.orEmpty()
                        val outText = outputTrans?.text.orEmpty()
                        if (inText.isNotBlank() || outText.isNotBlank()) {
                            _state.value = _state.value.copy(
                                liveTranscriptUser = inText.ifBlank { _state.value.liveTranscriptUser },
                                liveTranscriptAi = outText.ifBlank { _state.value.liveTranscriptAi }
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini 4 Live unavailable or dropped; auto-switching to steady Voice Chat", e)
                liveSession = null
                if (!userRequestedStopLive) {
                    // Instead of turning off and frustrating the user, seamlessly switch to Hands-Free Voice Chat
                    startVoiceChatInternal(
                        fallbackNotice = "Live stream switched to Steady Voice Chat (stays ON)",
                        stopExistingLive = false
                    )
                }
            }
        }
    }

    private fun handleLiveFunctionCall(call: FunctionCallPart): FunctionResponsePart {
        val outcome = try {
            runBlocking(Dispatchers.IO) {
                withTimeout(8_000L) {
                    when (call.name) {
                        "control_phone" -> {
                            val cmd = call.args["command"]?.jsonPrimitive?.content.orEmpty()
                            phoneController.executeSingleCommand(cmd)
                        }
                        "run_saved_task" -> {
                            val name = call.args["taskName"]?.jsonPrimitive?.content.orEmpty()
                            phoneController.runSavedTaskByName(name)
                        }
                        "save_trained_task" -> {
                            val name = call.args["taskName"]?.jsonPrimitive?.content.orEmpty()
                            val desc = call.args["description"]?.jsonPrimitive?.content.orEmpty()
                            val csv = call.args["commandsCsv"]?.jsonPrimitive?.content.orEmpty()
                            val cmds = csv.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            val jsonArr = JSONArray().apply { cmds.forEach { put(it) } }
                            repository.saveTrainedTask(name, desc, jsonArr.toString())
                            phoneController.executeCommandList(cmds)
                            "Saved & applied '$name' to memory."
                        }
                        "save_current_settings_to_memory" -> {
                            val name = call.args["presetName"]?.jsonPrimitive?.content.orEmpty()
                            phoneController.saveCurrentSettingsAsTask(name.ifBlank { "My Settings" })
                        }
                        "add_personal_note" -> {
                            val title = call.args["title"]?.jsonPrimitive?.content.orEmpty()
                            val content = call.args["content"]?.jsonPrimitive?.content.orEmpty()
                            repository.addNote(title, content, "Personal")
                            "Saved personal note '$title' to memory."
                        }
                        else -> "Unknown tool ${call.name}"
                    }
                }
            }
        } catch (e: Exception) {
            "Action error: ${e.localizedMessage ?: "failed"}"
        }
        val responseObj: JsonObject = buildJsonObject {
            put("result", JsonPrimitive(outcome))
        }
        return FunctionResponsePart(name = call.name, response = responseObj, id = call.id)
    }

    fun stopLiveConversation() {
        stopLiveConversationInternal(manual = true, releaseExternalMic = true)
    }

    private fun stopLiveConversationInternal(
        manual: Boolean,
        releaseExternalMic: Boolean = true
    ) {
        if (manual) userRequestedStopLive = true
        liveSessionJob?.cancel()
        liveSessionJob = null
        val activeSession = liveSession
        liveSession = null
        if (activeSession != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { activeSession.stopAudioConversation() }
                runCatching { activeSession.close() }
            }
        }
        if (manual) {
            if (releaseExternalMic) {
                VoiceWakeBus.setExternalMicBusy(false)
            }
            if (_state.value.mode == VoiceSessionMode.LIVE_CONVERSATION) {
                _state.value = _state.value.copy(
                    mode = VoiceSessionMode.IDLE,
                    statusText = "Gemini 4 Live ended"
                )
            }
        }
    }

    private suspend fun transcribeSpeechWav(wavBytes: ByteArray): String {
        val isAdmin = runCatching { repository.getSettingsOnce().isAdminMode }.getOrDefault(false)
        if (isAdmin) {
            val prompt = content {
                inlineData(wavBytes, "audio/wav")
                text(
                    "Transcribe what the user spoke in this audio clip accurately (English, Bengali, or Banglish). " +
                        "Return ONLY the spoken words, or an empty string if there was only background noise/silence."
                )
            }
            // Primary & Secondary Gemini STT (Admin Mode)
            for (model in listOf(sttModel, sttFallbackModel)) {
                try {
                    val text = model.generateContent(prompt).text?.trim().orEmpty()
                    if (text.isNotBlank() && !text.equals("empty", ignoreCase = true)) {
                        return text
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini audio transcription failed, trying next STT: ${e.message}")
                }
            }
        }

        // Backup: Groq Whisper
        val groqKeys = runCatching {
            repository.getProvidersOnce()
                .firstOrNull { it.providerType == ProviderType.GROQ_XAI.name && it.isEnabled }
                ?.allConfiguredKeys()
                .orEmpty()
        }.getOrDefault(emptyList())

        for (key in groqKeys) {
            try {
                val text = openAiClient.transcribeGroqWhisperWav(key, wavBytes)
                if (text.isNotBlank()) return text
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return ""
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        )
        for (src in sources) {
            val rec = runCatching {
                AudioRecord(
                    src,
                    CHAT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) return rec
            runCatching { rec?.release() }
        }
        return null
    }

    private fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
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
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(1.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes.size)
        }.array()

        return ByteArray(header.size + pcmBytes.size).apply {
            System.arraycopy(header, 0, this, 0, header.size)
            System.arraycopy(pcmBytes, 0, this, header.size, pcmBytes.size)
        }
    }

    fun release() {
        stopVoiceChat()
        stopLiveConversation()
        stopSingleTurnListening(restoreIdle = true)
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }
        runCatching { tts?.shutdown() }
    }
}
