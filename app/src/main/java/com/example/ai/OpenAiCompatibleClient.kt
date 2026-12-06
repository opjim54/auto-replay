package com.example.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ProviderHttpException(
    val httpCode: Int,
    val isTransientFallback: Boolean,
    message: String,
    /** Parsed from Retry-After / x-ratelimit-reset headers (0 = unknown). */
    val retryAfterMs: Long = 0L
) : IOException(message)

data class OpenAiChatResult(
    val text: String,
    val modelUsed: String,
    val latencyMs: Long
)

data class DiscoveredProviderModels(
    val textModels: List<String>,
    val visionModels: List<String>
)

/** One model as reported by a provider's official model catalog. */
data class DiscoveredModel(
    val id: String,
    val displayName: String,
    val supportsVision: Boolean,
    val supportsReasoning: Boolean,
    val contextWindow: Int,
    val maxOutputTokens: Int,
    /** true/false when the catalog exposes pricing, null when it doesn't. */
    val zeroPricing: Boolean?,
    val pricingInfo: String
)

/** Key / quota information exposed by the provider (OpenRouter /key). */
data class ProviderKeyInfo(val summary: String, val isFreeTier: Boolean?, val remainingCredits: Double?)

class OpenAiCompatibleClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * OpenAI-compatible chat completion. Supports several images in one multimodal user turn
     * (image_url data URIs), which Gemini's OpenAI endpoint, Groq, OpenRouter and most
     * OpenAI-compatible gateways accept.
     */
    suspend fun chatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        imageJpegBytes: ByteArray? = null,
        isOpenRouter: Boolean = false,
        temperature: Double = 0.55,
        images: List<ByteArray> = emptyList(),
        maxTokens: Int = 720
    ): OpenAiChatResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val normalizedUrl = normalizeChatUrl(baseUrl)
        val allImages = buildList {
            if (imageJpegBytes != null && imageJpegBytes.isNotEmpty()) add(imageJpegBytes)
            images.filter { it.isNotEmpty() }.forEach { add(it) }
        }

        val userContent: Any = if (allImages.isNotEmpty()) {
            JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", userPrompt))
                allImages.forEach { bytes ->
                    val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    put(
                        JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$base64")
                        )
                    )
                }
            }
        } else {
            userPrompt
        }

        val messagesArray = JSONArray().apply {
            if (systemPrompt.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            put(JSONObject().put("role", "user").put("content", userContent))
        }

        val bodyJson = JSONObject().apply {
            put("model", model.trim())
            put("messages", messagesArray)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
        }

        val requestBuilder = Request.Builder()
            .url(normalizedUrl)
            .addHeader("Authorization", "Bearer ${apiKey.trim()}")
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))

        if (isOpenRouter) {
            requestBuilder
                .addHeader("HTTP-Referer", "https://echopilot.local")
                .addHeader("X-Title", "EchoPilot")
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            val elapsed = System.currentTimeMillis() - start

            if (!response.isSuccessful) {
                throw httpError(response, rawBody)
            }

            val root = JSONObject(rawBody)
            root.optJSONObject("error")?.let { err ->
                // Some gateways return 200 with an error object.
                val code = err.optInt("code", 502)
                throw ProviderHttpException(code, code == 429 || code >= 500, "HTTP $code: ${err.optString("message")}")
            }
            val choices = root.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                throw ProviderHttpException(502, true, "Empty choices returned by $model")
            }

            val firstChoice = choices.getJSONObject(0)
            val messageObj = firstChoice.optJSONObject("message")
            val content = extractContent(messageObj)
            if (content.isBlank()) {
                throw ProviderHttpException(502, true, "Empty content returned by $model")
            }

            OpenAiChatResult(
                text = content,
                modelUsed = root.optString("model", model).ifBlank { model },
                latencyMs = elapsed
            )
        }
    }

    /** Handles string content, content-part arrays and strips <think> reasoning blocks. */
    private fun extractContent(messageObj: JSONObject?): String {
        if (messageObj == null) return ""
        val raw: String = when (val c = messageObj.opt("content")) {
            is String -> c
            is JSONArray -> buildString {
                for (i in 0 until c.length()) {
                    val part = c.optJSONObject(i) ?: continue
                    if (part.optString("type") == "text") append(part.optString("text"))
                }
            }
            else -> ""
        }
        return raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
    }

    private fun httpError(response: Response, rawBody: String): ProviderHttpException {
        val code = response.code
        val transient = code == 429 || code == 408 || code == 402 || code >= 500
        val errDetail = ErrorClassifier.scrub(parseErrorMessage(rawBody).ifBlank { "HTTP $code" })
        return ProviderHttpException(
            httpCode = code,
            isTransientFallback = transient,
            message = "HTTP $code: $errDetail",
            retryAfterMs = parseRetryAfter(response)
        )
    }

    /** Retry-After (seconds or HTTP date) or x-ratelimit-reset-* style headers. */
    private fun parseRetryAfter(response: Response): Long {
        response.header("Retry-After")?.trim()?.let { v ->
            v.toLongOrNull()?.let { return it * 1000L }
            v.toDoubleOrNull()?.let { return (it * 1000).toLong() }
        }
        listOf("x-ratelimit-reset-requests", "x-ratelimit-reset-tokens", "x-ratelimit-reset", "X-RateLimit-Reset").forEach { h ->
            response.header(h)?.trim()?.let { v -> parseDurationMs(v)?.let { return it } }
        }
        return 0L
    }

    /** Parses "2m59.56s", "7.66s", "120ms", plain seconds, or an epoch-millis timestamp. */
    private fun parseDurationMs(v: String): Long? {
        v.toLongOrNull()?.let { n ->
            return if (n > 1_000_000_000_000L) (n - System.currentTimeMillis()).coerceAtLeast(0L) else n * 1000L
        }
        val m = Regex("(?:(\\d+)h)?(?:(\\d+)m(?!s))?(?:([\\d.]+)s)?(?:(\\d+)ms)?").matchEntire(v) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val sec = m.groupValues[3].toDoubleOrNull() ?: 0.0
        val ms = m.groupValues[4].toLongOrNull() ?: 0L
        val total = h * 3_600_000L + min * 60_000L + (sec * 1000).toLong() + ms
        return if (total > 0) total else null
    }

    // ------------------------------------------------------------------------------------------
    // Model catalogs (Free Model Discovery)
    // ------------------------------------------------------------------------------------------

    /** OpenRouter official catalog: pricing + modalities + context per model. */
    suspend fun fetchOpenRouterCatalog(apiKey: String): List<DiscoveredModel> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/models")
            .apply { if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer ${apiKey.trim()}") }
            .addHeader("HTTP-Referer", "https://echopilot.local")
            .addHeader("X-Title", "EchoPilot")
            .get()
            .build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpError(response, raw)
            val data = JSONObject(raw).optJSONArray("data") ?: JSONArray()
            (0 until data.length()).mapNotNull { i ->
                val item = data.optJSONObject(i) ?: return@mapNotNull null
                val id = item.optString("id").trim()
                if (id.isBlank()) return@mapNotNull null
                val pricing = item.optJSONObject("pricing")
                val zero = pricing?.let { p ->
                    val keys = listOf("prompt", "completion", "request", "image")
                    keys.all { k -> (p.optString(k, "0").toDoubleOrNull() ?: 0.0) == 0.0 }
                }
                val arch = item.optJSONObject("architecture")
                val inputs = arch?.optJSONArray("input_modalities")?.toString().orEmpty().lowercase() +
                    arch?.optString("modality").orEmpty().lowercase()
                val params = item.optJSONArray("supported_parameters")?.toString().orEmpty().lowercase()
                val outputs = arch?.optJSONArray("output_modalities")?.toString().orEmpty().lowercase()
                if (outputs.isNotBlank() && "text" !in outputs) return@mapNotNull null
                DiscoveredModel(
                    id = id,
                    displayName = item.optString("name", id),
                    supportsVision = "image" in inputs,
                    supportsReasoning = "reasoning" in params,
                    contextWindow = item.optInt("context_length", 0),
                    maxOutputTokens = item.optJSONObject("top_provider")?.optInt("max_completion_tokens", 0) ?: 0,
                    zeroPricing = zero,
                    pricingInfo = pricing?.let { "prompt ${it.optString("prompt")} / completion ${it.optString("completion")}" }.orEmpty()
                )
            }
        }
    }

    /** OpenRouter key info: limits, remaining credits, free-tier flag. */
    suspend fun fetchOpenRouterKeyInfo(apiKey: String): ProviderKeyInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/key")
            .addHeader("Authorization", "Bearer ${apiKey.trim()}")
            .get()
            .build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpError(response, raw)
            val data = JSONObject(raw).optJSONObject("data") ?: JSONObject()
            val remaining = if (data.isNull("limit_remaining")) null else data.optDouble("limit_remaining")
            val isFree = if (data.has("is_free_tier")) data.optBoolean("is_free_tier") else null
            val rate = data.optJSONObject("rate_limit")
            val summary = buildString {
                append(if (isFree == true) "Free tier" else "Account")
                remaining?.let { append(" • credits left: ${"%.2f".format(it)}") }
                rate?.let { append(" • ${it.optInt("requests")} req/${it.optString("interval")}") }
            }
            ProviderKeyInfo(summary, isFree, remaining)
        }
    }

    /** Google Gemini native catalog (key sent as header, never in the URL). */
    suspend fun fetchGeminiCatalog(apiKey: String): List<DiscoveredModel> = withContext(Dispatchers.IO) {
        val out = mutableListOf<DiscoveredModel>()
        var pageToken = ""
        var pages = 0
        do {
            val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200" +
                if (pageToken.isNotBlank()) "&pageToken=$pageToken" else ""
            val req = Request.Builder().url(url).addHeader("x-goog-api-key", apiKey.trim()).get().build()
            val next = client.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw httpError(response, raw)
                val root = JSONObject(raw)
                val models = root.optJSONArray("models") ?: JSONArray()
                for (i in 0 until models.length()) {
                    val m = models.optJSONObject(i) ?: continue
                    val id = m.optString("name").removePrefix("models/").trim()
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                    if (id.isBlank() || "generateContent" !in methods) continue
                    val lower = id.lowercase()
                    if (listOf("embedding", "aqa", "tts", "imagen", "veo", "image-generation", "native-audio", "live").any { it in lower }) continue
                    out += DiscoveredModel(
                        id = id,
                        displayName = m.optString("displayName", id),
                        supportsVision = "gemini" in lower || "gemma-3" in lower,
                        supportsReasoning = m.optBoolean("thinking", false) || "pro" in lower,
                        contextWindow = m.optInt("inputTokenLimit", 0),
                        maxOutputTokens = m.optInt("outputTokenLimit", 0),
                        zeroPricing = null,
                        pricingInfo = ""
                    )
                }
                root.optString("nextPageToken")
            }
            pageToken = next
            pages++
        } while (pageToken.isNotBlank() && pages < 5)
        out
    }

    /** Generic OpenAI-compatible /models (Groq, xKiro, custom). Pricing only if the gateway exposes it. */
    suspend fun fetchOpenAiCompatibleCatalog(baseUrl: String, apiKey: String): List<DiscoveredModel> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(normalizeModelsUrl(baseUrl))
            .addHeader("Authorization", "Bearer ${apiKey.trim()}")
            .get()
            .build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpError(response, raw)
            val data = JSONObject(raw).optJSONArray("data") ?: JSONArray()
            (0 until data.length()).mapNotNull { i ->
                val item = data.optJSONObject(i) ?: return@mapNotNull null
                val id = item.optString("id").trim()
                if (id.isBlank()) return@mapNotNull null
                val lower = id.lowercase()
                if (listOf("whisper", "embed", "tts", "moderation", "guard", "orpheus", "playai").any { it in lower }) return@mapNotNull null
                if (item.has("active") && !item.optBoolean("active", true)) return@mapNotNull null
                val pricing = item.optJSONObject("pricing")
                val zero = pricing?.let { p ->
                    (p.optString("prompt", "0").toDoubleOrNull() ?: 0.0) == 0.0 &&
                        (p.optString("completion", "0").toDoubleOrNull() ?: 0.0) == 0.0
                }
                DiscoveredModel(
                    id = id,
                    displayName = item.optString("name", id),
                    supportsVision = isLikelyVisionModel(id, item),
                    supportsReasoning = listOf("reason", "think", "r1", "qwq", "gpt-oss", "max").any { it in lower },
                    contextWindow = item.optInt("context_window", item.optInt("context_length", 0)),
                    maxOutputTokens = item.optInt("max_completion_tokens", 0),
                    zeroPricing = zero,
                    pricingInfo = pricing?.toString()?.take(80).orEmpty()
                )
            }
        }
    }

    /** Kept for the legacy "Sync models" button. */
    suspend fun fetchAvailableModels(
        baseUrl: String,
        apiKey: String,
        isOpenRouter: Boolean = false
    ): DiscoveredProviderModels {
        val list = if (isOpenRouter) {
            fetchOpenRouterCatalog(apiKey).filter { it.zeroPricing == true || it.id.endsWith(":free") || it.id == "openrouter/free" }
        } else {
            fetchOpenAiCompatibleCatalog(baseUrl, apiKey)
        }
        return DiscoveredProviderModels(
            textModels = list.map { it.id }.distinct().take(30),
            visionModels = list.filter { it.supportsVision }.map { it.id }.distinct().take(20)
        )
    }

    suspend fun transcribeGroqWhisperWav(
        apiKey: String,
        wavBytes: ByteArray
    ): String = withContext(Dispatchers.IO) {
        val wavMediaType = "audio/wav".toMediaType()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", "whisper-large-v3-turbo")
            .addFormDataPart("response_format", "json")
            .addFormDataPart(
                "file",
                "wake.wav",
                wavBytes.toRequestBody(wavMediaType)
            )
            .build()

        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/audio/transcriptions")
            .addHeader("Authorization", "Bearer ${apiKey.trim()}")
            .post(multipart)
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw httpError(response, raw)
            }
            JSONObject(raw).optString("text").trim()
        }
    }

    private fun isLikelyVisionModel(modelId: String, item: JSONObject): Boolean {
        val lower = modelId.lowercase()
        val arch = item.optJSONObject("architecture")
        val modality = arch?.optString("modality").orEmpty().lowercase()
        val inputMods = arch?.optJSONArray("input_modalities")?.toString().orEmpty().lowercase()
        if ("image" in modality || "image" in inputMods || "multimodal" in modality) return true
        return "vision" in lower || "-vl" in lower || "_vl" in lower || "omni" in lower || "gemini" in lower ||
            "gemma-3" in lower || "llama-4" in lower || "pixtral" in lower || "scout" in lower || "maverick" in lower
    }

    private fun normalizeChatUrl(baseUrl: String): String {
        val url = baseUrl.trim()
        return when {
            url.endsWith("/chat/completions") -> url
            url.endsWith("/") -> "${url}chat/completions"
            else -> "$url/chat/completions"
        }
    }

    private fun normalizeModelsUrl(baseUrl: String): String {
        val url = baseUrl.trim().removeSuffix("/")
        return when {
            url.endsWith("/chat/completions") -> url.removeSuffix("/chat/completions") + "/models"
            url.endsWith("/models") -> url
            else -> "$url/models"
        }
    }

    private fun parseErrorMessage(raw: String): String {
        return try {
            val obj = JSONObject(raw)
            val err = obj.opt("error")
            when (err) {
                is JSONObject -> err.optString("message").ifBlank { err.toString().take(160) }
                is String -> err
                else -> obj.optString("message").ifBlank { raw.take(160) }
            }
        } catch (_: Exception) {
            raw.take(160)
        }
    }
}
