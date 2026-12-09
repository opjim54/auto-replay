package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.EchoRepository
import com.example.device.PlannerSchedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val pending = goAsync()
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val repo = EchoRepository.getInstance(appContext)
                    PlannerSchedulers.rescheduleAllPending(appContext, repo)
                    repo.cleanupExpiredPushNotifications()
                    PushNotificationCleanupWorker.schedulePeriodic(appContext)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
