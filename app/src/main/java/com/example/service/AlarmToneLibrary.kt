package com.example.service

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val TAG = "AlarmToneLibrary"

data class BuiltinAlarmTone(
    val key: String,
    val displayName: String,
    val vibeLabel: String,
    val soundType: String = "BUILTIN"
)

object AlarmToneLibrary {

    val BUILTIN_TONES = listOf(
        BuiltinAlarmTone("sunrise_chimes", "Sunrise Chimes", "Warm ascending harmony"),
        BuiltinAlarmTone("cyber_pulse", "Cyber Pulse", "Crisp futuristic digital arpeggio"),
        BuiltinAlarmTone("urgent_siren", "Urgent Alert", "High-clarity wake pulse"),
        BuiltinAlarmTone("soft_piano", "Soft Morning Notes", "Gentle acoustic chord"),
        BuiltinAlarmTone("zen_bell", "Zen Temple Bell", "Deep resonant meditation chime"),
        BuiltinAlarmTone("system_default", "Device Default Alarm", "Phone's built-in alarm ringtone", soundType = "SYSTEM")
    )

    @Volatile
    private var previewPlayer: MediaPlayer? = null

    fun ensureToneFile(context: Context, toneKey: String): File {
        val dir = File(context.filesDir, "alarm_tones").apply { mkdirs() }
        val file = File(dir, "$toneKey.wav")
        if (!file.exists() || file.length() < 1024L) {
            generateWavTone(toneKey, file)
        }
        return file
    }

    suspend fun downloadOnlineTone(
        context: Context,
        audioUrl: String,
        customTitle: String
    ): Result<BuiltinAlarmTone> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = audioUrl.trim()
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "Enter a valid http/https audio URL (MP3, WAV, or OGG)."
            }
            val dir = File(context.filesDir, "online_tones").apply { mkdirs() }
            val ext = cleanUrl.substringBefore('?').substringAfterLast('.', "mp3").take(5)
                .takeIf { it.all(Char::isLetterOrDigit) } ?: "mp3"
            val target = File(dir, "tone_${System.currentTimeMillis()}.$ext")

            val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 25_000
                instanceFollowRedirects = true
            }
            conn.connect()
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} while downloading audio")
            }
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > 12L * 1024L * 1024L) {
                            throw IllegalStateException("Audio file exceeds 12 MB limit")
                        }
                        output.write(buf, 0, read)
                    }
                }
            }
            if (target.length() < 1024L) {
                target.delete()
                throw IllegalStateException("Downloaded audio was empty or invalid")
            }
            val label = customTitle.trim().ifBlank {
                cleanUrl.substringBefore('?').substringAfterLast('/').ifBlank { "Online Sound" }.take(28)
            }
            Result.success(
                BuiltinAlarmTone(
                    key = target.absolutePath,
                    displayName = label,
                    vibeLabel = "Downloaded Online Audio",
                    soundType = "ONLINE_URL"
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Online tone download failed", e)
            Result.failure(e)
        }
    }

    fun resolvePlaybackUri(context: Context, soundType: String, soundUriOrKey: String): Uri {
        return when (soundType) {
            "PHONE_URI" -> runCatching { Uri.parse(soundUriOrKey) }
                .getOrElse { Uri.fromFile(ensureToneFile(context, "sunrise_chimes")) }
            "ONLINE_URL" -> {
                val f = File(soundUriOrKey)
                if (f.exists() && f.length() > 512L) {
                    Uri.fromFile(f)
                } else {
                    Uri.fromFile(ensureToneFile(context, "sunrise_chimes"))
                }
            }
            "SYSTEM" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: Uri.fromFile(ensureToneFile(context, "sunrise_chimes"))
            else -> Uri.fromFile(ensureToneFile(context, soundUriOrKey.ifBlank { "sunrise_chimes" }))
        }
    }

    fun playPreview(context: Context, soundType: String, soundUriOrKey: String, onEnded: () -> Unit = {}) {
        stopPreview()
        runCatching {
            val uri = resolvePlaybackUri(context, soundType, soundUriOrKey)
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = false
                setOnCompletionListener {
                    stopPreview()
                    onEnded()
                }
                setOnErrorListener { _, _, _ ->
                    stopPreview()
                    onEnded()
                    true
                }
                prepare()
                start()
            }
            previewPlayer = mp
        }.onFailure {
            Log.w(TAG, "Preview playback error: ${it.message}")
            stopPreview()
            onEnded()
        }
    }

    fun stopPreview() {
        runCatching {
            previewPlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        }
        previewPlayer = null
    }

    private fun generateWavTone(toneKey: String, outputFile: File) {
        val sampleRate = 22050
        val durationSec = 3.2
        val numSamples = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(numSamples)

        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            val sample = when (toneKey) {
                "cyber_pulse" -> {
                    val step = (t / 0.2).toInt() % 4
                    val freq = when (step) {
                        0 -> 587.33
                        1 -> 880.0
                        2 -> 1046.5
                        else -> 783.99
                    }
                    val localT = t % 0.2
                    val env = exp(-localT * 8.5)
                    (sin(2.0 * PI * freq * t) * 0.65 + sin(2.0 * PI * freq * 2.0 * t) * 0.25) * env
                }
                "urgent_siren" -> {
                    val cycle = t % 0.45
                    val active = cycle < 0.30
                    if (!active) 0.0 else {
                        val freq = if (((t / 0.15).toInt() % 2) == 0) 960.0 else 1240.0
                        (sin(2.0 * PI * freq * t) * 0.72 + sin(2.0 * PI * freq * 1.5 * t) * 0.2) * 0.9
                    }
                }
                "soft_piano" -> {
                    val chord = (t / 0.8).toInt() % 4
                    val base = when (chord) {
                        0 -> 261.63
                        1 -> 329.63
                        2 -> 392.00
                        else -> 523.25
                    }
                    val localT = t % 0.8
                    val env = exp(-localT * 3.2) * (1.0 - exp(-localT * 60.0))
                    (sin(2.0 * PI * base * t) * 0.55 + sin(2.0 * PI * base * 1.5 * t) * 0.25 + sin(2.0 * PI * base * 2.0 * t) * 0.15) * env
                }
                "zen_bell" -> {
                    val strike = t % 1.6
                    val env = exp(-strike * 2.1) * (1.0 - exp(-strike * 55.0))
                    (sin(2.0 * PI * 432.0 * t) * 0.6 + sin(2.0 * PI * 864.0 * t) * 0.25 + sin(2.0 * PI * 1296.0 * t) * 0.1) * env
                }
                else -> { // sunrise_chimes
                    val noteIdx = (t / 0.4).toInt() % 4
                    val freq = when (noteIdx) {
                        0 -> 523.25
                        1 -> 659.25
                        2 -> 783.99
                        else -> 1046.50
                    }
                    val localT = t % 0.4
                    val env = exp(-localT * 4.5) * (1.0 - exp(-localT * 50.0))
                    (sin(2.0 * PI * freq * t) * 0.65 + sin(2.0 * PI * (freq * 1.5) * t) * 0.2) * env
                }
            }
            val clipped = (sample.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
            pcm[i] = clipped
        }

        writePcmWav(outputFile, pcm, sampleRate)
    }

    private fun writePcmWav(file: File, pcm: ShortArray, sampleRate: Int) {
        val dataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        val dataBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { dataBuf.putShort(it) }

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(dataBuf.array())
        }
    }
}
