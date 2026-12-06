package com.example.device

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.EchoRepository
import com.example.data.local.CustomAlarmEntity
import com.example.data.local.ScheduledSmsEntity
import com.example.service.AlarmRingingReceiver
import com.example.service.ScheduledSmsReceiver
import java.util.Calendar

object PlannerSchedulers {
    const val EXTRA_SMS_ID = "extra_scheduled_sms_id"
    const val EXTRA_ALARM_ID = "extra_custom_alarm_id"

    private const val SMS_REQUEST_OFFSET = 10_000
    private const val ALARM_REQUEST_OFFSET = 50_000

    fun scheduleSms(context: Context, item: ScheduledSmsEntity) {
        if (item.status != "PENDING") return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduledSmsReceiver::class.java).apply {
            putExtra(EXTRA_SMS_ID, item.id)
        }
        val reqCode = SMS_REQUEST_OFFSET + (item.id % 30_000).toInt()
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = maxOf(item.scheduledAtMillis, System.currentTimeMillis() + 1_500L)
        scheduleExactOrFallback(am, triggerAt, pi)
    }

    fun cancelSms(context: Context, smsId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduledSmsReceiver::class.java)
        val reqCode = SMS_REQUEST_OFFSET + (smsId % 30_000).toInt()
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun computeNextTriggerMillis(alarm: CustomAlarmEntity, now: Long = System.currentTimeMillis()): Long {
        var trigger = alarm.triggerAtMillis
        if (alarm.repeatDaily) {
            val cal = Calendar.getInstance().apply { timeInMillis = trigger }
            while (cal.timeInMillis <= now) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            trigger = cal.timeInMillis
        } else if (trigger <= now) {
            trigger = now + 1_500L
        }
        return trigger
    }

    fun scheduleAlarm(context: Context, alarm: CustomAlarmEntity, overrideTriggerAtMillis: Long? = null) {
        if (!alarm.isEnabled) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmRingingReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
        }
        val reqCode = ALARM_REQUEST_OFFSET + (alarm.id % 30_000).toInt()
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = overrideTriggerAtMillis ?: computeNextTriggerMillis(alarm)
        if (DeviceContextDetector.hasExactAlarmPermission(context)) {
            val showIntent = Intent(context, com.example.MainActivity::class.java).let { mainIntent ->
                PendingIntent.getActivity(
                    context,
                    reqCode,
                    mainIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun scheduleSnoozeAlarm(context: Context, alarmId: Long, snoozeMinutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmRingingReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        val reqCode = ALARM_REQUEST_OFFSET + (alarmId % 30_000).toInt() + 30_000
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + snoozeMinutes * 60_000L
        scheduleExactOrFallback(am, triggerAt, pi)
    }

    fun cancelAlarm(context: Context, alarmId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmRingingReceiver::class.java)
        val reqCode = ALARM_REQUEST_OFFSET + (alarmId % 30_000).toInt()
        PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            am.cancel(it)
            it.cancel()
        }
        PendingIntent.getBroadcast(
            context,
            reqCode + 30_000,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            am.cancel(it)
            it.cancel()
        }
    }

    suspend fun rescheduleAllPending(context: Context, repository: EchoRepository) {
        val now = System.currentTimeMillis()
        repository.getPendingScheduledSmsOnce().forEach { sms ->
            if (sms.scheduledAtMillis >= now - 10 * 60_000L) {
                scheduleSms(context, sms)
            }
        }
        repository.getEnabledAlarmsOnce().forEach { alarm ->
            if (alarm.repeatDaily || alarm.triggerAtMillis > now - 60_000L) {
                scheduleAlarm(context, alarm)
            }
        }
    }

    private fun scheduleExactOrFallback(am: AlarmManager, triggerAt: Long, pi: PendingIntent) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }
}
