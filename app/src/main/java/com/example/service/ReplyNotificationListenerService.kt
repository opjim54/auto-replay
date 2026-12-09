package com.example.service

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.data.EchoRepository
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.data.local.SupportedMessagingApps
import com.example.device.DeviceContextDetector
import com.example.engine.ChatIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "ReplyListenerService"

object ReplyListenerBus {
    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _lastDiagnosticEvent = MutableStateFlow("Waiting for incoming messages...")
    val lastDiagnosticEvent: StateFlow<String> = _lastDiagnosticEvent.asStateFlow()

    // Tracks recently handled messages across NotificationListener & direct SmsReceiver
    private val handledMessages = ConcurrentHashMap<String, Long>()

    // Tracks our own outgoing auto-replies to prevent echo loops
    private val ownSentReplies = ConcurrentHashMap<String, Long>()

    data class ActiveReplyHook(
        val appPackage: String,
        val targetName: String,
        val action: Notification.Action,
        val remoteInputs: Array<RemoteInput>,
        val updatedAt: Long = System.currentTimeMillis()
    )

    private val activeReplyHooks = ConcurrentHashMap<String, ActiveReplyHook>()

    @Volatile
    private var serviceRef: WeakReference<ReplyNotificationListenerService>? = null

    fun attachService(service: ReplyNotificationListenerService?) {
        serviceRef = if (service != null) WeakReference(service) else null
    }

    fun cacheReplyHook(
        appPackage: String,
        targetName: String,
        action: Notification.Action,
        remoteInputs: Array<RemoteInput>
    ) {
        val normTarget = normalizeText(targetName)
        if (normTarget.isBlank()) return
        val key = "$appPackage|$normTarget"
        activeReplyHooks[key] = ActiveReplyHook(appPackage, targetName, action, remoteInputs)
        val shortTarget = normalizeText(targetName.substringBefore(" (").substringBefore(":"))
        if (shortTarget.isNotBlank() && shortTarget != normTarget) {
            activeReplyHooks["$appPackage|$shortTarget"] = ActiveReplyHook(appPackage, targetName, action, remoteInputs)
        }
        val digitsOnly = normTarget.filter { it.isDigit() }
        if (digitsOnly.length >= 7) {
            activeReplyHooks["$appPackage|digits:${digitsOnly.takeLast(8)}"] =
                ActiveReplyHook(appPackage, targetName, action, remoteInputs)
        }
        if (activeReplyHooks.size > 180) {
            val cutoff = System.currentTimeMillis() - 12 * 60 * 60_000L
            activeReplyHooks.entries.removeIf { it.value.updatedAt < cutoff }
        }
    }

    private fun recipientMatches(hookTarget: String, recipientQuery: String): Boolean {
        val normTarget = normalizeText(hookTarget)
        val normQuery = normalizeText(recipientQuery)
        if (normTarget.isBlank() || normQuery.isBlank()) return false
        if (normTarget == normQuery || normTarget.contains(normQuery) || normQuery.contains(normTarget)) {
            return true
        }
        val targetDigits = normTarget.filter { it.isDigit() }
        val queryDigits = normQuery.filter { it.isDigit() }
        return targetDigits.length >= 7 && queryDigits.length >= 7 &&
            (targetDigits.endsWith(queryDigits.takeLast(8)) || queryDigits.endsWith(targetDigits.takeLast(8)))
    }

    fun trySendCachedRemoteReply(
        context: Context,
        appPackage: String,
        recipientName: String,
        messageText: String
    ): Boolean {
        val normRecipient = normalizeText(recipientName)
        if (normRecipient.isBlank()) return false
        val queryDigits = normRecipient.filter { it.isDigit() }

        var matchedHook: ActiveReplyHook? = activeReplyHooks["$appPackage|$normRecipient"]
            ?: queryDigits.takeIf { it.length >= 7 }?.let { activeReplyHooks["$appPackage|digits:${it.takeLast(8)}"] }
            ?: activeReplyHooks.values.firstOrNull { hook ->
                (appPackage.isBlank() || hook.appPackage == appPackage) &&
                    recipientMatches(hook.targetName, recipientName)
            }

        if (matchedHook == null) {
            matchedHook = serviceRef?.get()?.findLiveActiveHook(appPackage) { candidateName ->
                recipientMatches(candidateName, recipientName)
            }
        }
        val hook = matchedHook ?: return false

        return runCatching {
            markSentReply(messageText)
            val intent = Intent()
            val bundle = Bundle()
            for (input in hook.remoteInputs) {
                bundle.putCharSequence(input.resultKey, messageText)
            }
            RemoteInput.addResultsToIntent(hook.remoteInputs, intent, bundle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            }
            hook.action.actionIntent.send(context, 0, intent)
            true
        }.getOrDefault(false)
    }

    fun setConnected(connected: Boolean, statusText: String) {
        _isListenerConnected.value = connected
        _lastDiagnosticEvent.value = statusText
    }

    fun recordEvent(event: String) {
        _lastDiagnosticEvent.value = event
    }

