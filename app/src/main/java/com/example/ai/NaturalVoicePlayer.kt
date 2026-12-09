package com.example.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class SpeechChunk(
    val text: String,
    val localeTag: String
)

/**
 * Shared human-sounding voice synthesis controller used across Live Voice and Wake-Word services.
 * Normalizes markdown/artifacts, splits into natural phrasing chunks, picks the highest-quality
 * installed Bangla/English voice per chunk, and manages transient audio ducking focus cleanly.
 */
class NaturalVoicePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val seq = AtomicLong(0L)

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false
    @Volatile
    private var lastUtteranceId: String = ""
    @Volatile
    var isSpeaking: Boolean = false
        private set
    @Volatile
    var startedAtMs: Long = 0L
        private set

    private var focusRequest: AudioFocusRequest? = null

    @Synchronized
    fun ensureEngineInitialized(onReady: (() -> Unit)? = null) {
        if (ready && tts != null) {
            onReady?.invoke()
            return
        }
        if (tts == null) {
            runCatching {
                tts = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        configureEngine()
                        ready = true
                        onReady?.invoke()
                    }
                }
            }
        }
    }

    private fun configureEngine() {
        val engine = tts ?: return
        runCatching {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setSpeechRate(0.96f)
            engine.setPitch(1.0f)
            engine.language = Locale.getDefault()
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                isSpeaking = true
                startedAtMs = System.currentTimeMillis()
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == null || utteranceId == lastUtteranceId) {
                    isSpeaking = false
                    abandonAudioFocus()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == null || utteranceId == lastUtteranceId) {
                    isSpeaking = false
                    abandonAudioFocus()
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (interrupted || utteranceId == null || utteranceId == lastUtteranceId) {
                    isSpeaking = false
                    abandonAudioFocus()
                }
            }
        })
    }

    fun speak(rawText: String, prefix: String = "jimpilot") {
        if (tts == null || !ready) {
            ensureEngineInitialized {
                speakInternal(rawText, prefix)
            }
            return
        }
        speakInternal(rawText, prefix)
    }

    private fun speakInternal(rawText: String, prefix: String) {
        val engine = tts ?: return
        if (!ready) return
        val chunks = prepareSpeechChunks(rawText)
        if (chunks.isEmpty()) return

        requestAudioFocus()
        isSpeaking = true
        startedAtMs = System.currentTimeMillis()

        val baseId = "${prefix}_${seq.incrementAndGet()}_${startedAtMs}"
        val finalUtteranceId = "${baseId}_${chunks.lastIndex}"
        lastUtteranceId = finalUtteranceId

        chunks.forEachIndexed { index, chunk ->
            applyBestVoiceForLocale(engine, chunk.localeTag)
            val uid = "${baseId}_$index"
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(chunk.text, queueMode, null, uid)
            if (index < chunks.lastIndex) {
                engine.playSilentUtterance(110L, TextToSpeech.QUEUE_ADD, "${baseId}_pause_$index")
            }
        }
    }

    fun stop() {
        isSpeaking = false
        lastUtteranceId = ""
        runCatching { tts?.stop() }
        abandonAudioFocus()
    }

    fun release() {
        stop()
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun applyBestVoiceForLocale(engine: TextToSpeech, localeTag: String) {
        runCatching {
            val targetLocales = if (localeTag == "bn") {
                listOf(Locale("bn", "BD"), Locale("bn", "IN"), Locale("bn"))
            } else {
                listOf(Locale.US, Locale.UK, Locale.ENGLISH)
            }
            val voices = engine.voices.orEmpty()
            val chosen: Voice? = targetLocales.firstNotNullOfOrNull { loc ->
                voices.filter { v ->
                    v.locale.language.equals(loc.language, ignoreCase = true) &&
                        (loc.country.isBlank() || v.locale.country.equals(loc.country, ignoreCase = true)) &&
                        !v.isNetworkConnectionRequired.let { false }
                }.maxByOrNull { scoreVoice(it) }
            } ?: voices.filter { v ->
                v.locale.language.equals(localeTag, ignoreCase = true)
            }.maxByOrNull { scoreVoice(it) }

            if (chosen != null) {
                engine.voice = chosen
            } else {
                val fallbackLocale = targetLocales.firstOrNull { loc ->
                    engine.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE
                } ?: Locale.getDefault()
                engine.language = fallbackLocale
            }
        }
    }

    private fun scoreVoice(voice: Voice): Int {
        var score = voice.quality
        if (voice.isNetworkConnectionRequired) score += 25
        val n = voice.name.lowercase(Locale.ROOT)
        if ("neural" in n || "natural" in n || "wavenet" in n || "studio" in n) score += 150
        if ("local" in n || "embedded" in n) score += 20
        return score
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    companion object {
        private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
        private val CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_-]*|```")
        private val MARKDOWN_REGEX = Regex("[*_~`#>]")
        private val EMOJI_MISC_REGEX = Regex("[\\p{So}\\p{Cn}]+")
        private val SENTENCE_SPLIT = Regex("(?<=[.!?।])\\s+|\\n+")

        fun detectLocaleTag(text: String): String {
            var bnLetters = 0
            var latinLetters = 0
            for (ch in text) {
                when {
                    ch in '\u0980'..'\u09FF' -> bnLetters++
                    ch in 'A'..'Z' || ch in 'a'..'z' -> latinLetters++
                }
            }
            val total = bnLetters + latinLetters
            if (total == 0) return "en"
            return if (bnLetters > 0 && (bnLetters.toFloat() / total.toFloat()) >= 0.15f) "bn" else "en"
        }

        fun normalizeForSpeech(raw: String): String {
            return raw
                .replace(CODE_FENCE_REGEX, " ")
                .replace(URL_REGEX, "link")
                .replace("→", ", ")
                .replace("->", ", ")
                .replace("•", ". ")
                .replace(MARKDOWN_REGEX, "")
                .replace(EMOJI_MISC_REGEX, " ")
                .replace(Regex("\\s*/\\s*"), " or ")
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\s*\\n+\\s*"), "\n")
                .trim()
        }

        fun prepareSpeechChunks(raw: String): List<SpeechChunk> {
            val clean = normalizeForSpeech(raw)
            if (clean.isBlank()) return emptyList()
            val rawParts = clean.split(SENTENCE_SPLIT)
                .map { it.trim() }
                .filter { it.isNotBlank() && it.any { c -> c.isLetterOrDigit() } }
            if (rawParts.isEmpty()) return emptyList()

            val merged = mutableListOf<String>()
            for (part in rawParts) {
                if (part.length > 180) {
                    var remaining = part
                    while (remaining.length > 180) {
                        val splitAt = remaining.substring(0, 180).lastIndexOfAny(charArrayOf(',', ';', ' '))
                            .takeIf { it >= 60 } ?: 180
                        merged += remaining.substring(0, splitAt).trim()
                        remaining = remaining.substring(splitAt).trim()
                    }
                    if (remaining.isNotBlank()) merged += remaining
                } else if (merged.isNotEmpty() && part.length < 18 &&
                    detectLocaleTag(merged.last()) == detectLocaleTag(part) &&
                    merged.last().length + part.length < 160
                ) {
                    merged[merged.lastIndex] = "${merged.last()} $part"
                } else {
                    merged += part
                }
            }
            return merged.map { chunk -> SpeechChunk(chunk, detectLocaleTag(chunk)) }
        }
    }
}
