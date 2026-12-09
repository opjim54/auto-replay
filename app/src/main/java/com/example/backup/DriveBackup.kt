package com.example.backup

import android.accounts.Account
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.EchoRepository
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val DRIVE_TAG = "DriveBackupAuth"

class DriveAuthCancelledException(message: String = "Google Drive sign-in cancelled") : Exception(message)

/** Google Sign-In / authorization for Drive appDataFolder + app-created files (least-privilege scopes). */
object DriveAuth {
    const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val SCOPE_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
    const val SCOPE_FULL_DRIVE_FORBIDDEN = "https://www.googleapis.com/auth/drive"

    val REQUIRED_SCOPES: List<String> = listOf(SCOPE_APPDATA, SCOPE_DRIVE_FILE, SCOPE_EMAIL)

    fun oauth2ScopeString(): String = "oauth2:" + REQUIRED_SCOPES.joinToString(" ")

    fun resolveWebClientId(context: Context): String {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (resId != 0) runCatching { context.getString(resId).trim() }.getOrDefault("") else ""
    }

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun request(accountEmail: String? = null): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(REQUIRED_SCOPES.map { Scope(it) })
            .apply {
                val clean = accountEmail?.trim().orEmpty()
                if (clean.contains("@")) {
                    setAccount(Account(clean, "com.google"))
                }
            }
            .build()

