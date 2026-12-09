package com.example.ai

import android.graphics.BitmapFactory
import android.util.Log
import com.example.data.EchoRepository
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.ErrorCategory
import com.example.data.local.ProviderType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

private const val TAG = "AiFallbackEngine"
private const val FIREBASE_TIMEOUT_MS = 35_000L
private const val MAX_ATTEMPTS = 6
private const val MAX_ATTEMPTS_PER_PROVIDER = 3

private val EMERGENCY_KEYWORDS = listOf(
    "emergency", "urgent", "asap", "hospital", "accident", "ambulance",
    "police", "fire", "help me", "joruri", "bipod", "bipode",
    "জরুরি", "বিপদ", "হাসপাতাল", "সাহায্য", "দুর্ঘটনা"
)

enum class TaskModality {
    TEXT,
    VISION
}

data class AiReplyResult(
    val replyText: String,
    val providerName: String,
    val modelUsed: String,
    val fallbackTrace: String,
    val latencyMs: Long,
    val isEmergency: Boolean,
    val modality: TaskModality = TaskModality.TEXT,
    val isSummary: Boolean = false,
    val providerId: Long = 0L
)

/** Every candidate failed. Carries the most relevant error and the full trace for Reply Logs. */
class AllProvidersFailedException(val last: ClassifiedError, val trace: String, val earliestRetryAt: Long) :
    IllegalStateException("${last.category.label}: ${last.message}")

/**
 * Runs AI requests through the [ModelRouter]: verified-free models only (by default), smart model
 * per task (fast / normal / reasoning / vision), API-key rotation, Retry-After aware fallback and
 * circuit breakers. A retry never sends a chat message — only a successful generation is returned.
 */
class AiFallbackEngine(private val repository: EchoRepository) {
    private val openAiClient = OpenAiCompatibleClient()
    val router = ModelRouter(repository, openAiClient)

    fun detectEmergency(text: String): Boolean {
        val lower = text.lowercase()
        return EMERGENCY_KEYWORDS.any { it in lower }
    }

