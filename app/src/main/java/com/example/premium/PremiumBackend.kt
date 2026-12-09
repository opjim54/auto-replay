package com.example.premium

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.BuildConfig
import com.example.backup.DriveAuth
import com.example.backup.await
import com.example.data.EchoRepository
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val TAG = "PremiumBackend"

/** Walks ContextWrappers up to the hosting Activity (needed for Credential Manager UI). */
tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

class PremiumSignInCancelled : Exception("Google sign-in was cancelled")
class PremiumBackendException(val code: String, message: String) : IOException(message)

/**
 * Identity for the secure backend: a Firebase Auth account signed in with Google. The app only ever
 * holds short-lived Firebase ID tokens — never a provider API key.
 */
object PremiumAuth {
    private fun auth(context: Context): FirebaseAuth {
        if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context)
        return FirebaseAuth.getInstance()
    }

    fun currentEmail(context: Context): String? = runCatching { auth(context).currentUser?.email }.getOrNull()

    fun isSignedIn(context: Context): Boolean = runCatching { auth(context).currentUser != null }.getOrDefault(false)

    /** Interactive Google sign-in (Credential Manager) → Firebase Auth. Needs an Activity context. */
    suspend fun signInWithGoogle(context: Context): String {
        val activity = context.findHostActivity() ?: throw IllegalStateException("Sign-in needs a visible screen")
        val webClientId = DriveAuth.resolveWebClientId(activity)
        if (webClientId.isBlank()) throw IllegalStateException("default_web_client_id missing — check google-services.json")
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()
        val response = try {
            CredentialManager.create(activity).getCredential(activity, request)
        } catch (e: GetCredentialCancellationException) {
            throw PremiumSignInCancelled()
        }
        val cred = response.credential
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Unexpected credential type")
        }
        val google = GoogleIdTokenCredential.createFrom(cred.data)
        val result = auth(activity).signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).await()
        return result.user?.email ?: google.id
    }

    /** Fresh-enough ID token (Firebase refreshes it automatically ~5 min before expiry). */
    suspend fun idToken(context: Context, forceRefresh: Boolean = false): String? = runCatching {
        auth(context).currentUser?.getIdToken(forceRefresh)?.await()?.token
    }.getOrNull()

    fun signOut(context: Context) {
        runCatching { auth(context).signOut() }
    }
}

/** Minimal client for the Firebase callable protocol (POST {"data":…} → {"result":…}) over OkHttp. */
object PremiumBackend {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    suspend fun baseUrl(context: Context): String {
        val override = runCatching { EchoRepository.getInstance(context).getSettingsOnce().premiumBackendUrl }.getOrDefault("")
        return override.ifBlank { BuildConfig.PREMIUM_BACKEND_URL }.trimEnd('/')
    }

    suspend fun proxyChatUrl(context: Context, providerId: String): String =
        "${baseUrl(context)}/aiProxy/v1/p/$providerId/chat/completions"

    private suspend fun appCheckToken(): String? = runCatching {
        FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token
    }.getOrNull()

    /** Calls a callable function; returns its `result` object. Throws [PremiumBackendException]. */
    suspend fun call(context: Context, function: String, data: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val token = PremiumAuth.idToken(context) ?: throw PremiumBackendException("unauthenticated", "Sign in with Google first")
        val url = "${baseUrl(context)}/$function"
        val builder = Request.Builder()
            .url(url)
            .post(JSONObject().put("data", data).toString().toRequestBody(JSON_TYPE))
            .addHeader("Authorization", "Bearer $token")
        appCheckToken()?.let { builder.addHeader("X-Firebase-AppCheck", it) }
        http.newCall(builder.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            val err = json?.optJSONObject("error")
            if (!r.isSuccessful || err != null) {
                val status = err?.optString("status").orEmpty().ifBlank { "HTTP_${r.code}" }
                val message = err?.optString("message").orEmpty().ifBlank { "Server error (${r.code})" }
                Log.w(TAG, "$function failed: $status")
                throw PremiumBackendException(status, message)
            }
            when (val res = json?.opt("result")) {
                is JSONObject -> res
                is JSONArray -> JSONObject().put("items", res)
                else -> JSONObject()
            }
        }
    }

    /** Admin actions (server checks the `admin` custom claim on every call). */
    suspend fun admin(context: Context, action: String, payload: JSONObject = JSONObject()): Any? {
        val res = call(context, "adminApi", JSONObject().put("action", action).put("payload", payload))
        return res.opt("result")
    }
}