    @Suppress("DEPRECATION")
    private fun legacyGso(): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_APPDATA), Scope(SCOPE_DRIVE_FILE), Scope(SCOPE_EMAIL))
            .build()

    /**
     * Prompts Google account selection via Credential Manager when switching accounts or starting fresh
     * so AuthorizationClient binds to the user's chosen Gmail and returns its address immediately.
     */
    suspend fun ensureSignedInWithCredentialManager(
        context: Context,
        switchAccount: Boolean
    ): String? {
        val activity = context.findActivity() ?: return null
        val webClientId = resolveWebClientId(activity)
        if (webClientId.isBlank()) {
            Log.w(DRIVE_TAG, "default_web_client_id missing; skipping Credential Manager pre-sign-in")
            return null
        }
        val credentialManager = CredentialManager.create(activity)
        if (switchAccount) {
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
                .onFailure { Log.w(DRIVE_TAG, "clearCredentialState notice: ${it.message}") }
        }
        val option = GetSignInWithGoogleOption.Builder(webClientId).build()
        val req = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val response = credentialManager.getCredential(activity, req)
            val cred = response.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idCred = GoogleIdTokenCredential.createFrom(cred.data)
                Log.i(DRIVE_TAG, "Credential Manager selected Gmail: ${idCred.id}")
                idCred.id
            } else {
                Log.w(DRIVE_TAG, "Credential Manager returned non-GoogleIdToken credential: ${cred.type}")
                null
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(DRIVE_TAG, "User cancelled Credential Manager Google Sign-In", e)
            throw DriveAuthCancelledException()
        } catch (e: NoCredentialException) {
            Log.w(DRIVE_TAG, "Credential Manager has no saved Google credential; continuing to AuthorizationClient", e)
            null
        } catch (e: GetCredentialException) {
            Log.e(DRIVE_TAG, "Credential Manager sign-in failed (${e.type}): ${e.message}", e)
            null
        }
    }

    /** May return a result that needs user consent ([AuthorizationResult.hasResolution]). */
    suspend fun authorize(context: Context, accountEmail: String? = null): AuthorizationResult {
        val host = context.findActivity() ?: context
        Log.i(DRIVE_TAG, "Requesting Drive OAuth authorization with scopes=${REQUIRED_SCOPES.joinToString()}")
        return Identity.getAuthorizationClient(host).authorize(request(accountEmail)).await()
    }

    fun resultFromIntent(context: Context, data: Intent?): AuthorizationResult {
        val host = context.findActivity() ?: context
        return Identity.getAuthorizationClient(host).getAuthorizationResultFromIntent(data)
    }

    @Suppress("DEPRECATION")
    fun legacySignInIntent(context: Context): Intent {
        val host = context.findActivity() ?: context
        return GoogleSignIn.getClient(host, legacyGso()).signInIntent
    }

    @Suppress("DEPRECATION")
    suspend fun tokenFromLegacySignInResult(context: Context, data: Intent?): Pair<String, String> {
        val account = GoogleSignIn.getSignedInAccountFromIntent(data).await()
        val androidAccount = account.account
            ?: throw IllegalStateException("Google Sign-In did not return an Android Account")
        val email = account.email.orEmpty()
        val token = withContext(Dispatchers.IO) {
            GoogleAuthUtil.getToken(context.applicationContext, androidAccount, oauth2ScopeString())
        }
        return token to email
    }

    /** Background-safe token: refreshes via AuthorizationClient first, then GoogleAuthUtil if previously signed in. */
    @Suppress("DEPRECATION")
    suspend fun silentToken(context: Context, knownEmail: String? = null): String? {
        val authRes = runCatching {
            Identity.getAuthorizationClient(context.applicationContext).authorize(request(knownEmail)).await()
        }.onFailure { e ->
            val code = (e as? ApiException)?.statusCode
            Log.w(DRIVE_TAG, "Background AuthorizationClient silentToken failed (code=$code): ${e.message}", e)
        }.getOrNull()
        if (authRes != null && !authRes.hasResolution() && !authRes.accessToken.isNullOrBlank()) {
            return authRes.accessToken
        }

        val lastAccount = GoogleSignIn.getLastSignedInAccount(context.applicationContext)?.account
            ?: knownEmail?.trim()?.takeIf { it.contains("@") }?.let { Account(it, "com.google") }
            ?: return null

        return withContext(Dispatchers.IO) {
            try {
                GoogleAuthUtil.getToken(context.applicationContext, lastAccount, oauth2ScopeString())
            } catch (e: UserRecoverableAuthException) {
                Log.w(DRIVE_TAG, "Google Drive background token needs interactive re-consent: ${e.message}")
                null
            } catch (e: Exception) {
                Log.e(DRIVE_TAG, "Background GoogleAuthUtil.getToken failed for ${lastAccount.name}", e)
                null
            }
        }
    }

    suspend fun clearToken(context: Context, token: String) {
        if (token.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching { GoogleAuthUtil.clearToken(context.applicationContext, token) }
                .onFailure { Log.w(DRIVE_TAG, "clearToken failed: ${it.message}") }
        }
    }

    fun formatApiException(e: Exception): String {
        val apiEx = e as? ApiException
        return if (apiEx != null) {
            val statusName = CommonStatusCodes.getStatusCodeString(apiEx.statusCode)
            "ApiException(code=${apiEx.statusCode}, status=$statusName, msg=${apiEx.message})"
        } else {
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    @Suppress("DEPRECATION")
    suspend fun signOut(context: Context) {
        val appCtx = context.applicationContext
        runCatching { CredentialManager.create(appCtx).clearCredentialState(ClearCredentialStateRequest()) }
            .onFailure { Log.w(DRIVE_TAG, "CredentialManager clearCredentialState warning: ${it.message}") }
        runCatching { Identity.getSignInClient(appCtx).signOut().await() }
            .onFailure { Log.w(DRIVE_TAG, "Identity signOut warning: ${it.message}") }
        runCatching { GoogleSignIn.getClient(appCtx, legacyGso()).signOut().await() }
            .onFailure { Log.w(DRIVE_TAG, "GoogleSignIn signOut warning: ${it.message}") }
    }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

data class DriveFileInfo(val id: String, val modifiedTime: String, val size: Long)

class DriveHttpException(val code: Int, message: String) : IOException(message)

/** Prevents concurrent manual/WorkManager uploads from creating duplicate app_backup.json files. */
object DriveSyncLock {
    val mutex = Mutex()
}

/** Minimal Google Drive API v3 client for appDataFolder (REST over OkHttp). */
class DriveBackupClient(private val accessToken: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()

    private fun base(url: String) = Request.Builder().url(url).addHeader("Authorization", "Bearer $accessToken")

    private fun execute(req: Request): String = http.newCall(req).execute().use { r ->
        val body = r.body?.string().orEmpty()
        if (!r.isSuccessful) {
            val msg = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
            throw DriveHttpException(r.code, "Drive HTTP ${r.code}${if (msg.isNotBlank()) ": $msg" else ""}")
        }
        body
    }

    suspend fun accountEmail(): String = withContext(Dispatchers.IO) {
        val driveEmail = runCatching {
            val body = execute(base("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)").get().build())
            JSONObject(body).optJSONObject("user")?.optString("emailAddress").orEmpty()
        }.getOrDefault("")
        if (driveEmail.isNotBlank()) return@withContext driveEmail
        val infoBody = execute(base("https://www.googleapis.com/oauth2/v3/userinfo").get().build())
        JSONObject(infoBody).optString("email").orEmpty()
    }

    suspend fun findBackups(): List<DriveFileInfo> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode("name = '${BackupManager.FILE_NAME}' and trashed = false", "UTF-8")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&fields=files(id,modifiedTime,size)&orderBy=modifiedTime%20desc"
        val files = JSONObject(execute(base(url).get().build())).optJSONArray("files")
        (0 until (files?.length() ?: 0)).map { i ->
            val f = files!!.getJSONObject(i)
            DriveFileInfo(f.getString("id"), f.optString("modifiedTime"), f.optString("size", "0").toLongOrNull() ?: 0L)
        }
    }

    /**
     * Overwrites the single app_backup.json (creates it once); duplicates are deleted.
     * The backup revision + checksum are stored as Drive appProperties (versioning metadata).
     */
    suspend fun upload(content: String, revision: Long = 0L, checksum: String = ""): String = DriveSyncLock.mutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = findBackups()
            val target = existing.firstOrNull()
            val props = JSONObject().put("revision", revision.toString()).put("checksum", checksum.take(64))
            val id = if (target != null) {
                val metadata = JSONObject().put("appProperties", props)
                val multipart = MultipartBody.Builder()
                    .setType("multipart/related".toMediaType())
                    .addPart(metadata.toString().toRequestBody(json))
                    .addPart(content.toRequestBody(json))
                    .build()
                val req = base("https://www.googleapis.com/upload/drive/v3/files/${target.id}?uploadType=multipart&fields=id")
                    .patch(multipart)
                    .build()
                JSONObject(execute(req)).optString("id", target.id)
            } else {
                val metadata = JSONObject()
                    .put("name", BackupManager.FILE_NAME)
                    .put("parents", org.json.JSONArray().put("appDataFolder"))
                    .put("mimeType", "application/json")
                    .put("appProperties", props)
                val multipart = MultipartBody.Builder()
                    .setType("multipart/related".toMediaType())
                    .addPart(metadata.toString().toRequestBody(json))
                    .addPart(content.toRequestBody(json))
                    .build()
                val req = base("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
                    .post(multipart)
                    .build()
                JSONObject(execute(req)).getString("id")
            }
            existing.drop(1).forEach { dup ->
                runCatching { execute(base("https://www.googleapis.com/drive/v3/files/${dup.id}").delete().build()) }
            }
            id
        }
    }

    suspend fun download(fileId: String): String = withContext(Dispatchers.IO) {
        execute(base("https://www.googleapis.com/drive/v3/files/$fileId?alt=media").get().build())
    }

    /** Drive's own MD5 of the stored bytes — used to verify an upload without re-downloading it. */
    suspend fun remoteMd5(fileId: String): String = withContext(Dispatchers.IO) {
        JSONObject(execute(base("https://www.googleapis.com/drive/v3/files/$fileId?fields=md5Checksum,size").get().build()))
            .optString("md5Checksum")
    }
}

