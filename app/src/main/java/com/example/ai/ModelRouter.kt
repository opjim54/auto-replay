package com.example.ai

import android.util.Log
import com.example.data.EchoRepository
import com.example.data.local.AiProviderConfigEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ErrorCategory
import com.example.data.local.ModelCatalogEntity
import com.example.data.local.ProviderType
import com.example.engine.ChatIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.pow

private const val TAG = "ModelRouter"
private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L
private const val MODEL_GONE_COOLDOWN_MS = 12 * 60 * 60 * 1000L
private const val CIRCUIT_OPEN_MS = 2 * 60 * 1000L
private const val CIRCUIT_THRESHOLD = 3

/** Separate routing lanes (section 10 A–F). */
enum class RouteTask { FAST, NORMAL, REASONING, VISION;

    companion object {
        fun classify(texts: List<String>, imageCount: Int): RouteTask {
            if (imageCount > 0) return VISION
            val joined = texts.joinToString(" ")
            val words = joined.split(Regex("\\s+")).count { it.isNotBlank() }
            val questions = joined.count { it == '?' }
            val complexCues = listOf("keno", "why", "how", "explain", "bujhao", "ki korbo", "advice", "compare", "difference", "কেন", "কিভাবে")
            return when {
                words <= 8 && questions <= 1 -> FAST
                words >= 60 || questions >= 3 || complexCues.any { joined.lowercase().contains(it) } -> REASONING
                else -> NORMAL
            }
        }
    }
}

data class RouteRequest(
    val task: RouteTask,
    val needsVision: Boolean,
    /** Private chat content (auto-replies). Owner's own assistant queries are not private. */
    val privateContent: Boolean,
    val onlyProviderId: Long? = null,
    val maxCandidates: Int = 8
)

data class RouteCandidate(
    val provider: AiProviderConfigEntity,
    val model: ModelCatalogEntity,
    val score: Double,
    val useFirebase: Boolean,
    val freeBasis: String
)

data class RoutePlan(val candidates: List<RouteCandidate>, val skipped: List<String>, val earliestRetryAt: Long)

/**
 * Free Model Discovery & Routing Engine.
 *  - Discovers models from each provider's official catalog (never only a hardcoded list).
 *  - Strict FREE-ONLY by default: a model is used only when zero cost is verifiable
 *    (catalog pricing = 0, an official ":free" variant, or a key the user confirmed is on a
 *    no-billing free plan — such keys physically cannot be charged; they get 429 instead).
 *  - Per-model health, Retry-After aware cooldowns, exponential backoff and circuit breakers.
 *  - Privacy-aware: never routes private chats/images to providers the user didn't allow.
 */
