package com.example.premium

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.EchoRepository
import com.example.service.BroadcastNotificationBanner
import com.example.service.PushNotificationDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

private const val TAG = "PremiumSync"

/** What the Premium Access card shows (all values come from the server). */
data class PremiumState(
    val signedIn: Boolean = false,
    val email: String = "",
    val badge: String = "FREE",
    val status: String = "",
    val isAdmin: Boolean = false,
    val providers: List<String> = emptyList(),
    val dailyLimit: Int = 0,
    val usedToday: Int = 0,
    val expiresAt: Long = 0L,
    val syncedAt: Long = 0L,
    val error: String = ""
) {
    val isPremium: Boolean get() = badge == "PREMIUM"
}

/**
 * Keeps the device in step with the server-side entitlement:
 *  - premium routing entries (no keys) are created/updated/removed to match exactly what the
 *    account is entitled to — revocation on the server removes them on the next sync;
 *  - the Premium badge and the server-verified admin flag are cached for display only;
 *  - admin cloud broadcasts are delivered once.
 */
object PremiumSync {
    private val lock = Mutex()
    private val _state = MutableStateFlow(PremiumState())
    val state: StateFlow<PremiumState> = _state

    suspend fun syncQuietly(context: Context) {
        if (!PremiumAuth.isSignedIn(context)) {
            _state.value = PremiumState()
            return
        }
        runCatching { sync(context) }.onFailure { Log.w(TAG, "Background premium sync failed: ${it.message}") }
    }

    suspend fun sync(context: Context): PremiumState = lock.withLock {
        val appCtx = context.applicationContext
        val repo = EchoRepository.getInstance(appCtx)
        if (!PremiumAuth.isSignedIn(appCtx)) {
            repo.removePremiumProviders()
            repo.preferences.clearPremiumState()
            return@withLock PremiumState().also { _state.value = it }
        }
        val res = try {
            PremiumBackend.call(appCtx, "getEntitlement", JSONObject().put("appVersion", BuildConfig.VERSION_NAME))
        } catch (e: PremiumBackendException) {
            val failed = _state.value.copy(signedIn = true, email = PremiumAuth.currentEmail(appCtx).orEmpty(), error = e.message.orEmpty())
            _state.value = failed
            return@withLock failed
        }
        val badge = res.optString("badge", "FREE")
        val isAdmin = res.optBoolean("isAdmin", false)
        val ent = res.optJSONObject("entitlement")
        val providersJson = res.optJSONArray("providers")
        val specs = mutableListOf<EchoRepository.PremiumProviderSpec>()
        if (badge == "PREMIUM" && providersJson != null) {
            for (i in 0 until providersJson.length()) {
                val p = providersJson.getJSONObject(i)
                if (!p.optBoolean("enabled")) continue
                val id = p.optString("id")
                specs += EchoRepository.PremiumProviderSpec(
                    providerId = id,
                    displayName = p.optString("displayName", id),
                    proxyUrl = PremiumBackend.proxyChatUrl(appCtx, id),
                    models = p.optJSONArray("models").strings(),
                    visionModels = p.optJSONArray("visionModels").strings(),
                    defaultModel = p.optString("defaultModel"),
                    priority = p.optInt("priority", 1)
                )
            }
        }
        repo.syncPremiumProviders(specs)
        val email = res.optString("email").ifBlank { PremiumAuth.currentEmail(appCtx).orEmpty() }
        repo.preferences.setPremiumState(
            badge = badge == "PREMIUM",
            email = email,
            status = if (badge == "PREMIUM") "Premium active • ${specs.size} provider(s)" else "Signed in • no premium entitlement",
            cloudAdmin = isAdmin
        )
        deliverBroadcasts(appCtx, repo, res)
        val usage = res.optJSONObject("usageToday")
        PremiumState(
            signedIn = true,
            email = email,
            badge = badge,
            status = res.optString("status"),
            isAdmin = isAdmin,
            providers = specs.map { it.displayName },
            dailyLimit = ent?.optInt("dailyRequestLimit") ?: 0,
            usedToday = usage?.optInt("requests") ?: 0,
            expiresAt = ent?.optLong("expiresAt") ?: 0L,
            syncedAt = System.currentTimeMillis()
        ).also { _state.value = it }
    }

    /** Redeems an access key on the server, then re-syncs. Returns the server's message. */
    suspend fun redeem(context: Context, key: String): Pair<Boolean, String> {
        val clean = key.trim()
        if (clean.isEmpty()) return false to "Enter an access key."
        val res = PremiumBackend.call(context, "redeemAccessKey", JSONObject().put("key", clean))
        val ok = res.optBoolean("ok")
        val message = res.optString("message").ifBlank { if (ok) "Premium access activated." else "Access key rejected." }
        if (ok) sync(context)
        return ok to message
    }

    suspend fun signOut(context: Context) {
        PremiumAuth.signOut(context)
        val repo = EchoRepository.getInstance(context.applicationContext)
        repo.removePremiumProviders()
        repo.preferences.clearPremiumState()
        _state.value = PremiumState()
    }

    private suspend fun deliverBroadcasts(context: Context, repo: EchoRepository, res: JSONObject) {
        val arr = res.optJSONArray("broadcasts") ?: return
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            val sentAt = b.optLong("sentAt")
            val expiresAt = b.optLong("expiresAt")
            val isNew = repo.importCloudBroadcast(b.optString("id"), b.optString("title"), b.optString("body"), b.optString("url"), sentAt, expiresAt)
            if (isNew) {
                PushNotificationDispatcher.showCloudBroadcast(
                    context,
                    BroadcastNotificationBanner(
                        id = -((b.optString("id").hashCode().toLong() and 0x7fffffffL) + 1L),
                        title = b.optString("title"),
                        body = b.optString("body"),
                        url = b.optString("url"),
                        audioRouteLabel = "Cloud",
                        timestampMs = sentAt,
                        expiresAtMs = expiresAt
                    )
                )
            }
        }
    }

    private fun org.json.JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
}
