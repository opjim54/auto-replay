package com.example.service

import android.app.Notification
import android.app.RemoteInput
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.example.engine.ChatIdentity
import java.util.concurrent.ConcurrentHashMap

/** One incoming chat message extracted from a notification (or an SMS broadcast). */
data class IncomingMessage(
    val messageId: String,
    val sender: String,
    val text: String,
    val timestamp: Long,
    val imageUris: List<Uri> = emptyList(),
    /** Inline picture (BigPictureStyle) attached to the newest message, if any. */
    val inlinePicture: Bitmap? = null,
    /** "📷 Photo" style placeholders: an image was sent but the app didn't expose it. */
    val mentionsHiddenImage: Boolean = false,
    /** Already-encoded JPEG images (sandbox tests). */
    val preloadedImages: List<ByteArray> = emptyList()
)

/** A notification's reply capability for one conversation (always resolved fresh before sending). */
data class ReplyHook(
    val appPackage: String,
    val conversationKey: String,
    val action: Notification.Action,
    val remoteInputs: Array<RemoteInput>,
    val notificationKey: String,
    val postTime: Long,
    val reactionActions: List<Notification.Action>
)

data class ParsedConversation(
    val appPackage: String,
    val conversationKey: String,
    val chatTitle: String,
    val isGroup: Boolean,
    val selfName: String,
    /** Unanswered incoming messages (after the owner's last message), oldest first. */
    val messages: List<IncomingMessage>,
    /** True when the newest message in the thread was written by the owner (manual reply). */
    val lastMessageFromSelf: Boolean,
    val lastSelfText: String,
    val hook: ReplyHook?,
    val usedMessagingStyle: Boolean,
    val senderIdentified: Boolean
)

/**
 * Converts a StatusBarNotification into a structured conversation using
 * NotificationCompat.MessagingStyle (per-message sender, timestamp and attachment URI).
 * Fixes the old behaviour where several notification updates were glued into one string and
 * each update triggered its own reply.
 */
object NotificationParser {
    private val HIDDEN_IMAGE_TEXT = Regex(
        "(?i)(📷|🖼|sent (a|an) (photo|image|picture)|sent \\d+ photos|^photo$|^image$|ছবি পাঠিয়েছে|ছবি)"
    )
    private val SUMMARY_TEXT = Regex("(?i)^\\d+\\s+(new\\s+)?messages?(\\s+from\\s+\\d+\\s+chats?)?$")

    /** Remembers the first time a conversation was seen, to ignore old history on first sight. */
    private val firstSeen = ConcurrentHashMap<String, Long>()
    private const val HISTORY_GRACE_MS = 15 * 60 * 1000L

