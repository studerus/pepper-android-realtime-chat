package ch.fhnw.pepper_realtime.network

import ch.fhnw.pepper_realtime.manager.MemoryGameManager
import ch.fhnw.pepper_realtime.data.LocationProvider
import ch.fhnw.pepper_realtime.data.SavedLocation
import ch.fhnw.pepper_realtime.manager.SettingsRepository
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.ToolRegistry
import okhttp3.WebSocket
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class GeminiLiveSessionTest {
    private val settings = mock<SettingsRepository>()
    private val socket = mock<WebSocket>()
    private val session = RealtimeSessionManager()
    private val messages = mutableListOf<JSONObject>()

    @Before
    fun setUp() {
        whenever(settings.model).thenReturn(GEMINI_38_LIVE_MODEL)
        whenever(settings.systemPrompt).thenReturn("")
        whenever(settings.preferredConversationLanguage).thenReturn("en")
        whenever(settings.enabledTools).thenReturn(emptySet())
        whenever(socket.send(any<String>())).thenAnswer {
            messages.add(JSONObject(it.getArgument<String>(0)))
            true
        }
        setField("settingsRepository", settings)
        setField("webSocket", socket)
        setField("connectionState", RealtimeSessionManager.ConnectionState.CONNECTED)
    }

    @Test
    fun `navigation declaration includes current saved locations only when enabled`() {
        val locations = mock<LocationProvider>()
        val context = mock<ToolContext>()
        whenever(context.locationProvider).thenReturn(locations)
        setField("toolRegistry", ToolRegistry())
        setField("toolContext", context)
        whenever(settings.enabledTools).thenReturn(setOf("navigate_to_location"))
        fun declaration() = setupPayload().getJSONArray("tools").getJSONObject(0)
            .getJSONArray("functionDeclarations").getJSONObject(0)
        whenever(locations.getSavedLocations()).thenReturn(listOf(SavedLocation("Kitchen"), SavedLocation("Lab")))
        assertEquals("navigate_to_location", declaration().getString("name"))
        assertTrue(declaration().getString("description").contains("Kitchen, Lab"))
        whenever(locations.getSavedLocations()).thenReturn(emptyList())
        assertTrue(declaration().getString("description").contains("no saved locations"))
        whenever(settings.enabledTools).thenReturn(emptySet())
        assertFalse(setupPayload().has("tools"))
    }

    @Test
    fun `3_8 input transcription uses preference as hint without restricting output language`() {
        for ((code, hint) in listOf("gsw" to "de-CH", "de" to "de", "en" to "en", "es" to "es")) {
            whenever(settings.preferredConversationLanguage).thenReturn(code)
            val setup = setupPayload()
            assertEquals(listOf(hint), setup.getJSONObject("inputAudioTranscription").getJSONArray("languageCodes").toList())
            assertEquals(0, setup.getJSONObject("outputAudioTranscription").length())
            assertFalse(setup.getJSONObject("generationConfig").getJSONObject("speechConfig").has("languageCode"))
        }
    }

    @Test
    fun `no preference and older Gemini models retain automatic transcription language detection`() {
        whenever(settings.preferredConversationLanguage).thenReturn("none")
        assertEquals(0, setupPayload().getJSONObject("inputAudioTranscription").length())
        whenever(settings.preferredConversationLanguage).thenReturn("gsw")
        for (model in listOf("models/gemini-3.1-flash-live-preview", "models/gemini-2.5-flash-native-audio-preview-12-2025")) {
            whenever(settings.model).thenReturn(model)
            assertEquals(0, setupPayload().getJSONObject("inputAudioTranscription").length())
        }
    }

    @Test
    fun `Gemini setup includes conversation preference without changing saved prompt`() {
        whenever(settings.systemPrompt).thenReturn("Custom role")
        whenever(settings.preferredConversationLanguage).thenReturn("gsw")
        val prompt = setupPayload().getJSONObject("systemInstruction")
            .getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(prompt.startsWith("Custom role\n\n"))
        assertTrue(prompt.contains("Default to Swiss German"))
        assertTrue(prompt.contains("Switch to another language only if the user clearly and unambiguously speaks to you in that language"))
        assertEquals("Custom role", settings.systemPrompt)
    }

    @Test
    fun `OpenAI Azure and xai session instructions include conversation preference`() {
        val registry = mock<ToolRegistry>()
        whenever(registry.buildToolsDefinitionForAzure(any(), any())).thenReturn(JSONArray())
        setField("toolRegistry", registry)
        setField("toolContext", mock<ToolContext>())
        whenever(settings.voice).thenReturn("ara")
        whenever(settings.model).thenReturn("gpt-realtime")
        whenever(settings.preferredConversationLanguage).thenReturn("fr")
        val method = RealtimeSessionManager::class.java
            .getDeclaredMethod("createSessionUpdatePayload", String::class.java).apply { isAccessible = true }
        for (provider in listOf(RealtimeApiProvider.OPENAI_DIRECT, RealtimeApiProvider.AZURE_OPENAI, RealtimeApiProvider.XAI)) {
            whenever(settings.apiProviderEnum).thenReturn(provider)
            val payload = method.invoke(session, "test") as JSONObject
            assertTrue(payload.getJSONObject("session").getString("instructions")
                .contains("Default to French, including greetings and clarification questions"))
        }
    }

    @Test
    fun `memory reveals and mismatches are silent while matches and completion request speech`() {
        val game = MemoryGameManager()
        val update: (String, Boolean) -> Unit = { text, respond ->
            assertTrue(session.sendGoogleTextMessage(text, respond))
        }
        game.startGame("easy", update)
        val cards = game.state.value.cards
        game.onCardClick(cards.first().id)
        game.onCardClick(cards.first { it.symbol != cards.first().symbol }.id)
        assertEquals(3, messages.size)
        assertTrue(messages.all { !it.getJSONObject("clientContent").getBoolean("turnComplete") })
        assertTrue(lastText().contains("two different cards"))
        game.dismissGame()

        messages.clear()
        game.startGame("easy", update)
        val pairs = game.state.value.cards.groupBy { it.symbol }.values
        pairs.forEach { pair ->
            game.onCardClick(pair[0].id)
            assertFalse(messages.last().getJSONObject("clientContent").getBoolean("turnComplete"))
            game.onCardClick(pair[1].id)
            assertTrue(messages.last().getJSONObject("clientContent").getBoolean("turnComplete"))
        }
        assertEquals(9, messages.size)
        assertTrue(lastText().contains("GAME COMPLETED"))
        assertFalse(game.state.value.isGameActive)
        game.dismissGame()
    }

    @Test
    fun `memory cancellation sends context and requests a Gemini response once`() {
        val game = MemoryGameManager()
        game.startGame("easy") { text, respond -> session.sendGoogleTextMessage(text, respond) }
        messages.clear()
        game.cancelGame()
        game.cancelGame()
        assertEquals(1, messages.size)
        assertTrue(messages.single().getJSONObject("clientContent").getBoolean("turnComplete"))
        assertTrue(lastText().contains("manually closed"))
    }

    @Test
    fun `3_1 still skips silent updates and sends realtime text`() {
        whenever(settings.model).thenReturn("models/gemini-3.1-flash-live-preview")
        assertTrue(session.sendGoogleTextMessage("silent", false))
        assertTrue(messages.isEmpty())
        assertTrue(session.sendGoogleTextMessage("hello", true))
        assertEquals("hello", messages.single().getJSONObject("realtimeInput").getString("text"))
    }

    @Test
    fun `3_8 setup omits thinking config even with saved thinking settings`() {
        whenever(settings.googleThinkingLevel).thenReturn("high")
        whenever(settings.googleThinkingBudget).thenReturn(1024)
        val setup = setupPayload()
        assertEquals(GEMINI_38_LIVE_MODEL, setup.getString("model"))
        assertFalse(setup.getJSONObject("generationConfig").has("thinkingConfig"))
        whenever(settings.model).thenReturn("models/gemini-3.1-flash-live-preview")
        assertEquals("high", setupPayload().getJSONObject("generationConfig")
            .getJSONObject("thinkingConfig").getString("thinkingLevel"))
        whenever(settings.model).thenReturn("models/gemini-2.5-flash-native-audio-preview-12-2025")
        assertEquals(1024, setupPayload().getJSONObject("generationConfig")
            .getJSONObject("thinkingConfig").getInt("thinkingBudget"))
    }

    @Test
    fun `Gemini 4 and Live 1 use beta Bidi while earlier models retain alpha`() {
        val provider = RealtimeApiProvider.GOOGLE_GEMINI
        val default = provider.getWebSocketUrl(null, null, "test")
        assertTrue(default.contains(".v1beta."))
        assertEquals(default, provider.getWebSocketUrl(null, GEMINI_4_LIVE_MODEL, "test"))
        assertEquals(default, provider.getWebSocketUrl(null, GEMINI_LIVE_1_MODEL, "test"))
        assertTrue(RealtimeApiProvider.usesGeminiBetaLiveApi("gemini-live-1"))
        assertFalse(RealtimeApiProvider.usesGeminiBetaLiveApi("models/gemini-live-duplex-1"))
        assertTrue(provider.getWebSocketUrl(null, GEMINI_38_LIVE_MODEL, "test").contains(".v1alpha."))
        assertFalse(RealtimeApiProvider.isGemini4LiveModel("models/gemini-4-live-translate"))
    }

    @Test
    fun `Live 1 combines proactive video with silent user turns and negotiated tool behavior`() {
        whenever(settings.model).thenReturn(GEMINI_LIVE_1_MODEL)
        whenever(settings.googleShowThinking).thenReturn(true)
        whenever(settings.googleProactiveVideo).thenReturn(true)
        whenever(settings.enabledTools).thenReturn(setOf("get_current_datetime", "analyze_vision"))
        setField("toolRegistry", ToolRegistry())
        setField("toolContext", mock<ToolContext>())
        setField("resumeSetupHandle", "checkpoint")
        for (level in listOf("minimal", "low", "medium", "high")) {
            whenever(settings.googleThinkingLevel).thenReturn(level)
            val setup = setupPayload()
            assertEquals("models/gemini-live-1", setup.getString("model"))
            assertEquals("checkpoint", setup.getJSONObject("sessionResumption").getString("handle"))
            assertTrue(setup.getJSONObject("proactivity").getBoolean("proactiveVideo"))
            assertFalse(setup.has("historyConfig"))
            val thinking = setup.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
            assertEquals(setOf("thinkingLevel"), thinking.keySet())
            assertEquals(level.uppercase(), thinking.getString("thinkingLevel"))
            val declaration = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0)
            assertEquals(if (level == "minimal") "BLOCKING" else "NON_BLOCKING", declaration.getString("behavior"))
            assertTrue(session.sendGoogleToolResult("call", "play_animation", "{}", "SILENT"))
            val response = messages.last().getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0)
            assertEquals(level == "minimal", response.has("scheduling"))
        }
        assertTrue(session.sendGoogleTextMessage("card revealed", false))
        val content = messages.last().getJSONObject("clientContent")
        assertFalse(content.getBoolean("turnComplete"))
        assertEquals("user", content.getJSONArray("turns").getJSONObject(0).getString("role"))
        session.setCameraStreaming(true)
        assertTrue(session.useStreamForVision())
        assertFalse(messages.last().getJSONObject("contextUpdate").getJSONObject("tools").toString().contains("analyze_vision"))
        session.setCameraStreaming(false)
        assertTrue(messages.last().getJSONObject("contextUpdate").getJSONObject("tools").toString().contains("analyze_vision"))
    }

    @Test
    fun `Gemini 4 setup and tool responses follow the negotiated thinking level`() {
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        whenever(settings.googleShowThinking).thenReturn(true)
        whenever(settings.googleProactiveAudio).thenReturn(true)
        whenever(settings.enabledTools).thenReturn(setOf("get_current_datetime"))
        setField("toolRegistry", ToolRegistry())
        setField("toolContext", mock<ToolContext>())
        setField("resumeSetupHandle", "checkpoint")
        for (level in listOf("minimal", "low", "medium", "high")) {
            whenever(settings.googleThinkingLevel).thenReturn(level)
            val setup = setupPayload()
            assertEquals(GEMINI_4_LIVE_MODEL, setup.getString("model"))
            assertEquals("checkpoint", setup.getJSONObject("sessionResumption").getString("handle"))
            assertEquals("en", setup.getJSONObject("inputAudioTranscription").getJSONArray("languageCodes").getString(0))
            assertFalse(setup.has("proactivity"))
            val thinking = setup.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
            assertEquals(level.uppercase(), thinking.getString("thinkingLevel"))
            assertFalse(thinking.has("thinkingBudget"))
            assertEquals(level != "minimal", thinking.optBoolean("includeThoughts"))
            val declaration = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0)
            assertEquals(if (level == "minimal") "BLOCKING" else "NON_BLOCKING", declaration.getString("behavior"))
            whenever(settings.googleThinkingLevel).thenReturn("minimal")
            assertTrue(session.sendGoogleToolResult("call", "play_animation", "{}", "SILENT"))
            val response = messages.last().getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0)
            assertEquals(level == "minimal", response.has("scheduling"))
            assertFalse(response.getJSONObject("response").has("scheduling"))
        }
    }

    @Test
    fun `proactive video respects opt-out and is never sent for earlier Gemini models`() {
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        whenever(settings.googleThinkingLevel).thenReturn("minimal")
        whenever(settings.googleProactiveVideo).thenReturn(false)
        assertFalse(setupPayload().has("proactivity"))
        whenever(settings.googleProactiveVideo).thenReturn(true)
        val config = setupPayload().getJSONObject("proactivity")
        assertEquals(setOf("proactiveVideo"), config.keySet())
        assertTrue(config.getBoolean("proactiveVideo"))
        for (old in listOf(GEMINI_38_LIVE_MODEL, "models/gemini-3.1-flash-live-preview")) {
            whenever(settings.model).thenReturn(old)
            assertFalse(setupPayload().has("proactivity"))
        }
        whenever(settings.model).thenReturn(GEMINI_38_LIVE_MODEL)
        whenever(settings.googleProactiveAudio).thenReturn(true)
        assertEquals(setOf("proactiveAudio"), setupPayload().getJSONObject("proactivity").keySet())
    }

    @Test
    fun `camera toggle replaces and restores session tools without reconnecting or exposing a photo tool`() {
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        whenever(settings.googleThinkingLevel).thenReturn("minimal")
        whenever(settings.enabledTools).thenReturn(setOf("analyze_vision", "look_at_position", "get_current_datetime"))
        whenever(settings.googleSearchGrounding).thenReturn(true)
        setField("toolContext", mock<ToolContext>())
        setField("toolRegistry", ToolRegistry())
        val setup = setupPayload()
        val normal = setup.getJSONArray("tools")
        assertTrue(normal.toString().contains("analyze_vision"))
        session.setCameraStreaming(true)
        session.setCameraStreaming(true)
        val live = messages.single().getJSONObject("contextUpdate")
            .getJSONObject("tools").getJSONArray("tools").toString()
        assertFalse(live.contains("analyze_vision"))
        assertTrue(live.contains("google_search") && live.contains("get_current_datetime"))
        assertEquals(ch.fhnw.pepper_realtime.BuildConfig.FLAVOR == "pepper", live.contains("look_at_position"))
        assertTrue(session.useStreamForVision())
        // A new setup while streaming must start with the same restrictions.
        assertEquals(live, setupPayload().getJSONArray("tools").toString())
        session.setCameraStreaming(false)
        val restored = messages.last().getJSONObject("contextUpdate")
        assertTrue(normal.similar(restored.getJSONObject("tools").getJSONArray("tools")))
        assertTrue(setup.getJSONObject("systemInstruction").similar(restored.getJSONObject("systemInstruction")))
        assertFalse(session.useStreamForVision())
        whenever(settings.model).thenReturn(GEMINI_38_LIVE_MODEL)
        setupPayload()
        messages.clear()
        session.setCameraStreaming(true)
        assertTrue(messages.isEmpty())
        assertFalse(session.useStreamForVision())
    }

    @Test
    fun `Gemini 4 context can be updated without requesting speech`() {
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        for (speak in listOf(false, true)) {
            assertTrue(session.sendGoogleTextMessage("card revealed", speak))
            assertEquals(speak, messages.last().getJSONObject("clientContent").getBoolean("turnComplete"))
        }
    }

    @Test
    fun `3_8 preserves silent tool scheduling`() {
        assertTrue(session.sendGoogleToolResult("call1", "analyze_vision", "{}", "SILENT"))
        val response = messages.single().getJSONObject("toolResponse")
            .getJSONArray("functionResponses").getJSONObject(0).getJSONObject("response")
        assertEquals("SILENT", response.getString("scheduling"))
    }

    @Test
    fun `vision image is returned once as a function response part on supported models`() {
        val imageData = "aW1hZ2U="
        val parts = JSONArray().put(JSONObject().put("inlineData", JSONObject()
            .put("mimeType", "image/jpeg").put("data", imageData)))
        for (model in listOf("models/gemini-3.1-flash-live-preview", GEMINI_38_LIVE_MODEL, GEMINI_4_LIVE_MODEL, GEMINI_LIVE_1_MODEL)) {
            whenever(settings.model).thenReturn(model)
            messages.clear()
            assertTrue(RealtimeApiProvider.supportsGoogleImageToolResponse(model))
            assertTrue(session.sendGoogleToolResult("vision-call", "analyze_vision",
                """{"description":"Analyze the attached photo."}""", parts = parts))
            val message = messages.single()
            assertEquals(setOf("toolResponse"), message.keySet())
            val response = message.getJSONObject("toolResponse")
                .getJSONArray("functionResponses").getJSONObject(0)
            assertEquals("vision-call", response.getString("id"))
            assertEquals("analyze_vision", response.getString("name"))
            val image = response.getJSONArray("parts").getJSONObject(0).getJSONObject("inlineData")
            assertEquals("image/jpeg", image.getString("mimeType"))
            assertEquals(imageData, image.getString("data"))
            val metadata = response.getJSONObject("response")
            assertFalse(metadata.has("scheduling"))
            assertFalse(metadata.toString().contains(imageData))
            assertEquals("Analyze the attached photo.", metadata.getJSONObject("result").getString("description"))
        }
        assertFalse(RealtimeApiProvider.supportsGoogleImageToolResponse("models/gemini-2.5-flash-native-audio-preview-12-2025"))
    }

    @Test
    fun `Google tool status reflects the tool error without changing successful results`() {
        val cases = listOf(
            """{"error":"No videos found"}""" to false,
            """{"success":true,"error":"Playback failed"}""" to false,
            """{"success":false}""" to false,
            """{"title":"Video"}""" to true,
            """{"success":true,"error":null}""" to true
        )
        for ((result, success) in cases) {
            assertTrue(session.sendGoogleToolResult("call", "play_youtube_video", result))
            val response = messages.last().getJSONObject("toolResponse")
                .getJSONArray("functionResponses").getJSONObject(0).getJSONObject("response")
            assertEquals(result, success, response.getBoolean("success"))
            val original = JSONObject(result)
            assertTrue(original.similar(response.getJSONObject("result")))
            if (!original.isNull("error")) assertEquals(original.getString("error"), response.getString("error"))
            else assertFalse(response.has("error"))
        }
    }

    @Test
    fun `vision errors remain text only tool responses`() {
        assertTrue(session.sendGoogleToolResult("failed-call", "analyze_vision",
            """{"success":false,"error":"Camera unavailable"}"""))
        val response = messages.single().getJSONObject("toolResponse")
            .getJSONArray("functionResponses").getJSONObject(0)
        assertFalse(response.has("parts"))
        assertEquals("failed-call", response.getString("id"))
        assertFalse(response.getJSONObject("response").getBoolean("success"))
    }

    private fun lastText(): String = messages.last().getJSONObject("clientContent")
        .getJSONArray("turns").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")

    @Test fun `3_1 setup opts into resumption and sends the handle only on resume`() {
        whenever(settings.model).thenReturn("models/gemini-3.1-flash-live-preview")
        assertEquals(0, setupPayload().getJSONObject("sessionResumption").length())
        setField("resumeSetupHandle", "checkpoint")
        assertEquals("checkpoint", setupPayload().getJSONObject("sessionResumption").getString("handle"))
        whenever(settings.model).thenReturn("models/gemini-3.8-live")
        assertFalse(setupPayload().has("sessionResumption"))
    }

    @Test
    fun `Gemini 4 updateSession sends contextUpdate with new language and keeps camera context synced`() {
        whenever(settings.apiProviderEnum).thenReturn(RealtimeApiProvider.GOOGLE_GEMINI)
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        whenever(settings.googleThinkingLevel).thenReturn("low")
        whenever(settings.systemPrompt).thenReturn("Base prompt")
        whenever(settings.preferredConversationLanguage).thenReturn("en")
        whenever(settings.enabledTools).thenReturn(setOf("analyze_vision", "get_current_datetime"))
        setField("toolContext", mock<ToolContext>())
        setField("toolRegistry", ToolRegistry())

        setupPayload()
        session.setCameraStreaming(true)
        messages.clear()

        whenever(settings.preferredConversationLanguage).thenReturn("gsw")
        session.updateSession()

        val update = messages.single().getJSONObject("contextUpdate")
        val instruction = update.getJSONObject("systemInstruction")
            .getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(instruction.contains("Default to Swiss German"))
        assertTrue(instruction.contains("The live camera is on."))
        val toolsStr = update.getJSONObject("tools").getJSONArray("tools").toString()
        assertFalse(toolsStr.contains("analyze_vision"))
        assertTrue(toolsStr.contains("get_current_datetime"))
        assertTrue(toolsStr.contains("\"behavior\":\"NON_BLOCKING\""))

        // Toggling camera off afterward must retain the updated Swiss German language rule.
        messages.clear()
        session.setCameraStreaming(false)
        val afterCameraOff = messages.single().getJSONObject("contextUpdate")
        val restoredInstruction = afterCameraOff.getJSONObject("systemInstruction")
            .getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(restoredInstruction.contains("Default to Swiss German"))
        assertFalse(restoredInstruction.contains("The live camera is on."))
        assertTrue(afterCameraOff.getJSONObject("tools").getJSONArray("tools").toString().contains("analyze_vision"))

        // Older Gemini models still ignore mid-session updateSession calls.
        whenever(settings.model).thenReturn(GEMINI_38_LIVE_MODEL)
        messages.clear()
        session.updateSession()
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `native web search suppresses client-side search_internet on Gemini and xai only when enabled`() {
        val apiKeys = mock<ch.fhnw.pepper_realtime.manager.ApiKeyManager>()
        whenever(apiKeys.isInternetSearchAvailable()).thenReturn(true)
        val context = mock<ToolContext>()
        whenever(context.apiKeyManager).thenReturn(apiKeys)
        setField("toolContext", context)
        setField("toolRegistry", ToolRegistry())

        // Gemini: google_search on suppresses search_internet; off re-enables it
        whenever(settings.apiProviderEnum).thenReturn(RealtimeApiProvider.GOOGLE_GEMINI)
        whenever(settings.model).thenReturn(GEMINI_4_LIVE_MODEL)
        whenever(settings.googleThinkingLevel).thenReturn("minimal")
        whenever(settings.enabledTools).thenReturn(setOf("search_internet", "get_current_datetime"))

        whenever(settings.googleSearchGrounding).thenReturn(true)
        val googleWithGrounding = setupPayload().getJSONArray("tools").toString()
        assertTrue(googleWithGrounding.contains("google_search"))
        assertFalse(googleWithGrounding.contains("search_internet"))
        assertTrue(googleWithGrounding.contains("get_current_datetime"))

        whenever(settings.googleSearchGrounding).thenReturn(false)
        val googleWithoutGrounding = setupPayload().getJSONArray("tools").toString()
        assertFalse(googleWithoutGrounding.contains("google_search"))
        assertTrue(googleWithoutGrounding.contains("search_internet"))

        // x.ai: xaiWebSearch on suppresses search_internet; off re-enables it; OpenAI always keeps it
        val payloadMethod = RealtimeSessionManager::class.java
            .getDeclaredMethod("createSessionUpdatePayload", String::class.java)
            .apply { isAccessible = true }
        whenever(settings.voice).thenReturn("ara")
        whenever(settings.model).thenReturn(XAI_DEFAULT_MODEL)
        whenever(settings.apiProviderEnum).thenReturn(RealtimeApiProvider.XAI)

        whenever(settings.xaiWebSearch).thenReturn(true)
        val xaiWithWebSearch = (payloadMethod.invoke(session, "test") as JSONObject)
            .getJSONObject("session").getJSONArray("tools").toString()
        assertTrue(xaiWithWebSearch.contains("\"type\":\"web_search\""))
        assertFalse(xaiWithWebSearch.contains("search_internet"))

        whenever(settings.xaiWebSearch).thenReturn(false)
        val xaiWithoutWebSearch = (payloadMethod.invoke(session, "test") as JSONObject)
            .getJSONObject("session").getJSONArray("tools").toString()
        assertFalse(xaiWithoutWebSearch.contains("\"type\":\"web_search\""))
        assertTrue(xaiWithoutWebSearch.contains("search_internet"))

        whenever(settings.apiProviderEnum).thenReturn(RealtimeApiProvider.OPENAI_DIRECT)
        whenever(settings.model).thenReturn("gpt-realtime-2.1")
        val openAiTools = (payloadMethod.invoke(session, "test") as JSONObject)
            .getJSONObject("session").getJSONArray("tools").toString()
        assertTrue(openAiTools.contains("search_internet"))
    }

    @Test
    fun `OpenAI transcription language follows preferred conversation language`() {
        val registry = mock<ToolRegistry>()
        whenever(registry.buildToolsDefinitionForAzure(any(), any())).thenReturn(JSONArray())
        setField("toolRegistry", registry)
        setField("toolContext", mock<ToolContext>())
        whenever(settings.apiProviderEnum).thenReturn(RealtimeApiProvider.OPENAI_DIRECT)
        whenever(settings.model).thenReturn("gpt-realtime-2.1")
        whenever(settings.voice).thenReturn("ash")
        whenever(settings.isUsingRealtimeAudioInput).thenReturn(true)
        whenever(settings.turnDetectionType).thenReturn("server_vad")
        whenever(settings.transcriptionModel).thenReturn("gpt-transcribe")
        whenever(settings.noiseReduction).thenReturn("off")
        val payloadMethod = RealtimeSessionManager::class.java
            .getDeclaredMethod("createSessionUpdatePayload", String::class.java)
            .apply { isAccessible = true }

        fun transcriptionObj(): JSONObject = (payloadMethod.invoke(session, "test") as JSONObject)
            .getJSONObject("session").getJSONObject("audio").getJSONObject("input").getJSONObject("transcription")

        whenever(settings.preferredConversationLanguage).thenReturn("gsw")
        assertEquals("de", transcriptionObj().getString("language"))

        whenever(settings.preferredConversationLanguage).thenReturn("fr")
        assertEquals("fr", transcriptionObj().getString("language"))

        whenever(settings.preferredConversationLanguage).thenReturn("none")
        assertFalse(transcriptionObj().has("language"))
    }

    private fun setupPayload(): JSONObject = RealtimeSessionManager::class.java
        .getDeclaredMethod("createGoogleSetupPayload").apply { isAccessible = true }
        .invoke(session).let { (it as JSONObject).getJSONObject("setup") }

    private fun setField(name: String, value: Any) {
        RealtimeSessionManager::class.java.getDeclaredField(name).apply {
            isAccessible = true
            set(session, value)
        }
    }
}