    fun markIncomingHandled(messageText: String) {
        val norm = normalizeText(messageText)
        if (norm.isBlank()) return
        val now = System.currentTimeMillis()
        handledMessages[norm] = now
        if (handledMessages.size > 120) {
            handledMessages.entries.removeIf { now - it.value > 60_000L }
        }
    }

    fun wasIncomingHandledRecently(messageText: String, windowMs: Long = 20_000L): Boolean {
        val norm = normalizeText(messageText)
        val ts = handledMessages[norm] ?: return false
        return System.currentTimeMillis() - ts < windowMs
    }

    fun markSentReply(replyText: String) {
        val norm = normalizeText(replyText)
        if (norm.isBlank()) return
        val now = System.currentTimeMillis()
        ownSentReplies[norm] = now
        if (ownSentReplies.size > 80) {
            ownSentReplies.entries.removeIf { now - it.value > 90_000L }
        }
    }

    fun isOwnRecentReply(incomingText: String): Boolean {
        val norm = normalizeText(incomingText)
        if (norm.isBlank()) return false
        val now = System.currentTimeMillis()
        return ownSentReplies.entries.any { (sentNorm, ts) ->
            now - ts < 90_000L && (norm == sentNorm || (sentNorm.length > 18 && norm.contains(sentNorm.take(24))))
        }
    }

    fun requestRebind(context: Context) {
        if (DeviceContextDetector.hasNotificationListenerPermission(context)) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(context, ReplyNotificationListenerService::class.java)
                )
            }
        }
    }

    private fun normalizeText(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), " ").take(160)
}

class ReplyNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: EchoRepository

    override fun onCreate() {
        super.onCreate()
        repository = EchoRepository.getInstance(applicationContext)
        ReplyPipeline.init(applicationContext)
        ReplyListenerBus.attachService(this)
        ReplyHookRegistry.liveLookup = { key -> findLiveHookForConversation(key) }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        ReplyListenerBus.attachService(this)
        ReplyHookRegistry.liveLookup = { key -> findLiveHookForConversation(key) }
        ReplyListenerBus.setConnected(true, "Listener connected & watching chats/SMS")
        Log.i(TAG, "NotificationListenerService connected")
        serviceScope.launch { recoverAfterRestart() }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        ReplyListenerBus.setConnected(false, "Listener disconnected — rebinding...")
        ReplyListenerBus.requestRebind(applicationContext)
    }

    override fun onDestroy() {
        ReplyHookRegistry.liveLookup = null
        ReplyListenerBus.attachService(null)
        ReplyListenerBus.setConnected(false, "Listener stopped")
        serviceScope.cancel()
        super.onDestroy()
    }

    /** Used by scheduled social messages (legacy name-based lookup). */
    fun findLiveActiveHook(
        appPackage: String,
        matcher: (String) -> Boolean
    ): ReplyListenerBus.ActiveReplyHook? {
        val active = runCatching { activeNotifications }.getOrNull() ?: return null
        for (sbn in active) {
            val pkg = sbn.packageName ?: continue
            if (appPackage.isNotBlank() && pkg != appPackage) continue
            val notification = sbn.notification ?: continue
            val action = NotificationParser.findReplyAction(notification) ?: continue
            val inputs = action.remoteInputs ?: continue
            if (inputs.isEmpty()) continue
            val extras = notification.extras ?: continue
            val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
            val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val matchedTarget = listOf(convTitle, rawTitle).filter { it.isNotBlank() }.firstOrNull { matcher(it) }
            if (matchedTarget != null) {
                return ReplyListenerBus.ActiveReplyHook(pkg, matchedTarget, action, inputs)
            }
        }
        return null
    }

    /** Newest live reply action for a conversation key (fixes stale PendingIntents). */
    private fun findLiveHookForConversation(conversationKey: String): ReplyHook? {
        val pkg = conversationKey.substringBefore('|')
        val active = runCatching { activeNotifications }.getOrNull() ?: return null
        return active
            .filter { it.packageName == pkg && it.notification != null && !NotificationParser.isGroupSummary(it.notification) }
            .sortedByDescending { it.postTime }
            .firstNotNullOfOrNull { sbn ->
                runCatching { NotificationParser.parse(sbn) }.getOrNull()
                    ?.takeIf { it.conversationKey == conversationKey }
                    ?.hook
            }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        if (NotificationParser.isOngoing(notification)) return
        // Only chat-like notifications: they must expose a quick-reply action.
        if (NotificationParser.findReplyAction(notification) == null) return
        serviceScope.launch { handlePosted(sbn) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        super.onNotificationRemoved(sbn, rankingMap, reason)
        // The owner tapped the chat notification → they are handling it personally.
        if (sbn == null || reason != REASON_CLICK || sbn.packageName == packageName) return
        serviceScope.launch {
            runCatching { NotificationParser.parse(sbn) }.getOrNull()?.let { parsed ->
                ReplyPipeline.onOwnerReplied(applicationContext, parsed.conversationKey, "You opened this chat — auto-reply cancelled")
                repository.clearPendingForConversation(parsed.conversationKey, parsed.chatTitle)
            }
        }
    }

    private suspend fun handlePosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        val parsed = runCatching { NotificationParser.parse(sbn) }
            .onFailure { Log.w(TAG, "Unable to parse notification from $pkg: ${it.javaClass.simpleName}") }
            .getOrNull() ?: return
        val appLabel = SupportedMessagingApps.labelFor(pkg)
        parsed.hook?.let { ReplyHookRegistry.update(it) }
        // Keep the legacy name-based cache alive for scheduled social messages.
        parsed.hook?.let { h ->
            ReplyListenerBus.cacheReplyHook(pkg, parsed.chatTitle, h.action, h.remoteInputs)
        }

        runCatching {
            repository.recordCapability(pkg, appLabel) { cap ->
                cap.copy(
                    messagingStyle = cap.messagingStyle || parsed.usedMessagingStyle,
                    senderIdentified = cap.senderIdentified || parsed.senderIdentified,
                    groupIdentified = cap.groupIdentified || parsed.isGroup,
                    contentAccess = cap.contentAccess || parsed.messages.any { it.text.isNotBlank() },
                    imageAccess = cap.imageAccess || parsed.messages.any { it.imageUris.isNotEmpty() || it.inlinePicture != null },
                    replyAction = cap.replyAction || parsed.hook != null,
                    reactionAction = cap.reactionAction || (parsed.hook?.reactionActions?.isNotEmpty() == true),
                    lastNote = if (parsed.messages.any { it.mentionsHiddenImage }) "Images are shown only as a placeholder (not accessible)" else cap.lastNote
                )
            }
        }

        if (parsed.lastMessageFromSelf) {
            // The owner (or our own auto-reply) is the newest message in the thread.
            if (!ReplyListenerBus.isOwnRecentReply(parsed.lastSelfText)) {
                ReplyPipeline.onOwnerReplied(applicationContext, parsed.conversationKey, "You replied yourself — auto-reply cancelled")
            }
            return
        }
        val fresh = parsed.messages.filter { !ReplyListenerBus.isOwnRecentReply(it.text) }
        if (fresh.isEmpty()) return
        fresh.forEach { ReplyListenerBus.markIncomingHandled(it.text) }
        val display = if (parsed.isGroup) "Group ${parsed.chatTitle}" else parsed.chatTitle
        ReplyListenerBus.setConnected(true, "Received from $display ($appLabel)")
        ReplyPipeline.submit(
            applicationContext,
            ConversationEnvelope(
                appPackage = pkg,
                appLabel = appLabel,
                conversationKey = parsed.conversationKey,
                chatTitle = parsed.chatTitle,
                isGroup = parsed.isGroup,
                channel = ReplyChannel.Notification
            ),
            fresh
        )
    }

    /**
     * Process-death / reboot recovery: replays the still-visible chat notifications (already
     * processed message ids are skipped by the ledger) and closes out pending messages whose
     * notification is gone, with a clear log entry instead of a silent loss.
     */
    private suspend fun recoverAfterRestart() {
        delay(1500L)
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        val liveKeys = HashSet<String>()
        active.forEach { sbn ->
            val n = sbn.notification ?: return@forEach
            if (sbn.packageName == packageName || NotificationParser.isOngoing(n)) return@forEach
            if (NotificationParser.findReplyAction(n) == null) return@forEach
            NotificationParser.parse(sbn)?.let { liveKeys += it.conversationKey }
            handlePosted(sbn)
        }
        val pending = runCatching { repository.getAllPending() }.getOrDefault(emptyList())
        pending.groupBy { it.conversationKey }.forEach { (key, items) ->
            if (key !in liveKeys && !key.startsWith("sms|")) {
                val first = items.first()
                repository.insertLog(
                    ReplyLogEntity(
                        senderName = if (first.isGroup) "group:${first.chatName}" else first.chatName,
                        appPackage = first.appPackage,
                        appLabel = SupportedMessagingApps.labelFor(first.appPackage),
                        incomingMessage = items.joinToString("\n") { if (first.isGroup) "${it.sender}: ${it.text}" else it.text },
                        replyMessage = "",
                        providerUsed = "Recovery",
                        modelUsed = "-",
                        fallbackTrace = "App restarted while this reply was pending and the chat notification is gone, so it can no longer be answered automatically.",
                        latencyMs = 0L,
                        status = ReplyStatus.FAILED.name,
                        conversationKey = key,
                        messageCount = items.size,
                        errorCategory = "REPLY_ACTION_EXPIRED",
                        isGroup = first.isGroup,
                        groupName = if (first.isGroup) first.chatName else ""
                    )
                )
                items.forEach { repository.markProcessed(it.messageId, key) }
                repository.deletePendingConversation(key)
            }
        }
    }

    companion object {
        /** Exposed for diagnostics: whether this service currently has listener access. */
        fun hasAccess(context: Context): Boolean = DeviceContextDetector.hasNotificationListenerPermission(context)

        @Suppress("unused")
        private fun normalize(text: String): String = ChatIdentity.normalize(text)
    }
}