    fun findReplyAction(notification: Notification): Notification.Action? {
        val standard = notification.actions.orEmpty().toList()
        val wearable = Notification.WearableExtender(notification).actions.orEmpty()
        val withInput = (standard + wearable).filter { a -> a.remoteInputs?.isNotEmpty() == true }
        if (withInput.isEmpty()) return null
        return withInput.firstOrNull { a ->
            val freeForm = a.remoteInputs?.any { it.allowFreeFormInput } == true
            val title = a.title?.toString()?.lowercase().orEmpty()
            freeForm && ("reply" in title || "send" in title || "message" in title || "উত্তর" in title || "জবাব" in title)
        } ?: withInput.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true } ?: withInput.firstOrNull()
    }

    /** Non-text actions that look like official reactions ("Like", "❤️", "React"). */
    fun findReactionActions(notification: Notification): List<Notification.Action> =
        notification.actions.orEmpty().filter { a ->
            val t = a.title?.toString()?.lowercase().orEmpty()
            a.remoteInputs.isNullOrEmpty() && ("react" in t || "like" in t || t.any { ch -> ch.code > 0x2600 })
        }

    fun isSummaryText(text: String): Boolean = SUMMARY_TEXT.matches(text.trim().lowercase())

    @Suppress("DEPRECATION")
    fun parse(sbn: StatusBarNotification): ParsedConversation? {
        val notification = sbn.notification ?: return null
        val pkg = sbn.packageName ?: return null
        val extras: Bundle = notification.extras ?: return null
        val replyAction = findReplyAction(notification)
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification) }.getOrNull()

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.let { ChatIdentity.clean(it) }.orEmpty()
        val convTitleExtra = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.let { ChatIdentity.clean(it) }.orEmpty()
        val selfName = (style?.user?.name?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()).orEmpty().let { ChatIdentity.clean(it) }
        val selfKey = style?.user?.key

        if (style != null && style.messages.isNotEmpty()) {
            val all = style.messages
            fun isSelf(m: NotificationCompat.MessagingStyle.Message): Boolean {
                val p = m.person ?: return true
                if (selfKey != null && p.key == selfKey) return true
                val name = p.name?.toString()?.let { ChatIdentity.clean(it) }.orEmpty()
                return name.isNotBlank() && selfName.isNotBlank() && name.equals(selfName, ignoreCase = true)
            }
            val distinctSenders = all.filter { !isSelf(it) }
                .mapNotNull { it.person?.name?.toString()?.let { n -> ChatIdentity.normalize(n) } }
                .toSet()
            val convTitle = style.conversationTitle?.toString()?.let { ChatIdentity.clean(it) }.orEmpty().ifBlank { convTitleExtra }
            val latestOther = all.lastOrNull { !isSelf(it) }?.person?.name?.toString()?.let { ChatIdentity.clean(it) }.orEmpty()
            val isGroup = style.isGroupConversation ||
                extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
                distinctSenders.size >= 2 ||
                (convTitle.isNotBlank() && latestOther.isNotBlank() && !ChatIdentity.namesMatch(convTitle, latestOther))
            val chatTitle = when {
                isGroup -> convTitle.ifBlank { rawTitle.substringBefore(":").trim().ifBlank { rawTitle } }
                latestOther.isNotBlank() -> latestOther
                else -> rawTitle.ifBlank { convTitle }
            }
            if (chatTitle.isBlank()) return null
            val key = ChatIdentity.conversationKey(pkg, isGroup, chatTitle)
            val now = System.currentTimeMillis()
            val firstSight = firstSeen.putIfAbsent(key, now) == null
            if (firstSeen.size > 500) firstSeen.entries.removeIf { now - it.value > 24 * 60 * 60 * 1000L }

            val lastSelfIndex = all.indexOfLast { isSelf(it) }
            val tail = all.drop(lastSelfIndex + 1)
            val inlinePic = extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)
            val messages = tail.mapIndexedNotNull { idx, m ->
                val sender = m.person?.name?.toString()?.let { ChatIdentity.clean(it) }.orEmpty().ifBlank { chatTitle }
                val text = m.text?.toString()?.let { ChatIdentity.clean(it) }.orEmpty()
                val ts = if (m.timestamp > 0) m.timestamp else sbn.postTime
                if (firstSight && now - ts > HISTORY_GRACE_MS) return@mapIndexedNotNull null
                val uri = m.dataUri?.takeIf { (m.dataMimeType ?: "").startsWith("image/") }
                val isLast = idx == tail.lastIndex
                val hidden = uri == null && text.isNotBlank() && HIDDEN_IMAGE_TEXT.containsMatchIn(text)
                if (text.isBlank() && uri == null && !(isLast && inlinePic != null)) return@mapIndexedNotNull null
                IncomingMessage(
                    messageId = ChatIdentity.messageId(key, sender, ts, text + (uri?.toString() ?: "")),
                    sender = sender,
                    text = if (hidden) "" else text,
                    timestamp = ts,
                    imageUris = listOfNotNull(uri),
                    inlinePicture = if (isLast) inlinePic else null,
                    mentionsHiddenImage = hidden
                )
            }
            val last = all.last()
            return ParsedConversation(
                appPackage = pkg,
                conversationKey = key,
                chatTitle = chatTitle,
                isGroup = isGroup,
                selfName = selfName,
                messages = messages,
                lastMessageFromSelf = isSelf(last),
                lastSelfText = if (isSelf(last)) last.text?.toString().orEmpty() else "",
                hook = buildHook(pkg, key, sbn, replyAction),
                usedMessagingStyle = true,
                senderIdentified = latestOther.isNotBlank()
            )
        }

        // ---- Plain notification (no MessagingStyle) ----
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()).orEmpty().let { ChatIdentity.clean(it) }
        if (text.isBlank() || isSummaryText(text)) return null
        val colonSplit = if (":" in rawTitle) {
            val left = rawTitle.substringBefore(":").trim()
            val right = rawTitle.substringAfter(":").trim()
            if (left.isNotBlank() && right.isNotBlank()) left to right else null
        } else null
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || colonSplit != null ||
            (convTitleExtra.isNotBlank() && rawTitle.isNotBlank() && !ChatIdentity.namesMatch(convTitleExtra, rawTitle))
        val chatTitle = when {
            isGroup && convTitleExtra.isNotBlank() -> convTitleExtra
            isGroup && colonSplit != null -> colonSplit.first
            else -> rawTitle.ifBlank { convTitleExtra }
        }
        if (chatTitle.isBlank()) return null
        val sender = when {
            isGroup && colonSplit != null -> colonSplit.second
            isGroup && rawTitle.isNotBlank() && rawTitle != chatTitle -> rawTitle
            isGroup && ":" in text -> text.substringBefore(":").trim()
            else -> chatTitle
        }
        val body = if (isGroup && ":" in text && text.substringBefore(":").trim() == sender) text.substringAfter(":").trim() else text
        val key = ChatIdentity.conversationKey(pkg, isGroup, chatTitle)
        val bucket = sbn.postTime / (10 * 60 * 1000L)
        val hidden = HIDDEN_IMAGE_TEXT.containsMatchIn(body)
        val pic = extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)
        val msg = IncomingMessage(
            messageId = ChatIdentity.messageId(key, sender, bucket, body),
            sender = sender,
            text = if (hidden && pic == null) "" else body,
            timestamp = sbn.postTime,
            inlinePicture = pic,
            mentionsHiddenImage = hidden && pic == null
        )
        return ParsedConversation(
            appPackage = pkg,
            conversationKey = key,
            chatTitle = chatTitle,
            isGroup = isGroup,
            selfName = selfName,
            messages = listOf(msg),
            lastMessageFromSelf = false,
            lastSelfText = "",
            hook = buildHook(pkg, key, sbn, replyAction),
            usedMessagingStyle = false,
            senderIdentified = sender.isNotBlank()
        )
    }

    private fun buildHook(pkg: String, key: String, sbn: StatusBarNotification, action: Notification.Action?): ReplyHook? {
        val inputs = action?.remoteInputs ?: return null
        if (inputs.isEmpty()) return null
        return ReplyHook(
            appPackage = pkg,
            conversationKey = key,
            action = action,
            remoteInputs = inputs,
            notificationKey = sbn.key,
            postTime = sbn.postTime,
            reactionActions = findReactionActions(sbn.notification)
        )
    }

    fun isOngoing(notification: Notification): Boolean =
        (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

    fun isGroupSummary(notification: Notification): Boolean =
        (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

    fun sdkAtLeastP(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
}

/**
 * Latest reply hook per conversation. Before every send the pipeline asks the live listener for
 * the CURRENT notification's action — the root fix for stale PendingIntents ("Error (-)").
 */
object ReplyHookRegistry {
    private val hooks = ConcurrentHashMap<String, ReplyHook>()

    @Volatile
    var liveLookup: ((String) -> ReplyHook?)? = null

    fun update(hook: ReplyHook) {
        hooks.merge(hook.conversationKey, hook) { old, new -> if (new.postTime >= old.postTime) new else old }
        if (hooks.size > 300) {
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            hooks.entries.removeIf { it.value.postTime < cutoff }
        }
    }

    fun cached(conversationKey: String): ReplyHook? = hooks[conversationKey]

    /** Live notification first (newest PendingIntent), cached hook as fallback. */
    fun fresh(conversationKey: String): ReplyHook? =
        runCatching { liveLookup?.invoke(conversationKey) }.getOrNull()?.also { update(it) } ?: hooks[conversationKey]

    fun forget(conversationKey: String) {
        hooks.remove(conversationKey)
    }
}