class ModelRouter(
    private val repository: EchoRepository,
    private val client: OpenAiCompatibleClient
) {
    private val discoveryLocks = ConcurrentHashMap<Long, Mutex>()

    companion object {
        /** Premium providers authenticate with a fresh Firebase ID token resolved at call time. */
        const val PREMIUM_SESSION_PLACEHOLDER = "premium-session"

        /** Keys that returned 401/403 in this process (hashed — never stored in plaintext). */
        private val badKeyHashes: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun keyHash(key: String): String = ChatIdentity.sha1("k:" + key.trim())

        /**
         * Zero-cost verification. Returns the basis string or null when the model may cost money.
         */
        fun zeroCostBasis(provider: AiProviderConfigEntity, model: ModelCatalogEntity, firebaseAdmin: Boolean = false): String? {
            if (firebaseAdmin || provider.providerType == ProviderType.GEMINI_FIREBASE.name) return "FIREBASE_AI_LOGIC"
            // Admin-paid models the server explicitly entitles this account to (checked server-side per request).
            if (provider.providerType == ProviderType.PREMIUM_PROXY.name) return "PREMIUM_ENTITLEMENT"
            val id = model.modelId.lowercase()
            val isOpenRouter = provider.providerType == ProviderType.OPENROUTER.name
            return when {
                model.freeBasis == "CATALOG_PRICING" -> "CATALOG_PRICING"
                (id.endsWith(":free") || id == "openrouter/free") &&
                    (isOpenRouter || provider.providerType == ProviderType.KIRO.name) -> "FREE_SUFFIX"
                !isOpenRouter && provider.freeTierConfirmed -> "USER_CONFIRMED_FREE_TIER"
                else -> null
            }
        }

        fun qualityScore(id: String, reasoning: Boolean, context: Int): Double {
            val l = id.lowercase()
            var q = when {
                listOf("max", "-pro", "pro-", "super", "large", "70b", "120b", "235b", "405b", "ultra").any { it in l } -> 0.9
                listOf("lite", "mini", "nano", "8b", "small", "instant", "9b", "4b", "1b", "3b").any { it in l } -> 0.45
                listOf("flash", "27b", "30b", "32b", "plus", "medium", "scout", "omni", "vl").any { it in l } -> 0.7
                else -> 0.6
            }
            if (reasoning) q += 0.08
            if (context >= 128_000) q += 0.04
            return q.coerceAtMost(1.0)
        }

        fun speedScore(id: String, avgLatencyMs: Long): Double {
            if (avgLatencyMs > 0) return (1.0 - avgLatencyMs / 9000.0).coerceIn(0.05, 1.0)
            val l = id.lowercase()
            return when {
                listOf("lite", "flash", "instant", "nano", "mini", "8b", "small", "turbo").any { it in l } -> 0.85
                listOf("max", "pro", "large", "reasoning", "thinking", "120b", "235b").any { it in l } -> 0.4
                else -> 0.6
            }
        }
    }

    fun isKeyBad(key: String): Boolean = keyHash(key) in badKeyHashes

    fun usableKeys(provider: AiProviderConfigEntity): List<String> =
        if (provider.providerType == ProviderType.PREMIUM_PROXY.name) listOf(PREMIUM_SESSION_PLACEHOLDER)
        else provider.allConfiguredKeys().filter { !isKeyBad(it) }

    private fun isFirebaseAdmin(provider: AiProviderConfigEntity, settings: EchoSettings): Boolean =
        provider.providerType == ProviderType.GEMINI_FIREBASE.name

    // ------------------------------------------------------------------------------------------
    // Discovery
    // ------------------------------------------------------------------------------------------

    suspend fun refreshAll(force: Boolean): Map<String, String> {
        val out = linkedMapOf<String, String>()
        repository.getProvidersOnce().filter { it.isEnabled }.forEach { p ->
            val res = refreshCatalog(p, force)
            out[p.displayName] = res.fold({ "$it models" }, { "failed: ${ErrorClassifier.classify(it).message}" })
        }
        repository.setLastModelDiscoveryAt(System.currentTimeMillis())
        return out
    }

    /** Pulls the provider's official model list and merges it into the local catalog. */
    suspend fun refreshCatalog(provider: AiProviderConfigEntity, force: Boolean): Result<Int> {
        val lock = discoveryLocks.getOrPut(provider.id) { Mutex() }
        return lock.withLock {
            val existing = repository.getCatalogForProvider(provider.id)
            // Premium catalogs come from the server entitlement (PremiumSync), never from a provider listing.
            if (provider.providerType == ProviderType.PREMIUM_PROXY.name) return@withLock Result.success(existing.size)
            val fresh = existing.any { it.source == "DISCOVERED" && System.currentTimeMillis() - it.lastCheckedAt < CATALOG_TTL_MS }
            if (!force && fresh) return@withLock Result.success(existing.size)

            val keys = usableKeys(provider)
            val key = keys.firstOrNull().orEmpty()
            val now = System.currentTimeMillis()
            val listing: Result<List<DiscoveredModel>> = try {
                Result.success(
                    when (provider.providerType) {
                        ProviderType.OPENROUTER.name -> client.fetchOpenRouterCatalog(key)
                        ProviderType.GEMINI_FIREBASE.name ->
                            if (key.isBlank()) {
                                listOf(
                                    DiscoveredModel("gemini-4-hydrogen", "Gemini 4 Hydrogen (Default)", supportsVision = true, supportsReasoning = true, contextWindow = 1_000_000, maxOutputTokens = 8192, zeroPricing = true, pricingInfo = "Firebase AI Logic"),
                                    DiscoveredModel("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite (Fast)", supportsVision = true, supportsReasoning = false, contextWindow = 1_000_000, maxOutputTokens = 8192, zeroPricing = true, pricingInfo = "Firebase AI Logic"),
                                    DiscoveredModel("gemini-3.8-flash", "Gemini 3.8 Flash", supportsVision = true, supportsReasoning = true, contextWindow = 1_000_000, maxOutputTokens = 8192, zeroPricing = true, pricingInfo = "Firebase AI Logic")
                                )
                            } else client.fetchGeminiCatalog(key)
                        else -> if (key.isBlank()) throw IllegalStateException("No API key to list models")
                        else client.fetchOpenAiCompatibleCatalog(provider.baseUrl, key)
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

            if (provider.providerType == ProviderType.OPENROUTER.name && key.isNotBlank()) {
                runCatching { client.fetchOpenRouterKeyInfo(key) }.getOrNull()?.let { info ->
                    repository.updateProviderRouting(provider.id, quotaInfo = info.summary)
                }
            }

            val byId = existing.associateBy { it.modelId }
            val configuredText = provider.textModelsList()
            val configuredVision = provider.visionModelsList().toSet()
            val configured = (configuredText + configuredVision).distinct()

            val discovered = listing.getOrNull()
            if (discovered != null) {
                val relevant = if (provider.providerType == ProviderType.OPENROUTER.name) {
                    // 300+ paid models exist — keep zero-priced ones + anything the user configured.
                    discovered.filter { it.zeroPricing == true || it.id.endsWith(":free") || it.id in configured || it.id == "openrouter/free" }
                } else discovered
                val listedIds = relevant.map { it.id }.toSet()
                relevant.forEach { d ->
                    val prev = byId[d.id]
                    val basis = when (d.zeroPricing) {
                        true -> "CATALOG_PRICING"
                        false -> "PAID"
                        null -> "NOT_VERIFIED"
                    }
                    val entity = ModelCatalogEntity(
                        id = prev?.id ?: 0,
                        providerId = provider.id,
                        modelId = d.id,
                        displayName = d.displayName.take(80),
                        freeBasis = basis,
                        isFree = false,
                        supportsVision = d.supportsVision || d.id in configuredVision,
                        supportsReasoning = d.supportsReasoning,
                        contextWindow = d.contextWindow,
                        maxOutputTokens = d.maxOutputTokens,
                        health = if (prev == null || prev.health == "UNAVAILABLE") "UNTESTED" else prev.health,
                        avgLatencyMs = prev?.avgLatencyMs ?: 0L,
                        successCount = prev?.successCount ?: 0,
                        failureCount = prev?.failureCount ?: 0,
                        consecutiveFailures = if (prev?.health == "UNAVAILABLE") 0 else prev?.consecutiveFailures ?: 0,
                        cooldownUntil = if (prev?.health == "UNAVAILABLE") 0L else prev?.cooldownUntil ?: 0L,
                        lastError = if (prev?.health == "UNAVAILABLE") "" else prev?.lastError.orEmpty(),
                        lastCheckedAt = now,
                        pricingInfo = d.pricingInfo.take(120),
                        source = "DISCOVERED"
                    )
                    repository.upsertCatalog(entity.copy(isFree = zeroCostBasis(provider, entity) != null))
                }
                // Configured candidates that the provider no longer lists are deprecated/unavailable.
                configured.filter { it !in listedIds }.forEach { id ->
                    val prev = byId[id]
                    repository.upsertCatalog(
                        (prev ?: ModelCatalogEntity(providerId = provider.id, modelId = id)).copy(
                            health = "UNAVAILABLE",
                            lastError = "Not listed in ${provider.displayName}'s model catalog",
                            cooldownUntil = now + CATALOG_TTL_MS,
                            lastCheckedAt = now,
                            source = "CONFIGURED",
                            supportsVision = id in configuredVision
                        )
                    )
                }
                repository.deleteStaleDiscovered(provider.id, now)
                Result.success(relevant.size)
            } else {
                // No catalog endpoint (or no key yet): fall back to configured candidates, still verified at call time.
                configured.forEach { id ->
                    val prev = byId[id]
                    val base = prev ?: ModelCatalogEntity(providerId = provider.id, modelId = id, displayName = id)
                    val updated = base.copy(
                        supportsVision = base.supportsVision || id in configuredVision,
                        source = if (prev?.source == "DISCOVERED") "DISCOVERED" else "CONFIGURED"
                    )
                    repository.upsertCatalog(updated.copy(isFree = zeroCostBasis(provider, updated) != null))
                }
                val err = listing.exceptionOrNull()
                Log.w(TAG, "Catalog listing unavailable for ${provider.displayName}: ${err?.javaClass?.simpleName}")
                if (configured.isNotEmpty()) Result.success(configured.size)
                else Result.failure(err ?: IllegalStateException("No models"))
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Planning
    // ------------------------------------------------------------------------------------------

    suspend fun plan(req: RouteRequest): RoutePlan {
        val settings = repository.getSettingsOnce()
        val now = System.currentTimeMillis()
        val paidAllowed = settings.allowPaidModels && !settings.freeModelsOnly
        val skipped = mutableListOf<String>()
        var earliest = Long.MAX_VALUE
        val candidates = mutableListOf<RouteCandidate>()

        val providers = repository.getProvidersOnce()
            .filter { it.isEnabled && (req.onlyProviderId == null || it.id == req.onlyProviderId) }
            .sortedBy { it.priorityOrder }
        if (providers.isEmpty()) {
            return RoutePlan(emptyList(), listOf("No AI provider is enabled — add an API key in Control → AI Engine"), 0L)
        }

        for (p in providers) {
            val firebase = isFirebaseAdmin(p, settings)
            if (!firebase && usableKeys(p).isEmpty()) {
                skipped += "${p.displayName}: ${if (p.allConfiguredKeys().isEmpty()) "no API key" else "API key rejected (401/403)"}"
                continue
            }
            if (p.lastStatus == "INVALID_KEY" && !firebase) {
                skipped += "${p.displayName}: invalid API key"
                continue
            }
            if (p.cooldownUntil > now) {
                skipped += "${p.displayName}: cooling down (rate limit/quota)"
                earliest = min(earliest, p.cooldownUntil)
                continue
            }
            if (req.privateContent) {
                if (!p.allowPrivateData) {
                    skipped += "${p.displayName}: private chats not allowed (Privacy Controls)"
                    continue
                }
                if (settings.privacyFirstMode && p.prohibitsPersonalData) {
                    skipped += "${p.displayName}: excluded by Privacy-First mode"
                    continue
                }
            }
            if (req.needsVision && !p.allowImages) {
                skipped += "${p.displayName}: images not allowed for this provider"
                continue
            }

            var models = repository.getCatalogForProvider(p.id)
            if (models.isEmpty() || models.none { it.source == "DISCOVERED" && now - it.lastCheckedAt < CATALOG_TTL_MS }) {
                withTimeoutOrNull(9_000L) { refreshCatalog(p, force = false) }
                models = repository.getCatalogForProvider(p.id)
            }
            var providerHadModel = false
            for (m in models) {
                if (req.needsVision && !m.supportsVision) continue
                if (m.cooldownUntil > now) {
                    earliest = min(earliest, m.cooldownUntil)
                    continue
                }
                val basis = zeroCostBasis(p, m, firebase)
                if (basis == null && !paidAllowed) continue
                providerHadModel = true
                candidates += RouteCandidate(p, m, score(req, settings, p, m), firebase, basis ?: "PAID_ALLOWED")
            }
            if (!providerHadModel) {
                skipped += when {
                    req.needsVision -> "${p.displayName}: no verified-free vision model available"
                    else -> "${p.displayName}: no verified-free model available (confirm free-tier key or refresh models)"
                }
            }
        }

        val ordered = candidates.sortedByDescending { it.score }.take(req.maxCandidates)
        return RoutePlan(ordered, skipped, if (earliest == Long.MAX_VALUE) 0L else earliest)
    }

    private fun score(req: RouteRequest, settings: EchoSettings, p: AiProviderConfigEntity, m: ModelCatalogEntity): Double {
        var wq = when (req.task) {
            RouteTask.FAST -> 0.25
            RouteTask.NORMAL -> 0.45
            RouteTask.REASONING -> 0.65
            RouteTask.VISION -> 0.5
        }
        var ws = when (req.task) {
            RouteTask.FAST -> 0.6
            RouteTask.NORMAL -> 0.45
            RouteTask.REASONING -> 0.2
            RouteTask.VISION -> 0.35
        }
        when (settings.modelPriorityMode) {
            "QUALITY_FIRST" -> { wq += 0.25; ws -= 0.1 }
            "SPEED_FIRST" -> { ws += 0.25; wq -= 0.1 }
        }
        val q = qualityScore(m.modelId, m.supportsReasoning, m.contextWindow)
        val s = speedScore(m.modelId, m.avgLatencyMs)
        val total = (m.successCount + m.failureCount).coerceAtLeast(0)
        val reliability = if (total == 0) 0.6 else m.successCount.toDouble() / total
        val priorityBonus = (6 - p.priorityOrder).coerceIn(0, 5) * 0.06
        val selectedBonus = if (m.modelId == p.selectedModel) 0.05 else 0.0
        val healthPenalty = m.consecutiveFailures * 0.12 + if (m.health == "ERROR") 0.1 else 0.0
        return q * wq + s * ws + reliability * 0.15 + priorityBonus + selectedBonus - healthPenalty
    }

    // ------------------------------------------------------------------------------------------
    // Feedback
    // ------------------------------------------------------------------------------------------

    suspend fun onSuccess(c: RouteCandidate, latencyMs: Long) {
        val m = repository.getCatalogEntry(c.provider.id, c.model.modelId) ?: c.model
        val avg = if (m.avgLatencyMs <= 0) latencyMs else (m.avgLatencyMs * 0.7 + latencyMs * 0.3).toLong()
        repository.upsertCatalog(
            m.copy(
                health = "OK",
                successCount = m.successCount + 1,
                consecutiveFailures = 0,
                cooldownUntil = 0L,
                avgLatencyMs = avg,
                lastError = "",
                lastCheckedAt = System.currentTimeMillis()
            )
        )
        repository.updateProviderTelemetry(c.provider.id, "ACTIVE", "", latencyMs)
        repository.updateActiveTelemetry(c.provider.displayName, c.model.modelId)
    }

    suspend fun onFailure(c: RouteCandidate, error: ClassifiedError, key: String) {
        val now = System.currentTimeMillis()
        val m = repository.getCatalogEntry(c.provider.id, c.model.modelId) ?: c.model
        val failures = m.consecutiveFailures + 1
        when (error.category) {
            ErrorCategory.INVALID_API_KEY -> {
                if (key.isNotBlank()) badKeyHashes += keyHash(key)
                if (usableKeys(c.provider).isEmpty()) {
                    repository.updateProviderTelemetry(c.provider.id, "INVALID_KEY", error.message.take(120), 0L)
                }
            }
            ErrorCategory.MODEL_UNAVAILABLE -> repository.upsertCatalog(
                m.copy(health = "UNAVAILABLE", cooldownUntil = now + MODEL_GONE_COOLDOWN_MS, lastError = error.message.take(160),
                    failureCount = m.failureCount + 1, lastCheckedAt = now)
            )
            ErrorCategory.QUOTA_EXHAUSTED -> {
                val wait = error.retryAfterMs.takeIf { it > 0 } ?: 60 * 60 * 1000L
                if (c.provider.providerType == ProviderType.OPENROUTER.name || error.httpStatus == 402) {
                    repository.updateProviderRouting(c.provider.id, cooldownUntil = now + wait)
                    repository.updateProviderTelemetry(c.provider.id, "RATE_LIMITED", "Quota exhausted", 0L)
                } else {
                    repository.upsertCatalog(
                        m.copy(health = "QUOTA_EXHAUSTED", cooldownUntil = now + wait, lastError = error.message.take(160),
                            failureCount = m.failureCount + 1, lastCheckedAt = now)
                    )
                }
            }
            ErrorCategory.RATE_LIMITED -> {
                val backoff = error.retryAfterMs.takeIf { it > 0 }
                    ?: min(10 * 60_000L, (20_000L * 2.0.pow((failures - 1).coerceAtMost(5))).toLong())
                repository.upsertCatalog(
                    m.copy(health = "RATE_LIMITED", cooldownUntil = now + backoff, consecutiveFailures = failures,
                        failureCount = m.failureCount + 1, lastError = error.message.take(160), lastCheckedAt = now)
                )
                repository.updateProviderTelemetry(c.provider.id, "RATE_LIMITED", error.message.take(120), 0L)
            }
            ErrorCategory.NETWORK -> Unit // device problem, not the model's fault
            else -> {
                val open = failures >= CIRCUIT_THRESHOLD
                if (!c.useFirebase && error.httpStatus == 400 && c.model.supportsVision) {
                    // Most common 400 on a vision call: the endpoint doesn't really accept images.
                    repository.upsertCatalog(m.copy(supportsVision = false, lastError = error.message.take(160), lastCheckedAt = now))
                } else {
                    repository.upsertCatalog(
                        m.copy(health = "ERROR", consecutiveFailures = failures, failureCount = m.failureCount + 1,
                            cooldownUntil = if (open) now + CIRCUIT_OPEN_MS else m.cooldownUntil,
                            lastError = error.message.take(160), lastCheckedAt = now)
                    )
                }
                repository.updateProviderTelemetry(c.provider.id, "ERROR", error.message.take(120), 0L)
            }
        }
    }
}
