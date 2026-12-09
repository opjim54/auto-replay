package com.example.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.EchoRepository
import java.util.concurrent.TimeUnit

private const val TAG = "PushCleanupWorker"

/**
 * Background WorkManager task that automatically removes admin push notification records
 * once their 24-hour TTL expires — even when the app is closed or restarted.
 * Only touches `push_notifications` (recording `EXPIRED_24H` in `push_notification_audit`);
 * unrelated reply logs, memories, rules, and settings remain untouched.
 */
class PushNotificationCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val repo = EchoRepository.getInstance(applicationContext)
            val removed = repo.cleanupExpiredPushNotifications()
            if (removed > 0) {
                Log.i(TAG, "Auto-deleted $removed expired (>24h) push notification record(s)")
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Push cleanup pass failed, will retry", e)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "echopilot_push_cleanup_periodic"
        private const val EXACT_WORK_NAME = "echopilot_push_cleanup_next_expiry"

        /**
         * Ensures a reliable periodic sweep (every 1 hour) runs across app restarts & reboots.
         */
        fun schedulePeriodic(context: Context) {
            runCatching {
                val req = PeriodicWorkRequestBuilder<PushNotificationCleanupWorker>(
                    1, TimeUnit.HOURS
                ).build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    req
                )
            }
        }

        /**
         * Schedules an exact one-shot cleanup right when the earliest active notification hits 24h.
         */
        fun scheduleNextExpiry(context: Context, nextExpiresAtMs: Long?) {
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                if (nextExpiresAtMs == null) {
                    wm.cancelUniqueWork(EXACT_WORK_NAME)
                    return
                }
                val delayMs = (nextExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(1_000L)
                val req = OneTimeWorkRequestBuilder<PushNotificationCleanupWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .build()
                wm.enqueueUniqueWork(
                    EXACT_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    req
                )
            }
        }
    }
}
