package com.example.ai

import android.util.Log
import com.example.data.EchoRepository
import com.example.data.local.DeleteHistoryEntity
import com.example.data.local.SavedMemoryEntity
import com.example.engine.ExtractedFact
import com.example.engine.MemoryBrain
import com.example.engine.MemoryCommand
import com.example.engine.MemoryFactForPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the memory layer contributes to one reply. */
data class MemoryTurnResult(
    val relevantFacts: List<MemoryFactForPrompt>,
    val historyLines: List<String>,
    val actionNote: String,
    val actionsForLog: List<String>
)

/**
 * The per-chat "brain": every DM and every group has its own independent memory (chat_id).
 *  - SAVE ("mone rakho", "save it", ...)  -> extracts ONLY the important fact as key/value.
 *  - FORGET ("vuila jao", "delete koro")  -> deletes it but keeps delete_history.
 *  - RECALL (memory-related questions)    -> loads only the RELEVANT facts (+ their history).
 * Ordinary messages never load long-term memory (saves tokens, cost and latency).
 */
class MemoryService(
    private val repository: EchoRepository,
    private val aiEngine: AiFallbackEngine
) {
    private val dateFormat = SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH)

    suspend fun process(
        chatId: String,
        chatName: String,
        chatType: String,
        messages: List<Pair<String, String>>, // sender to text
        useAiExtractor: Boolean
    ): MemoryTurnResult {
        val notes = mutableListOf<String>()
        val actions = mutableListOf<String>()
        var recallQuery = ""
        var explicitRecall = false

        for ((sender, text) in messages) {
            if (text.isBlank()) continue
            val intent = MemoryBrain.detect(text)
            when (intent.command) {
                MemoryCommand.SAVE -> {
                    if (intent.containsSecret) {
                        notes += "Did NOT save it because it looks like a password/OTP/PIN — politely say secrets aren't stored"
                        actions += "memory: refused to store secret"
                        continue
                    }
                    val fact = extract(chatId, sender, text, useAiExtractor) ?: continue
                    val outcome = repository.saveMemoryFact(chatId, chatName, chatType, fact.key, fact.value, sender, text)
                    when (outcome.status) {
                        "UPDATED" -> {
                            notes += "Updated memory '${fact.key}': was \"${outcome.previousValue}\", now \"${fact.value}\" (asked by $sender)"
                            actions += "memory UPDATED ${fact.key}"
                        }
                        "UNCHANGED" -> notes += "'${fact.key}' was already saved as \"${fact.value}\""
                        else -> {
                            notes += "Saved to memory: ${fact.key} = \"${fact.value}\" (asked by $sender)"
                            actions += "memory SAVED ${fact.key}"
                        }
                    }
                }
                MemoryCommand.FORGET -> {
                    val items = repository.getSavedMemories(chatId)
                    val target = MemoryBrain.pickForgetTarget(text, items, { it.keywords }, { it.updatedAt })
                    if (target == null) {
                        notes += "Asked to forget something, but nothing is saved in this chat — say so briefly"
                    } else {
                        repository.forgetMemory(target, sender, "$sender asked to delete/forget it")
                        notes += "Deleted memory '${target.key}' (was \"${target.value}\") because $sender asked to forget it"
                        actions += "memory DELETED ${target.key}"
                    }
                }
                MemoryCommand.RECALL_QUESTION -> {
                    recallQuery += " $text"
                    explicitRecall = explicitRecall || intent.explicitRecall
                }
                MemoryCommand.NONE -> Unit
            }
        }

        val effectiveQuery = recallQuery.ifBlank {
            messages.map { it.second }.filter { it.isNotBlank() }.joinToString(" ")
        }.trim()
        if (effectiveQuery.isBlank()) {
            return MemoryTurnResult(emptyList(), emptyList(), notes.joinToString("; "), actions)
        }

        val saved = repository.getSavedMemories(chatId)
        val relevant = if (saved.isNotEmpty()) {
            MemoryBrain.rank(effectiveQuery, saved, { it.keywords }, { it.updatedAt }, explicitRecall)
        } else {
            emptyList()
        }
        val history = if (recallQuery.isNotBlank()) repository.getMemoryHistory(chatId, 30) else emptyList()
        val relevantHistory = if (history.isNotEmpty()) {
            MemoryBrain.rank(
                effectiveQuery, history,
                { h -> MemoryBrain.keywordsFor(h.key, h.previousValue + " " + h.newValue) },
                { it.timestamp },
                explicitRecall = false,
                limit = 4
            )
        } else {
            emptyList()
        }
        if (relevant.isNotEmpty() || relevantHistory.isNotEmpty()) {
            actions += "memory RECALL ${relevant.joinToString(",") { it.key }}".trim()
        }
        return MemoryTurnResult(
            relevantFacts = relevant.map { MemoryFactForPrompt(it.key, it.value, it.savedBy) },
            historyLines = relevantHistory.map { describe(it) },
            actionNote = notes.joinToString("; "),
            actionsForLog = actions
        )
    }

    private fun describe(h: DeleteHistoryEntity): String {
        val time = dateFormat.format(Date(h.timestamp))
        return when (h.action) {
            "UPDATED", "EDITED_MANUALLY" -> "${h.key} changed from \"${h.previousValue}\" to \"${h.newValue}\" by ${h.changedBy} on $time"
            "DELETED", "DELETED_MANUALLY" -> "${h.key} was \"${h.previousValue}\" but was deleted on $time (${h.reason})"
            "CLEARED" -> "${h.key} was \"${h.previousValue}\" but memory was cleared on $time"
            else -> "${h.key}: ${h.action} on $time"
        }
    }

    private suspend fun extract(chatId: String, sender: String, text: String, useAi: Boolean): ExtractedFact? {
        val heuristic = MemoryBrain.heuristicExtract(text, sender)
        if (!useAi) return heuristic
        val existingKeys = repository.getSavedMemories(chatId).map { it.key }.take(30)
        val system = """
            You extract ONE fact that a chat participant explicitly asked to remember.
            Respond with ONLY compact JSON: {"key":"snake_case_english_key","value":"short value"}
            Rules:
            - key: 1-4 lowercase English words joined by underscores (e.g. class_off_day, assistant_name, birthday, exam_date).
            - If the fact updates an existing key, reuse it exactly. Existing keys: ${existingKeys.joinToString(", ").ifBlank { "none" }}
            - value: only the essential information, max 12 words, in the SAME language and script as the message. No filler, no "mone rakho".
            - If someone gives "you" (the person being messaged) a name, use key "assistant_name" and add who gave it, e.g. "Nehal (Hafsa ei nam dise)".
        """.trimIndent()
        return try {
            val raw = withTimeoutOrNull(12_000L) {
                aiEngine.generateUtility(system, "Message from $sender: \"$text\"")
            }
            raw?.let { MemoryBrain.parseExtractorJson(it) } ?: heuristic
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MemoryService", "AI extractor unavailable (${e.javaClass.simpleName}); using heuristic")
            heuristic
        }
    }

    /** Convenience used by the UI (My Memory). */
    suspend fun memoriesFor(chatId: String): List<SavedMemoryEntity> = repository.getSavedMemories(chatId)
}
