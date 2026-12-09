package com.example.device

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.service.ReplyNotificationListenerService

data class DeviceGuardSnapshot(
    val isScreenOn: Boolean,
    val isDeviceLocked: Boolean,
    val isActivelyUsed: Boolean,
    val foregroundPackage: String?,
    val hasNotificationAccess: Boolean,
    val hasUsageStatsAccess: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    val hasSmsPermission: Boolean = false,
    val hasExactAlarmPermission: Boolean = true
)

object DeviceContextDetector {

    fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    fun isDeviceLocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return km.isKeyguardLocked
    }

    /**
     * Returns true when the user is actively online / using the phone (screen ON & unlocked).
     * Returns false when screen is OFF or phone is locked/idle.
     */
    fun isPhoneActivelyInUse(context: Context): Boolean {
        if (!isScreenInteractive(context)) return false
        if (isDeviceLocked(context)) return false
        return true
    }

    /**
     * Returns the package currently open in the foreground if screen is ON & unlocked
     * and UsageStats permission is granted. Returns null if screen is OFF or locked.
     */
    fun getForegroundPackage(context: Context): String? {
        if (!isScreenInteractive(context) || isDeviceLocked(context)) return null
        if (!hasUsageStatsPermission(context)) return null
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            // Look back 30 minutes so staying inside one chat app long-term still resolves reliably
            val events = usm.queryEvents(now - 30 * 60_000L, now)
            val event = UsageEvents.Event()
            var lastResumedPkg: String? = null
            var lastResumedTime = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
                if (isForegroundEvent && event.timeStamp >= lastResumedTime) {
                    lastResumedTime = event.timeStamp
                    lastResumedPkg = event.packageName
                }
            }
            if (!lastResumedPkg.isNullOrBlank()) {
                return lastResumedPkg
            }
            // Fallback to queryUsageStats if no recent events in window
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - 30 * 60_000L,
                now
            )
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName
        } catch (_: Exception) {
            null
        }
    }

    fun hasNotificationListenerPermission(context: Context): Boolean {
        val cn = ComponentName(context, ReplyNotificationListenerService::class.java)
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        return flat?.contains(cn.flattenToString()) == true
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasSmsPermissions(context: Context): Boolean {
        val receive = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED
        val send = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        return receive && send
    }

    fun hasExactAlarmPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun snapshot(context: Context): DeviceGuardSnapshot {
        val screenOn = isScreenInteractive(context)
        val locked = isDeviceLocked(context)
        return DeviceGuardSnapshot(
            isScreenOn = screenOn,
            isDeviceLocked = locked,
            isActivelyUsed = isPhoneActivelyInUse(context),
            foregroundPackage = getForegroundPackage(context),
            hasNotificationAccess = hasNotificationListenerPermission(context),
            hasUsageStatsAccess = hasUsageStatsPermission(context),
            isBatteryOptimizationIgnored = isBatteryOptimizationIgnored(context),
            hasSmsPermission = hasSmsPermissions(context),
            hasExactAlarmPermission = hasExactAlarmPermission(context)
        )
    }
}
