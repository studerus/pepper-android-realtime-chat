package ch.fhnw.pepper_realtime.controller

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GazeFrameRequestsTest {
    @Test fun `only captures begun after alignment can satisfy a gaze request`() = runTest {
        val frames = GazeFrameRequests()
        frames.setActive(true)
        val old = frames.beginningCapture()
        val next = async(start = CoroutineStart.UNDISPATCHED) { frames.awaitNext(5000) }
        assertFalse(frames.deliver(old, "front"))
        assertFalse(next.isCompleted)
        assertTrue(frames.deliver(frames.beginningCapture(), "left"))
        assertEquals("left", next.await())
    }

    @Test fun `stop and timeout release waiters and discard late frames across restart`() = runTest {
        val frames = GazeFrameRequests()
        frames.setActive(true)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { frames.awaitNext(5000) }
        val old = frames.beginningCapture()
        frames.setActive(false)
        assertNull(waiting.await())
        frames.setActive(true)
        assertFalse(frames.deliver(old, "old session"))
        assertNull(frames.awaitNext(5000))
        assertTrue(frames.beginningCapture().isEmpty())
    }
}
