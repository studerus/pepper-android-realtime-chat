package ch.fhnw.pepper_realtime.controller

import ch.fhnw.pepper_realtime.manager.AudioPlayer
import ch.fhnw.pepper_realtime.manager.SettingsRepository
import ch.fhnw.pepper_realtime.network.GoogleLiveEvents
import ch.fhnw.pepper_realtime.network.RealtimeEvents
import ch.fhnw.pepper_realtime.network.RealtimeSessionManager
import ch.fhnw.pepper_realtime.tools.*
import ch.fhnw.pepper_realtime.ui.ChatMessage
import ch.fhnw.pepper_realtime.ui.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class ChatToolLifetimeTest {
    private class Fixture(scope: CoroutineScope, dispatcher: CoroutineDispatcher) {
        val registry = ChatWorkRegistry().apply { begin() }
        val tools = mock<ToolRegistry>()
        val context = mock<ToolContext>()
        val callContext = mock<ToolContext>()
        val viewModel = mock<ChatViewModel>()
        val network = mock<RealtimeSessionManager>()
        val settings = mock<SettingsRepository>()
        val controller = mock<ChatSessionController>()
        val ui = mutableListOf<() -> Unit>()
        val handler = ChatRealtimeHandler(viewModel, mock<AudioPlayer>(), null, dispatcher, scope,
            tools, context, network, settings, registry) { ui.add(it) }
        init {
            whenever(context.forOperation(any())).thenReturn(callContext)
            handler.sessionController = controller
        }
        fun openAi(id: String = "call", name: String = "test_tool") {
            handler.onResponseDone(RealtimeEvents.ResponseDone().apply {
                response = RealtimeEvents.Response().apply {
                    output = listOf(RealtimeEvents.Item().apply {
                        type = "function_call"; callId = id; this.name = name; arguments = "{}"
                    })
                }
            })
        }
    }

    @Test fun `queued result cannot update the next chat`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.tools.executeTool(any(), any(), any())).thenReturn("done")
        f.openAi()
        runCurrent()
        assertEquals(1, f.ui.size)
        f.registry.begin()
        f.ui.forEach { it() }
        verify(f.viewModel, never()).updateFunctionCallResult(any(), any())
        verify(f.tools).executeTool(eq("test_tool"), any(), same(f.callContext))
    }

    @Test fun `results update their own cards even with multiple calls`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.tools.executeTool(eq("first"), any(), any())).thenReturn("first-result")
        whenever(f.tools.executeTool(eq("second"), any(), any())).thenReturn("second-result")
        f.openAi("one", "first")
        f.openAi("two", "second")
        runCurrent()
        val cards = argumentCaptor<ChatMessage>()
        verify(f.viewModel, times(2)).addMessage(cards.capture())
        f.ui.reversed().forEach { it() }
        verify(f.viewModel).updateFunctionCallResult(cards.allValues[0].uuid, "first-result")
        verify(f.viewModel).updateFunctionCallResult(cards.allValues[1].uuid, "second-result")
    }

    @Test fun `google cancellation stops queued execution`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("call", "test_tool")))
        f.handler.onGoogleToolCallCancellation(listOf("call"))
        runCurrent()
        verify(f.tools, never()).executeTool(any(), any(), any())
        verify(f.network, never()).sendGoogleToolResult(any(), any(), any(), anyOrNull(), anyOrNull())
    }

    @Test fun `stale Google photo call with a look target never executes while streaming`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.settings.model).thenReturn(ch.fhnw.pepper_realtime.network.GEMINI_4_LIVE_MODEL)
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("call", "analyze_vision",
            mapOf("look_at" to mapOf("x" to 1, "y" to 0, "z" to 0)))))
        whenever(f.network.useStreamForVision()).thenReturn(true)
        runCurrent()
        verify(f.tools, never()).executeTool(any(), any(), any())
        verify(f.network).sendGoogleToolResult(eq("call"), eq("analyze_vision"),
            argThat { contains("live_camera_active") }, isNull(), isNull())
    }

    @Test fun `Google look result attaches the stream JPEG only to its own tool response`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.tools.executeTool(any(), any(), any())).thenReturn(
            """{"status":"tool_response_image","base64":"aW1hZ2U=","mimeType":"image/jpeg"}""")
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("gaze", "look_at_position")))
        runCurrent()
        val metadata = argumentCaptor<String>()
        val parts = argumentCaptor<org.json.JSONArray>()
        verify(f.network).sendGoogleToolResult(eq("gaze"), eq("look_at_position"), metadata.capture(), isNull(), parts.capture())
        assertFalse(metadata.firstValue.contains("aW1hZ2U="))
        assertEquals("aW1hZ2U=", parts.firstValue.getJSONObject(0).getJSONObject("inlineData").getString("data"))
    }

    @Test fun `noncooperative old tool cannot send a result after reconnection`() = runBlocking {
        val parent = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val f = Fixture(parent, Dispatchers.IO)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val returned = CountDownLatch(1)
        whenever(f.tools.executeTool(any(), any(), any())).thenAnswer {
            started.countDown()
            try {
                while (release.count > 0) {
                    try { release.await() } catch (_: InterruptedException) { /* Deliberately ignores cancellation. */ }
                }
                "old-result"
            } finally { returned.countDown() }
        }
        try {
            f.openAi()
            assertTrue(started.await(3, TimeUnit.SECONDS))
            f.registry.begin()
            release.countDown()
            assertTrue(returned.await(3, TimeUnit.SECONDS))
            withTimeout(3000) { parent.coroutineContext.job.children.toList().joinAll() }
            verify(f.controller, never()).sendToolResult(any(), any(), anyOrNull(), any())
            assertTrue(f.ui.isEmpty())
            assertNotNull(f.registry.current!!.beginCall("call"))
        } finally { release.countDown(); parent.cancel() }
    }

    @Test fun `announced Google movement tool uses SILENT scheduling even after playback ends`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.settings.model).thenReturn(ch.fhnw.pepper_realtime.network.GEMINI_4_LIVE_MODEL)
        whenever(f.viewModel.ignoreGoogleAudioUntilNextTurn).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(false))
        val moveTool = mock<Tool>()
        whenever(moveTool.skipResponseIfAnnounced).thenReturn(true)
        whenever(f.tools.getOrCreateTool("move_pepper")).thenReturn(moveTool)
        whenever(f.tools.executeTool(eq("move_pepper"), any(), any())).thenReturn("""{"status":"Movement started"}""")

        // Model spoke in this turn, then playback already finished before toolCall arrived
        f.handler.onGoogleModelTurnStarted()
        f.handler.onAudioDelta(byteArrayOf(1, 2, 3, 4), null)
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("mv1", "move_pepper", mapOf("distance_forward" to -2.0))))
        runCurrent()

        verify(f.network).sendGoogleToolResult(eq("mv1"), eq("move_pepper"), any(), eq("SILENT"), isNull())
    }

    @Test fun `announced Google movement tool still speaks when tool returns an immediate error`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.settings.model).thenReturn(ch.fhnw.pepper_realtime.network.GEMINI_4_LIVE_MODEL)
        whenever(f.viewModel.ignoreGoogleAudioUntilNextTurn).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(false))
        val moveTool = mock<Tool>()
        whenever(moveTool.skipResponseIfAnnounced).thenReturn(true)
        whenever(f.tools.getOrCreateTool("move_pepper")).thenReturn(moveTool)
        whenever(f.tools.executeTool(eq("move_pepper"), any(), any())).thenReturn("""{"error":"Movement blocked by safety check"}""")

        f.handler.onGoogleModelTurnStarted()
        f.handler.onAudioDelta(byteArrayOf(1, 2, 3, 4), null)
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("mv2", "move_pepper", mapOf("distance_forward" to -2.0))))
        runCurrent()

        verify(f.network).sendGoogleToolResult(eq("mv2"), eq("move_pepper"), any(), isNull(), isNull())
    }

    @Test fun `unannounced Google movement tool allows normal confirmation after previous turn ended`() = runTest {
        val f = Fixture(this, StandardTestDispatcher(testScheduler))
        whenever(f.settings.model).thenReturn(ch.fhnw.pepper_realtime.network.GEMINI_4_LIVE_MODEL)
        whenever(f.viewModel.ignoreGoogleAudioUntilNextTurn).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(false))
        val moveTool = mock<Tool>()
        whenever(moveTool.skipResponseIfAnnounced).thenReturn(true)
        whenever(f.tools.getOrCreateTool("move_pepper")).thenReturn(moveTool)
        whenever(f.tools.executeTool(eq("move_pepper"), any(), any())).thenReturn("""{"status":"Movement started"}""")

        // Previous turn spoke and finished
        f.handler.onGoogleModelTurnStarted()
        f.handler.onAudioDelta(byteArrayOf(1, 2, 3, 4), null)
        f.handler.onResponseDone(RealtimeEvents.ResponseDone())

        // New turn invokes tool directly without prior speech
        f.handler.onGoogleToolCall(listOf(GoogleLiveEvents.FunctionCall("mv3", "move_pepper", mapOf("distance_forward" to -2.0))))
        runCurrent()

        verify(f.network).sendGoogleToolResult(eq("mv3"), eq("move_pepper"), any(), isNull(), isNull())
    }
}