enum class BackupStage { IDLE, PREPARING, AUTHORIZING, UPLOADING, VERIFYING, DONE, FAILED, QUEUED }

/** Live backup progress shared by the background worker and the "Backup Now" button. */
data class BackupProgress(val stage: BackupStage, val percent: Int, val message: String) {
    val running: Boolean get() = stage in setOf(BackupStage.PREPARING, BackupStage.AUTHORIZING, BackupStage.UPLOADING, BackupStage.VERIFYING)

    companion object {
        val IDLE = BackupProgress(BackupStage.IDLE, 0, "")
    }
}

object BackupProgressBus {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(BackupProgress.IDLE)
    val state: kotlinx.coroutines.flow.StateFlow<BackupProgress> = _state

    fun post(stage: BackupStage, percent: Int, message: String) {
        _state.value = BackupProgress(stage, percent.coerceIn(0, 100), message)
    }
}

/**
 * Counts data changes so an upload that started before a change can detect it and schedule a
 * follow-up (instead of cancelling the running upload, which starved backups during busy chats).
 */
object BackupChangeCounter {
    private val seq = java.util.concurrent.atomic.AtomicLong(0L)
    fun bump(): Long = seq.incrementAndGet()
    fun current(): Long = seq.get()
}

sealed interface BackupRunResult {
    data class Success(val revision: Long, val sizeKb: Int, val keysIncluded: Boolean) : BackupRunResult
    data class NeedsReauth(val message: String) : BackupRunResult
    data class Offline(val message: String) : BackupRunResult
    data class Failed(val message: String, val retryable: Boolean) : BackupRunResult
}

