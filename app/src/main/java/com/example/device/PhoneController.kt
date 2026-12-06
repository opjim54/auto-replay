package com.example.device

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import com.example.data.EchoRepository
import com.example.data.local.SupportedMessagingApps
import com.example.service.AutoReplyForegroundService
import org.json.JSONArray

data class CommandExecutionResult(
    val executedSummary: String,
    val success: Boolean
)

class PhoneController(
    private val context: Context,
    private val repository: EchoRepository
) {
    suspend fun executeCommandList(commands: List<String>): CommandExecutionResult {
        if (commands.isEmpty()) {
            return CommandExecutionResult("No device actions to run.", false)
        }
        val results = mutableListOf<String>()
        for (rawCmd in commands) {
            results.add(executeSingleCommand(rawCmd))
        }
        return CommandExecutionResult(
            executedSummary = results.joinToString(" • "),
            success = true
        )
    }

    suspend fun executeSingleCommand(rawCommand: String): String {
        val parts = rawCommand.trim().split(":", limit = 2)
        val action = parts[0].uppercase().trim()
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        return when (action) {
            "SET_AUTO_REPLY" -> {
                val enable = parseBoolArg(arg)
                repository.setAutoReplyEnabled(enable)
                if (enable) {
                    runCatching { AutoReplyForegroundService.start(context) }
                } else {
                    runCatching { AutoReplyForegroundService.stop(context) }
                }
                "Auto-Reply ${if (enable) "ON" else "OFF"}"
            }
            "SET_GROUP_AUTO_REPLY" -> {
                val enable = parseBoolArg(arg)
                repository.setGroupAutoReplyEnabled(enable)
                "Group Chat Auto-Reply ${if (enable) "ON" else "OFF"}"
            }
            "SET_ALWAYS_REPLY" -> {
                val always = parseBoolArg(arg)
                repository.setAlwaysReplyMode(always)
                if (always) "Always Reply 24/7 ON" else "Pause While Using Phone ON"
            }
            "SET_PAUSE_WHEN_USING_PHONE" -> {
                val pause = parseBoolArg(arg)
                repository.setAlwaysReplyMode(!pause)
                "Pause While Using Phone ${if (pause) "ON" else "OFF"}"
            }
            "SET_SKIP_ACTIVE_APP" -> {
                val skip = parseBoolArg(arg)
                repository.setSkipActiveForegroundApp(skip)
                "Skip Currently Open App ${if (skip) "ON" else "OFF"}"
            }
            "SET_REPLY_DELAY" -> {
                val sec = arg.filter { it.isDigit() }.toIntOrNull()?.coerceIn(5, 10) ?: 6
                repository.setReplyDelaySeconds(sec)
                "Reply Delay set to ${sec}s"
            }
            "SET_WAKE_WORD" -> {
                val name = arg.ifBlank { "Jim" }
                repository.setWakeWordName(name)
                "Wake Name set to '$name'"
            }
            "SET_OWNER_NAME" -> {
                val name = arg.ifBlank { "Owner" }
                repository.setOwnerName(name)
                "Owner Name set to '$name'"
            }
            "SET_SEARCH_GROUNDING" -> {
                val enable = parseBoolArg(arg)
                repository.setSearchGroundingEnabled(enable)
                "Search Grounding ${if (enable) "ON" else "OFF"}"
            }
            "SET_AUTO_DETECT_OTHER_APPS" -> {
                val enable = parseBoolArg(arg)
                repository.setAutoDetectOtherReplyApps(enable)
                "Auto-Detect Other Chat Apps ${if (enable) "ON" else "OFF"}"
            }
            "SET_APP_AUTO_REPLY" -> {
                val split = arg.split("|", limit = 2)
                val targetApp = split.getOrNull(0)?.trim().orEmpty()
                val enable = parseBoolArg(split.getOrNull(1).orEmpty())
                val pkg = resolveMessagingPackage(targetApp)
                if (pkg != null) {
                    repository.toggleAppEnabled(pkg, enable)
                    "${SupportedMessagingApps.labelFor(pkg)} Auto-Reply ${if (enable) "ON" else "OFF"}"
                } else {
                    "Unknown app '$targetApp'"
                }
            }
            "SET_LOGGED_IN_SKIP" -> {
                val split = arg.split("|", limit = 2)
                val targetApp = split.getOrNull(0)?.trim().orEmpty()
                val skip = parseBoolArg(split.getOrNull(1).orEmpty())
                val pkg = resolveMessagingPackage(targetApp)
                if (pkg != null) {
                    repository.toggleLoggedInExclusion(pkg, skip)
                    "${SupportedMessagingApps.labelFor(pkg)} Logged-In Skip ${if (skip) "ON" else "OFF"}"
                } else {
                    "Unknown app '$targetApp'"
                }
            }
            "SAVE_CURRENT_SETTINGS" -> {
                saveCurrentSettingsAsTask(arg.ifBlank { "My Saved Settings" })
            }
            "ADD_BLACKLIST" -> {
                if (arg.isNotBlank()) {
                    repository.addBlacklist(arg, "")
                    "Blacklisted '$arg'"
                } else {
                    "No contact/keyword given for blacklist"
                }
            }
            "OPEN_APP" -> openAppByNameOrPackage(arg)
            "OPEN_SETTINGS" -> openSettingsSection(arg)
            "FLASHLIGHT" -> setFlashlight(parseBoolArg(arg))
            "VOLUME_UP" -> adjustVolume(AudioManager.ADJUST_RAISE, "Volume Raised")
            "VOLUME_DOWN" -> adjustVolume(AudioManager.ADJUST_LOWER, "Volume Lowered")
            "VOLUME_MUTE" -> muteMediaVolume()
            "VOLUME_MAX" -> maxMediaVolume()
            "ADD_NOTE" -> {
                val noteParts = arg.split("|", limit = 2)
                val title = noteParts.getOrNull(0)?.trim().orEmpty().ifBlank { "Voice Note" }
                val body = noteParts.getOrNull(1)?.trim().orEmpty().ifBlank { title }
                repository.addNote(title = title, content = body, category = "Personal")
                "Saved note to memory: $title"
            }
            "SET_ALARM" -> openAlarmIntent(arg)
            "WEB_SEARCH" -> openWebSearch(arg)
            "YOUTUBE_SEARCH" -> openYouTubeSearch(arg)
            "RUN_TASK" -> runSavedTaskByName(arg)
            else -> "Executed: $rawCommand"
        }
    }

    suspend fun saveCurrentSettingsAsTask(taskName: String): String {
        val s = repository.getSettingsOnce()
        val cmds = listOf(
            "SET_AUTO_REPLY:${s.autoReplyEnabled}",
            "SET_PAUSE_WHEN_USING_PHONE:${!s.alwaysReplyMode}",
            "SET_SKIP_ACTIVE_APP:${s.skipActiveForegroundApp}",
            "SET_REPLY_DELAY:${s.replyDelaySeconds}",
            "SET_SEARCH_GROUNDING:${s.searchGroundingEnabled}",
            "SET_AUTO_DETECT_OTHER_APPS:${s.autoDetectOtherReplyApps}",
            "SET_WAKE_WORD:${s.wakeWordName}"
        )
        val desc = buildString {
            append("AutoReply=${if (s.autoReplyEnabled) "ON" else "OFF"}, ")
            append("PauseWhileActive=${if (!s.alwaysReplyMode) "ON" else "OFF"}, ")
            append("SkipOpenApp=${if (s.skipActiveForegroundApp) "ON" else "OFF"}, ")
            append("Delay=${s.replyDelaySeconds}s, Wake=${s.wakeWordName}")
        }
        val json = JSONArray().apply { cmds.forEach { put(it) } }.toString()
        repository.saveTrainedTask(taskName.trim(), desc, json)
        return "Saved current settings to memory as '${taskName.trim()}'"
    }

    suspend fun runSavedTaskByName(taskName: String): String {
        val tasks = repository.getAllTasksOnce()
        val matched = tasks.firstOrNull {
            it.taskName.equals(taskName.trim(), ignoreCase = true) ||
                taskName.contains(it.taskName, ignoreCase = true) ||
                it.taskName.contains(taskName.trim(), ignoreCase = true)
        } ?: return "No saved workflow named '$taskName'."

        val array = JSONArray(matched.actionCommandsJson)
        val cmds = (0 until array.length()).map { array.getString(it) }
        repository.incrementTaskUsage(matched.id)
        val res = executeCommandList(cmds)
        return "Ran '${matched.taskName}': ${res.executedSummary}"
    }

    private fun parseBoolArg(arg: String): Boolean {
        val lower = arg.trim().lowercase()
        return lower == "true" || lower == "on" || lower == "yes" || lower == "1" || lower == "enable"
    }

    private fun resolveMessagingPackage(target: String): String? {
        val lower = target.trim().lowercase()
        if ("." in lower) return target.trim()
        return SupportedMessagingApps.ALL.firstOrNull {
            it.label.lowercase() == lower ||
                it.label.lowercase().contains(lower) ||
                it.shortCode.lowercase() == lower
        }?.packageName
    }

    private fun openAppByNameOrPackage(target: String): String {
        val lower = target.lowercase()
        val mappedPkg = when {
            "whatsapp business" in lower -> "com.whatsapp.w4b"
            "whatsapp" in lower -> "com.whatsapp"
            "messenger lite" in lower -> "com.facebook.mlite"
            "messenger" in lower -> "com.facebook.orca"
            "facebook lite" in lower -> "com.facebook.lite"
            "facebook" in lower -> "com.facebook.katana"
            "threads" in lower -> "com.instagram.barcelona"
            "instagram" in lower -> "com.instagram.android"
            "telegram x" in lower -> "org.thunderdog.challegram"
            "telegram" in lower -> "org.telegram.messenger"
            "snapchat" in lower -> "com.snapchat.android"
            "discord" in lower -> "com.discord"
            "twitter" in lower || lower == "x" || "open x" in lower -> "com.twitter.android"
            "tiktok lite" in lower -> "com.zhiliaoapp.musically.go"
            "tiktok" in lower -> "com.zhiliaoapp.musically"
            "linkedin" in lower -> "com.linkedin.android"
            "imo" in lower -> "com.imo.android.imoim"
            "viber" in lower -> "com.viber.voip"
            "signal" in lower -> "org.thoughtcrime.securesms"
            "line" in lower -> "jp.naver.line.android"
            "wechat" in lower -> "com.tencent.mm"
            "reddit" in lower -> "com.reddit.frontpage"
            "skype" in lower -> "com.skype.raider"
            "slack" in lower -> "com.Slack"
            "teams" in lower -> "com.microsoft.teams"
            "google chat" in lower -> "com.google.android.apps.dynamite"
            "message" in lower || "sms" in lower -> "com.google.android.apps.messaging"
            "youtube" in lower -> "com.google.android.youtube"
            "chrome" in lower || "browser" in lower -> "com.android.chrome"
            "settings" in lower -> return openSettingsSection("main")
            "." in lower -> target
            else -> null
        }

        val pm = context.packageManager
        val launchIntent = if (mappedPkg != null) {
            pm.getLaunchIntentForPackage(mappedPkg)
        } else {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
            val match = resolveInfos.firstOrNull {
                it.loadLabel(pm).toString().contains(target, ignoreCase = true)
            }
            match?.activityInfo?.packageName?.let { pm.getLaunchIntentForPackage(it) }
        }

        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "Opened $target"
        } else {
            "App '$target' not installed"
        }
    }

    private fun openSettingsSection(section: String): String {
        val lower = section.lowercase()
        val action = when {
            "wifi" in lower || "wi-fi" in lower || "internet" in lower -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" in lower -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" in lower || "brightness" in lower || "screen" in lower -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" in lower || "volume" in lower -> Settings.ACTION_SOUND_SETTINGS
            "battery" in lower -> Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            "notification" in lower -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "usage" in lower -> Settings.ACTION_USAGE_ACCESS_SETTINGS
            "airplane" in lower -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "location" in lower -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            "Opened ${section.ifBlank { "System" }} Settings"
        } catch (e: Exception) {
            "Could not open settings: ${e.message}"
        }
    }

    private fun setFlashlight(on: Boolean): String {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "No flash hardware found"
            cm.setTorchMode(cameraId, on)
            "Flashlight ${if (on) "ON" else "OFF"}"
        } catch (e: Exception) {
            "Flashlight unavailable: ${e.message}"
        }
    }

    private fun adjustVolume(direction: Int, label: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        return label
    }

    private fun muteMediaVolume(): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
        return "Media Volume Muted"
    }

    private fun maxMediaVolume(): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
        return "Media Volume Max"
    }

    private fun openAlarmIntent(label: String): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "EchoPilot Alarm" })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened Alarm setup"
        } catch (e: Exception) {
            "Could not open Clock app"
        }
    }

    private fun openWebSearch(query: String): String {
        return try {
            val uri = Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            "Searched web for '$query'"
        } catch (e: Exception) {
            "Web search failed"
        }
    }

    private fun openYouTubeSearch(query: String): String {
        return try {
            val uri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.youtube")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (ytIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(ytIntent)
            } else {
                val browserIntent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(browserIntent)
            }
            "Searching YouTube for '$query'"
        } catch (e: Exception) {
            "YouTube search failed: ${e.message}"
        }
    }
}
