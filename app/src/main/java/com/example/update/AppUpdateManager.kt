package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "AppUpdateManager"

const val UPDATE_CHECK_URL = "https://jtblion.top/apps/version.json"
const val DEFAULT_UPDATE_APK_URL = "https://jtblion.top/apps/app.apk"

data class AppUpdateInfo(
    val latestVersion: String,
    val latestVersionCode: Int?,
    val changelog: String,
    val forceUpdate: Boolean,
    val downloadUrl: String
)

enum class AppUpdatePhase {
    IDLE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    ERROR
}

data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.IDLE,
    val info: AppUpdateInfo? = null,
    val dismissedByLater: Boolean = false,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val downloadedApkPath: String? = null,
    val errorMessage: String? = null
) {
    val shouldShowModal: Boolean
        get() = info != null &&
            phase != AppUpdatePhase.IDLE &&
            (!dismissedByLater || info.forceUpdate)

    fun formattedMbProgress(): String {
        val downMb = downloadedBytes / (1024.0 * 1024.0)
        return if (totalBytes > 0L) {
            val totalMb = totalBytes / (1024.0 * 1024.0)
            String.format(Locale.US, "%.1f MB / %.1f MB - %d%%", downMb, totalMb, progressPercent)
        } else {
            String.format(Locale.US, "%.1f MB downloaded (%d%%)", downMb, progressPercent)
        }
    }

    fun formattedSpeed(): String {
        return when {
            speedBytesPerSec <= 0L -> "Calculating..."
            speedBytesPerSec >= 1024L * 1024L ->
                String.format(Locale.US, "%.2f MB/s", speedBytesPerSec / (1024.0 * 1024.0))
            else ->
                String.format(Locale.US, "%d KB/s", (speedBytesPerSec / 1024L).coerceAtLeast(1L))
        }
    }
}

object AppUpdateBus {
    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    fun publishAvailable(info: AppUpdateInfo) {
        val cur = _state.value
        if (cur.phase == AppUpdatePhase.DOWNLOADING) return
        _state.value = AppUpdateUiState(
            phase = AppUpdatePhase.UPDATE_AVAILABLE,
            info = info,
            dismissedByLater = false
        )
    }

    fun markDownloading(
        info: AppUpdateInfo,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long
    ) {
        _state.value = _state.value.copy(
            phase = AppUpdatePhase.DOWNLOADING,
            info = info,
            dismissedByLater = false,
            progressPercent = percent.coerceIn(0, 100),
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
            errorMessage = null
        )
    }

    fun markReadyToInstall(info: AppUpdateInfo, apkFile: File) {
        _state.value = _state.value.copy(
            phase = AppUpdatePhase.READY_TO_INSTALL,
            info = info,
            progressPercent = 100,
            downloadedBytes = apkFile.length(),
            totalBytes = apkFile.length(),
            speedBytesPerSec = 0L,
            downloadedApkPath = apkFile.absolutePath,
            errorMessage = null
        )
    }

    fun markError(info: AppUpdateInfo, message: String) {
        _state.value = _state.value.copy(
            phase = AppUpdatePhase.ERROR,
            info = info,
            speedBytesPerSec = 0L,
            errorMessage = message
        )
    }

    fun dismissOptionalUpdate() {
        val cur = _state.value
        if (cur.info?.forceUpdate == false) {
            _state.value = cur.copy(dismissedByLater = true)
        }
    }
}

object AppUpdateManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun checkForUpdate(context: Context? = null): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val checkUrl = if (context != null) {
                runCatching {
                    com.example.data.EchoRepository.getInstance(context).getSettingsOnce().updateCheckUrl.takeIf { it.isNotBlank() }
                }.getOrNull() ?: UPDATE_CHECK_URL
            } else UPDATE_CHECK_URL

            val defaultApkUrl = if (context != null) {
                runCatching {
                    com.example.data.EchoRepository.getInstance(context).getSettingsOnce().defaultUpdateApkUrl.takeIf { it.isNotBlank() }
                }.getOrNull() ?: DEFAULT_UPDATE_APK_URL
            } else DEFAULT_UPDATE_APK_URL

            val request = Request.Builder()
                .url("$checkUrl?t=${System.currentTimeMillis()}")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "Update check HTTP ${resp.code}")
                    return@withContext null
                }
                val raw = resp.body?.string()?.trim().orEmpty()
                if (raw.isBlank()) return@withContext null
                val json = JSONObject(raw)

                val latestVersion = sequenceOf("latestVersion", "versionName", "version", "latest_version")
                    .map { json.optString(it).trim() }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()

                val latestCode = when {
                    json.has("latestVersionCode") -> json.optInt("latestVersionCode", -1).takeIf { it > 0 }
                    json.has("versionCode") -> json.optInt("versionCode", -1).takeIf { it > 0 }
                    else -> null
                }

                val isNewerByName = latestVersion.isNotBlank() &&
                    isRemoteVersionNewer(BuildConfig.VERSION_NAME, latestVersion)
                val isNewerByCode = latestCode != null && latestCode > BuildConfig.VERSION_CODE

                if (!isNewerByName && !isNewerByCode) {
                    return@withContext null
                }

                val changelogRaw = json.opt("changelog") ?: json.opt("releaseNotes") ?: json.opt("notes")
                val changelog = when (changelogRaw) {
                    is JSONArray -> (0 until changelogRaw.length())
                        .mapNotNull { idx -> changelogRaw.optString(idx)?.trim()?.takeIf { it.isNotBlank() } }
                        .joinToString("\n") { "• $it" }
                    is String -> changelogRaw.trim()
                    else -> ""
                }.ifBlank { "Bug fixes, stability improvements, and latest EchoPilot features." }

                val forceUpdate = when {
                    json.has("forceUpdate") -> json.optBoolean("forceUpdate", true)
                    json.has("force_update") -> json.optBoolean("force_update", true)
                    else -> true
                }

                val downloadUrl = sequenceOf("downloadUrl", "download_url", "apkUrl", "url")
                    .map { json.optString(it).trim() }
                    .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
                    ?: defaultApkUrl

                val info = AppUpdateInfo(
                    latestVersion = latestVersion.ifBlank { "v${latestCode ?: 2}" },
                    latestVersionCode = latestCode,
                    changelog = changelog,
                    forceUpdate = forceUpdate,
                    downloadUrl = downloadUrl
                )
                AppUpdateBus.publishAvailable(info)
                info
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check skipped: ${e.message}")
            null
        }
    }

    fun isRemoteVersionNewer(current: String, remote: String): Boolean {
        fun parseParts(ver: String): List<Int> {
            return ver.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .split(".")
                .map { seg -> seg.filter { it.isDigit() }.toIntOrNull() ?: 0 }
        }
        val curParts = parseParts(current)
        val remParts = parseParts(remote)
        val maxLen = maxOf(curParts.size, remParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val r = remParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun targetApkFile(context: Context): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "EchoPilot-update.apk")
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return runCatching {
            val installIntent = buildInstallIntent(context, apkFile)
            context.startActivity(installIntent)
            true
        }.onFailure {
            Log.e(TAG, "Failed opening APK installer", it)
        }.getOrDefault(false)
    }
}