/** One complete, verified backup run (build → authorize → upload → verify), with progress. */
object DriveBackupEngine {
    private val runLock = Mutex()

    private fun isOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    private fun md5Hex(text: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { ((it.toInt() and 0xFF) + 0x100).toString(16).substring(1) }

    suspend fun run(context: Context, source: String): BackupRunResult = runLock.withLock {
        val appCtx = context.applicationContext
        val repository = EchoRepository.getInstance(appCtx)
        val prefs = repository.preferences
        val settings = repository.getSettingsOnce()
        if (!settings.driveConnected) {
            BackupProgressBus.post(BackupStage.FAILED, 0, "Google Drive is not connected")
            return@withLock BackupRunResult.Failed("Google Drive is not connected", retryable = false)
        }
        if (!isOnline(appCtx)) {
            prefs.setPendingBackup(true)
            BackupScheduler.enqueue(appCtx)
            val msg = "No internet — backup saved as pending and will sync automatically"
            prefs.recordBackupResult(false, msg)
            BackupProgressBus.post(BackupStage.QUEUED, 0, msg)
            return@withLock BackupRunResult.Offline(msg)
        }
        val seqAtStart = BackupChangeCounter.current()
        try {
            BackupProgressBus.post(BackupStage.PREPARING, 10, "Collecting settings, memory, contacts & groups…")
            val built = BackupManager(appCtx).build()
            BackupProgressBus.post(BackupStage.AUTHORIZING, 30, "Authorizing Google Drive…")
            val firstToken = DriveAuth.silentToken(appCtx, settings.driveAccountEmail)
            if (firstToken == null) {
                val msg = "Google Drive needs re-authorization (Settings → Google Drive → Change)"
                prefs.recordBackupResult(false, msg)
                BackupProgressBus.post(BackupStage.FAILED, 30, msg)
                return@withLock BackupRunResult.NeedsReauth(msg)
            }
            var token: String = firstToken
            BackupProgressBus.post(BackupStage.UPLOADING, 55, "Uploading backup (${built.json.length / 1024} KB)…")
            val fileId = try {
                DriveBackupClient(token).upload(built.json, built.revision, built.checksum)
            } catch (e: DriveHttpException) {
                if (e.code != 401) throw e
                DriveAuth.clearToken(appCtx, token)
                token = DriveAuth.silentToken(appCtx, settings.driveAccountEmail) ?: throw e
                DriveBackupClient(token).upload(built.json, built.revision, built.checksum)
            }
            BackupProgressBus.post(BackupStage.VERIFYING, 85, "Verifying uploaded file…")
            val remote = runCatching { DriveBackupClient(token).remoteMd5(fileId) }.getOrDefault("")
            if (remote.isNotBlank() && !remote.equals(md5Hex(built.json), ignoreCase = true)) {
                throw IOException("Uploaded file failed integrity verification")
            }
            val keysIncluded = built.keysIncluded
            prefs.setBackupRevision(built.revision)
            prefs.recordBackupResult(
                true,
                "Backup #${built.revision} saved to Google Drive (${built.json.length / 1024} KB)" +
                    if (!keysIncluded) " — API keys not included (set a backup password)" else ""
            )
            BackupProgressBus.post(BackupStage.DONE, 100, "Backup #${built.revision} complete")
            // Data changed while we were uploading: schedule one follow-up instead of losing it.
            if (BackupChangeCounter.current() != seqAtStart) {
                prefs.setPendingBackup(true)
                BackupScheduler.enqueue(appCtx)
            }
            BackupRunResult.Success(built.revision, built.json.length / 1024, keysIncluded)
        } catch (e: CancellationException) {
            BackupProgressBus.post(BackupStage.IDLE, 0, "")
            throw e
        } catch (e: DriveHttpException) {
            Log.e(DRIVE_TAG, "Backup ($source) HTTP ${e.code}", e)
            val msg = if (e.code == 401 || e.code == 403) "Google Drive access was revoked — reconnect Google Drive" else e.message.orEmpty()
            prefs.setPendingBackup(true)
            prefs.recordBackupResult(false, msg)
            BackupProgressBus.post(BackupStage.FAILED, 0, msg)
            if (e.code == 401 || e.code == 403) BackupRunResult.NeedsReauth(msg) else BackupRunResult.Failed(msg, retryable = true)
        } catch (e: Exception) {
            Log.e(DRIVE_TAG, "Backup ($source) failed", e)
            val msg = "Backup failed (${e.javaClass.simpleName}) — will retry automatically"
            prefs.setPendingBackup(true)
            prefs.recordBackupResult(false, msg)
            BackupProgressBus.post(BackupStage.FAILED, 0, msg)
            BackupRunResult.Failed(msg, retryable = true)
        }
    }
}

/**
 * Silent background backup. Requires network (WorkManager waits for connectivity, which is the
 * "retry automatically when internet returns" behaviour), retries with exponential backoff up to
 * 30 attempts, and only clears the pending flag after a successful upload.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repository = EchoRepository.getInstance(applicationContext)
        val prefs = repository.preferences
        val current = repository.getSettingsOnce()
        if (!current.driveConnected) return Result.success()
        // Another job (manual or the other queue) already uploaded everything: nothing to do.
        if (!current.pendingBackup) return Result.success()
        if (runAttemptCount >= BackupScheduler.MAX_ATTEMPTS) {
            prefs.recordBackupResult(false, "Backup failed ${BackupScheduler.MAX_ATTEMPTS} times — will try again on the next change")
            return Result.failure()
        }
        return when (val r = DriveBackupEngine.run(applicationContext, source = "worker#${runAttemptCount + 1}")) {
            is BackupRunResult.Success -> Result.success()
            is BackupRunResult.NeedsReauth -> Result.failure() // pending flag kept; resumes after reconnect
            is BackupRunResult.Offline -> Result.retry()
            is BackupRunResult.Failed -> if (r.retryable) Result.retry() else Result.failure()
        }
    }
}

object BackupScheduler {
    const val MAX_ATTEMPTS = 30
    const val WORK_NAME = "echopilot_drive_backup"

    /**
     * Debounced and duplicate-free: KEEP means a burst of changes collapses into the one job that is
     * already waiting (it builds the JSON when it runs, so it always uploads the latest data). A job
     * that is already uploading is never cancelled; [DriveBackupEngine] schedules one follow-up if
     * data changed meanwhile. Requires network, so offline changes sync when connectivity returns.
     */
    fun enqueue(context: Context, delaySeconds: Long = 20L) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    const val LAZY_WORK_NAME = "echopilot_drive_backup_lazy"

