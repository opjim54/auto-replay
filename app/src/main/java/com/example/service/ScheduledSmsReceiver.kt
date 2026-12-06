package com.example.service

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.EchoRepository
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.data.local.ScheduledSmsEntity
import com.example.device.PlannerSchedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "ScheduledSmsReceiver"
private const val DIRECT_SMS_PACKAGE = "android.provider.Telephony.SMS"
private const val SCHEDULED_CHANNEL_ID = "echopilot_scheduled_sms"
private const val ACTION_SMS_SENT_CALLBACK = "com.example.action.SCHEDULED_SMS_SENT_RESULT"

class ScheduledSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        if (intent.action == ACTION_SMS_SENT_CALLBACK) {
            val smsId = intent.getLongExtra(PlannerSchedulers.EXTRA_SMS_ID, -1L)
            val resultCode = resultCode
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (smsId > 0L) {
                        val repo = EchoRepository.getInstance(appContext)
                        val item = repo.getScheduledSmsByIdOnce(smsId) ?: return@launch
                        if (resultCode == Activity.RESULT_OK) {
                            repo.updateScheduledSms(
                                item.copy(
                                    status = "SENT",
                                    statusDetail = "Delivered automatically via Carrier SMS"
                                )
                            )
                            repo.insertLog(
                                ReplyLogEntity(
                                    senderName = item.recipientNameOrNumber,
                                    appPackage = item.platformPackage,
                                    appLabel = item.platformLabel,
                                    incomingMessage = "[Scheduled Auto-SMS]",
                                    replyMessage = item.messageText,
                                    providerUsed = "Scheduled SMS",
                                    modelUsed = "Exact Timer",
                                    fallbackTrace = "Carrier confirmed SMS delivery to ${item.recipientNameOrNumber}",
                                    latencyMs = 0L,
                                    status = ReplyStatus.SENT.name
                                )
                            )
                            postStatusNotification(
                                appContext,
                                item.id.toInt(),
                                "Scheduled SMS sent to ${item.recipientNameOrNumber}",
                                item.messageText,
                                null
                            )
                        } else {
                            val errReason = when (resultCode) {
                                SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular signal"
                                SmsManager.RESULT_ERROR_RADIO_OFF -> "Airplane mode / Radio off"
                                SmsManager.RESULT_ERROR_NULL_PDU -> "Carrier PDU error"
                                else -> "Carrier error code $resultCode (check SIM balance/number)"
                            }
                            repo.updateScheduledSms(
                                item.copy(
                                    status = "FAILED",
                                    statusDetail = errReason
                                )
                            )
                            postStatusNotification(
                                appContext,
                                item.id.toInt(),
                                "Scheduled SMS Failed (${item.recipientNameOrNumber})",
                                "$errReason — Tap to retry",
                                buildTargetLaunchIntent(appContext, item)
                            )
                        }
                    }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val smsId = intent.getLongExtra(PlannerSchedulers.EXTRA_SMS_ID, -1L)
        if (smsId <= 0L) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = EchoRepository.getInstance(appContext)
                val item = repo.getScheduledSmsByIdOnce(smsId) ?: return@launch
                if (item.status == "SENT") return@launch
                executeScheduledSend(appContext, repo, item)
            } catch (e: Exception) {
                Log.e(TAG, "Failed executing scheduled SMS #$smsId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private fun cleanPhoneNumber(raw: String): String {
            val cleaned = raw.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            return if (cleaned.count { it.isDigit() } >= 3) cleaned else ""
        }

        private fun resolveSmsManager(context: Context): SmsManager {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val base = context.getSystemService(SmsManager::class.java)
                val subId = SubscriptionManager.getDefaultSmsSubscriptionId()
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    runCatching { base.createForSubscriptionId(subId) }.getOrDefault(base)
                } else {
                    base
                }
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
        }

        suspend fun executeScheduledSend(
            context: Context,
            repo: EchoRepository,
            item: ScheduledSmsEntity
        ) {
            val isCarrierSms = item.platformPackage == DIRECT_SMS_PACKAGE ||
                item.platformPackage == "com.google.android.apps.messaging" ||
                item.platformPackage == "com.samsung.android.messaging"

            if (isCarrierSms) {
                val phone = cleanPhoneNumber(item.recipientNameOrNumber)
                if (phone.isBlank()) {
                    repo.updateScheduledSms(
                        item.copy(
                            status = "FAILED",
                            statusDetail = "Enter a valid phone number (e.g. +88017...) for Direct Carrier SMS"
                        )
                    )
                    return
                }
                val hasSendSms = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.SEND_SMS
                ) == PackageManager.PERMISSION_GRANTED
                if (hasSendSms) {
                    val sentDispatched = runCatching {
                        val smsManager = resolveSmsManager(context)
                        val sentCallbackIntent = Intent(context, ScheduledSmsReceiver::class.java).apply {
                            action = ACTION_SMS_SENT_CALLBACK
                            putExtra(PlannerSchedulers.EXTRA_SMS_ID, item.id)
                        }
                        val sentPi = PendingIntent.getBroadcast(
                            context,
                            (item.id.toInt() + 140_000),
                            sentCallbackIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val parts = smsManager.divideMessage(item.messageText)
                        if (parts.size > 1) {
                            val sentList = ArrayList<PendingIntent>(parts.size).apply {
                                repeat(parts.size) { add(sentPi) }
                            }
                            smsManager.sendMultipartTextMessage(
                                phone,
                                null,
                                parts,
                                sentList,
                                null
                            )
                        } else {
                            smsManager.sendTextMessage(
                                phone,
                                null,
                                item.messageText,
                                sentPi,
                                null
                            )
                        }
                        ReplyListenerBus.markSentReply(item.messageText)
                        true
                    }.getOrElse { err ->
                        repo.updateScheduledSms(
                            item.copy(
                                status = "FAILED",
                                statusDetail = "SMS error: ${err.message.orEmpty().take(90)}"
                            )
                        )
                        false
                    }

                    if (sentDispatched) {
                        repo.updateScheduledSms(
                            item.copy(
                                status = "SENDING",
                                statusDetail = "Submitted to SIM carrier for $phone..."
                            )
                        )
                    }
                    return
                }
            }

            // Try live Notification / cached RemoteInput hook for WhatsApp / Messenger / Telegram / Instagram / etc.
            val sentViaHook = ReplyListenerBus.trySendCachedRemoteReply(
                context = context,
                appPackage = item.platformPackage,
                recipientName = item.recipientNameOrNumber,
                messageText = item.messageText
            )

            if (sentViaHook) {
                repo.updateScheduledSms(
                    item.copy(
                        status = "SENT",
                        statusDetail = "Sent automatically to ${item.recipientNameOrNumber} on ${item.platformLabel}"
                    )
                )
                repo.insertLog(
                    ReplyLogEntity(
                        senderName = item.recipientNameOrNumber,
                        appPackage = item.platformPackage,
                        appLabel = item.platformLabel,
                        incomingMessage = "[Scheduled Message]",
                        replyMessage = item.messageText,
                        providerUsed = "Scheduled Social",
                        modelUsed = "Live Chat Hook",
                        fallbackTrace = "Auto-delivered on scheduled time to ${item.recipientNameOrNumber} (${item.platformLabel})",
                        latencyMs = 0L,
                        status = ReplyStatus.SENT.name
                    )
                )
                postStatusNotification(
                    context,
                    item.id.toInt(),
                    "Scheduled message sent (${item.platformLabel})",
                    "To ${item.recipientNameOrNumber}: ${item.messageText}",
                    null
                )
                return
            }

            // Fallback: copy message to clipboard + open exact target user/ID deep link via notification
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Scheduled Message", item.messageText))
            }
            val launchIntent = buildTargetLaunchIntent(context, item)
            val detail = if (isCarrierSms) {
                "SEND_SMS permission needed — tap notification to send in SMS app"
            } else {
                "No live notification hook for '${item.recipientNameOrNumber}' yet — message copied, tap notification to open chat directly!"
            }
            repo.updateScheduledSms(
                item.copy(
                    status = "READY_TO_SEND",
                    statusDetail = detail
                )
            )
            postStatusNotification(
                context,
                item.id.toInt(),
                "Open ${item.platformLabel} Chat: ${item.recipientNameOrNumber}",
                "Text copied! Tap to open ${item.recipientNameOrNumber} chat & send: ${item.messageText}",
                launchIntent
            )
        }

        private fun buildTargetLaunchIntent(context: Context, item: ScheduledSmsEntity): Intent {
            val target = item.recipientNameOrNumber.trim()
            val encodedText = Uri.encode(item.messageText)
            val cleanHandle = target.trimStart('@').replace(" ", "")
            val digitsOnly = target.filter { it.isDigit() }

            val targetedIntent: Intent? = when (item.platformPackage) {
                DIRECT_SMS_PACKAGE,
                "com.google.android.apps.messaging",
                "com.samsung.android.messaging" -> {
                    val number = cleanPhoneNumber(target).ifBlank { target }
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                        putExtra("sms_body", item.messageText)
                    }
                }
                "com.whatsapp", "com.whatsapp.w4b" -> {
                    if (digitsOnly.length >= 7) {
                        val waNumber = if (digitsOnly.startsWith("0") && digitsOnly.length == 11) {
                            "88$digitsOnly"
                        } else {
                            digitsOnly
                        }
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://api.whatsapp.com/send?phone=$waNumber&text=$encodedText")
                        ).setPackage(item.platformPackage)
                    } else null
                }
                "org.telegram.messenger", "org.thunderdog.challegram", "org.telegram.plus" -> {
                    val tgTarget = if (digitsOnly.length >= 7 && !target.startsWith("@")) "+$digitsOnly" else cleanHandle
                    if (tgTarget.isNotBlank()) {
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$tgTarget"))
                            .setPackage(item.platformPackage)
                    } else null
                }
                "com.facebook.orca", "com.facebook.mlite" -> {
                    if (cleanHandle.isNotBlank() && " " !in target) {
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://m.me/$cleanHandle"))
                            .setPackage(item.platformPackage)
                    } else null
                }
                "com.instagram.android" -> {
                    if (cleanHandle.isNotBlank() && " " !in target) {
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com/$cleanHandle"))
                            .setPackage(item.platformPackage)
                    } else null
                }
                else -> null
            }

            if (targetedIntent != null) {
                targetedIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (targetedIntent.resolveActivity(context.packageManager) != null) {
                    return targetedIntent
                }
            }

            return context.packageManager.getLaunchIntentForPackage(item.platformPackage)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        private fun postStatusNotification(
            context: Context,
            id: Int,
            title: String,
            body: String,
            actionIntent: Intent?
        ) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    SCHEDULED_CHANNEL_ID,
                    "Scheduled Messages",
                    NotificationManager.IMPORTANCE_HIGH
                )
                nm.createNotificationChannel(ch)
            }
            val targetIntent = actionIntent ?: Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pi = PendingIntent.getActivity(
                context,
                id + 90_000,
                targetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, SCHEDULED_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(id + 70_000, notif)
        }
    }
}
