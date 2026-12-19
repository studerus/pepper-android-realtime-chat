package ch.fhnw.pepper_realtime.controller

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.gson.JsonObject
import ch.fhnw.pepper_realtime.R
import ch.fhnw.pepper_realtime.di.ApplicationScope
import ch.fhnw.pepper_realtime.di.IoDispatcher
import ch.fhnw.pepper_realtime.manager.AudioPlayer
import ch.fhnw.pepper_realtime.manager.TurnManager
import ch.fhnw.pepper_realtime.network.GoogleLiveEvents
import ch.fhnw.pepper_realtime.network.RealtimeEventHandler
import ch.fhnw.pepper_realtime.network.RealtimeEvents
import ch.fhnw.pepper_realtime.network.RealtimeSessionManager
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.ToolRegistry
import ch.fhnw.pepper_realtime.ui.ChatMessage
import ch.fhnw.pepper_realtime.ui.ChatViewModel
import ch.fhnw.pepper_realtime.network.RealtimeApiProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runInterruptible
import ch.fhnw.pepper_realtime.tools.ChatWorkRegistry
import ch.fhnw.pepper_realtime.tools.OperationScope
import org.json.JSONArray
import org.json.JSONObject

class ChatRealtimeHandler(
    private val viewModel: ChatViewModel,
    private val audioPlayer: AudioPlayer,
    private val turnManager: TurnManager?,
    private val ioDispatcher: CoroutineDispatcher,
    private val applicationScope: CoroutineScope,
    private val toolRegistry: ToolRegistry,
    private var toolContext: ToolContext?,
    private val sessionManager: RealtimeSessionManager,
    private val settingsRepository: ch.fhnw.pepper_realtime.manager.SettingsRepository,
    private val workRegistry: ChatWorkRegistry,
    private val postToMain: (() -> Unit) -> Unit = { action -> Handler(Looper.getMainLooper()).post { action() } }
) : RealtimeEventHandler.Listener {

    companion object {
        private const val TAG = "ChatRealtimeHandler"
    }

    var sessionController: ChatSessionController? = null

    
    // Google Live API: counter to generate unique turn IDs
    private var googleTurnCounter = 0

    // Tracks whether the current Google turn has already produced speech before a tool call
    @Volatile
    private var currentGoogleTurnHadSpeech = false

    fun setToolContext(context: ToolContext?) {
        this.toolContext = context
    }

    override fun onSessionUpdated(event: RealtimeEvents.SessionUpdated) {
        sessionManager.onSessionUpdated()
    }

    override fun onAudioTranscriptDelta(delta: String?, responseId: String?) {
        // For Google Live API, responseId is null - use a synthetic ID based on turn counter
        val effectiveResponseId = responseId ?: getGoogleTurnId()
        
        if (responseId != null && responseId == viewModel.cancelledResponseId) {
            return // drop transcript of cancelled response (only for non-Google)
        }

        if (responseId == null && !delta.isNullOrBlank()) {
            currentGoogleTurnHadSpeech = true
        }

        // Debug: Log first delta to verify transcript is being processed
        val isFirstDelta = effectiveResponseId != viewModel.lastChatBubbleResponseId
        if (isFirstDelta) {
            Log.d(TAG, "First transcript delta received for response: $effectiveResponseId, expectingFinalAnswer=${viewModel.isExpectingFinalAnswerAfterToolCall}")
            // Set status to Speaking (without transcript)
            val speakingText = viewModel.getApplication<android.app.Application>().getString(R.string.status_speaking)
            viewModel.setStatusText(speakingText)
        }

        // Check if we need a new bubble for the final answer after a tool call
        // This must be checked BEFORE the early return for same responseId
        if (viewModel.isExpectingFinalAnswerAfterToolCall) {
            Log.d(TAG, "Creating new chat bubble for final answer after tool call")
            viewModel.addMessage(ChatMessage(delta ?: "", ChatMessage.Sender.ROBOT))
            viewModel.isExpectingFinalAnswerAfterToolCall = false
            viewModel.lastChatBubbleResponseId = effectiveResponseId
            return
        }

        // Fix for double bubble creation:
        // Check if we are already handling this response ID.
        // If so, append to the last message.
        if (effectiveResponseId == viewModel.lastChatBubbleResponseId) {
            viewModel.appendToLastRobotMessage(delta ?: "")
            return
        }

        // Need new bubble for new response or first message
        val needNew = isMessageListEmpty()
                || !isLastMessageFromRobot()
                || effectiveResponseId != viewModel.lastChatBubbleResponseId

        if (needNew) {
            Log.d(TAG, "Creating new chat bubble for transcript (needNew=true, responseId=$effectiveResponseId)")
            viewModel.addMessage(ChatMessage(delta ?: "", ChatMessage.Sender.ROBOT))
            viewModel.lastChatBubbleResponseId = effectiveResponseId
        } else {
            viewModel.appendToLastRobotMessage(delta ?: "")
        }
    }

    override fun onAudioTranscriptDone(transcript: String?, responseId: String?) {
        if (responseId == viewModel.cancelledResponseId) {
            return
        }
        
        // Status bar update removed - transcript is in bubble

        // Update chat bubble with complete transcript
        if (isLastMessageFromRobot() && responseId == viewModel.lastChatBubbleResponseId) {
            viewModel.updateLastRobotMessage(transcript ?: "")
        }
    }

    private fun isMessageListEmpty(): Boolean {
        val list = viewModel.messageList.value
        return list.isNullOrEmpty()
    }

    private fun isLastMessageFromRobot(): Boolean {
        val list = viewModel.messageList.value
        if (list.isNullOrEmpty()) return false
        return list.last().sender == ChatMessage.Sender.ROBOT
    }

    override fun onAudioDelta(pcm16: ByteArray, responseId: String?) {
        // For Google Live API, responseId is null - use a synthetic ID based on turn counter
        val effectiveResponseId = responseId ?: getGoogleTurnId()
        
        // Ignore audio from cancelled response (only for non-Google with actual responseId)
        if (responseId != null && responseId == viewModel.cancelledResponseId) {
            return
        }
        
        // Google Live API: Ignore audio after manual interrupt until next turn
        // This prevents continued playback after user taps interrupt button
        if (responseId == null && viewModel.ignoreGoogleAudioUntilNextTurn.value) {
            return
        }

        if (responseId == null) {
            currentGoogleTurnHadSpeech = true
        }

        // Note: State transition to SPEAKING is handled by AudioPlayer.Listener.onPlaybackStarted()
        // when playback actually begins, not here when audio chunks arrive
        if (viewModel.currentResponseId != effectiveResponseId) {
            try {
                audioPlayer.onResponseBoundary()
            } catch (_: Exception) {
            }
            viewModel.currentResponseId = effectiveResponseId
        }

        viewModel.setAudioPlaying(true) // Audio chunks are being played
        audioPlayer.addChunk(pcm16)
        audioPlayer.startIfNeeded()
    }

    override fun onAudioDone() {
        audioPlayer.markResponseDone()
    }

    override fun onResponseDone(event: RealtimeEvents.ResponseDone) {
        currentGoogleTurnHadSpeech = false
        val session = workRegistry.current ?: return
        viewModel.setResponseGenerating(false) // API finished generating
        Log.i(TAG, "Full response received. Processing final output.")
        try {
            if (event.response?.output.isNullOrEmpty()) {
                Log.i(TAG, "Response.done with no output. Finishing turn and returning to LISTENING.")

                if (turnManager != null && !audioPlayer.isPlaying()) {
                    turnManager.setState(TurnManager.State.LISTENING)
                }
                return
            }

            val functionCalls = mutableListOf<RealtimeEvents.Item>()
            val messageItems = mutableListOf<RealtimeEvents.Item>()

            for (item in event.response!!.output!!) {
                when (item.type) {
                    "function_call" -> functionCalls.add(item)
                    "message" -> messageItems.add(item)
                }
            }

            if (functionCalls.isNotEmpty()) {
                // x.ai server-side tools that are executed by the API, not locally
                val serverSideTools = setOf("web_search", "web_search_with_snippets", "x_search", "x_keyword_search", "x_semantic_search", "x_user_search", "file_search")
                
                for (fc in functionCalls) {
                    val toolName = fc.name
                    val callId = fc.callId ?: continue
                    val operation = session.beginCall(callId) ?: continue
                    val argsString = fc.arguments

                    // Convert to JSONObject for ToolRegistry compatibility
                    val args = JSONObject(argsString ?: "{}")

                    // Always show function call card in UI
                    val functionCall = ChatMessage.createFunctionCall(toolName.orEmpty(), args.toString(), ChatMessage.Sender.ROBOT)
                    viewModel.addMessage(functionCall)

                    // Check if this is a server-side tool (executed by x.ai, not locally)
                    if (toolName in serverSideTools) {
                        Log.i(TAG, "Server-side tool '$toolName' - handled by API, no local execution needed")
                        // Update UI to show it's being handled server-side
                        postToMain {
                            operation.runIfActive { viewModel.updateFunctionCallResult(functionCall.uuid, "{\"status\":\"Executed by server\"}") }
                        }
                        // Do NOT send result back - server handles this
                        continue
                    }

                    // Check if tool should skip response when already announced
                    val tool = toolRegistry.getOrCreateTool(toolName.orEmpty())
                    val candidateSkipResponse = messageItems.isNotEmpty() && (tool?.skipResponseIfAnnounced == true)

                    viewModel.isExpectingFinalAnswerAfterToolCall = !candidateSkipResponse
                    
                    launchTool(operation, toolName.orEmpty(), args) { result ->
                        session.completeCall(callId)
                        postToMain {
                            operation.runIfActive { viewModel.updateFunctionCallResult(functionCall.uuid, result) }
                        }
                        val shouldRequestResponse = !candidateSkipResponse || isToolResultError(result)
                        if (!shouldRequestResponse) {
                            Log.d(TAG, "Tool '$toolName' was announced in response, skipping follow-up response request")
                        } else {
                            viewModel.isExpectingFinalAnswerAfterToolCall = true
                        }
                        sessionController?.sendToolResult(callId, result, requestResponse = shouldRequestResponse)
                    }
                }
            }

            if (messageItems.isNotEmpty()) {
                Log.d(TAG, "Final assistant message added to local history.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing response.done message. Attempting to recover.", e)
        }
    }

    override fun onAssistantItemAdded(itemId: String?) {
        try {
            viewModel.lastAssistantItemId = itemId
        } catch (_: Exception) {
        }
    }

    override fun onResponseBoundary(newResponseId: String?) {
        try {
            Log.d(TAG, "Response boundary detected - new ID: $newResponseId, previous ID: ${viewModel.currentResponseId}")
            audioPlayer.onResponseBoundary()
        } catch (e: Exception) {
            Log.w(TAG, "Error during response boundary reset", e)
        }
    }

    override fun onResponseCreated(responseId: String?) {
        try {
            viewModel.setResponseGenerating(true) // API started generating
            Log.d(TAG, "New response created with ID: $responseId")
        } catch (_: Exception) {
        }
    }

    override fun onError(error: RealtimeEvents.ErrorEvent) {
        val code = error.error?.code ?: "Unknown"
        val msg = error.error?.message ?: "An unknown error occurred."

        // Handle harmless errors that can occur during normal operation
        if (code == "response_cancel_not_active") {
            // This happens when trying to cancel a response that already finished - harmless race condition
            Log.d(TAG, "Interrupt race condition (harmless): $msg")
            return
        }
        if (code == "conversation_already_has_active_response" ||
            msg.contains("already has an active response", ignoreCase = true)
        ) {
            // Harmless race when server VAD or a concurrent trigger starts a response in flight
            // at the same instant the client sends response.create.
            Log.w(TAG, "Active response collision (harmless race): $msg")
            return
        }
        if (code == "invalid_value" && msg.contains("already shorter than")) {
            // This happens when truncating audio that's shorter than the truncate position - harmless
            Log.d(TAG, "Truncate position beyond audio length (harmless): $msg")
            return
        }

        if (sessionManager.onSessionError(error)) return

        Log.e(TAG, "WebSocket Error Received - Code: $code, Message: $msg")

        viewModel.addMessage(
            ChatMessage(
                viewModel.getApplication<android.app.Application>().getString(R.string.server_error_prefix, msg),
                ChatMessage.Sender.ROBOT
            )
        )
        viewModel.setStatusText(viewModel.getApplication<android.app.Application>().getString(R.string.error_generic, code))

    }

    override fun onUserSpeechStarted(itemId: String?) {
        viewModel.markUserSpeech(true)
        viewModel.setStatusText(viewModel.getApplication<android.app.Application>().getString(R.string.status_listening))
        Log.d(TAG, "User speech started (Realtime API): $itemId")

        val placeholder = ChatMessage("...", ChatMessage.Sender.USER)
        placeholder.itemId = itemId
        Log.d(TAG, "Created placeholder with itemId: $itemId, UUID: ${placeholder.uuid}")
        viewModel.addMessage(placeholder)
    }

    override fun onUserSpeechStopped(itemId: String?) {
        viewModel.markUserSpeech(false)
    }

    override fun onAudioBufferCommitted(itemId: String?) {
        // Server has accepted the audio input and will generate a response
        // Transition to THINKING state (equivalent to after Azure speech recognition sends transcript)
        if (turnManager != null && turnManager.state == TurnManager.State.LISTENING) {
            turnManager.setState(TurnManager.State.THINKING)
        }
    }

    override fun onUserTranscriptCompleted(itemId: String?, transcript: String?) {
        val clean = transcript?.trim()
        if (clean.isNullOrEmpty()) {
            // Remove empty "..." placeholder created on phantom VAD speech_started.
            if (itemId != null) {
                viewModel.removeMessageByItemId(itemId)
            }
            return
        }
        viewModel.noteUserInput()
        // For Google Live API (itemId is null): append to last user message or create new
        if (itemId == null) {
            val list = viewModel.messageList.value
            val lastMessage = list?.lastOrNull()
            
            if (lastMessage != null && lastMessage.sender == ChatMessage.Sender.USER) {
                // Append to existing user message
                viewModel.appendToLastUserMessage(clean)
            } else {
                // Create new user message
                val msg = ChatMessage(clean, ChatMessage.Sender.USER)
                viewModel.addMessage(msg)
            }
            return
        }
        
        // For OpenAI/Azure (has itemId): use placeholder system
        val updated = viewModel.updateMessageByItemId(itemId, clean)

        if (!updated) {
            Log.w(TAG, "No placeholder found for item $itemId, adding new message")
            val msg = ChatMessage(clean, ChatMessage.Sender.USER)
            msg.itemId = itemId
            viewModel.addMessage(msg)
        }
    }

    override fun onUserTranscriptFailed(itemId: String?, event: RealtimeEvents.UserTranscriptFailed) {
        val msg = event.error?.message ?: "Unknown error"
        Log.w(TAG, "User transcript failed: $msg")

        viewModel.updateMessageByItemId(itemId, "(Transcription failed)")
    }

    override fun onUnknown(type: String, raw: JsonObject?) {
        // Ignore known heartbeat/info and high-frequency incremental events
        if (type == "ping" ||
            type == "conversation.created" ||
            type == "input_audio_buffer.cleared" ||
            type == "conversation.item.input_audio_transcription.delta"
        ) {
            Log.d(TAG, "Received heartbeat/info message: $type")
            return
        }
        Log.w(TAG, "Unknown WebSocket message type: $type")
    }

    override fun onUserItemCreated(itemId: String?, event: RealtimeEvents.ConversationItemCreated) {
        // Default: no action needed
    }

    // ==================== GOOGLE LIVE API EVENT HANDLERS ====================

    override fun onGoogleSetupComplete() {
        Log.i(TAG, "Google Live API setup complete")
        currentGoogleTurnHadSpeech = false
        // Reset interrupt flag for fresh session
        viewModel.setIgnoreGoogleAudio(false)
        // Notify session manager that Google setup is confirmed
        sessionManager.onGoogleSetupComplete()
    }

    override fun onGoogleResumptionUpdate(update: GoogleLiveEvents.SessionResumptionUpdate) {
        sessionController?.updateGoogleCheckpoint(update)
    }

    override fun onGoogleModelTurnStarted() {
        currentGoogleTurnHadSpeech = false
        viewModel.setResponseGenerating(true)
        // First modelTurn received - Google has started responding
        // Increment turn counter for new response ID
        googleTurnCounter++
        
        // Clear the manual interrupt flag - new turn means user triggered new response
        viewModel.setIgnoreGoogleAudio(false)
        
        // Reset thinking bubble tracking for new turn
        currentThinkingBubbleId = null
        
        // Transition to THINKING state (this mutes the microphone)
        if (turnManager != null && turnManager.state == TurnManager.State.LISTENING) {
            turnManager.setState(TurnManager.State.THINKING)
        }
    }
    
    // Helper to get current Google turn ID
    private fun getGoogleTurnId(): String = "google_turn_$googleTurnCounter"

    override fun onGoogleInterrupted() {
        Log.i(TAG, "Google: Barge-in detected - stopping audio playback")
        currentGoogleTurnHadSpeech = false
        audioPlayer.interruptNow()
        viewModel.setAudioPlaying(false)
        
        // Clear pending tool calls on interrupt
        workRegistry.current?.cancelPendingCalls()
        
        // Clear the manual interrupt flag - server confirmed interruption
        viewModel.setIgnoreGoogleAudio(false)
    }

    override fun onGoogleToolCall(functionCalls: List<GoogleLiveEvents.FunctionCall>) {
        val session = workRegistry.current ?: return
        Log.i(TAG, "Google: Processing ${functionCalls.size} tool call(s)")
        
        for (fc in functionCalls) {
            val toolName = fc.name ?: continue
            val callId = fc.id ?: continue
            
            val operation = session.beginCall(callId) ?: continue
            
            // Convert args map to JSONObject (handling nested objects and arrays)
            val args = convertToJsonObject(fc.args ?: emptyMap())

            Log.i(TAG, "Google tool call: $toolName (id=$callId), args=$args")

            // Show function call card in UI
            val functionCall = ChatMessage.createFunctionCall(toolName, args.toString(), ChatMessage.Sender.ROBOT)
            viewModel.addMessage(functionCall)

            // Check if tool should skip response when already announced in the same turn
            val tool = toolRegistry.getOrCreateTool(toolName)
            val wasAnnounced = currentGoogleTurnHadSpeech || audioPlayer.isPlaying()
            val candidateSkipResponse = wasAnnounced && (tool?.skipResponseIfAnnounced == true)

            viewModel.isExpectingFinalAnswerAfterToolCall = !candidateSkipResponse

            launchTool(operation, toolName, args) { toolResult ->
                session.completeCall(callId)
                // Keep image bytes out of the chat history; attach them only to the tool response.
                val imageResult = if (toolName == "analyze_vision" || toolName == "look_at_position") {
                    try {
                        JSONObject(toolResult).takeIf { it.optString("status") == "tool_response_image" }
                    } catch (_: Exception) { null }
                } else null
                val imageParts = imageResult?.let {
                    JSONArray().put(JSONObject().put("inlineData", JSONObject()
                        .put("data", it.getString("base64"))
                        .put("mimeType", it.getString("mimeType"))))
                }
                val responseResult = imageResult?.apply {
                    remove("base64")
                    remove("mimeType")
                }?.toString() ?: toolResult

                // Update UI on main thread
                postToMain {
                    operation.runIfActive { viewModel.updateFunctionCallResult(functionCall.uuid, responseResult) }
                }

                // Never suppress follow-up speech if the tool returned an immediate error
                val skipResponse = candidateSkipResponse && !isToolResultError(responseResult)
                if (skipResponse) {
                    Log.d(TAG, "Google: Tool '$toolName' was announced in this turn, using SILENT scheduling")
                } else {
                    viewModel.isExpectingFinalAnswerAfterToolCall = true
                }

                // Send result back to Google
                if (skipResponse && !RealtimeApiProvider.usesGeminiBetaLiveApi(settingsRepository.model)) {
                    Log.d(TAG, "Google: Skipping tool response for '$toolName' (skipResponseIfAnnounced)")
                } else {
                    val legacyVision = toolName == "analyze_vision" &&
                        !RealtimeApiProvider.supportsGoogleImageToolResponse(settingsRepository.model)
                    val scheduling = if (legacyVision || skipResponse) "SILENT" else null
                    val sent = sessionManager.sendGoogleToolResult(callId, toolName, responseResult, scheduling, imageParts)
                    if (!sent) {
                        Log.e(TAG, "Failed to send Google tool result for $toolName")
                    }
                }
            }
        }
    }

    override fun onGoogleToolCallCancellation(ids: List<String>) {
        Log.i(TAG, "Google: Tool call cancellation for ${ids.size} call(s)")
        ids.forEach { id ->
            workRegistry.current?.cancelCall(id)
        }
    }

    private fun isToolResultError(toolResult: String): Boolean {
        return try {
            val json = JSONObject(toolResult)
            json.has("error") && !json.isNull("error") && json.optString("error").isNotBlank()
        } catch (_: Exception) {
            false
        }
    }

    private fun launchTool(operation: OperationScope, name: String, args: JSONObject, onResult: (String) -> Unit) {
        val context = toolContext?.forOperation(operation) ?: return
        operation.launchIn(applicationScope, ioDispatcher) {
            try {
                // execute() is synchronous: cancellation must also interrupt blocking waits/runBlocking.
                val result = runInterruptible {
                    // A call from before the camera context update can still be in flight.
                    if (name == "analyze_vision" && sessionManager.useStreamForVision()) {
                        JSONObject().put("status", "live_camera_active")
                            .put("description", "Use the incoming live video frames to answer the user's question directly. No separate photo was taken.")
                            .toString()
                    } else toolRegistry.executeTool(name, args, context)
                }
                operation.runIfActive { onResult(result) }
            } catch (_: CancellationException) {
                // A cancelled call has no result in this or any subsequent session.
            } catch (error: Exception) {
                Log.e(TAG, "Tool execution crashed for $name", error)
                operation.runIfActive {
                    onResult(JSONObject().put("error", "Tool execution failed: ${error.message}").toString())
                }
            }
        }
    }

    // Track if we have an active thinking bubble to append to
    private var currentThinkingBubbleId: String? = null

    override fun onGoogleThinkingDelta(text: String) {
        // Only show thinking traces if enabled in settings
        if (!settingsRepository.googleShowThinking) return
        
        // Skip empty or whitespace-only chunks
        if (text.isBlank()) return
        
        // Clean up text: trim and normalize multiple newlines to single ones
        val cleanText = text.trim()
            .replace(Regex("\\n{3,}"), "\n\n")  // Max 2 consecutive newlines
            .trimEnd()
        if (cleanText.isEmpty()) return
        
        // Note: Google sends thinking traces as single chunks, not streaming word-by-word
        // Check if we already have a thinking bubble to append to
        if (currentThinkingBubbleId != null) {
            // Append to existing thinking bubble
            viewModel.appendToThinkingMessage(cleanText)
        } else {
            // Create new thinking bubble with emoji prefix
            val thinkingMessage = ChatMessage.createThinking("💭 $cleanText")
            currentThinkingBubbleId = thinkingMessage.uuid
            viewModel.addMessage(thinkingMessage)
        }
    }

    /**
     * Convert a Map<String, Any> to JSONObject, properly handling nested objects and arrays.
     * Gson deserializes JSON arrays as ArrayList and objects as LinkedTreeMap.
     */
    private fun convertToJsonObject(map: Map<String, Any?>): JSONObject {
        val json = JSONObject()
        for ((key, value) in map) {
            json.put(key, convertToJsonValue(value))
        }
        return json
    }

    private fun convertToJsonValue(value: Any?): Any? {
        return when (value) {
            null -> JSONObject.NULL
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                convertToJsonObject(value as Map<String, Any?>)
            }
            is List<*> -> {
                val jsonArray = JSONArray()
                for (item in value) {
                    jsonArray.put(convertToJsonValue(item))
                }
                jsonArray
            }
            is Number, is String, is Boolean -> value
            else -> value.toString()
        }
    }
}