    /** Short-term chat window changes: at most one upload every ~15 minutes. */
    fun enqueueLazy(context: Context) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(LAZY_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(LAZY_WORK_NAME)
    }

    /** Immediate job (replaces a waiting one) — used when connectivity-dependent work must start now. */
    fun backupNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}

/** Manual export to the phone's Download folder / import from a picked file (no Google Drive needed). */
object LocalBackupFiles {
    fun exportFileName(): String =
        "Full_App_Backup_${SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())}.json"

    /** Android 10+: writes straight into Download via MediaStore. Returns null on Android 9 or on MediaStore denial (caller falls back to SAF). */
    suspend fun exportToDownloads(context: Context, content: String): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, exportFileName())
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        var createdUri: Uri? = null
        runCatching {
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null
            createdUri = uri
            resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not open the file for writing")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.getOrElse {
            createdUri?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
            null
        }
    }

    /** Writes to a user-chosen location (Storage Access Framework) — used on Android 9 and below. */
    suspend fun writeToUri(context: Context, uri: Uri, content: String) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            ?: throw IOException("Could not open the selected file")
    }

    suspend fun readText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            if (bytes.size > 50 * 1024 * 1024) throw IOException("File is too large to be an EchoPilot backup")
            String(bytes, Charsets.UTF_8)
        } ?: throw IOException("Could not open the selected file")
    }
}
