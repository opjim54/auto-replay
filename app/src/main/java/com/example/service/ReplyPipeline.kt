package com.example.service

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ai.AiFallbackEngine
import com.example.ai.AiReplyResult
import com.example.ai.ClassifiedError
import com.example.ai.ErrorClassifier
import com.example.ai.MemoryService
import com.example.ai.MemoryTurnResult
import com.example.ai.NoEligibleProviderException
import com.example.ai.RouteRequest
import com.example.ai.RouteTask
import com.example.data.EchoRepository
import com.example.data.local.ChatType
import com.example.data.local.ConversationProfileEntity
import com.example.data.local.EchoSettings
import com.example.data.local.ErrorCategory
import com.example.data.local.GroupChatRuleEntity
import com.example.data.local.OfflineTopicEntity
import com.example.data.local.PendingMessageEntity
import com.example.data.local.ReplyLogEntity
import com.example.data.local.ReplyStatus
import com.example.data.local.SupportedMessagingApps
import com.example.device.DeviceContextDetector
import com.example.engine.AddressForm
import com.example.engine.AddressingPolicy
import com.example.engine.AddressingValidator
import com.example.engine.ChatIdentity
import com.example.engine.EmojiKnowledge
import com.example.engine.GenderPresentation
import com.example.engine.GroupMemberMatcher
import com.example.engine.GroupReplyGatekeeper
import com.example.engine.LanguageStyleDetector
import com.example.engine.MemoryBrain
import com.example.engine.MemoryCommand
import com.example.engine.OfflineAssistantPolicy
import com.example.engine.OfflineTopicExtractor
import com.example.engine.Personality
import com.example.engine.PersonalitySelector
import com.example.engine.PromptComposer
import com.example.engine.ReactionPlanner
import com.example.engine.RelationshipKind
import com.example.engine.ReplyContext
import com.example.engine.ReplyQualityGuard
import com.example.engine.ResponseLength
import com.example.engine.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.pow

private const val TAG = "ReplyPipeline"
private const val MAX_BUFFER = 25
private const val MAX_RESTARTS = 2
private const val MAX_RETRIES = 3
private const val MAX_IMAGES = 4
private const val CONCURRENT_AI_CALLS = 4

/** Where a generated reply goes. */
sealed interface ReplyChannel {
    data object Notification : ReplyChannel
    data class Sms(val number: String) : ReplyChannel
    data object Preview : ReplyChannel
}

data class ConversationEnvelope(
    val appPackage: String,
    val appLabel: String,
    val conversationKey: String,
    val chatTitle: String,
    val isGroup: Boolean,
    val channel: ReplyChannel
)

/**
 * Multi-conversation reply engine.
 *
 *  - One queue + one coroutine per conversation: different chats/groups are processed in
 *    parallel (bounded by a semaphore), a slow chat never blocks the others, and messages of
 *    different conversations can never be mixed.
 *  - Consecutive messages are aggregated with a debounce window (capped by a max wait) and
 *    answered with ONE coherent reply. If more messages arrive while the AI is still writing, the
 *    draft is discarded and regenerated with everything (at most twice) before sending.
 *  - Stable per-message ids + a persistent processed-ids ledger = idempotent, no duplicate replies.
 *  - Pending messages are persisted; after a crash/restart they are recovered from the live
 *    notifications. Transient AI failures are retried with backoff; the reply action is resolved
 *    FRESH right before sending.
 */
object ReplyPipeline {
    private lateinit var appContext: Context
    private lateinit var repository: EchoRepository
    private lateinit var aiEngine: AiFallbackEngine
    private lateinit var memoryService: MemoryService
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val aiSlots = Semaphore(CONCURRENT_AI_CALLS)
    private val states = ConcurrentHashMap<String, ConvState>()
    @Volatile
    private var initialized = false

    private enum class Phase { IDLE, WAITING, GENERATING, SENDING }

    private class ConvState(val key: String) {
        val buffer = ArrayList<IncomingMessage>()
        val appendedToMemory = HashSet<String>()
        val memoryHandled = HashSet<String>()
        var memoryNote: MemoryTurnResult? = null
        var envelope: ConversationEnvelope? = null
        var firstArrival = 0L
        var lastArrival = 0L
        var job: Job? = null
        var generation = 0
        var phase = Phase.IDLE
        var restarts = 0
        var retryCount = 0
        var pendingRerun = false
        var batchId = ""
        var lastPersonality: Personality? = null
        var lastPersonalityAt = 0L
        /** Fingerprint of everything that shapes a reply for this chat (profile, members, memory, persona settings). */
        var configFingerprint = ""
        /** When this process last saw the chat's configuration change (0 = never). */
        var configChangedAt = 0L
    }

    /** Snapshot of the configuration a reply was generated with. */
    private data class ConfigSnapshot(val fingerprint: String, val changedAt: Long)

    /** Only the settings that change how a reply is written (telemetry/backup bookkeeping excluded). */
    private fun personaSignature(s: EchoSettings): String = listOf(
        s.replyIdentity, s.responseLength, s.languageMatchMode, s.preferredLanguage, s.defaultPersonality,
        s.characterMode, s.enabledPersonalities.sorted().joinToString(","), s.genderPresentation,
        s.personalityIntensity, s.formality, s.romanticTone, s.humorLevel, s.emojiLevel, s.poeticLanguage,
        s.useSlang, s.customPersonalityText, s.ownerName, s.accountName, s.customOfflineMessage,
        s.useExactCustomOfflineMessage, s.shareContactNotesWithAi, s.privacyFirstMode, s.memoryEnabled
    ).joinToString("\u0001")

    /**
     * Reads the LATEST saved configuration for a chat straight from the database. Never cached:
     * this is what guarantees an edit to notes / character / memory / members applies to the very
     * next reply (and forces a regeneration if it lands while a reply is being written).
     */
    private suspend fun configSnapshot(
        settings: EchoSettings,
        profile: ConversationProfileEntity?,
        isGroup: Boolean,
        chatId: String
    ): ConfigSnapshot {
        val members = if (isGroup && profile != null) {
            runCatching { repository.getGroupMembers(profile.id) }.getOrDefault(emptyList())
        } else emptyList()
        val memories = runCatching { repository.getSavedMemories(chatId) }.getOrDefault(emptyList())
        val memoryVersion = memories.maxOfOrNull { it.updatedAt } ?: 0L
        val fp = ChatIdentity.sha1(
            listOf(
                profile?.toString().orEmpty(),
                members.sortedBy { it.id }.toString(),
                personaSignature(settings),
                "${memories.size}:$memoryVersion"
            ).joinToString("|")
        )
        val changedAt = maxOf(
            profile?.updatedAt ?: 0L,
            members.maxOfOrNull { it.updatedAt } ?: 0L,
            settings.configUpdatedAt,
            memoryVersion
        )
        return ConfigSnapshot(fp, changedAt)
    }

