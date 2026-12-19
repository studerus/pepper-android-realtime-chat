package ch.fhnw.pepper_realtime.network

import android.util.Log
import ch.fhnw.pepper_realtime.manager.ApiKeyManager
import ch.fhnw.pepper_realtime.manager.ConversationLanguage
import ch.fhnw.pepper_realtime.manager.SettingsRepository
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.ToolRegistry
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import java.util.UUID
import kotlin.math.min

@Singleton
class RealtimeSessionManager internal constructor(private val socketFactory: WebSocket.Factory) {
    @Inject constructor() : this(HttpClientManager.getInstance().getWebSocketClient())

    /**
     * Represents the current state of the WebSocket connection.
     * Used for robust state tracking without automatic reconnection.
     */
    enum class ConnectionState {
        DISCONNECTED,  // No connection
        CONNECTING,    // connect() called, waiting for onOpen
        CONFIGURING,   // Socket open, waiting for the server to accept the initial setup
        CONNECTED,     // Server-confirmed session, ready for application traffic
        CLOSING        // close() called, waiting for onClosed
    }

    interface Listener {
        fun onOpen(response: Response)
        fun onTextMessage(text: String)
        fun onBinaryMessage(bytes: ByteString)
        fun onClosing(code: Int, reason: String)
        fun onClosed(code: Int, reason: String)
        fun onFailure(t: Throwable, response: Response?)
    }

    fun interface SessionConfigCallback {
        fun onSessionConfigured(success: Boolean, error: String?)
    }

    companion object {
        private const val TAG = "RealtimeSession"

        // Latency measurement for audio response time
        @Volatile
        var responseCreateTimestamp: Long = 0

        // Pre-allocated components for audio chunk payloads to reduce GC pressure
        // Base64-encoded 4800 bytes (100ms @ 24kHz) = ~6400 chars, plus JSON wrapper ~50 chars
        private const val AUDIO_PAYLOAD_PREFIX = """{"type":"input_audio_buffer.append","audio":""""
        private const val AUDIO_PAYLOAD_SUFFIX = """"}"""
        private const val ESTIMATED_AUDIO_PAYLOAD_SIZE = 6500

        // Google Live API audio payload components (16kHz - Google's native input rate)
        private const val GOOGLE_AUDIO_PAYLOAD_PREFIX = """{"realtimeInput":{"audio":{"data":""""
        private const val GOOGLE_AUDIO_PAYLOAD_SUFFIX = """","mimeType":"audio/pcm;rate=16000"}}}"""
    }

    // Reusable StringBuilder for audio chunk payloads - reduces allocations from ~10/sec to 0
    private val audioPayloadBuilder = StringBuilder(ESTIMATED_AUDIO_PAYLOAD_SIZE)

    private val connectionLock = Any()
    private var webSocket: WebSocket? = null
    var listener: Listener? = null
    private var sessionConfigCallback: SessionConfigCallback? = null
    private var connectionConfigCallback: SessionConfigCallback? = null
    private data class PendingSetup(
        val token: Long,
        val google: Boolean,
        val eventId: String,
        val callback: SessionConfigCallback?
    )
    private var pendingSetup: PendingSetup? = null
    private var updateAfterSetup = false
    private var resumeSetupHandle: String? = null
    @Volatile private var betaLiveThinkingLevel: String? = null
    private var cameraContext: GeminiCameraContext? = null
    private var cameraStreaming = false
    private var configuredCameraStreaming = false
    @Volatile var hasSentConversationInput = false
        private set

    // Connection state tracking - volatile for thread-safe access from callbacks
    private val connected = MutableStateFlow(false)
    val connectedState = connected.asStateFlow()
    @Volatile
    private var connectionState = ConnectionState.DISCONNECTED
        set(value) {
            field = value
            connected.value = value == ConnectionState.CONNECTED
        }

    /**
     * Monotonically increasing token to invalidate callbacks from previous/stale WebSockets.
     * This prevents "zombie" sessions after rapid reconnects or refreshes.
     */
    @Volatile
    private var connectionToken: Long = 0

    private fun redactUrlForLogs(url: String): String {
        // Avoid leaking API keys in logs (e.g., Google uses ?key=...).
        return try {
            val uri = android.net.Uri.parse(url)
            val redactedQuery = uri.queryParameterNames.joinToString("&") { name ->
                val value = if (name.equals("key", ignoreCase = true)) "<redacted>" else (uri.getQueryParameter(name) ?: "")
                "$name=$value"
            }
            uri.buildUpon().encodedQuery(redactedQuery).build().toString()
        } catch (_: Exception) {
            // Fallback: best-effort redaction
            url.replace(Regex("([?&]key=)[^&]+", RegexOption.IGNORE_CASE), "$1<redacted>")
        }
    }

    // Session configuration dependencies
    private var toolRegistry: ToolRegistry? = null
    private var toolContext: ToolContext? = null
    private var settingsRepository: SettingsRepository? = null
    private var keyManager: ApiKeyManager? = null

    fun setSessionConfigCallback(callback: SessionConfigCallback?) {
        this.sessionConfigCallback = callback
    }

    /**
     * Called by event handler when Google Live API sends setupComplete.
     * This confirms the session is ready for communication.
     */
    fun onGoogleSetupComplete() = acknowledgeSetup(google = true)

    fun onSessionUpdated() = acknowledgeSetup(google = false)

    private fun acknowledgeSetup(google: Boolean) {
        val pending = synchronized(connectionLock) {
            pendingSetup?.takeIf { it.google == google }
        } ?: return
        finishSetup(pending, null)
    }

    /** Only an error for the initial setup may fail that setup. Some providers omit event_id. */
    fun onSessionError(error: RealtimeEvents.ErrorEvent): Boolean {
        val pending = synchronized(connectionLock) {
            val setup = pendingSetup ?: return false
            val eventId = error.error?.eventId
            if (!eventId.isNullOrEmpty() && eventId != setup.eventId) return false
            setup
        }
        return finishSetup(pending, error.error?.message ?: "Session setup rejected")
    }

