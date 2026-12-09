package com.example.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.engine.ChatIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SMS_TAG = "SmsAutoReplyReceiver"
private const val DIRECT_SMS_PACKAGE = "sms"

/**
 * Direct SMS fallback. Messages go through the SAME [ReplyPipeline] (aggregation, memory, routing,
 * logging) as chat apps. The NotificationListener path normally wins (it sees the SMS app's
 * notification first); this receiver only replies when that didn't happen, so there's no double reply.
 */
class SmsAutoReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val hasSendPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        if (!hasSendPerm) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return
        val senderNumber = messages.firstOrNull()?.displayOriginatingAddress?.trim().orEmpty()
        val body = messages.joinToString("") { it.displayMessageBody.orEmpty() }.trim()
        val sentAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        if (senderNumber.isBlank() || body.isBlank()) return
        if (ReplyListenerBus.isOwnRecentReply(body)) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Give the NotificationListener a short window to take this message via the SMS app.
                delay(2_500L)
                if (ReplyListenerBus.wasIncomingHandledRecently(body)) {
                    Log.d(SMS_TAG, "SMS already handled by NotificationListenerService")
                    return@launch
                }
                ReplyListenerBus.markIncomingHandled(body)
                val key = ChatIdentity.conversationKey(DIRECT_SMS_PACKAGE, false, senderNumber)
                ReplyPipeline.submit(
                    appContext,
                    ConversationEnvelope(
                        appPackage = DIRECT_SMS_PACKAGE,
                        appLabel = "Direct SMS",
                        conversationKey = key,
                        chatTitle = senderNumber,
                        isGroup = false,
                        channel = ReplyChannel.Sms(senderNumber)
                    ),
                    listOf(
                        IncomingMessage(
                            messageId = ChatIdentity.messageId(key, senderNumber, sentAt, body),
                            sender = senderNumber,
                            text = body,
                            timestamp = sentAt
                        )
                    )
                )
            } catch (e: Exception) {
                Log.e(SMS_TAG, "Direct SMS intake failed", e)
                ReplyListenerBus.recordEvent("Direct SMS intake failed: ${e.javaClass.simpleName}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