    private enum class OutcomeKind { DONE, RETRY_LATER, PENDING_STOP }
    private data class Outcome(val kind: OutcomeKind, val retryInMs: Long = 0L)

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            repository = EchoRepository.getInstance(appContext)
            aiEngine = AiFallbackEngine(repository)
            memoryService = MemoryService(repository, aiEngine)
            registerNetworkCallback()
            initialized = true
        }
    }

    val engine: AiFallbackEngine
        get() = aiEngine

    private fun registerNetworkCallback() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    retryAllPending("network restored")
                }
            })
        }.onFailure { Log.d(TAG, "Network callback status: ${it.javaClass.simpleName}") }
    }

    // ------------------------------------------------------------------------------------------
    // Intake
    // ------------------------------------------------------------------------------------------

    fun submit(context: Context, env: ConversationEnvelope, messages: List<IncomingMessage>) {
        init(context)
        if (messages.isEmpty()) return
        scope.launch {
            val fresh = messages.filter { m ->
                (m.text.isNotBlank() || m.imageUris.isNotEmpty() || m.inlinePicture != null ||
                    m.mentionsHiddenImage || m.preloadedImages.isNotEmpty()) &&
                    !ReplyListenerBus.isOwnRecentReply(m.text) &&
                    !repository.isProcessed(m.messageId)
            }
            if (fresh.isEmpty()) return@launch
            val state = states.getOrPut(env.conversationKey) { ConvState(env.conversationKey) }
            val added: List<IncomingMessage>
            synchronized(state) {
                val known = state.buffer.mapTo(HashSet()) { it.messageId }
                added = fresh.filter { it.messageId !in known }
                if (added.isEmpty()) return@launch
                val now = System.currentTimeMillis()
                if (state.buffer.isEmpty()) state.firstArrival = now
                state.lastArrival = now
                state.buffer.addAll(added)
                state.buffer.sortBy { it.timestamp }
                while (state.buffer.size > MAX_BUFFER) state.buffer.removeAt(0)
                state.envelope = env
            }
            added.forEach { m ->
                runCatching {
                    repository.savePending(
                        PendingMessageEntity(
                            messageId = m.messageId, conversationKey = env.conversationKey, appPackage = env.appPackage,
                            chatName = env.chatTitle, isGroup = env.isGroup, sender = m.sender, text = m.text.take(500),
                            hasImage = m.imageUris.isNotEmpty() || m.inlinePicture != null, messageTimestamp = m.timestamp
                        )
                    )
                }
            }
            ReplyListenerBus.recordEvent(
                "Queued ${added.size} msg from ${if (env.isGroup) "group ${env.chatTitle}" else env.chatTitle} (${env.appLabel})"
            )
            schedule(state)
        }
    }

    /** The owner replied manually in this chat → cancel the pending auto-reply. */
    fun onOwnerReplied(context: Context, conversationKey: String, reason: String) {
        init(context)
        val state = states[conversationKey]
        if (state == null) {
            scope.launch {
                runCatching { repository.clearPendingForConversation(conversationKey) }
            }
            return
        }
        val dropped: List<IncomingMessage>
        val env: ConversationEnvelope?
        synchronized(state) {
            if (state.phase == Phase.SENDING) return
            if (state.buffer.isEmpty()) {
                env = state.envelope
                dropped = emptyList()
            } else {
                state.job?.cancel()
                state.job = null
                state.generation++
                dropped = state.buffer.toList()
                env = state.envelope
                state.buffer.clear()
                state.phase = Phase.IDLE
                state.retryCount = 0
                state.restarts = 0
                state.batchId = ""
            }
        }
        scope.launch {
            if (dropped.isNotEmpty()) {
                dropped.forEach { repository.markProcessed(it.messageId, conversationKey) }
                repository.deletePendingByMessageIds(dropped.map { it.messageId })
                if (env != null) {
                    log(env, dropped, ReplyStatus.SKIPPED_USER_REPLIED, trace = reason)
                }
            }
            repository.clearPendingForConversation(
                conversationKey,
                env?.chatTitle.orEmpty(),
                (env?.channel as? ReplyChannel.Sms)?.number.orEmpty()
            )
        }
    }

    fun retryAllPending(reason: String) {
        if (!initialized) return
        states.values.forEach { s ->
            val idle = synchronized(s) { s.buffer.isNotEmpty() && s.phase == Phase.IDLE }
            if (idle) {
                synchronized(s) { s.retryCount = 0; s.lastArrival = 0L; s.firstArrival = 0L }
                schedule(s)
            }
        }
        scope.launch {
            val pending = runCatching { repository.getAllPending() }.getOrDefault(emptyList())
            if (pending.isNotEmpty()) {
                pending.groupBy { it.conversationKey }.forEach { (key, list) ->
                    val s = states.getOrPut(key) { ConvState(key) }
                    val needsSchedule = synchronized(s) {
                        if (s.buffer.isEmpty() && s.phase == Phase.IDLE) {
                            val first = list.first()
                            val env = s.envelope ?: ConversationEnvelope(
                                appPackage = first.appPackage,
                                appLabel = SupportedMessagingApps.labelFor(first.appPackage),
                                conversationKey = key,
                                chatTitle = first.chatName,
                                isGroup = first.isGroup,
                                channel = if (key.startsWith("sms|")) {
                                    val smsNum = key.substringAfter("sms|d|", key.removePrefix("sms|")).ifBlank { first.sender }
                                    ReplyChannel.Sms(smsNum)
                                } else ReplyChannel.Notification
                            )
                            s.envelope = env
                            list.forEach { p ->
                                s.buffer.add(
                                    IncomingMessage(
                                        messageId = p.messageId,
                                        sender = p.sender,
                                        text = p.text,
                                        timestamp = p.messageTimestamp
                                    )
                                )
                            }
                            s.retryCount = 0
                            s.firstArrival = 0L
                            s.lastArrival = 0L
                            true
                        } else false
                    }
                    if (needsSchedule) schedule(s)
                }
            }
        }
        ReplyListenerBus.recordEvent("Retrying pending replies ($reason)")
    }

    private fun schedule(state: ConvState) {
        synchronized(state) {
            val running = state.job
            if (running != null && running.isActive) {
                when (state.phase) {
                    Phase.SENDING -> { state.pendingRerun = true; return }
                    Phase.GENERATING -> {
                        if (state.restarts >= MAX_RESTARTS) { state.pendingRerun = true; return }
                        state.restarts++
                    }
                    else -> Unit
                }
                running.cancel()
            }
            state.generation++
            val gen = state.generation
            state.phase = Phase.WAITING
            state.job = scope.launch { runBatch(state, gen) }
        }
    }

    private fun readArrivalTimes(state: ConvState): Pair<Long, Long> =
        synchronized(state) { state.firstArrival to state.lastArrival }

    private fun startGeneratingBatch(state: ConvState, gen: Int): Pair<List<IncomingMessage>, ConversationEnvelope>? =
        synchronized(state) {
            if (gen != state.generation) null
            else {
                val batch = state.buffer.toList()
                val env = state.envelope ?: return@synchronized null
                state.phase = Phase.GENERATING
                if (state.batchId.isBlank()) state.batchId = UUID.randomUUID().toString().take(8)
                batch to env
            }
        }

    private fun finishDoneBatch(state: ConvState, ids: Set<String>) {
        synchronized(state) {
            state.buffer.removeAll { it.messageId in ids }
            state.appendedToMemory.removeAll(ids)
            state.memoryHandled.removeAll(ids)
            state.memoryNote = null
            state.retryCount = 0
            state.restarts = 0
            state.batchId = ""
            if (state.buffer.isEmpty()) { state.firstArrival = 0L; state.lastArrival = 0L }
        }
    }

    private fun incrementRetryCount(state: ConvState) {
        synchronized(state) { state.retryCount++ }
    }

    private fun resetRetryCount(state: ConvState) {
        synchronized(state) { state.retryCount = 0 }
    }

    private fun snapshotAndClearOnFailure(state: ConvState): Pair<ConversationEnvelope?, List<IncomingMessage>> =
        synchronized(state) {
            val env = state.envelope
            val batch = state.buffer.toList()
            if (env != null) state.buffer.clear()
            env to batch
        }

    private fun finalizeBatchState(state: ConvState, gen: Int): Boolean =
        synchronized(state) {
            if (gen == state.generation) {
                state.phase = Phase.IDLE
                state.job = null
                if (state.pendingRerun && state.buffer.isNotEmpty()) {
                    state.pendingRerun = false
                    state.firstArrival = System.currentTimeMillis()
                    state.lastArrival = state.firstArrival
                    true
                } else false
            } else false
        }

    private fun tryConsumeRetrySchedule(state: ConvState, gen: Int): Boolean =
        synchronized(state) {
            val stillCurrent = gen == state.generation && state.phase == Phase.IDLE && state.buffer.isNotEmpty()
            if (stillCurrent) {
                state.firstArrival = 0L
                state.lastArrival = 0L
            }
            stillCurrent
        }

    private suspend fun runBatch(state: ConvState, gen: Int) {
        var rerunDelay = -1L
        val wakeLock = (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EchoPilot::ReplyBatch")
        wakeLock.acquire(120_000L)
        try {
            val settings = repository.getSettingsOnce()
            // ---- debounce / aggregation window ----
            while (true) {
                val (first, last) = readArrivalTimes(state)
                val now = System.currentTimeMillis()
                val wait = min(
                    settings.aggregationWindowMs - (now - last),
                    settings.aggregationMaxWaitMs - (now - first)
                )
                if (wait <= 0) break
                delay(wait.coerceAtMost(1500L))
            }
            val startPair = startGeneratingBatch(state, gen) ?: return
            val batch = startPair.first
            val env = startPair.second
            if (batch.isEmpty()) return
            val outcome = process(state, env, batch, settings, gen)
            when (outcome.kind) {
                OutcomeKind.DONE -> {
                    val ids = batch.mapTo(HashSet()) { it.messageId }
                    finishDoneBatch(state, ids)
                    repository.deletePendingByMessageIds(ids.toList())
                }
                OutcomeKind.RETRY_LATER -> {
                    incrementRetryCount(state)
                    rerunDelay = outcome.retryInMs
                }
                OutcomeKind.PENDING_STOP -> resetRetryCount(state)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected pipeline error", e)
            val (env, batch) = snapshotAndClearOnFailure(state)
            if (env != null) {
                val ce = ErrorClassifier.classify(e)
                log(env, batch, ReplyStatus.FAILED, provider = "Error", trace = ce.message, category = ce.category)
                batch.forEach { repository.markProcessed(it.messageId, env.conversationKey) }
                repository.deletePendingByMessageIds(batch.map { it.messageId })
            }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
            val rerunNow = finalizeBatchState(state, gen)
            if (rerunNow) {
                schedule(state)
            } else if (rerunDelay >= 0) {
                scope.launch {
                    delay(rerunDelay)
                    if (tryConsumeRetrySchedule(state, gen)) {
                        schedule(state)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Processing one aggregated batch
    // ------------------------------------------------------------------------------------------

    private data class Generated(
        val ai: AiReplyResult?,
        val reply: String,
        val trace: String,
        val isEmergency: Boolean,
        val reaction: String?,
        val memoryActions: List<String>,
        /** Fingerprint of the configuration used; blank for template replies. */
        val configFingerprint: String = ""
    )

    private fun claimAppendedToMemory(state: ConvState, batch: List<IncomingMessage>): List<IncomingMessage> =
        synchronized(state) { batch.filter { state.appendedToMemory.add(it.messageId) } }

    private fun readFirstArrival(state: ConvState): Long =
        synchronized(state) { state.firstArrival }

    private fun transitionToSending(state: ConvState, gen: Int) {
        synchronized(state) {
            if (gen != state.generation) throw CancellationException("Superseded by newer messages")
            state.phase = Phase.SENDING
        }
    }

    private fun readRetryCount(state: ConvState): Int =
        synchronized(state) { state.retryCount }

    private fun syncConfigFreshness(state: ConvState, snapshot: ConfigSnapshot): Long =
        synchronized(state) {
            if (state.configFingerprint.isNotEmpty() && state.configFingerprint != snapshot.fingerprint) {
                state.lastPersonality = null
                state.lastPersonalityAt = 0L
                state.configChangedAt = System.currentTimeMillis()
            }
            state.configFingerprint = snapshot.fingerprint
            maxOf(state.configChangedAt, snapshot.changedAt)
        }

    private fun getUnhandledMemoryBatch(state: ConvState, batch: List<IncomingMessage>): List<IncomingMessage> =
        synchronized(state) { batch.filter { it.messageId !in state.memoryHandled } }

    private fun markMemoryHandled(state: ConvState, batch: List<IncomingMessage>, res: MemoryTurnResult) {
        synchronized(state) {
            batch.forEach { state.memoryHandled += it.messageId }
            state.memoryNote = res
        }
    }

    private fun readRecentPersonality(state: ConvState, now: Long): Personality? =
        synchronized(state) { if (now - state.lastPersonalityAt < 20 * 60_000L) state.lastPersonality else null }

    private fun saveRecentPersonality(state: ConvState, personality: Personality, now: Long) {
        synchronized(state) {
            state.lastPersonality = personality
            state.lastPersonalityAt = now
        }
    }

    private suspend fun process(
        state: ConvState,
        env: ConversationEnvelope,
        batch: List<IncomingMessage>,
        settings: EchoSettings,
        gen: Int
    ): Outcome {
        val pkg = env.appPackage
        val isSms = env.channel is ReplyChannel.Sms
        val start = System.currentTimeMillis()

        // ---- hard gates (nothing is stored or sent for these) ----
        if (!settings.autoReplyEnabled) {
            ReplyListenerBus.recordEvent("Skipped ${env.chatTitle}: Master Auto-Reply is OFF")
            return done(env, batch)
        }
        if (!isSms) {
            val disabled = pkg in settings.disabledPackages
            val allowedOther = SupportedMessagingApps.isKnown(pkg) || settings.autoDetectOtherReplyApps
            if (disabled || !allowedOther) {
                log(env, batch, ReplyStatus.SKIPPED_APP_DISABLED, trace = "Auto-reply is turned OFF for ${env.appLabel} (Command → Platforms)")
                return done(env, batch)
            }
        } else if ("com.google.android.apps.messaging" in settings.disabledPackages &&
            "com.samsung.android.messaging" in settings.disabledPackages
        ) {
            return done(env, batch)
        }

        var groupRule: GroupChatRuleEntity? = null
        if (env.isGroup) {
            if (!settings.groupAutoReplyEnabled) {
                log(env, batch, ReplyStatus.SKIPPED_GROUP_DISABLED, trace = "Group Auto-Reply is OFF (Command → Group Chats)",
                    category = ErrorCategory.GROUP_NOT_ALLOWED)
                return done(env, batch)
            }
            val entry = repository.findGroupListEntry(env.chatTitle, pkg)
            if (entry?.listType == "BLOCK") {
                log(env, batch, ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED, trace = "Group '${env.chatTitle}' is in your Blocked Groups list",
                    category = ErrorCategory.GROUP_NOT_ALLOWED)
                return done(env, batch)
            }
            if (settings.groupWhitelistOnly && entry == null) {
                log(
                    env, batch, ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED,
                    trace = "Group '${env.chatTitle}' is not in your Allowed Groups list. Use “Allow this group” on this log entry to add it.",
                    category = ErrorCategory.GROUP_NOT_ALLOWED
                )
                return done(env, batch)
            }
            groupRule = entry
        }

        val chatType = if (env.isGroup) ChatType.GROUP else ChatType.DIRECT
        val profile = repository.findProfile(env.chatTitle, pkg, chatType)
        if (profile != null && !profile.autoReplyEnabled) {
            log(env, batch, ReplyStatus.SKIPPED_CONTACT_DISABLED, trace = "Auto-reply disabled in ${if (env.isGroup) "Group" else "Contact"} Details for ${profile.displayName}")
            return done(env, batch)
        }
        if (env.isGroup && profile != null && profile.allowedSenders.isNotBlank()) {
            val allowed = profile.allowedSenders.split(",", "\n").map { it.trim() }.filter { it.isNotBlank() }
            val anyAllowed = batch.any { m -> allowed.any { ChatIdentity.namesMatch(it, m.sender) } }
            if (!anyAllowed) {
                log(env, batch, ReplyStatus.SKIPPED_GROUP_NOT_ALLOWED, trace = "None of the senders are in this group's Allowed Senders list",
                    category = ErrorCategory.GROUP_NOT_ALLOWED)
                return done(env, batch)
            }
        }
        val blacklist = repository.getAllBlacklistOnce()
        val blacklisted = blacklist.firstOrNull { rule ->
            val appMatches = rule.appPackage.isBlank() || rule.appPackage == pkg
            appMatches && (env.chatTitle.contains(rule.contactOrKeyword, ignoreCase = true) ||
                batch.any { m -> m.sender.contains(rule.contactOrKeyword, true) || m.text.contains(rule.contactOrKeyword, true) })
        }
        if (blacklisted != null) {
            log(env, batch, ReplyStatus.SKIPPED_BLACKLIST, trace = "Matched blacklist entry '${blacklisted.contactOrKeyword}'")
            return done(env, batch)
        }

        // ---- short-term memory (sliding window per chat / group) ----
        val chatId = env.conversationKey
        val window = repository.getChatWindow(chatId, settings.shortTermWindow)
        if (settings.memoryEnabled) {
            val toAppend = claimAppendedToMemory(state, batch)
            toAppend.forEach { m ->
                repository.appendChatMemory(
                    chatId, chatType, env.chatTitle, pkg, m.sender,
                    m.text.ifBlank { if (m.imageUris.isNotEmpty() || m.inlinePicture != null || m.mentionsHiddenImage) "[image]" else "" },
                    isOutgoing = false, timestamp = m.timestamp, window = settings.shortTermWindow
                )
            }
        }

        // ---- soft gates (owner is present) ----
        val fg = if (settings.skipActiveForegroundApp) DeviceContextDetector.getForegroundPackage(appContext) else null
        if (!isSms && (pkg in settings.excludedLoggedInPackages || pkg == fg)) {
            log(env, batch, ReplyStatus.SKIPPED_LOGGED_IN_APP, trace = "You are active in ${env.appLabel} — auto-reply skipped")
            return done(env, batch)
        }
        if (!settings.alwaysReplyMode && DeviceContextDetector.isPhoneActivelyInUse(appContext)) {
            log(env, batch, ReplyStatus.SKIPPED_PHONE_ACTIVE, trace = "Smart Idle Guard: phone is in use ('Pause While Using Phone' is ON)")
            return done(env, batch)
        }
        if (!settings.privacyConsentAccepted) {
            log(env, batch, ReplyStatus.PENDING, provider = "Waiting", category = ErrorCategory.PRIVACY_BLOCKED,
                trace = "Accept the AI data-sharing consent (Command tab) before chats can be sent to AI providers. Reply kept pending.")
            return Outcome(OutcomeKind.PENDING_STOP)
        }

        // ---- generate ----
        val generatedOrNull: Generated? = try {
            generate(state, env, batch, settings, profile, groupRule, window, preview = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return handleGenerationFailure(state, env, batch, e, start)
        }
        if (generatedOrNull == null) {
            log(env, batch, ReplyStatus.SKIPPED_NO_REPLY_NEEDED, provider = "AI decision", trace = "AI decided these group messages don't need a reply from you")
            return done(env, batch)
        }
        var generated: Generated = generatedOrNull

        // ---- natural minimum delay + presence re-check ----
        val minSendAt = readFirstArrival(state) + settings.replyDelaySeconds * 1000L
        val remaining = minSendAt - System.currentTimeMillis()
        if (remaining > 0) delay(remaining)
        val fresh = repository.getSettingsOnce()

        // ---- configuration changed while this reply was being prepared? regenerate once ----
        if (generated.configFingerprint.isNotBlank()) {
            val latestProfile = repository.findProfile(env.chatTitle, pkg, chatType)
            val latest = configSnapshot(fresh, latestProfile, env.isGroup, chatId)
            if (latest.fingerprint != generated.configFingerprint) {
                ReplyListenerBus.recordEvent("Settings for ${env.chatTitle} changed during generation — regenerating with the new configuration")
                val regenerated = try {
                    generate(state, env, batch, fresh, latestProfile, groupRule, window, preview = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return handleGenerationFailure(state, env, batch, e, start)
                }
                if (regenerated == null) {
                    log(env, batch, ReplyStatus.SKIPPED_NO_REPLY_NEEDED, provider = "AI decision", trace = "AI decided these group messages don't need a reply (after settings update)")
                    return done(env, batch)
                }
                generated = regenerated.copy(trace = regenerated.trace + " | regenerated: settings changed before sending")
            }
        }
        if (!fresh.autoReplyEnabled) return done(env, batch)
        val fgNow = if (fresh.skipActiveForegroundApp) DeviceContextDetector.getForegroundPackage(appContext) else null
        if (!isSms && (pkg == fgNow || pkg in fresh.excludedLoggedInPackages)) {
            log(env, batch, ReplyStatus.SKIPPED_LOGGED_IN_APP, trace = "You opened ${env.appLabel} before the reply was sent")
            return done(env, batch)
        }
        if (!fresh.alwaysReplyMode && DeviceContextDetector.isPhoneActivelyInUse(appContext)) {
            log(env, batch, ReplyStatus.SKIPPED_PHONE_ACTIVE, trace = "You picked up the phone before the reply was sent")
            return done(env, batch)
        }
        transitionToSending(state, gen)

        // ---- send (exactly once) ----
        val sendError: ClassifiedError? = when (val ch = env.channel) {
            is ReplyChannel.Notification -> sendViaNotification(env.conversationKey, generated.reply)
            is ReplyChannel.Sms -> sendSms(ch.number, generated.reply)
            ReplyChannel.Preview -> null
        }
        val processing = System.currentTimeMillis() - start
        if (sendError != null) {
            batch.forEach { repository.markProcessed(it.messageId, env.conversationKey) }
            log(
                env, batch, ReplyStatus.FAILED, reply = generated.reply, provider = generated.ai?.providerName ?: "Send",
                model = generated.ai?.modelUsed ?: "-", trace = "${sendError.message} | ${generated.trace}",
                category = sendError.category, http = sendError.httpStatus, latency = generated.ai?.latencyMs ?: 0L,
                processing = processing, isEmergency = generated.isEmergency
            )
            ReplyListenerBus.recordEvent("Send failed for ${env.chatTitle}: ${sendError.category.label}")
            return done(env, batch, alreadyMarked = true)
        }

        // ---- reactions (only where the platform exposes an official action) ----
        var reactionNote = ""
        if (generated.reaction != null) {
            val hook = ReplyHookRegistry.fresh(env.conversationKey)
            val action = hook?.reactionActions?.firstOrNull { a ->
                val t = a.title?.toString().orEmpty().lowercase()
                generated.reaction in t ||
                    (generated.reaction == "👍" && "like" in t) ||
                    (generated.reaction == "❤️" && ("love" in t || "heart" in t))
            }
            reactionNote = if (action != null) {
                runCatching { action.actionIntent.send(appContext, 0, Intent()) }
                    .fold({ " | reaction ${generated.reaction} sent" }, { " | reaction failed (${it.javaClass.simpleName})" })
            } else {
                " | reaction ${generated.reaction} not sent: ${env.appLabel} doesn't expose a reaction action"
            }
        }

        if (settings.memoryEnabled) {
            repository.appendChatMemory(
                chatId, chatType, env.chatTitle, pkg, settings.resolvedBossDisplayName(), generated.reply,
                isOutgoing = true, timestamp = System.currentTimeMillis(), window = settings.shortTermWindow
            )
        }
        batch.forEach { repository.markProcessed(it.messageId, env.conversationKey) }
        val memoryTrace = if (generated.memoryActions.isNotEmpty()) " | " + generated.memoryActions.joinToString(", ") else ""
        log(
            env, batch, ReplyStatus.SENT, reply = generated.reply, provider = generated.ai?.providerName ?: "Custom Offline Template",
            model = generated.ai?.modelUsed ?: "Manual Setup",
            trace = generated.trace + memoryTrace + reactionNote +
                if (env.channel is ReplyChannel.Notification) " | sent as conversation reply (Android notifications don't expose quote-reply)" else "",
            latency = generated.ai?.latencyMs ?: 0L, processing = processing, isEmergency = generated.isEmergency,
            isSummary = false
        )
        ReplyListenerBus.recordEvent(
            "Replied to ${if (env.isGroup) "group ${env.chatTitle}" else env.chatTitle} (${env.appLabel}) via ${generated.ai?.providerName ?: "template"}"
        )
        maybeAlert(fresh, generated.isEmergency, batch.joinToString(" ") { it.text }, replied = true)
        return done(env, batch, alreadyMarked = true)
    }

    private suspend fun done(env: ConversationEnvelope, batch: List<IncomingMessage>, alreadyMarked: Boolean = false): Outcome {
        if (!alreadyMarked) batch.forEach { repository.markProcessed(it.messageId, env.conversationKey) }
        val smsNum = (env.channel as? ReplyChannel.Sms)?.number.orEmpty()
        runCatching { repository.clearPendingForConversation(env.conversationKey, env.chatTitle, smsNum) }
        return Outcome(OutcomeKind.DONE)
    }

    private suspend fun handleGenerationFailure(
        state: ConvState,
        env: ConversationEnvelope,
        batch: List<IncomingMessage>,
        e: Exception,
        start: Long
    ): Outcome {
        val ce = ErrorClassifier.classify(e)
        val transient = ce.category in setOf(
            ErrorCategory.NETWORK, ErrorCategory.NO_PROVIDER, ErrorCategory.RATE_LIMITED,
            ErrorCategory.QUOTA_EXHAUSTED, ErrorCategory.TIMEOUT, ErrorCategory.PROVIDER_ERROR
        )
        val retries = readRetryCount(state)
        val processing = System.currentTimeMillis() - start
        if (transient && retries < MAX_RETRIES) {
            val base = if (ce.category == ErrorCategory.NETWORK) 30_000.0 else 45_000.0
            val wait = (if (ce.retryAfterMs > 0) ce.retryAfterMs else (base * 2.0.pow(retries)).toLong())
                .coerceIn(15_000L, 10 * 60_000L)
            if (retries == 0) {
                log(env, batch, ReplyStatus.RETRYING, provider = "Retry queue", trace = "${ce.message} — retrying in ${wait / 1000}s",
                    category = ce.category, http = ce.httpStatus, processing = processing)
            }
            repository.markPendingConversation(env.conversationKey, "RETRYING", System.currentTimeMillis() + wait, ce.message)
            ReplyListenerBus.recordEvent("Retrying ${env.chatTitle} in ${wait / 1000}s (${ce.category.label})")
            return Outcome(OutcomeKind.RETRY_LATER, wait)
        }
        if (transient) {
            log(env, batch, ReplyStatus.PENDING, provider = "Pending", trace = "${ce.message} — reply kept pending; it will be retried when providers recover or new messages arrive",
                category = ce.category, http = ce.httpStatus, processing = processing)
            repository.markPendingConversation(env.conversationKey, "WAITING_PROVIDER", 0L, ce.message)
            return Outcome(OutcomeKind.PENDING_STOP)
        }
        batch.forEach { repository.markProcessed(it.messageId, env.conversationKey) }
        log(env, batch, ReplyStatus.FAILED, provider = "Error", trace = ce.message, category = ce.category, http = ce.httpStatus,
            processing = processing)
        ReplyListenerBus.recordEvent("Failed replying to ${env.chatTitle}: ${ce.category.label}")
        return Outcome(OutcomeKind.DONE)
    }

    /**
     * Builds the full context and asks the router for a reply. Returns null when the AI decided a
     * group message needs no reply.
     */
    private suspend fun generate(
        state: ConvState,
        env: ConversationEnvelope,
        batch: List<IncomingMessage>,
        settings: EchoSettings,
        profile: ConversationProfileEntity?,
        groupRule: GroupChatRuleEntity?,
        window: List<com.example.data.local.ChatMemoryEntity>,
        preview: Boolean
    ): Generated? {
        val owner = settings.resolvedBossDisplayName()
        val texts = batch.map { it.text }.filter { it.isNotBlank() }
        val isEmergency = aiEngine.detectEmergency(texts.joinToString(" "))
        val chatType = if (env.isGroup) ChatType.GROUP else ChatType.DIRECT

        // ---- configuration freshness: invalidate everything cached under an older configuration ----
        val snapshot = configSnapshot(settings, profile, env.isGroup, env.conversationKey)
        val configChangedAt: Long = syncConfigFreshness(state, snapshot)

        // Owner's exact away message on first contact (legacy feature, kept).
        val hasImages = batch.any { it.imageUris.isNotEmpty() || it.inlinePicture != null || it.preloadedImages.isNotEmpty() }
        if (!env.isGroup && settings.useExactCustomOfflineMessage && settings.customOfflineMessage.isNotBlank() &&
            window.none { it.isOutgoing } && !hasImages
        ) {
            return Generated(null, settings.customOfflineMessage, "Exact custom offline message used", isEmergency, null, emptyList())
        }

        val frequency = profile?.replyFrequency?.takeIf { it.isNotBlank() } ?: "SMART"
        val shareNotes = (settings.shareContactNotesWithAi || preview) && (profile?.shareWithAi != false)
        val groupMembers = if (env.isGroup && profile != null && shareNotes) {
            runCatching { repository.getGroupMembers(profile.id) }.getOrDefault(emptyList())
        } else emptyList()
        val now = System.currentTimeMillis()
        val joinedIncoming = texts.joinToString(" ")
        val emojiAnalysis = EmojiKnowledge.analyze(texts)
        val isIdentityQuery = OfflineAssistantPolicy.isIdentityOrConfusionQuery(joinedIncoming, owner)
        val memoryCmd = MemoryBrain.detect(joinedIncoming).command != MemoryCommand.NONE

        if (env.isGroup) {
            val ownerAliases = listOf(owner, settings.ownerName, settings.accountName, settings.wakeWordName, profile?.nickname.orEmpty())
            val memberAliases = groupMembers.flatMap { listOf(it.actualName, it.nickname, it.preferredCallingName) }
            val gateDecision = GroupReplyGatekeeper.evaluate(
                frequency = frequency,
                incomingTexts = texts,
                ownerNames = ownerAliases,
                otherMemberNames = memberAliases,
                topicFocus = listOfNotNull(groupRule?.topicFocus, profile?.groupPurpose).joinToString(" "),
                isEmergency = isEmergency,
                isIdentityQuery = isIdentityQuery,
                memoryCommandDetected = memoryCmd,
                hasImages = hasImages,
                lastOutgoingAtMs = window.lastOrNull { it.isOutgoing }?.timestamp,
                nowMs = now,
                lastMessageWasOutgoing = window.lastOrNull()?.isOutgoing == true
            )
            if (!gateDecision.shouldReply) {
                ReplyListenerBus.recordEvent("Group filter (${env.chatTitle}): ${gateDecision.reason}")
                return null
            }
        }

        // ---- images (vision) ----
        val images = mutableListOf<ByteArray>()
        var inaccessible = 0
        var imageNote = ""
        val visionAllowed = settings.imageAnalysisEnabled && (settings.imageConsentAccepted || preview)
        for (m in batch) {
            val count = m.imageUris.size + (if (m.inlinePicture != null) 1 else 0) + m.preloadedImages.size
            if (!visionAllowed) {
                inaccessible += count + if (m.mentionsHiddenImage) 1 else 0
                if (count > 0) imageNote = if (!settings.imageAnalysisEnabled) "image analysis disabled" else "image consent not given"
                continue
            }
            m.preloadedImages.forEach { if (images.size < MAX_IMAGES) images += it }
            m.imageUris.forEach { uri ->
                if (images.size >= MAX_IMAGES) return@forEach
                val bytes = loadJpeg(uri)
                if (bytes != null) images += bytes else inaccessible++
            }
            m.inlinePicture?.let { bmp ->
                if (images.size < MAX_IMAGES) compress(bmp)?.let { images += it } ?: run { inaccessible++ }
            }
            if (m.mentionsHiddenImage) inaccessible++
        }

        // ---- memory brain ----
        val memory: MemoryTurnResult = if (settings.memoryEnabled) {
            val unhandled = getUnhandledMemoryBatch(state, batch)
            if (unhandled.isEmpty() && state.memoryNote != null) {
                state.memoryNote!!
            } else {
                val res = memoryService.process(
                    chatId = env.conversationKey,
                    chatName = env.chatTitle,
                    chatType = chatType,
                    messages = batch.map { it.sender to it.text },
                    useAiExtractor = true
                )
                markMemoryHandled(state, batch, res)
                res
            }
        } else MemoryTurnResult(emptyList(), emptyList(), "", emptyList())

        // ---- language, addressing, personality ----
        val historyIncoming = window.filter { !it.isOutgoing }.takeLast(3).map { it.messageText }
        val style = LanguageStyleDetector.detect(texts.ifEmpty { historyIncoming })
        val langMode = profile?.languageMode?.takeIf { it != "DEFAULT" && it.isNotBlank() }
            ?: settings.languageMatchMode.let { if (it == "ASK") "MATCH" else it }
        val preferredLanguage = profile?.preferredLanguage?.ifBlank { null } ?: settings.preferredLanguage
        var styleInstruction = LanguageStyleDetector.styleInstruction(style, langMode, preferredLanguage)
        if (!profile?.writingStyle.isNullOrBlank()) styleInstruction += " Owner's writing-style note: ${profile!!.writingStyle}."

        val relationship = RelationshipKind.from(profile?.relationship)
        val form = AddressingPolicy.resolve(AddressForm.parse(profile?.addressForm), relationship, style.addressCue, env.isGroup)
        val gender = GenderPresentation.parse(profile?.gender?.takeIf { it != "DEFAULT" } ?: settings.genderPresentation)
        val manual = Personality.parse(profile?.personality?.ifBlank { null } ?: settings.defaultPersonality)
        val mode = when {
            profile?.characterMode == "FIXED" -> "FIXED"
            profile?.characterMode == "ADAPTIVE" -> "ADAPTIVE"
            profile != null && profile.personality.isNotBlank() -> "FIXED"
            else -> settings.characterMode
        }
        val enabled = settings.enabledPersonalities.mapNotNull { Personality.parse(it) }.toSet()
        val previous = readRecentPersonality(state, now)
        // Per-contact/group character is always explicit; a global character is explicit once changed from the default.
        val explicitCharacter = (profile?.personality?.isNotBlank() == true) ||
            (manual != null && manual != Personality.FRIENDLY)
        val choice = PersonalitySelector.choose(
            mode, manual, enabled, relationship, gender, env.isGroup, texts, previous, explicit = explicitCharacter
        )
        saveRecentPersonality(state, choice.primary, now)

        val length = ResponseLength.parse(profile?.replyLength?.takeIf { it != "DEFAULT" })
            ?: ResponseLength.parse(settings.responseLength)
            ?: ResponseLength.auto(texts)

        val profileContext = if (!env.isGroup && profile != null && shareNotes) listOfNotNull(
            profile.interests.takeIf { it.isNotBlank() }?.let { "Shared interests: $it" },
            profile.context.takeIf { it.isNotBlank() }?.let { "Important context: $it" },
            profile.preferences.takeIf { it.isNotBlank() }?.let { "Conversation preferences: $it" },
            profile.notes.takeIf { it.isNotBlank() }?.let { "Notes: $it" }
        ) else emptyList()
        val replyTarget = if (env.isGroup) batch.lastOrNull()?.sender ?: env.chatTitle else env.chatTitle
        val activeMember = if (env.isGroup) GroupMemberMatcher.matchMember(replyTarget, groupMembers) else null
        val activeMemberCallName = activeMember?.effectiveCallingName().orEmpty()
        val activeMemberSummary = activeMember?.let { GroupMemberMatcher.formatMemberContext(it) }.orEmpty()
        val groupMembersDirectory = if (env.isGroup && groupMembers.isNotEmpty()) {
            GroupMemberMatcher.formatDirectory(groupMembers)
        } else emptyList()
        val groupContext = if (env.isGroup) listOfNotNull(
            groupRule?.topicFocus?.takeIf { it.isNotBlank() }?.let { "Topic focus: $it" },
            profile?.groupPurpose?.takeIf { it.isNotBlank() && shareNotes }?.let { "Group purpose: $it" },
            profile?.context?.takeIf { it.isNotBlank() && shareNotes }?.let { "Background: $it" },
            if (groupMembersDirectory.isEmpty()) profile?.members?.takeIf { it.isNotBlank() && shareNotes }?.let { "Members (name – relationship – nickname): $it" } else null,
            profile?.insideJokes?.takeIf { it.isNotBlank() && shareNotes }?.let { "Inside jokes: $it" },
            profile?.preferences?.takeIf { it.isNotBlank() && shareNotes }?.let { "Group preferences: $it" },
            profile?.notes?.takeIf { it.isNotBlank() && shareNotes }?.let { "Group notes: $it" },
            profile?.preferredLanguage?.takeIf { it.isNotBlank() }?.let { "Group language: $it" }
        ) else emptyList()

        val isHostileRemark = OfflineAssistantPolicy.isHostileOrSkeptical(joinedIncoming)
        val suggestedDisclosure = if (isIdentityQuery) {
            OfflineAssistantPolicy.disclosureForScript(style.script, owner)
        } else ""

        val recentOutgoing = window.filter { it.isOutgoing }.takeLast(3).map { it.messageText }
        // Replies written after the latest configuration change (only these may guide continuity).
        val recentOutgoingCurrent = window.filter { it.isOutgoing && it.timestamp >= configChangedAt }
            .takeLast(3).map { it.messageText }
        val staleRepliesVisible = configChangedAt > 0L && window.any { it.isOutgoing && it.timestamp < configChangedAt }
        val configChangeNote = if (staleRepliesVisible) {
            "The owner updated this ${if (env.isGroup) "group" else "contact"}'s settings after some earlier replies were sent. " +
                "Use ONLY the current details, notes, memory, addressing and the ${choice.primary.label} character below. " +
                "Earlier replies marked [old settings] must not influence tone, persona, nicknames or facts."
        } else ""
        val lastAssistantReply = recentOutgoing.lastOrNull().orEmpty().lowercase()
        val previousOfferedNote = listOf("নোট", "note", "অফলাইন", "offline", "assistant")
            .any { it in lastAssistantReply }
        val extractedTopic = OfflineTopicExtractor.extract(texts, previousOfferedNote)
        val pendingTopicNote = if (extractedTopic != null && !preview) {
            "Important topic '${extractedTopic.topic}' from $replyTarget will be saved for $owner"
        } else ""

        val historyLines = window.map {
            TranscriptLine(it.sender, it.messageText, it.isOutgoing, it.timestamp)
        }.let { if (settings.privacyFirstMode) it.takeLast(4) else it }
        val newLines = batch.map { m ->
            TranscriptLine(
                sender = m.sender,
                text = m.text,
                isOutgoing = false,
                timestamp = m.timestamp,
                hasImage = m.imageUris.isNotEmpty() || m.inlinePicture != null || m.preloadedImages.isNotEmpty() || m.mentionsHiddenImage
            )
        }

        fun context(imageCount: Int, inaccessibleCount: Int) = ReplyContext(
            ownerName = owner,
            replyIdentity = settings.replyIdentity,
            appLabel = env.appLabel,
            isGroup = env.isGroup,
            chatName = env.chatTitle,
            replyTarget = replyTarget,
            newMessages = newLines,
            history = historyLines,
            addressForm = form,
            customAddress = profile?.customAddress.orEmpty(),
            relationship = relationship,
            relationshipLabel = profile?.relationship?.ifBlank { relationship.label } ?: relationship.label,
            nickname = activeMemberCallName.ifBlank { profile?.nickname.orEmpty() },
            styleInstruction = styleInstruction,
            personality = choice,
            customPersonality = listOf(settings.customPersonalityText, profile?.customPersonality.orEmpty()).filter { it.isNotBlank() }.joinToString(" "),
            gender = gender,
            intensity = profile?.personalityIntensity?.takeIf { it > 0 } ?: settings.personalityIntensity,
            formality = profile?.formality?.takeIf { it >= 0 } ?: settings.formality,
            romanticTone = profile?.romanticTone?.takeIf { it >= 0 } ?: settings.romanticTone,
            humorLevel = profile?.humorLevel?.takeIf { it >= 0 } ?: settings.humorLevel,
            emojiLevel = profile?.emojiLevel?.takeIf { it >= 0 } ?: settings.emojiLevel,
            poeticLanguage = profile?.poeticLanguage == true || settings.poeticLanguage,
            useSlang = profile?.useSlang == true || settings.useSlang,
            length = length,
            memories = memory.relevantFacts,
            memoryHistory = memory.historyLines,
            memoryActionNote = memory.actionNote,
            profileContext = profileContext,
            groupContext = groupContext,
            topicsToAvoid = profile?.topicsToAvoid.orEmpty(),
            specialInstructions = listOf(
                profile?.specialInstructions.orEmpty(),
                activeMember?.specialInstructions.orEmpty()
            ).filter { it.isNotBlank() }.joinToString(" "),
            allowNoReply = env.isGroup && frequency != "ALWAYS",
            replyFrequency = frequency,
            isEmergency = isEmergency,
            customOfflineMessage = settings.customOfflineMessage,
            isFirstContact = window.isEmpty(),
            imageCount = imageCount,
            inaccessibleImageCount = inaccessibleCount,
            nowLabel = SimpleDateFormat("EEE dd MMM yyyy, hh:mm a", Locale.ENGLISH).format(Date()),
            recentOutgoing = recentOutgoingCurrent,
            activeMemberCallName = activeMemberCallName,
            activeMemberSummary = activeMemberSummary,
            groupMembersDirectory = groupMembersDirectory,
            isIdentityQuery = isIdentityQuery,
            isHostileRemark = isHostileRemark,
            suggestedDisclosure = suggestedDisclosure,
            offlineTopicSavedNote = pendingTopicNote,
            emojiContext = emojiAnalysis.summaryForPrompt,
            incomingWasEmojiOnly = emojiAnalysis.isEmojiOnlyMessage,
            scriptStyle = style.script,
            configChangeNote = configChangeNote,
            configChangedAt = configChangedAt
        )

        var usedImages: List<ByteArray> = images
        var inaccessibleTotal = inaccessible
        var prompt = PromptComposer.compose(context(usedImages.size, inaccessibleTotal))
        val task = RouteTask.classify(texts, usedImages.size)
        var visionFallbackNote = ""

        suspend fun call(userPrompt: String): AiReplyResult = aiSlots.withPermit {
            try {
                aiEngine.generateRouted(
                    request = RouteRequest(task, needsVision = usedImages.isNotEmpty(), privateContent = !preview),
                    systemPrompt = prompt.system,
                    userPrompt = userPrompt,
                    images = usedImages,
                    maxTokens = prompt.maxTokens
                )
            } catch (e: NoEligibleProviderException) {
                if (usedImages.isEmpty()) throw e
                // No vision model available: answer the text honestly without pretending to see the image.
                inaccessibleTotal += usedImages.size
                usedImages = emptyList()
                visionFallbackNote = " | no eligible vision model — replied without image analysis"
                prompt = PromptComposer.compose(context(0, inaccessibleTotal))
                aiEngine.generateRouted(
                    request = RouteRequest(RouteTask.classify(texts, 0), needsVision = false, privateContent = !preview),
                    systemPrompt = prompt.system,
                    userPrompt = prompt.user,
                    maxTokens = prompt.maxTokens
                )
            }
        }

        val senderUpset = PersonalitySelector.isSad(texts) || PersonalitySelector.isAngry(texts)
        val first = call(prompt.user)
        var result = first
        var check = ReplyQualityGuard.validate(
            first.replyText, owner, form, env.isGroup, style.script, langMode, length,
            recentOutgoing, isIdentityQuery, incomingWasEmojiOnly = emojiAnalysis.isEmojiOnlyMessage,
            character = choice.primary, senderUpset = senderUpset
        )
        if (check.noReply) return null
        var qualityNote = ""
        if (check.problems.isNotEmpty()) {
            val retry = runCatching {
                call(prompt.user + "\n\nDraft you wrote: \"${check.cleaned}\"\n" + PromptComposer.correctionNote(check.problems))
            }.getOrNull()
            if (retry != null) {
                val check2 = ReplyQualityGuard.validate(
                    retry.replyText, owner, form, env.isGroup, style.script, langMode, length,
                    recentOutgoing, isIdentityQuery, incomingWasEmojiOnly = emojiAnalysis.isEmojiOnlyMessage,
                    character = choice.primary, senderUpset = senderUpset
                )
                if (check2.noReply) return null
                if (check2.problems.size <= check.problems.size) {
                    result = retry
                    check = check2
                }
            }
            qualityNote = " | regenerated once (${check.problems.size} issue(s) left)"
        }
        var finalText = check.cleaned
        if (form != AddressForm.TUI && AddressingValidator.violations(finalText, form, env.isGroup).isNotEmpty() &&
            form == AddressForm.TUMI
        ) {
            finalText = AddressingValidator.correctTuiToTumi(finalText)
            qualityNote += " | pronoun safety correction applied"
        }
        val maxWords = when (length) {
            ResponseLength.VERY_SHORT -> 30
            ResponseLength.SHORT -> 70
            ResponseLength.BALANCED -> 130
            ResponseLength.DETAILED -> 260
        }
        finalText = ReplyQualityGuard.trimToSentences(finalText, maxWords)
        if (finalText.isBlank()) throw IllegalStateException("AI returned an empty reply")

        var offlineTopicSavedNote = ""
        if (extractedTopic != null && !preview) {
            val insertedId = runCatching {
                repository.insertOfflineTopic(
                    OfflineTopicEntity(
                        chatId = env.conversationKey,
                        chatName = env.chatTitle,
                        chatType = chatType,
                        appPackage = env.appPackage,
                        senderName = replyTarget,
                        topic = extractedTopic.topic,
                        summary = extractedTopic.summary,
                        sourceMessage = joinedIncoming.take(500)
                    )
                )
            }.getOrDefault(0L)
            if (insertedId > 0L) {
                offlineTopicSavedNote = "Saved topic '${extractedTopic.topic}' from $replyTarget (id=$insertedId)"
                runCatching {
                    PushNotificationDispatcher.notifyOfflineTopic(
                        context = appContext,
                        topicId = insertedId,
                        senderName = replyTarget,
                        chatName = env.chatTitle,
                        topicTitle = extractedTopic.topic,
                        summary = extractedTopic.summary
                    )
                }
            }
        }

        val reaction = if (settings.reactionsEnabled && profile?.reactionsEnabled != false && !preview) {
            ReactionPlanner.choose(
                texts.joinToString(" "),
                settings.allowedReactions.split(",").map { it.trim() }.filter { it.isNotBlank() },
                settings.reactionFrequency,
                batch.size + (System.currentTimeMillis() / 60_000L).toInt()
            )
        } else null

        val styleTag = " | style=${style.script.name}, address=${form.name}, character=${choice.primary.name}" +
            (if (configChangeNote.isNotBlank()) ", config=updated" else "") +
            (choice.secondary?.let { "+${it.name}" } ?: "") + ", length=${length.name}" +
            (if (inaccessibleTotal > 0) ", images inaccessible=$inaccessibleTotal${if (imageNote.isNotBlank()) " ($imageNote)" else ""}" else "") +
            (if (usedImages.isNotEmpty()) ", images analyzed=${usedImages.size}" else "")
        val topicTrace = if (offlineTopicSavedNote.isNotBlank()) " | $offlineTopicSavedNote" else ""
        return Generated(
            ai = result,
            reply = finalText,
            trace = result.fallbackTrace + styleTag + qualityNote + visionFallbackNote + topicTrace,
            isEmergency = isEmergency,
            reaction = reaction,
            memoryActions = memory.actionsForLog,
            configFingerprint = snapshot.fingerprint
        )
    }

    // ------------------------------------------------------------------------------------------
    // Sandbox preview (Command tab) — same pipeline, no sending
    // ------------------------------------------------------------------------------------------

    suspend fun preview(
        context: Context,
        senderName: String,
        appPackage: String,
        message: String,
        imageJpeg: ByteArray?,
        isGroup: Boolean,
        groupName: String
    ): AiReplyResult {
        init(context)
        val settings = repository.getSettingsOnce()
        val title = if (isGroup) groupName.ifBlank { "Group Chat" } else senderName.ifBlank { "Friend" }
        val key = "sandbox|" + ChatIdentity.conversationKey(appPackage, isGroup, title)
        val env = ConversationEnvelope(appPackage, SupportedMessagingApps.labelFor(appPackage), key, "$title (Test)", isGroup, ReplyChannel.Preview)
        val lines = message.split("\n").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf("") }
        val now = System.currentTimeMillis()
        val batch = lines.mapIndexed { i, text ->
            IncomingMessage(
                messageId = ChatIdentity.messageId(key, senderName, now + i, text),
                sender = senderName.ifBlank { "Friend" },
                text = text,
                timestamp = now + i,
                preloadedImages = if (i == lines.lastIndex && imageJpeg != null) listOf(imageJpeg) else emptyList()
            )
        }
        val state = ConvState(key)
        val window = repository.getChatWindow(key, settings.shortTermWindow)
        if (settings.memoryEnabled) {
            batch.forEach { m ->
                repository.appendChatMemory(key, if (isGroup) ChatType.GROUP else ChatType.DIRECT, env.chatTitle, appPackage,
                    m.sender, m.text.ifBlank { "[image]" }, false, m.timestamp, settings.shortTermWindow)
            }
        }
        val profile = repository.findProfile(title, appPackage, if (isGroup) ChatType.GROUP else ChatType.DIRECT)
        val rule = if (isGroup) repository.findMatchingGroupRule(title, appPackage) else null
        val generated = generate(state, env, batch, settings, profile, rule, window, preview = true)
            ?: return AiReplyResult("[No reply needed]", "AI decision", "-", "Group messages didn't need a reply", 0L, false)
        if (settings.memoryEnabled) {
            repository.appendChatMemory(key, if (isGroup) ChatType.GROUP else ChatType.DIRECT, env.chatTitle, appPackage,
                settings.resolvedBossDisplayName(), generated.reply, true, System.currentTimeMillis(), settings.shortTermWindow)
        }
        val ai = generated.ai
        val result = AiReplyResult(
            replyText = generated.reply,
            providerName = ai?.providerName ?: "Custom Offline Template",
            modelUsed = ai?.modelUsed ?: "Manual Setup",
            fallbackTrace = generated.trace + if (generated.memoryActions.isNotEmpty()) " | " + generated.memoryActions.joinToString(", ") else "",
            latencyMs = ai?.latencyMs ?: 0L,
            isEmergency = generated.isEmergency,
            modality = ai?.modality ?: com.example.ai.TaskModality.TEXT
        )
        log(env, batch, ReplyStatus.SENT, reply = result.replyText, provider = result.providerName, model = result.modelUsed,
            trace = result.fallbackTrace, latency = result.latencyMs, processing = System.currentTimeMillis() - now,
            isEmergency = result.isEmergency)
        return result
    }

    // ------------------------------------------------------------------------------------------
    // Sending
    // ------------------------------------------------------------------------------------------

    private suspend fun sendViaNotification(conversationKey: String, text: String): ClassifiedError? {
        var hook = ReplyHookRegistry.fresh(conversationKey)
            ?: return ClassifiedError(
                ErrorCategory.REPLY_ACTION_UNSUPPORTED, 0,
                "No reply action available — the notification was dismissed or this app doesn't offer quick reply."
            )
        repeat(2) { attempt ->
            try {
                ReplyListenerBus.markSentReply(text)
                fireRemoteInput(hook, text)
                return null
            } catch (e: PendingIntent.CanceledException) {
                // Nothing was delivered — safe to retry once with the newest notification action.
                if (attempt == 1) return ErrorClassifier.classify(e)
                delay(700L)
                hook = ReplyHookRegistry.fresh(conversationKey) ?: return ErrorClassifier.classify(e)
            } catch (e: Exception) {
                return ClassifiedError(ErrorCategory.SEND_FAILED, 0, "Message sending failed (${e.javaClass.simpleName})")
            }
        }
        return ClassifiedError(ErrorCategory.SEND_FAILED, 0, "Message sending failed")
    }

    private fun fireRemoteInput(hook: ReplyHook, text: String) {
        val intent = Intent()
        val bundle = Bundle()
        for (input in hook.remoteInputs) bundle.putCharSequence(input.resultKey, text)
        RemoteInput.addResultsToIntent(hook.remoteInputs, intent, bundle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        }
        hook.action.actionIntent.send(appContext, 0, intent)
    }

    private fun sendSms(number: String, text: String): ClassifiedError? {
        val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return ClassifiedError(ErrorCategory.MISSING_PERMISSION, 0, "SEND_SMS permission is not granted")
        return try {
            val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: return ClassifiedError(ErrorCategory.SEND_FAILED, 0, "SMS service unavailable")
            ReplyListenerBus.markSentReply(text)
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(text), null, null)
            null
        } catch (e: Exception) {
            ClassifiedError(ErrorCategory.SEND_FAILED, 0, "SMS sending failed (${e.javaClass.simpleName})")
        }
    }

    private fun maybeAlert(settings: EchoSettings, isEmergency: Boolean, text: String, replied: Boolean) {
        if (!AlertVolumeController.shouldTrigger(settings, isEmergency, text, replied)) return
        val reason = if (isEmergency) "emergency message" else "AI alert"
        runCatching { AutoReplyForegroundService.requestAlert(appContext, reason) }
            .onFailure { AlertVolumeController.trigger(appContext, settings, reason) }
    }

    // ------------------------------------------------------------------------------------------
    // Images
    // ------------------------------------------------------------------------------------------

    private fun loadJpeg(uri: Uri): ByteArray? = try {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        bmp?.let { b -> compress(b).also { b.recycle() } }
    } catch (e: Exception) {
        Log.w(TAG, "Image attachment inaccessible: ${e.javaClass.simpleName}")
        null
    }

    private fun compress(bitmap: Bitmap): ByteArray? = try {
        val maxDim = 1024
        val scale = minOf(maxDim.toFloat() / bitmap.width.coerceAtLeast(1), maxDim.toFloat() / bitmap.height.coerceAtLeast(1), 1f)
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        } else bitmap
        ByteArrayOutputStream().use { out ->
            target.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (target !== bitmap) target.recycle()
            out.toByteArray()
        }
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------------------------------
    // Logging
    // ------------------------------------------------------------------------------------------

    private suspend fun log(
        env: ConversationEnvelope,
        batch: List<IncomingMessage>,
        status: ReplyStatus,
        reply: String = "",
        provider: String = "Skipped",
        model: String = "-",
        trace: String = "",
        category: ErrorCategory = ErrorCategory.NONE,
        http: Int = 0,
        latency: Long = 0L,
        processing: Long = 0L,
        isEmergency: Boolean = false,
        isSummary: Boolean = false
    ) {
        val incoming = batch.joinToString("\n") { m ->
            val body = m.text.ifBlank { if (m.mentionsHiddenImage || m.imageUris.isNotEmpty() || m.inlinePicture != null || m.preloadedImages.isNotEmpty()) "[image]" else "" }
            if (env.isGroup) "${m.sender}: $body" else body
        }.take(1500)
        runCatching {
            repository.insertLog(
                ReplyLogEntity(
                    senderName = if (env.isGroup) "group:${env.chatTitle}" else env.chatTitle,
                    appPackage = env.appPackage,
                    appLabel = env.appLabel,
                    incomingMessage = incoming,
                    replyMessage = reply,
                    providerUsed = provider,
                    modelUsed = model,
                    fallbackTrace = ErrorClassifier.scrub(trace).take(1200),
                    latencyMs = latency,
                    status = status.name,
                    isEmergency = isEmergency,
                    isSummary = isSummary,
                    conversationKey = env.conversationKey,
                    messageCount = batch.size.coerceAtLeast(1),
                    errorCategory = if (category == ErrorCategory.NONE) "" else category.name,
                    httpStatus = http,
                    processingMs = processing,
                    isGroup = env.isGroup,
                    groupName = if (env.isGroup) env.chatTitle else "",
                    batchId = states[env.conversationKey]?.batchId.orEmpty()
                )
            )
        }.onFailure { Log.e(TAG, "Unable to write reply log", it) }
    }
}