    private fun finishSetup(pending: PendingSetup, error: String?): Boolean {
        var failedSocket: WebSocket? = null
        synchronized(connectionLock) {
            if (pendingSetup !== pending || pending.token != connectionToken) return false
            pendingSetup = null
            if (error == null) {
                connectionState = ConnectionState.CONNECTED
                if (updateAfterSetup) {
                    updateAfterSetup = false
                    updateSession()
                }
                syncCameraContext()
            } else {
                failedSocket = detachConnection()
            }
        }
        try { failedSocket?.cancel() } finally {
            pending.callback?.onSessionConfigured(error == null, error)
        }
        return true
    }

    /** Called under connectionLock; callbacks and socket cleanup run outside the lock. */
    private fun detachConnection(): WebSocket? {
        connectionToken++
        connectionState = ConnectionState.DISCONNECTED
        pendingSetup = null
        connectionConfigCallback = null
        resumeSetupHandle = null
        cameraContext = null
        updateAfterSetup = false
        return webSocket.also { webSocket = null }
    }

    /**
     * Set dependencies for session configuration
     */
    fun setSessionDependencies(
        toolRegistry: ToolRegistry,
        toolContext: ToolContext,
        settingsRepository: SettingsRepository,
        keyManager: ApiKeyManager
    ) {
        this.toolRegistry = toolRegistry
        this.toolContext = toolContext
        this.settingsRepository = settingsRepository
        this.keyManager = keyManager
    }

    /**
     * Returns true only when the WebSocket is fully connected and ready for communication.
     * Unlike a simple null check, this properly handles CONNECTING and CLOSING states.
     */
    val isConnected: Boolean
        get() = connectionState == ConnectionState.CONNECTED

    /**
     * Current connection state for diagnostic purposes.
     */
    val currentConnectionState: ConnectionState
        get() = connectionState

    fun connect(url: String, headers: Map<String, String>?) {
        openSocket(url, headers, null)
    }

    fun resumeGoogleSession(url: String, headers: Map<String, String>?, handle: String) {
        openSocket(url, headers, handle)
    }

    private fun openSocket(url: String, headers: Map<String, String>?, handle: String?) {
        val builder = okhttp3.Request.Builder().url(url)
        headers?.forEach { (key, value) ->
            builder.addHeader(key, value)
        }
        val request = builder.build()
        val connectionListener: Listener?
        val myToken: Long
        synchronized(connectionLock) {
            if (connectionState != ConnectionState.DISCONNECTED) return
            resumeSetupHandle = handle
            hasSentConversationInput = false
            connectionListener = listener
            connectionConfigCallback = sessionConfigCallback
            myToken = ++connectionToken
            connectionState = ConnectionState.CONNECTING
        }
        Log.i(TAG, "Connecting WebSocket (token=$myToken, url=${redactUrlForLogs(url)})")

        val wsListener = object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val accepted = synchronized(connectionLock) {
                    if (myToken != connectionToken || connectionState != ConnectionState.CONNECTING) false
                    else {
                        webSocket = ws
                        connectionState = ConnectionState.CONFIGURING
                        true
                    }
                }
                if (!accepted) {
                    ws.cancel()
                    return
                }
                Log.i(TAG, "WebSocket onOpen: ${response.message} Code: ${response.code}")
                connectionListener?.onOpen(response) ?: Log.w(TAG, "WARNING: onOpen called but listener is null!")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (myToken != connectionToken) return
                connectionListener?.onTextMessage(text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (myToken != connectionToken) return
                connectionListener?.onBinaryMessage(bytes)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                synchronized(connectionLock) {
                    if (myToken != connectionToken) return
                    connectionState = ConnectionState.CLOSING
                }
                Log.d(TAG, "Connection state: CLOSING (code=$code, reason=$reason)")
                connectionListener?.onClosing(code, reason)
                ws.close(1000, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                synchronized(connectionLock) {
                    if (myToken != connectionToken) return
                    detachConnection()
                }
                Log.d(TAG, "Connection state: DISCONNECTED (code=$code, reason=$reason)")
                connectionListener?.onClosed(code, reason)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                synchronized(connectionLock) {
                    if (myToken != connectionToken) return
                    detachConnection()
                }
                Log.e(TAG, "WebSocket failure: ${t.message}", t)
                Log.d(TAG, "Connection state: DISCONNECTED (failure)")
                connectionListener?.onFailure(t, response) ?: Log.w(TAG, "WARNING: onFailure called but listener is null!")
            }
        }
        try {
            val socket = socketFactory.newWebSocket(request, wsListener)
            val stale = synchronized(connectionLock) {
                if (myToken != connectionToken) true else { webSocket = socket; false }
            }
            if (stale) socket.cancel()
        } catch (error: Exception) {
            synchronized(connectionLock) {
                if (myToken == connectionToken) detachConnection()
            }
            throw error
        }
    }