    /**
     * Core routed generation. Throws [NoEligibleProviderException] (nothing usable / all cooling
     * down), [NetworkUnavailableException] or [AllProvidersFailedException].
     */
    suspend fun generateRouted(
        request: RouteRequest,
        systemPrompt: String,
        userPrompt: String,
        images: List<ByteArray> = emptyList(),
        maxTokens: Int = 400,
        temperature: Double = 0.55
    ): AiReplyResult {
        val plan = router.plan(request)
        if (plan.candidates.isEmpty()) {
            throw NoEligibleProviderException(plan.skipped.ifEmpty { listOf("No eligible model") }, plan.earliestRetryAt)
        }
        val trace = mutableListOf<String>()
        if (plan.skipped.isNotEmpty()) trace += "skipped: " + plan.skipped.take(3).joinToString("; ")
        var attempts = 0
        val perProvider = mutableMapOf<Long, Int>()
        var lastError: ClassifiedError? = null
        // Generous output budget: reasoning-capable free models spend tokens "thinking" first.
        val outputBudget = (maxTokens * 4 + 512).coerceAtMost(4096)

        for (candidate in plan.candidates) {
            if (attempts >= MAX_ATTEMPTS) break
            val used = perProvider[candidate.provider.id] ?: 0
            if (used >= MAX_ATTEMPTS_PER_PROVIDER) continue
            val isPremium = candidate.provider.providerType == ProviderType.PREMIUM_PROXY.name
            val keys = when {
                candidate.useFirebase -> listOf("")
                // Premium: short-lived Firebase ID token; the server holds the real provider key.
                isPremium -> listOfNotNull(com.example.premium.PremiumAuth.idToken(repository.applicationContext))
                else -> router.usableKeys(candidate.provider)
            }
            if (keys.isEmpty()) {
                if (isPremium) trace += "${candidate.provider.displayName}: not signed in to Premium — skipped"
                continue
            }
            attempts++
            perProvider[candidate.provider.id] = used + 1

            for ((keyIndex, key) in keys.withIndex()) {
                val start = System.currentTimeMillis()
                try {
                    val text: String
                    val modelUsed: String
                    if (candidate.useFirebase) {
                        text = runFirebaseGemini(candidate.model.modelId, systemPrompt, userPrompt, images, outputBudget, temperature)
                        modelUsed = candidate.model.modelId
                    } else {
                        val res = openAiClient.chatCompletion(
                            baseUrl = candidate.provider.baseUrl,
                            apiKey = key,
                            model = candidate.model.modelId,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            isOpenRouter = candidate.provider.providerType == ProviderType.OPENROUTER.name,
                            temperature = temperature,
                            images = if (request.needsVision) images else emptyList(),
                            maxTokens = outputBudget
                        )
                        text = res.text
                        modelUsed = res.modelUsed
                    }
                    val latency = System.currentTimeMillis() - start
                    router.onSuccess(candidate, latency)
                    val keyTag = if (keys.size > 1) " [Key #${keyIndex + 1}]" else ""
                    trace += "${candidate.provider.displayName} [${if (request.needsVision) "VISION" else request.task.name}:$modelUsed, ${candidate.freeBasis}] -> OK (${latency}ms)"
                    return AiReplyResult(
                        replyText = text,
                        providerName = candidate.provider.displayName + keyTag,
                        modelUsed = modelUsed,
                        fallbackTrace = trace.joinToString(" | "),
                        latencyMs = latency,
                        isEmergency = false,
                        modality = if (request.needsVision) TaskModality.VISION else TaskModality.TEXT,
                        providerId = candidate.provider.id
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val ce = ErrorClassifier.classify(e)
                    lastError = ce
                    router.onFailure(candidate, ce, key)
                    trace += "${candidate.provider.displayName} [${candidate.model.modelId}] -> ${ce.category.name}${if (ce.httpStatus > 0) " ${ce.httpStatus}" else ""}"
                    Log.w(TAG, "Candidate ${candidate.provider.displayName}/${candidate.model.modelId} failed: ${ce.category}")
                    // Key-scoped problems: try the next key of the same provider. Otherwise next candidate.
                    val rotateKey = ce.category == ErrorCategory.INVALID_API_KEY ||
                        ce.category == ErrorCategory.RATE_LIMITED || ce.category == ErrorCategory.QUOTA_EXHAUSTED
                    if (!rotateKey) break
                }
            }
        }
        val last = lastError ?: ClassifiedError(ErrorCategory.NO_PROVIDER, 0, "No candidate could be tried")
        if (last.category == ErrorCategory.NETWORK) {
            throw NetworkUnavailableException("Network connection error — reply kept pending")
        }
        val retryAt = router.plan(request.copy(maxCandidates = 1)).let { p ->
            if (p.candidates.isNotEmpty()) System.currentTimeMillis() + 30_000L else p.earliestRetryAt
        }
        throw AllProvidersFailedException(last, trace.joinToString(" | ").take(900), retryAt)
    }

    private fun normalizeFirebaseModelName(name: String): String {
        val clean = name.trim().lowercase()
        return when {
            clean.contains("3.5-flash-lite") || clean.contains("flash-lite") -> "gemini-3.5-flash-lite"
            clean.contains("3.8-flash") -> "gemini-3.8-flash"
            clean.contains("4-argon") -> "gemini-4-argon"
            clean == "gemini-4-hydrogen" -> "gemini-4-hydrogen"
            else -> "gemini-4-hydrogen"
        }
    }

    private suspend fun runFirebaseGemini(
        modelName: String,
        systemPrompt: String,
        userPrompt: String,
        images: List<ByteArray>,
        maxTokens: Int,
        temperatureValue: Double
    ): String {
        val targetModel = normalizeFirebaseModelName(modelName)
        val bitmaps = images.mapNotNull { BitmapFactory.decodeByteArray(it, 0, it.size) }

        suspend fun attempt(modelId: String, timeoutMs: Long): String? {
            val thinking = if (modelId == "gemini-3.5-flash-lite") ThinkingLevel.MINIMAL else ThinkingLevel.LOW
            val model: GenerativeModel = Firebase.ai.generativeModel(
                modelName = modelId,
                generationConfig = generationConfig {
                    temperature = temperatureValue.toFloat()
                    maxOutputTokens = maxTokens
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = thinking
                    }
                },
                systemInstruction = content { text(systemPrompt) }
            )
            return withTimeout(timeoutMs) {
                if (bitmaps.isNotEmpty()) {
                    model.generateContent(
                        content {
                            bitmaps.forEach { image(it) }
                            text(userPrompt)
                        }
                    ).text
                } else {
                    model.generateContent(userPrompt).text
                }
            }?.trim().orEmpty()
        }

        try {
            val primaryText = try {
                attempt(targetModel, 25_000L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (targetModel != "gemini-3.5-flash-lite") {
                    Log.w(TAG, "Primary Firebase model $targetModel failed, falling back to gemini-3.5-flash-lite: ${e.message}")
                    null
                } else {
                    throw e
                }
            }

            val finalText = if (!primaryText.isNullOrBlank()) {
                primaryText
            } else {
                attempt("gemini-3.5-flash-lite", 30_000L).orEmpty()
            }

            if (finalText.isBlank()) throw ProviderHttpException(502, true, "Empty response from Gemini AI")
            return finalText
        } finally {
            bitmaps.forEach { runCatching { it.recycle() } }
        }
    }

    /** Voice / text assistant for the owner (owner's own data, not a third-party chat). */
    suspend fun generateAssistantResponse(
        userMessage: String,
        extraContext: String = "",
        imageJpegBytes: ByteArray? = null
    ): AiReplyResult {
        val notes = repository.getActiveNotesOnce()
        val notesSummary = if (notes.isEmpty()) "None" else notes.joinToString("\n") { "- ${it.title}: ${it.content}" }
        val systemPrompt = """
            You are JimPilot, a sharp, friendly personal AI co-pilot on the user's Android phone.
            Reply concisely, naturally, and in the exact same language/style the user uses (English, Bengali, or Banglish).
            Spell every word correctly.
            User Notes / Memory:
            $notesSummary
            $extraContext
        """.trimIndent()
        val images = listOfNotNull(imageJpegBytes?.takeIf { it.isNotEmpty() })
        return generateRouted(
            request = RouteRequest(
                task = RouteTask.classify(listOf(userMessage), images.size),
                needsVision = images.isNotEmpty(),
                privateContent = false
            ),
            systemPrompt = systemPrompt,
            userPrompt = userMessage,
            images = images,
            maxTokens = 400
        )
    }

    /** Small helper call (memory fact extraction). Fast lane, private content. */
    suspend fun generateUtility(systemPrompt: String, userPrompt: String): String =
        generateRouted(
            request = RouteRequest(task = RouteTask.FAST, needsVision = false, privateContent = true, maxCandidates = 4),
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            maxTokens = 120,
            temperature = 0.1
        ).replyText

    /**
     * "Sync models" button: refreshes the official catalog and stores the verified-free text and
     * vision model lists on the provider (shown in the provider card).
     */
    suspend fun syncProviderModels(provider: AiProviderConfigEntity): Result<DiscoveredProviderModels> {
        if (provider.providerType == ProviderType.PREMIUM_PROXY.name) {
            // Premium model lists are defined by the administrator on the server.
            val st = com.example.premium.PremiumSync.sync(repository.applicationContext)
            if (st.error.isNotBlank()) return Result.failure(IllegalStateException(st.error))
            val latest = repository.getProvidersOnce().firstOrNull { it.displayName == provider.displayName }
                ?: return Result.failure(IllegalStateException("This premium provider is no longer included in your plan."))
            return Result.success(DiscoveredProviderModels(textModels = latest.textModelsList(), visionModels = latest.visionModelsList()))
        }
        if (provider.allConfiguredKeys().isEmpty() && provider.providerType != ProviderType.OPENROUTER.name) {
            return Result.failure(IllegalStateException("Add at least 1 API key first to sync models."))
        }
        val refreshed = router.refreshCatalog(provider, force = true)
        if (refreshed.isFailure) return Result.failure(refreshed.exceptionOrNull() ?: IllegalStateException("Sync failed"))
        val catalog = repository.getCatalogForProvider(provider.id)
            .filter { it.health != "UNAVAILABLE" }
        val latest = repository.getProvidersOnce().firstOrNull { it.id == provider.id } ?: provider
        val free = catalog.filter { ModelRouter.zeroCostBasis(latest, it) != null }
        val text = free.map { it.modelId }.distinct()
        val vision = free.filter { it.supportsVision }.map { it.modelId }.distinct()
        if (text.isNotEmpty()) {
            repository.updateProvider(
                latest.copy(
                    selectedModel = if (latest.selectedModel in text) latest.selectedModel else text.first(),
                    freeModelsCsv = text.take(30).joinToString(","),
                    visionModelsCsv = vision.take(20).joinToString(","),
                    lastStatus = "READY",
                    lastError = ""
                )
            )
        }
        return Result.success(DiscoveredProviderModels(textModels = text, visionModels = vision))
    }

    suspend fun testProviderConnection(provider: AiProviderConfigEntity): Result<AiReplyResult> {
        return try {
            val isAdmin = repository.getSettingsOnce().isAdminMode
            val firebaseDirect = isAdmin && provider.providerType == ProviderType.GEMINI_FIREBASE.name &&
                provider.allConfiguredKeys().isEmpty()
            val premium = provider.providerType == ProviderType.PREMIUM_PROXY.name
            if (!firebaseDirect && !premium && provider.allConfiguredKeys().isEmpty()) {
                return Result.failure(IllegalStateException("Add at least 1 API key first to test ${provider.displayName}."))
            }
            runCatching { router.refreshCatalog(provider, force = true) }
            val res = generateRouted(
                request = RouteRequest(RouteTask.FAST, needsVision = false, privateContent = false, onlyProviderId = provider.id, maxCandidates = 3),
                systemPrompt = "You are a connectivity test responder.",
                userPrompt = "Reply with only: OK",
                maxTokens = 20,
                temperature = 0.0
            )
            Result.success(res)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val ce = ErrorClassifier.classify(e)
            Result.failure(IllegalStateException("${ce.category.label}: ${ce.message}"))
        }
    }
}
