package com.example.backup

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.EchoRepository
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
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

/** Google Sign-In / authorization for the hidden Drive appDataFolder (no Firebase). */
object DriveAuth {
    const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(SCOPE_APPDATA)))
            .build()

    /** May return a result that needs user consent ([AuthorizationResult.hasResolution]). */
    suspend fun authorize(context: Context): AuthorizationResult =
        Identity.getAuthorizationClient(context).authorize(request()).await()

    fun resultFromIntent(context: Context, data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    /** Background-safe token: null when the user must (re)authorize in the app. */
    suspend fun silentToken(context: Context): String? {
        val result = authorize(context)
        return if (result.hasResolution()) null else result.accessToken
    }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

data class DriveFileInfo(val id: String, val modifiedTime: String, val size: Long)

class DriveHttpException(val code: Int, message: String) : IOException(message)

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
        val body = execute(base("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)").get().build())
        JSONObject(body).optJSONObject("user")?.optString("emailAddress").orEmpty()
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

    /** Overwrites the single app_backup.json (creates it once); duplicates are deleted. */
    suspend fun upload(content: String): String = withContext(Dispatchers.IO) {
        val existing = findBackups()
        val target = existing.firstOrNull()
        val id = if (target != null) {
            val req = base("https://www.googleapis.com/upload/drive/v3/files/${target.id}?uploadType=media")
                .patch(content.toRequestBody(json))
                .build()
            JSONObject(execute(req)).optString("id", target.id)
        } else {
            val metadata = JSONObject()
                .put("name", BackupManager.FILE_NAME)
                .put("parents", org.json.JSONArray().put("appDataFolder"))
                .put("mimeType", "application/json")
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

    suspend fun download(fileId: String): String = withContext(Dispatchers.IO) {
        execute(base("https://www.googleapis.com/drive/v3/files/$fileId?alt=media").get().build())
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
        val settings = repository.getSettingsOnce()
        if (!settings.driveConnected) return Result.success()
        if (runAttemptCount >= BackupScheduler.MAX_ATTEMPTS) {
            prefs.recordBackupResult(false, "Backup failed ${BackupScheduler.MAX_ATTEMPTS} times — will try again on the next change")
            return Result.failure()
        }
        return try {
            val token = DriveAuth.silentToken(applicationContext)
            if (token == null) {
                prefs.recordBackupResult(false, "Google Drive needs re-authorization (Memory → Backup → Connect)")
                return Result.failure()
            }
            val content = BackupManager(applicationContext).buildJson()
            DriveBackupClient(token).upload(content)
            prefs.recordBackupResult(true, "Backed up to Google Drive (${content.length / 1024} KB)")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveHttpException) {
            prefs.recordBackupResult(false, e.message.orEmpty())
            if (e.code == 401 || e.code == 403) Result.failure() else Result.retry()
        } catch (e: Exception) {
            prefs.recordBackupResult(false, "Backup attempt ${runAttemptCount + 1} failed (${e.javaClass.simpleName}) — retrying")
            Result.retry()
        }
    }
}

object BackupScheduler {
    const val MAX_ATTEMPTS = 30
    const val WORK_NAME = "echopilot_drive_backup"

    /** Debounced: bursts of changes collapse into one upload. */
    fun enqueue(context: Context, delaySeconds: Long = 20L) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    fun backupNow(context: Context) = enqueue(context, 0L)
}

/** Manual export to the phone's Download folder / import from a picked file (no Google Drive needed). */
object LocalBackupFiles {
    fun exportFileName(): String =
        "My_Memory_Backup_${SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())}.json"

    /** Android 10+: writes straight into Download via MediaStore. Returns null on Android 9 and below. */
    suspend fun exportToDownloads(context: Context, content: String): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, exportFileName())
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the file in Download")
        try {
            resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not open the file for writing")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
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
