package com.example.ai

import android.app.PendingIntent
import com.example.data.local.ErrorCategory
import kotlinx.coroutines.TimeoutCancellationException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class ClassifiedError(
    val category: ErrorCategory,
    val httpStatus: Int,
    /** Human-readable, secret-free description safe for Reply Logs. */
    val message: String,
    val retryAfterMs: Long = 0L
)

/** Thrown when every candidate was filtered out or failed — the reply stays PENDING. */
class NoEligibleProviderException(val reasons: List<String>, val earliestRetryAt: Long) :
    IllegalStateException("No eligible free provider: ${reasons.joinToString(" | ").take(400)}")

/** Thrown when the device has no network — the reply stays PENDING and is retried on reconnect. */
class NetworkUnavailableException(message: String) : IllegalStateException(message)

/** Raised by the privacy layer before anything leaves the device. */
class PrivacyBlockedException(message: String) : IllegalStateException(message)

/**
 * Maps any exception from the AI / send pipeline to a precise category. The old code logged
 * `e.message` only — exceptions such as PendingIntent.CanceledException have a NULL message, which
 * is exactly why the Reply Logs showed the useless "FAILED — Error (-)".
 */
object ErrorClassifier {
    private val SECRET_PATTERNS = listOf(
        Regex("AIza[0-9A-Za-z_\\-]{20,}"),
        Regex("sk-[0-9A-Za-z_\\-]{12,}"),
        Regex("gsk_[0-9A-Za-z]{12,}"),
        Regex("(?i)bearer\\s+[0-9A-Za-z._\\-]{8,}"),
        Regex("(?i)(api[_-]?key|key)=([0-9A-Za-z._\\-]{8,})")
    )

    /** Removes anything that looks like an API key / token from text destined for logs or UI. */
    fun scrub(text: String): String {
        var out = text
        SECRET_PATTERNS.forEach { r -> out = r.replace(out, "[redacted]") }
        return out
    }

    fun classify(e: Throwable): ClassifiedError {
        val raw = scrub(e.message.orEmpty()).take(220)
        return when (e) {
            is PendingIntent.CanceledException -> ClassifiedError(
                ErrorCategory.REPLY_ACTION_EXPIRED, 0,
                "The app replaced its notification before the reply was sent (reply action expired)."
            )
            is NoEligibleProviderException -> ClassifiedError(
                ErrorCategory.NO_PROVIDER, 0,
                "No free provider is available right now: ${e.reasons.take(4).joinToString("; ")}".take(260),
                retryAfterMs = (e.earliestRetryAt - System.currentTimeMillis()).coerceAtLeast(0L)
            )
            is AllProvidersFailedException -> e.last.copy(
                message = "${e.last.message} — tried: ${scrub(e.trace).take(300)}".take(420),
                retryAfterMs = (e.earliestRetryAt - System.currentTimeMillis()).coerceAtLeast(0L)
            )
            is NetworkUnavailableException -> ClassifiedError(ErrorCategory.NETWORK, 0, raw.ifBlank { "No internet connection." })
            is PrivacyBlockedException -> ClassifiedError(ErrorCategory.PRIVACY_BLOCKED, 0, raw)
            is ProviderHttpException -> classifyHttp(e.httpCode, raw, e.retryAfterMs)
            is TimeoutCancellationException, is SocketTimeoutException, is InterruptedIOException ->
                ClassifiedError(ErrorCategory.TIMEOUT, 0, "The AI provider did not answer in time.")
            is UnknownHostException, is ConnectException ->
                ClassifiedError(ErrorCategory.NETWORK, 0, "Network connection error (${e.javaClass.simpleName}).")
            is SSLException -> ClassifiedError(ErrorCategory.NETWORK, 0, "Secure connection failed (${e.javaClass.simpleName}).")
            is SecurityException -> ClassifiedError(ErrorCategory.MISSING_PERMISSION, 0, raw.ifBlank { "Permission denied by Android." })
            else -> {
                val lower = raw.lowercase()
                when {
                    "quota" in lower || "exhausted" in lower -> ClassifiedError(ErrorCategory.QUOTA_EXHAUSTED, 0, raw)
                    "rate limit" in lower || "429" in lower -> ClassifiedError(ErrorCategory.RATE_LIMITED, 429, raw)
                    "api key" in lower || "unauthorized" in lower || "401" in lower ->
                        ClassifiedError(ErrorCategory.INVALID_API_KEY, 401, raw)
                    else -> ClassifiedError(
                        ErrorCategory.UNKNOWN, 0,
                        "${e.javaClass.simpleName}${if (raw.isNotBlank()) ": $raw" else ""}"
                    )
                }
            }
        }
    }

    fun classifyHttp(code: Int, message: String, retryAfterMs: Long): ClassifiedError {
        val lower = message.lowercase()
        val modelGone = "model" in lower && (
            "not found" in lower || "does not exist" in lower || "decommission" in lower || "deprecated" in lower ||
                "not supported" in lower || "invalid model" in lower || "no endpoints" in lower || "unknown model" in lower
            )
        val category = when {
            code == 401 -> ErrorCategory.INVALID_API_KEY
            code == 403 && modelGone -> ErrorCategory.MODEL_UNAVAILABLE
            code == 403 -> ErrorCategory.INVALID_API_KEY
            code == 404 -> ErrorCategory.MODEL_UNAVAILABLE
            code == 400 && modelGone -> ErrorCategory.MODEL_UNAVAILABLE
            code == 402 -> ErrorCategory.QUOTA_EXHAUSTED
            code == 429 && ("quota" in lower || "exhausted" in lower || "per day" in lower || "daily" in lower ||
                "credits" in lower) -> ErrorCategory.QUOTA_EXHAUSTED
            code == 429 -> ErrorCategory.RATE_LIMITED
            code == 408 || code == 504 -> ErrorCategory.TIMEOUT
            code >= 500 -> ErrorCategory.PROVIDER_ERROR
            else -> ErrorCategory.PROVIDER_ERROR
        }
        return ClassifiedError(category, code, message.ifBlank { "HTTP $code" }, retryAfterMs)
    }
}