    fun sendUserTextMessage(text: String): Boolean {
        return try {
            val createItemPayload = JSONObject().apply {
                put("type", "conversation.item.create")
                put("item", JSONObject().apply {
                    put("type", "message")
                    put("role", "user")
                    put("content", JSONArray().put(JSONObject().apply {
                        put("type", "input_text")
                        put("text", text)
                    }))
                })
            }
            Log.d(TAG, "Sending conversation.item.create: $text")
            send(createItemPayload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating user text message", e)
            false
        }
    }

    fun requestResponse(): Boolean {
        return try {
            val createResponsePayload = JSONObject().apply {
                put("type", "response.create")
            }
            // Reset latency measurement for new response and record timestamp
            RealtimeEventHandler.resetLatencyMeasurement()
            responseCreateTimestamp = System.currentTimeMillis()
            Log.d(TAG, "Sending response.create at $responseCreateTimestamp")
            send(createResponsePayload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating response request", e)
            false
        }
    }

    /**
     * Send a user image message to the Realtime API (GA/Beta) as a conversation item
     * Uses input_image content with a data URL to avoid separate upload steps.
     *
     * @param base64 Base64-encoded JPEG/PNG without data URL prefix
     * @param mime MIME type, e.g. "image/jpeg" (default recommended)
     */
    fun sendUserImageMessage(base64: String, mime: String?): Boolean {
        return try {
            val safeMime = if (mime.isNullOrEmpty()) "image/jpeg" else mime

            val payload = JSONObject().apply {
                put("type", "conversation.item.create")
                put("item", JSONObject().apply {
                    put("type", "message")
                    put("role", "user")
                    put("content", JSONArray().put(JSONObject().apply {
                        put("type", "input_image")
                        put("image_url", "data:$safeMime;base64,$base64")
                    }))
                })
            }
            Log.d(TAG, "Sending conversation.item.create with image content")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating user image message", e)
            false
        }
    }

    fun sendToolResult(callId: String, result: String): Boolean {
        return try {
            val toolResultPayload = JSONObject().apply {
                put("type", "conversation.item.create")
                put("item", JSONObject().apply {
                    put("type", "function_call_output")
                    put("call_id", callId)
                    put("output", result)
                })
            }
            Log.d(TAG, "Sending tool result: $toolResultPayload")
            send(toolResultPayload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating tool result message", e)
            false
        }
    }

    /**
     * Send audio chunk to Realtime API input audio buffer.
     * 
     * Optimized for high-frequency calls (~10/sec at 24kHz with 100ms chunks):
     * - Reuses StringBuilder to avoid repeated allocations
     * - Uses string template instead of JSONObject for less overhead
     * - Reduces GC pressure on resource-constrained devices like Pepper's tablet
     *
     * @param base64Audio Base64-encoded PCM16 audio data
     * @return true if sent successfully
     */
    fun sendAudioChunk(base64Audio: String): Boolean {
        return try {
            // Reuse StringBuilder - clear and rebuild payload
            audioPayloadBuilder.setLength(0)
            audioPayloadBuilder.append(AUDIO_PAYLOAD_PREFIX)
            audioPayloadBuilder.append(base64Audio)
            audioPayloadBuilder.append(AUDIO_PAYLOAD_SUFFIX)
            
            send(audioPayloadBuilder.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating audio chunk payload", e)
            false
        }
    }

    // ==================== GOOGLE LIVE API METHODS ====================

    /**
     * Send audioStreamEnd event to Google Live API.
     * Should be called when audio input is paused for more than ~1 second,
     * e.g., when microphone is muted or when transitioning away from LISTENING state.
     * This signals to Google to flush any buffered audio and process it.
     *
     * @return true if sent successfully
     */
    fun sendGoogleAudioStreamEnd(): Boolean {
        return try {
            val payload = JSONObject().apply {
                put("realtimeInput", JSONObject().apply {
                    put("audioStreamEnd", true)
                })
            }
            Log.d(TAG, "Sending Google audioStreamEnd")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error sending Google audioStreamEnd", e)
            false
        }
    }

    /**
     * Send an image/video frame to Google Live API via realtimeInput.video.
     * This is the streaming format that adds to context WITHOUT triggering a response.
     * Use this for Drawing Game or other cases where you want silent context updates.
     * 
     * Format: {"realtimeInput": {"video": {"data": ..., "mimeType": "image/jpeg"}}}
     * Analogous to audio: {"realtimeInput": {"audio": {"data": ..., "mimeType": "audio/pcm"}}}
     *
     * @param base64 Base64-encoded image data (NO_WRAP)
     * @param mime MIME type (e.g., "image/jpeg", "image/png")
     * @return true if sent successfully
     */
    fun sendGoogleMediaFrame(base64: String, mime: String): Boolean {
        return try {
            val payload = JSONObject().apply {
                put("realtimeInput", JSONObject().apply {
                    put("video", JSONObject().apply {
                        put("data", base64)
                        put("mimeType", mime)
                    })
                })
            }
            Log.d(TAG, "Sending Google video frame (${mime}, ${base64.length} chars)")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating Google video frame payload", e)
            false
        }
    }

    /**
     * Clears any uncommitted input audio buffered on OpenAI/Azure/x.ai Realtime servers
     * so residual tail audio from a previous turn cannot trigger phantom VAD detections.
     */
    fun clearInputAudioBuffer(): Boolean {
        return send("""{"type":"input_audio_buffer.clear"}""")
    }

    /**
     * Send audio chunk to Google Live API.
     * Uses 16kHz PCM16 mono format for optimal Pepper tablet performance.
     *
     * @param base64Audio Base64-encoded PCM16 audio data at 16kHz
     * @return true if sent successfully
     */
    fun sendGoogleAudioChunk(base64Audio: String): Boolean {
        return try {
            audioPayloadBuilder.setLength(0)
            audioPayloadBuilder.append(GOOGLE_AUDIO_PAYLOAD_PREFIX)
            audioPayloadBuilder.append(base64Audio)
            audioPayloadBuilder.append(GOOGLE_AUDIO_PAYLOAD_SUFFIX)
            
            send(audioPayloadBuilder.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating Google audio chunk payload", e)
            false
        }
    }

    /**
     * Send text message to Google Live API.
     * Gemini 3.1: uses realtimeInput (clientContent only for initial history seeding).
     *   realtimeInput.text always triggers a model response, so silent context updates
     *   (triggerResponse=false) are skipped entirely for 3.1.
     * Gemini 3.8 Live and 2.5: use clientContent with turnComplete control.
     *
     * @param text Text message to send
     * @param triggerResponse If true, triggers model response; if false, silent context update (except 3.1)
     * @return true if sent successfully
     */
    fun sendGoogleTextMessage(text: String, triggerResponse: Boolean = true): Boolean {
        return try {
            val isGemini31 = RealtimeApiProvider.isGemini31Model(settingsRepository?.model)

            if (isGemini31 && !triggerResponse) {
                Log.d(TAG, "Skipping silent text update for Gemini 3.1 (realtimeInput has no silent mode): ${text.take(50)}...")
                return true
            }

            val payload = if (isGemini31) {
                JSONObject().apply {
                    put("realtimeInput", JSONObject().apply {
                        put("text", text)
                    })
                }
            } else {
                val turns = JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().apply {
                        put("text", text)
                    }))
                })
                JSONObject().apply {
                    put("clientContent", JSONObject().apply {
                        put("turns", turns)
                        put("turnComplete", triggerResponse)
                    })
                }
            }
            Log.d(TAG, "Sending Google text message (triggerResponse=$triggerResponse): ${text.take(50)}...")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating Google text message", e)
            false
        }
    }

    /**
     * Send an image to Google Live API.
     * Gemini 3.1: uses realtimeInput.video format (clientContent restricted to initial history).
     * Gemini 3.8 Live and 2.5: use clientContent with inlineData.
     *
     * @param base64 Base64-encoded image data
     * @param mime MIME type (e.g., "image/jpeg", "image/png")
     * @param turnComplete If true, triggers model response; if false, silent context update (except 3.1)
     * @return true if sent successfully
     */
    fun sendGoogleImageMessage(base64: String, mime: String, turnComplete: Boolean = true): Boolean {
        return try {
            val payload = if (RealtimeApiProvider.isGemini31Model(settingsRepository?.model)) {
                JSONObject().apply {
                    put("realtimeInput", JSONObject().apply {
                        put("video", JSONObject().apply {
                            put("data", base64)
                            put("mimeType", mime)
                        })
                    })
                }
            } else {
                JSONObject().apply {
                    put("clientContent", JSONObject().apply {
                        put("turns", JSONArray().put(JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().put(JSONObject().apply {
                                put("inlineData", JSONObject().apply {
                                    put("mimeType", mime)
                                    put("data", base64)
                                })
                            }))
                        }))
                        put("turnComplete", turnComplete)
                    })
                }
            }
            Log.d(TAG, "Sending Google image message (${mime}, ${base64.length} chars, turnComplete=$turnComplete)")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating Google image message", e)
            false
        }
    }

    /**
     * Send tool response to Google Live API.
     * After receiving toolCall.functionCalls, execute tools and send results here.
     *
     * @param callId The function call ID from the toolCall
     * @param toolName The name of the tool that was called
     * @param resultJson JSON string containing the tool result
     * @param scheduling Optional scheduling mode for NON_BLOCKING tools: "INTERRUPT", "WHEN_IDLE", or "SILENT".
     *                   Ignored for Gemini 3.1 (async function calls not supported).
     * @param parts Optional multimodal function response parts (for example inline image data).
     * @return true if sent successfully
     */
    fun sendGoogleToolResult(
        callId: String,
        toolName: String,
        resultJson: String,
        scheduling: String? = null,
        parts: JSONArray? = null
    ): Boolean {
        return try {
            // Normalize tool response
            val parsedResult = try {
                JSONObject(resultJson)
            } catch (_: Exception) {
                null
            }
            val error = parsedResult?.takeUnless { it.isNull("error") }?.optString("error").orEmpty()
            val success = error.isBlank() && (parsedResult?.optBoolean("success", true) ?: true)
            val level = betaLiveThinkingLevel
            val effectiveScheduling = when {
                level != null -> scheduling.takeIf { level == "MINIMAL" }
                RealtimeApiProvider.isGemini31Model(settingsRepository?.model) -> null
                else -> scheduling
            }
            val normalizedResponse = JSONObject().apply {
                put("success", success)
                put("result", parsedResult ?: resultJson)
                if (error.isNotBlank()) put("error", error)
                if (level == null && effectiveScheduling != null) {
                    put("scheduling", effectiveScheduling)
                }
            }

            val payload = JSONObject().apply {
                put("toolResponse", JSONObject().apply {
                    put("functionResponses", JSONArray().put(JSONObject().apply {
                        put("id", callId)
                        put("name", toolName)
                        put("response", normalizedResponse)
                        if (level != null && effectiveScheduling != null) put("scheduling", effectiveScheduling)
                        if (parts != null) put("parts", parts)
                    }))
                })
            }
            Log.d(TAG, "Sending Google tool result for $toolName (call_id=$callId, scheduling=$effectiveScheduling)")
            send(payload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error creating Google tool result", e)
            false
        }
    }

    /**
     * Create Google Live API setup payload.
     * This should be the first message sent after WebSocket connection.
     */
    private fun createGoogleSetupPayload(): JSONObject {
        val settings = settingsRepository!!

        val payload = JSONObject()
        val setup = JSONObject()

        // Model
        setup.put("model", settings.model)
        val usesBetaLiveApi = RealtimeApiProvider.usesGeminiBetaLiveApi(settings.model)
        val level = if (usesBetaLiveApi) settings.googleThinkingLevel.uppercase()
            .takeIf { it in setOf("LOW", "MEDIUM", "HIGH") } ?: "MINIMAL" else null
        betaLiveThinkingLevel = level

        // Generation config with audio output and voice
        val generationConfig = JSONObject().apply {
            put("responseModalities", JSONArray().put("AUDIO"))
            put("speechConfig", JSONObject().apply {
                put("voiceConfig", JSONObject().apply {
                    put("prebuiltVoiceConfig", JSONObject().apply {
                        put("voiceName", settings.voice)
                    })
                })
            })
        }
        setup.put("generationConfig", generationConfig)

        // Input hints do not restrict the spoken response language.
        val inputTranscription = JSONObject()
        if (usesBetaLiveApi || RealtimeApiProvider.isGemini38LiveModel(settings.model)) {
            ConversationLanguage.fromCode(settings.preferredConversationLanguage).transcriptionHint?.let { hint ->
                inputTranscription.put("languageCodes", JSONArray().put(hint))
            }
        }
        setup.put("inputAudioTranscription", inputTranscription)
        setup.put("outputAudioTranscription", JSONObject())  // Model speech -> text

        // Realtime input config (VAD) - using settings from UI
        val startSensitivity = if (settings.googleStartSensitivity == "HIGH") 
            "START_SENSITIVITY_HIGH" else "START_SENSITIVITY_LOW"
        val endSensitivity = if (settings.googleEndSensitivity == "HIGH") 
            "END_SENSITIVITY_HIGH" else "END_SENSITIVITY_LOW"
        
        val realtimeInputConfig = JSONObject().apply {
            put("automaticActivityDetection", JSONObject().apply {
                put("disabled", false)
                put("startOfSpeechSensitivity", startSensitivity)
                put("endOfSpeechSensitivity", endSensitivity)
                put("prefixPaddingMs", settings.googlePrefixPaddingMs)
                put("silenceDurationMs", settings.googleSilenceDurationMs)
            })
        }
        setup.put("realtimeInputConfig", realtimeInputConfig)
        
        // Thinking config - format differs between model generations
        val isGemini31 = RealtimeApiProvider.isGemini31Model(settings.model)
        if (RealtimeApiProvider.supportsGoogleSessionResumption(settings.model)) {
            setup.put("sessionResumption", JSONObject().apply { resumeSetupHandle?.let { put("handle", it) } })
        }
        if (level != null) {
            generationConfig.put("thinkingConfig", JSONObject().apply {
                put("thinkingLevel", level)
                if (level != "MINIMAL" && RealtimeApiProvider.isGemini4LiveModel(settings.model) &&
                    settings.googleShowThinking) put("includeThoughts", true)
            })
        } else if (isGemini31) {
            generationConfig.put("thinkingConfig", JSONObject().apply {
                put("thinkingLevel", settings.googleThinkingLevel)
            })
        } else if (!RealtimeApiProvider.isGemini38LiveModel(settings.model)) {
            generationConfig.put("thinkingConfig", JSONObject().apply {
                put("thinkingBudget", settings.googleThinkingBudget)
            })
        }
        
        // Proactive audio - not supported in Gemini 3.1
        if (usesBetaLiveApi && settings.googleProactiveVideo) {
            // Both models enable proactive audio and include all video frames by default.
            setup.put("proactivity", JSONObject().put("proactiveVideo", true))
        } else if (!isGemini31 && !usesBetaLiveApi && settings.googleProactiveAudio) {
            setup.put("proactivity", JSONObject().apply {
                put("proactiveAudio", true)
            })
        }
        
        // Context window compression - enables unlimited session length via sliding window
        // Without compression: 15min audio-only, 2min audio+video
        // With compression: unlimited
        if (settings.googleContextCompression) {
            setup.put("contextWindowCompression", JSONObject().apply {
                put("slidingWindow", JSONObject()) // Default parameters (80% trigger)
            })
            Log.i(TAG, "Context window compression enabled for long sessions")
        }

        // System instruction
        val systemPrompt = ConversationLanguage.composePrompt(
            settings.systemPrompt, settings.preferredConversationLanguage, settings.localContext.orEmpty())
        if (systemPrompt.isNotEmpty()) {
            setup.put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", systemPrompt)
                }))
            })
        }

        // Tools (using Google's format: google_search and/or functionDeclarations)
        val enabledTools = settings.enabledTools
        val googleTools = buildGoogleToolsDefinition(enabledTools, level)
        cameraContext = if (usesBetaLiveApi) GeminiCameraContext.create(systemPrompt, googleTools,
            ch.fhnw.pepper_realtime.BuildConfig.FLAVOR == "pepper") else null
        configuredCameraStreaming = cameraStreaming
        val activeTools = cameraContext?.tools(cameraStreaming) ?: googleTools
        if (activeTools.length() > 0) setup.put("tools", activeTools)
        if (cameraStreaming) {
            cameraContext?.let { setup.put("systemInstruction", it.instruction(true)) }
        }

        payload.put("setup", setup)

        // Log full payload for debugging (truncated if too long)
        val payloadStr = payload.toString()
        val preview = if (payloadStr.length > 1000) payloadStr.take(1000) + "...[truncated]" else payloadStr
        Log.i(TAG, "Created Google setup payload - Model: ${settings.model}, Voice: ${settings.voice}")
        Log.d(TAG, "Google setup payload: $preview")
        return payload
    }

    /**
     * Build tools definition in Google's format.
     * Includes functionDeclarations for custom tools and optional google_search for grounding.
     */
    private fun buildGoogleToolsDefinition(enabledTools: Set<String>, betaLevel: String?): JSONArray {
        val toolsArray = JSONArray()
        val functionDeclarations = JSONArray()

        // Add Google Search grounding if enabled
        val googleSearchEnabled = settingsRepository?.googleSearchGrounding == true
        if (googleSearchEnabled) {
            toolsArray.put(JSONObject().apply {
                put("google_search", JSONObject())
            })
            Log.d(TAG, "Google Search grounding enabled")
        }

        if (toolRegistry == null || toolContext == null) {
            return toolsArray
        }

        for (toolName in toolRegistry!!.getAllToolNames()) {
            if (toolName !in enabledTools) continue
            // Native Google Search takes precedence over the client-side search_internet tool.
            if (googleSearchEnabled && toolName == "search_internet") continue

            val tool = toolRegistry!!.getOrCreateTool(toolName) ?: continue
            if (!tool.isAvailable(toolContext!!)) continue

            try {
                val openAiDef = toolRegistry!!.definitionForSession(tool, toolContext!!)
                
                // Convert OpenAI format to Google format
                val googleDecl = JSONObject().apply {
                    put("name", openAiDef.optString("name", toolName))
                    put("description", openAiDef.optString("description", ""))
                    
                    // Non-blocking tools:
                    // - legacy analyze_vision: image sent separately, response uses scheduling=SILENT
                    // - skipResponseIfAnnounced tools: action may be announced, response uses scheduling=SILENT
                    // NON_BLOCKING is required for scheduling to work
                    val legacyVision = toolName == "analyze_vision" &&
                        !RealtimeApiProvider.supportsGoogleImageToolResponse(settingsRepository?.model)
                    if (legacyVision || tool.skipResponseIfAnnounced || (betaLevel != null && betaLevel != "MINIMAL")) {
                        put("behavior", "NON_BLOCKING")
                        Log.i(TAG, "Tool '$toolName' marked as NON_BLOCKING (skipResponseIfAnnounced=${tool.skipResponseIfAnnounced})")
                    } else if (betaLevel != null || RealtimeApiProvider.isGemini38LiveModel(settingsRepository?.model)) {
                        // Preserve synchronous sequencing when the model supports it.
                        put("behavior", "BLOCKING")
                    }
                    
                    // Parameters
                    val params = openAiDef.optJSONObject("parameters")
                    if (params != null) {
                        put("parameters", params)
                    }
                }
                functionDeclarations.put(googleDecl)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to convert tool definition for Google: $toolName", e)
            }
        }

        if (functionDeclarations.length() > 0) {
            toolsArray.put(JSONObject().apply {
                put("functionDeclarations", functionDeclarations)
            })
        }

        Log.d(TAG, "Built Google tools: ${if (settingsRepository?.googleSearchGrounding == true) "google_search + " else ""}${functionDeclarations.length()} function declarations")
        return toolsArray
    }

    fun setCameraStreaming(active: Boolean) = synchronized(connectionLock) {
        cameraStreaming = active
        syncCameraContext()
    }

    // Reconcile once after setup as well: the camera can change during the handshake.
    private fun syncCameraContext() {
        val context = cameraContext ?: return
        if (isConnected && configuredCameraStreaming != cameraStreaming &&
            send(context.update(cameraStreaming).toString())) configuredCameraStreaming = cameraStreaming
    }

    fun useStreamForVision(): Boolean = synchronized(connectionLock) {
        cameraStreaming && cameraContext != null
    }

    fun send(text: String): Boolean = synchronized(connectionLock) {
        // Check connection state first for better diagnostics
        if (connectionState != ConnectionState.CONNECTED) {
            Log.w(TAG, "Cannot send - connection state: $connectionState")
            return false
        }

        val ws = webSocket
        if (ws == null) {
            // This shouldn't happen if state tracking is correct, but handle it defensively
            Log.w(TAG, "Cannot send - webSocket is null despite CONNECTED state (race condition?)")
            connectionState = ConnectionState.DISCONNECTED
            return false
        }

        return try {
            val result = ws.send(text)
            if (result) hasSentConversationInput = true
            if (!result) {
                Log.w(TAG, "WebSocket.send() returned false - connection may be broken")
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "WebSocket.send() threw exception", e)
            false
        }
    }

    val pendingSendBytes: Long
        get() = webSocket?.queueSize() ?: 0L

    fun close(code: Int, reason: String?) {
        // Invalidate even an already-failed socket before another attempt starts.
        val ws = synchronized(connectionLock) { detachConnection() }
        try {
            // Attempt a graceful close first...
            ws?.close(code, reason)
        } catch (_: Exception) {
            // Ignore exceptions during close
        }

        // ...but also cancel to ensure immediate teardown and prevent "zombie" sessions.
        try {
            ws?.cancel()
        } catch (_: Exception) {
            // Ignore
        }

    }

    /**
     * Configure initial session with tools, voice, temperature, and instructions
     * This should be called when WebSocket connection is established
     */
    fun configureInitialSession() {
        var pending: PendingSetup? = null
        val error = synchronized(connectionLock) {
            if (pendingSetup != null || isConnected) return
            if (connectionState != ConnectionState.CONFIGURING) {
                "Not connected (state: $connectionState)"
            } else {
                val google = settingsRepository?.apiProviderEnum?.isGoogleProvider() == true
                val setup = PendingSetup(connectionToken, google, "setup_${UUID.randomUUID()}", connectionConfigCallback)
                pending = setup
                pendingSetup = setup
                try {
                    check(settingsRepository != null && toolRegistry != null && toolContext != null) { "Missing dependencies" }
                    val payload = if (google) createGoogleSetupPayload() else {
                        createSessionUpdatePayload("Initial session").put("event_id", setup.eventId)
                    }
                    // Only setup may be sent before the server acknowledges it.
                    if (webSocket?.send(payload.toString()) == true) null else "Failed to send initial session config"
                } catch (error: Exception) {
                    "Error creating initial session config: ${error.message}"
                }
            }
        }
        if (error != null) {
            val setup = pending
            if (setup != null) finishSetup(setup, error)
            else sessionConfigCallback?.onSessionConfigured(false, error)
        }
    }

    /**
     * Update session configuration with current settings
     * This should be called when settings change during an active session.
     *
     * Gemini Live 1 and Gemini 4 Live support mid-session prompt/tool updates via contextUpdate;
     * older Google Live API models require reconnecting.
     */
    fun updateSession(): Unit = synchronized(connectionLock) {
        val settings = settingsRepository
        val isGoogle = settings?.apiProviderEnum?.isGoogleProvider() == true
        val supportsGoogleContextUpdate = isGoogle &&
            RealtimeApiProvider.supportsGoogleContextUpdate(settings?.model)

        if (connectionState == ConnectionState.CONFIGURING && (!isGoogle || supportsGoogleContextUpdate)) {
            updateAfterSetup = true
            return
        }
        if (!isConnected) {
            Log.w(TAG, "Session update SKIPPED - connection state: $connectionState")
            return
        }

        if (settings == null || toolRegistry == null || toolContext == null) {
            Log.w(TAG, "Session update SKIPPED - missing dependencies")
            return
        }

        if (isGoogle) {
            if (!supportsGoogleContextUpdate) {
                Log.w(TAG, "Session update SKIPPED - Google Live API model requires reconnection for config changes")
                return
            }
            sendGoogleContextUpdate(settings)
            return
        }

        try {
            // Debug YouTube API key availability
            val enabledTools = settings.enabledTools
            if (keyManager != null && enabledTools.contains("play_youtube_video")) {
                val hasYouTubeKey = keyManager!!.isYouTubeAvailable()
                if (!hasYouTubeKey) {
                    Log.w(TAG, "YouTube tool enabled but no API key found!")
                }
            }

            val payload = createSessionUpdatePayload("Session update")
            val sent = send(payload.toString())

            if (!sent) {
                Log.e(TAG, "Failed to send session update")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error updating session config", e)
        }
    }

    private fun sendGoogleContextUpdate(settings: SettingsRepository) {
        try {
            val systemPrompt = ConversationLanguage.composePrompt(
                settings.systemPrompt, settings.preferredConversationLanguage, settings.localContext.orEmpty())
            val googleTools = buildGoogleToolsDefinition(settings.enabledTools, betaLiveThinkingLevel)
            val updatedContext = GeminiCameraContext.create(
                systemPrompt, googleTools, ch.fhnw.pepper_realtime.BuildConfig.FLAVOR == "pepper")
            val payload = updatedContext.update(cameraStreaming)
            if (send(payload.toString())) {
                cameraContext = updatedContext
                configuredCameraStreaming = cameraStreaming
                Log.i(TAG, "Sent Google contextUpdate (streaming=$cameraStreaming, language=${settings.preferredConversationLanguage})")
            } else {
                Log.e(TAG, "Failed to send Google contextUpdate")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sending Google contextUpdate", e)
        }
    }

    /**
     * Creates the session.update payload based on current settings.
     * Eliminates duplication between initial config and updates.
     */
    @Throws(Exception::class)
    private fun createSessionUpdatePayload(contextLog: String): JSONObject {
        val settings = settingsRepository!!
        val voice = settings.voice
        val speed = settings.speed
        val model = settings.model
        val temperature = settings.temperature
        val systemPrompt = ConversationLanguage.composePrompt(
            settings.systemPrompt, settings.preferredConversationLanguage, settings.localContext.orEmpty())
        val enabledTools = settings.enabledTools

        Log.i(TAG, "$contextLog - Model: $model, Enabled tools: $enabledTools")

        val payload = JSONObject()
        payload.put("type", "session.update")

        val sessionConfig = JSONObject()

        // x.ai Grok Voice Agent API - uses similar structure to OpenAI GA API
        if (settings.apiProviderEnum == RealtimeApiProvider.XAI) {
            // x.ai audio configuration
            val audio = JSONObject()

            // Input format
            val input = JSONObject().apply {
                put("format", JSONObject().apply {
                    put("type", "audio/pcm")
                    put("rate", 24000)
                })
            }
            audio.put("input", input)

            // Output format  
            val output = JSONObject().apply {
                put("format", JSONObject().apply {
                    put("type", "audio/pcm")
                    put("rate", 24000)
                })
            }
            audio.put("output", output)

            sessionConfig.put("audio", audio)

            // x.ai voice IDs are lowercase: eve, ara, rex, sal, leo.
            val normalizedVoice = voice.lowercase()
            val xaiVoices = setOf("ara", "rex", "sal", "eve", "leo")
            val xaiVoice = if (normalizedVoice in xaiVoices) {
                normalizedVoice
            } else {
                // Fallback mapping from OpenAI voice names (for backwards compatibility)
                when (normalizedVoice) {
                    "alloy", "ash" -> "ara"
                    "echo", "ballad" -> "rex"
                    "shimmer", "coral" -> "eve"
                    "verse" -> "sal"
                    "sage" -> "leo"
                    else -> "ara"
                }
            }
            sessionConfig.put("voice", xaiVoice)

            // Turn detection for x.ai (server VAD)
            if (settings.isUsingRealtimeAudioInput) {
                sessionConfig.put("turn_detection", JSONObject().apply {
                    put("type", "server_vad")
                    put("threshold", settings.vadThreshold.coerceIn(0.1f, 0.9f))
                    put("prefix_padding_ms", settings.prefixPadding)
                    put("silence_duration_ms", settings.silenceDuration)
                })
            }

            Log.i(TAG, "x.ai config - Voice: $xaiVoice")
        }
        // For OpenAI Direct/Azure with GA Realtime models, use GA API structure
        else if (
            (settings.apiProviderEnum == RealtimeApiProvider.OPENAI_DIRECT ||
                settings.apiProviderEnum == RealtimeApiProvider.AZURE_OPENAI) &&
            RealtimeApiProvider.isOpenAiGaRealtimeModel(model)
        ) {
            sessionConfig.put("type", "realtime")

            // GA API uses structured audio configuration
            val audio = JSONObject()

            // Output configuration
            val output = JSONObject().apply {
                put("voice", voice)
                put("speed", speed)
                put("format", JSONObject().apply {
                    put("type", "audio/pcm")
                    put("rate", 24000)
                })
            }
            audio.put("output", output)

            // Input configuration with turn detection
            val input = JSONObject()

            // Enable input audio configuration if using Realtime API audio mode
            if (settings.isUsingRealtimeAudioInput) {
                // Turn Detection configuration
                val turnDetection = JSONObject()
                val turnDetType = settings.turnDetectionType
                turnDetection.put("type", turnDetType)
                turnDetection.put("create_response", true)
                turnDetection.put("interrupt_response", true)

                if (turnDetType == "server_vad") {
                    turnDetection.put("threshold", settings.vadThreshold)
                    turnDetection.put("prefix_padding_ms", settings.prefixPadding)
                    turnDetection.put("silence_duration_ms", settings.silenceDuration)

                    // Idle timeout only supported for server_vad
                    val idleTimeout = settings.idleTimeout
                    if (idleTimeout != null && idleTimeout > 0) {
                        turnDetection.put("idle_timeout_ms", idleTimeout)
                    }
                } else if (turnDetType == "semantic_vad") {
                    val eagerness = settings.eagerness
                    turnDetection.put("eagerness", eagerness)
                }

                input.put("turn_detection", turnDetection)

                // Transcription configuration (language follows Preferred Conversation Language)
                val transcription = JSONObject().apply {
                    put("model", settings.transcriptionModel)
                    ConversationLanguage.fromCode(settings.preferredConversationLanguage)
                        .openAiTranscriptionLanguage?.let { put("language", it) }
                    val transcriptPrompt = settings.transcriptionPrompt
                    if (!transcriptPrompt.isNullOrEmpty()) {
                        put("prompt", transcriptPrompt)
                    }
                }
                input.put("transcription", transcription)

                // Noise Reduction configuration
                val noiseReduction = settings.noiseReduction
                if (noiseReduction != "off") {
                    input.put("noise_reduction", JSONObject().apply {
                        put("type", noiseReduction)
                    })
                } else {
                    input.put("noise_reduction", JSONObject.NULL)
                }

                // Input format
                input.put("format", JSONObject().apply {
                    put("type", "audio/pcm")
                    put("rate", 24000)
                })

                Log.i(TAG, "Input audio enabled - Turn: $turnDetType, Transcription: ${settings.transcriptionModel}")
            } else {
                // Azure Speech mode - disable turn detection
                input.put("turn_detection", JSONObject.NULL)
            }

            audio.put("input", input)
            sessionConfig.put("audio", audio)
            // Note: temperature not supported in GA API

            // Reasoning effort - only set for reasoning-capable Realtime models
            // (e.g. gpt-realtime-2 / 2.1 with minimal/low/medium/high/xhigh effort levels).
            // Plain GA models (gpt-realtime, gpt-realtime-mini, gpt-realtime-1.5) must
            // not receive this field to avoid an "unknown parameter" rejection.
            if (RealtimeApiProvider.isOpenAiReasoningModel(model)) {
                val effort = settings.openAiReasoningEffort
                sessionConfig.put("reasoning", JSONObject().apply {
                    put("effort", effort)
                })
                Log.i(TAG, "Reasoning effort enabled for $model: $effort")
            }
        } else {
            // Legacy preview models (Beta API) - use legacy parameters with server VAD
            sessionConfig.put("voice", voice)
            sessionConfig.put("speed", speed)
            sessionConfig.put("temperature", temperature)
            sessionConfig.put("output_audio_format", "pcm16")

            // Configure audio input for Realtime API audio mode
            if (settings.isUsingRealtimeAudioInput) {
                // Turn Detection configuration
                val turnDetection = JSONObject()
                val turnDetType = settings.turnDetectionType
                turnDetection.put("type", turnDetType)
                turnDetection.put("create_response", true)
                turnDetection.put("interrupt_response", true)

                if (turnDetType == "server_vad") {
                    turnDetection.put("threshold", settings.vadThreshold)
                    turnDetection.put("prefix_padding_ms", settings.prefixPadding)
                    turnDetection.put("silence_duration_ms", settings.silenceDuration)
                }

                val idleTimeout = settings.idleTimeout
                if (idleTimeout != null && idleTimeout > 0) {
                    turnDetection.put("idle_timeout_ms", idleTimeout)
                }

                sessionConfig.put("turn_detection", turnDetection)

                // Configure input audio format
                sessionConfig.put("input_audio_format", "pcm16")

                // Enable input audio transcription (language follows Preferred Conversation Language)
                val inputTranscription = JSONObject().apply {
                    put("model", settings.transcriptionModel)
                    ConversationLanguage.fromCode(settings.preferredConversationLanguage)
                        .openAiTranscriptionLanguage?.let { put("language", it) }
                    val transcriptPrompt = settings.transcriptionPrompt
                    if (!transcriptPrompt.isNullOrEmpty()) {
                        put("prompt", transcriptPrompt)
                    }
                }
                sessionConfig.put("input_audio_transcription", inputTranscription)

                Log.i(TAG, "Beta API: Turn detection=$turnDetType, Transcription=${settings.transcriptionModel}")
            } else {
                // Azure Speech mode - disable server VAD
                sessionConfig.put("turn_detection", JSONObject.NULL)
            }
        }
        sessionConfig.put("instructions", systemPrompt)

        // Build tools array (suppress client-side search_internet when x.ai native web_search is active)
        val effectiveTools = if (settings.apiProviderEnum == RealtimeApiProvider.XAI && settings.xaiWebSearch) {
            enabledTools - "search_internet"
        } else {
            enabledTools
        }
        val toolsArray = toolRegistry!!.buildToolsDefinitionForAzure(toolContext!!, effectiveTools)
        
        // Add x.ai native tools (web_search and x_search) if enabled
        if (settings.apiProviderEnum == RealtimeApiProvider.XAI) {
            val xaiToolsAdded = mutableListOf<String>()
            
            if (settings.xaiWebSearch) {
                toolsArray.put(JSONObject().apply {
                    put("type", "web_search")
                })
                xaiToolsAdded.add("web_search")
            }
            
            if (settings.xaiXSearch) {
                toolsArray.put(JSONObject().apply {
                    put("type", "x_search")
                })
                xaiToolsAdded.add("x_search")
            }
            
            if (xaiToolsAdded.isNotEmpty()) {
                Log.i(TAG, "x.ai: Added native tools: ${xaiToolsAdded.joinToString(", ")}")
            }
        }
        
        sessionConfig.put("tools", toolsArray)

        payload.put("session", sessionConfig)

        Log.d(TAG, "$contextLog payload built with ${toolsArray.length()} tools")
        logToolsDebug(toolsArray, contextLog)

        return payload
    }

    /**
     * Log tools array for debugging
     */
    private fun logToolsDebug(toolsArray: JSONArray, context: String) {
        try {
            Log.d(TAG, "$context tools: ${toolsArray.length()} tools")
            // Reduced verbosity - only log first 3 tools
            val logLimit = min(3, toolsArray.length())
            for (i in 0 until logLimit) {
                val tool = toolsArray.getJSONObject(i)
                Log.d(TAG, "  $context tool $i: ${tool.optString("name")}")
            }
            if (toolsArray.length() > logLimit) {
                Log.d(TAG, "  ... and ${toolsArray.length() - logLimit} more tools")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error logging tools debug info", e)
        }
    }
}
