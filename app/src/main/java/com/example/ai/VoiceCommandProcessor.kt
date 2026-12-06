package com.example.ai

import com.example.data.EchoRepository
import com.example.data.local.TrainedTaskEntity
import com.example.device.PhoneController
import org.json.JSONArray
import org.json.JSONObject

data class VoiceTurnResult(
    val userText: String,
    val assistantText: String,
    val executedActions: String,
    val savedWorkflowName: String?,
    val providerUsed: String
)

class VoiceCommandProcessor(
    private val repository: EchoRepository,
    private val aiEngine: AiFallbackEngine,
    private val phoneController: PhoneController
) {
    suspend fun processCommand(
        userInput: String,
        recentTurns: List<VoiceTurnResult> = emptyList()
    ): VoiceTurnResult {
        val trimmed = userInput.trim()
        if (trimmed.isBlank()) {
            return VoiceTurnResult(
                userText = "",
                assistantText = "Please speak or type a command.",
                executedActions = "",
                savedWorkflowName = null,
                providerUsed = "Local"
            )
        }

        val savedTasks = repository.getAllTasksOnce()
        val settings = repository.getSettingsOnce()

        // Direct fast-path if input closely matches a trained workflow name and user is not editing/saving
        val directMatch = findMatchingTask(trimmed, savedTasks)
        if (directMatch != null && !looksLikeSaveRequest(trimmed)) {
            val summary = phoneController.runSavedTaskByName(directMatch.taskName)
            return VoiceTurnResult(
                userText = trimmed,
                assistantText = "Running saved setting/workflow '${directMatch.taskName}'. $summary",
                executedActions = summary,
                savedWorkflowName = null,
                providerUsed = "Memory Recall"
            )
        }

        val tasksDescription = if (savedTasks.isEmpty()) {
            "None"
        } else {
            savedTasks.joinToString("\n") { "- ${it.taskName}: ${it.description} -> ${it.actionCommandsJson}" }
        }

        val currentSettingsSummary = """
            - Auto-Reply Master: ${if (settings.autoReplyEnabled) "ON" else "OFF"}
            - Pause While Using Phone/Online: ${if (!settings.alwaysReplyMode) "ON" else "OFF"}
            - Skip Currently Open App: ${if (settings.skipActiveForegroundApp) "ON" else "OFF"}
            - Reply Delay: ${settings.replyDelaySeconds}s
            - Wake Name: ${settings.wakeWordName}
            - Owner Name: ${settings.ownerName}
            - Search Grounding: ${if (settings.searchGroundingEnabled) "ON" else "OFF"}
            - Auto-Detect Other Chat Apps: ${if (settings.autoDetectOtherReplyApps) "ON" else "OFF"}
        """.trimIndent()

        val conversationCtx = if (recentTurns.isEmpty()) {
            "None"
        } else {
            recentTurns.take(4).reversed().joinToString("\n") {
                "User: ${it.userText}\nAssistant: ${it.assistantText}"
            }
        }

        val prompt = """
            Analyze this user voice/text request for their Android phone assistant EchoPilot.
            User request: "$trimmed"
            
            Recent conversation context:
            $conversationCtx
            
            Current live app settings:
            $currentSettingsSummary
            
            Saved workflows & setting presets in memory:
            $tasksDescription
            
            Supported device & settings commands (each string in "commands" array must follow one of these exact formats):
            - "SET_AUTO_REPLY:true" or "SET_AUTO_REPLY:false"
            - "SET_GROUP_AUTO_REPLY:true" or "SET_GROUP_AUTO_REPLY:false"
            - "SET_PAUSE_WHEN_USING_PHONE:true" or "SET_PAUSE_WHEN_USING_PHONE:false"
            - "SET_ALWAYS_REPLY:true" or "SET_ALWAYS_REPLY:false"
            - "SET_SKIP_ACTIVE_APP:true" or "SET_SKIP_ACTIVE_APP:false"
            - "SET_REPLY_DELAY:<5..10>"
            - "SET_WAKE_WORD:<assistant wake name>"
            - "SET_OWNER_NAME:<owner name>"
            - "SET_SEARCH_GROUNDING:true" or "SET_SEARCH_GROUNDING:false"
            - "SET_AUTO_DETECT_OTHER_APPS:true" or "SET_AUTO_DETECT_OTHER_APPS:false"
            - "SET_APP_AUTO_REPLY:<app name>|<true or false>"
            - "SET_LOGGED_IN_SKIP:<app name>|<true or false>"
            - "SAVE_CURRENT_SETTINGS:<preset name>"
            - "ADD_BLACKLIST:<contact or keyword>"
            - "OPEN_APP:<app name like WhatsApp, Messenger, Instagram, Telegram, YouTube, Chrome>"
            - "OPEN_SETTINGS:<wifi|bluetooth|display|sound|battery|notification|usage|airplane|location|main>"
            - "FLASHLIGHT:on" or "FLASHLIGHT:off"
            - "VOLUME_UP" / "VOLUME_DOWN" / "VOLUME_MUTE" / "VOLUME_MAX"
            - "ADD_NOTE:<short title>|<note content>"
            - "SET_ALARM:<label>"
            - "WEB_SEARCH:<query>"
            - "YOUTUBE_SEARCH:<song or video query>"
            - "RUN_TASK:<exact saved workflow name>"
            
            Rules:
            1. If the user asks to save ANY settings, rules, or routine to memory (e.g. "save this setting in memory as...", "eta memory te save kor", "ei setting save rakh", "remember this setup"):
               - Set "saveTaskName" to a short clear name (derive one automatically if user didn't give an explicit name, e.g. "Custom Preset").
               - Set "saveTaskDescription" to what the preset configures.
               - Include the exact setting/action commands in "commands" so they are BOTH applied now AND saved to memory!
               - If they specifically say "save current settings", emit "SAVE_CURRENT_SETTINGS:<name>" in "commands".
            2. If the user asks to remember a personal fact, note, schedule, or instruction (e.g. "save in memory amar exam ase", "remember I am busy until 5pm"), include "ADD_NOTE:<title>|<content>" in "commands" (and optionally set "saveNoteTitle" & "saveNoteContent").
            3. If the user just wants to chat or ask a question without changing settings or opening apps, leave "commands" empty and reply warmly and accurately in "spokenReply" matching their language (English, Bengali, or Banglish) with ZERO spelling mistakes.
            4. If the user asks to run a previously saved setting preset or workflow by name, put "RUN_TASK:<name>" in "commands".
            5. Respond with ONLY valid raw JSON (no markdown fences, no commentary outside JSON):
            {
              "spokenReply": "natural friendly accurately-spelled reply in user's language (English/Bengali/Banglish)",
              "commands": ["..."],
              "saveTaskName": "",
              "saveTaskDescription": "",
              "saveNoteTitle": "",
              "saveNoteContent": ""
            }
        """.trimIndent()

        val aiRes = aiEngine.generateAssistantResponse(
            userMessage = prompt,
            extraContext = "Always return strict raw JSON matching the requested keys."
        )

        val parsed = parseStructuredJson(aiRes.replyText)
        val commands = parsed.commands
        var savedNameOut: String? = null

        val saveName = parsed.saveTaskName.trim()
        val saveDesc = parsed.saveTaskDescription.trim()
        // Persist setting/workflow preset to memory (exclude SAVE_CURRENT_SETTINGS since it saves itself)
        val presetCommands = commands.filterNot { it.startsWith("SAVE_CURRENT_SETTINGS:", ignoreCase = true) }
        if (saveName.isNotBlank() && presetCommands.isNotEmpty()) {
            val jsonArr = JSONArray().apply { presetCommands.forEach { put(it) } }
            repository.saveTrainedTask(
                taskName = saveName,
                description = saveDesc.ifBlank { trimmed },
                actionCommandsJson = jsonArr.toString()
            )
            savedNameOut = saveName
        }

        // Also persist personal memory note if AI populated saveNoteContent without already emitting ADD_NOTE
        val hasAddNoteCmd = commands.any { it.startsWith("ADD_NOTE:", ignoreCase = true) }
        if (!hasAddNoteCmd && parsed.saveNoteContent.isNotBlank()) {
            val title = parsed.saveNoteTitle.ifBlank { "Saved Memory" }
            repository.addNote(title = title, content = parsed.saveNoteContent.trim(), category = "Personal")
            if (savedNameOut == null) savedNameOut = title
        }

        val executionSummary = if (commands.isNotEmpty()) {
            phoneController.executeCommandList(commands).executedSummary
        } else {
            ""
        }

        if (savedNameOut == null) {
            val saveCurrentArg = commands.firstOrNull {
                it.startsWith("SAVE_CURRENT_SETTINGS:", ignoreCase = true)
            }?.substringAfter(":")?.trim()
            if (!saveCurrentArg.isNullOrBlank()) {
                savedNameOut = saveCurrentArg
            }
        }

        val finalReply = parsed.spokenReply.ifBlank {
            if (executionSummary.isNotBlank()) executionSummary else "Done!"
        }

        return VoiceTurnResult(
            userText = trimmed,
            assistantText = finalReply,
            executedActions = executionSummary,
            savedWorkflowName = savedNameOut,
            providerUsed = "${aiRes.providerName} (${aiRes.modelUsed})"
        )
    }

    private fun looksLikeSaveRequest(text: String): Boolean {
        val lower = text.lowercase()
        return "save" in lower || "remember" in lower || "train" in lower ||
            "memory" in lower || "rakh" in lower || "মনে রাখ" in lower || "সেভ" in lower
    }

    private fun findMatchingTask(input: String, tasks: List<TrainedTaskEntity>): TrainedTaskEntity? {
        val cleanInput = input.lowercase().trim()
        return tasks.firstOrNull { task ->
            val name = task.taskName.lowercase().trim()
            cleanInput == name ||
                cleanInput == "run $name" ||
                cleanInput == "start $name" ||
                cleanInput == "apply $name" ||
                cleanInput == "$name chalao" ||
                cleanInput == "$name on kor" ||
                cleanInput == "$name on koro"
        }
    }

    private data class ParsedActionJson(
        val spokenReply: String,
        val commands: List<String>,
        val saveTaskName: String,
        val saveTaskDescription: String,
        val saveNoteTitle: String,
        val saveNoteContent: String
    )

    private fun parseStructuredJson(raw: String): ParsedActionJson {
        val jsonText = extractFirstJsonObject(raw)
        if (jsonText != null) {
            try {
                val obj = JSONObject(jsonText)
                val arr = obj.optJSONArray("commands") ?: JSONArray()
                val cmds = (0 until arr.length()).mapNotNull { idx ->
                    arr.optString(idx)?.trim()?.takeIf { it.isNotBlank() }
                }
                return ParsedActionJson(
                    spokenReply = obj.optString("spokenReply", "").trim(),
                    commands = cmds,
                    saveTaskName = obj.optString("saveTaskName", "").trim(),
                    saveTaskDescription = obj.optString("saveTaskDescription", "").trim(),
                    saveNoteTitle = obj.optString("saveNoteTitle", "").trim(),
                    saveNoteContent = obj.optString("saveNoteContent", "").trim()
                )
            } catch (_: Exception) {
            }
        }
        // Never leak raw JSON syntax into TTS spoken output
        val fallbackSpeech = raw
            .replace(Regex("```json|```"), "")
            .trim()
            .let { if (it.startsWith("{") && it.endsWith("}")) "Done!" else it }
        return ParsedActionJson(
            spokenReply = fallbackSpeech,
            commands = emptyList(),
            saveTaskName = "",
            saveTaskDescription = "",
            saveNoteTitle = "",
            saveNoteContent = ""
        )
    }

    private fun extractFirstJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start in 0 until end) {
            return raw.substring(start, end + 1)
        }
        return null
    }
}
