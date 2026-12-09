package ch.fhnw.pepper_realtime.tools.navigation

import ch.fhnw.pepper_realtime.manager.audio.ToneGenerator
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI

class FollowHumanToolTest {

    @Test
    fun `follow target stops followDistance short of human along robot-to-human line`() {
        // Human 3m directly ahead -> target 2m ahead, yaw 0
        val straight = FollowHumanTool.computeFollowTarget(3.0, 0.0, 1.0)
        assertTrue(straight.shouldMove)
        assertEquals(2.0, straight.x, 1e-4)
        assertEquals(0.0, straight.y, 1e-4)
        assertEquals(0.0, straight.yaw, 1e-4)

        // Human 3m ahead and 4m left (dist=5m) -> stop at dist 4m along same ray
        val diagonal = FollowHumanTool.computeFollowTarget(3.0, 4.0, 1.0)
        assertTrue(diagonal.shouldMove)
        assertEquals(2.4, diagonal.x, 1e-4)
        assertEquals(3.2, diagonal.y, 1e-4)
        assertTrue(diagonal.yaw > 0.9 && diagonal.yaw < 0.95)
    }

    @Test
    fun `follow target stays still inside deadzone and turns in place if human steps sideways`() {
        // Already at 1.1m straight ahead (within 1.0 + 0.25 deadzone) -> no jitter
        val inside = FollowHumanTool.computeFollowTarget(1.1, 0.05, 1.0)
        assertFalse(inside.shouldMove)

        // At 1.0m directly to the left (yaw = 90°) -> turn in place without translating
        val sideways = FollowHumanTool.computeFollowTarget(0.0, 1.0, 1.0)
        assertTrue(sideways.shouldMove)
        assertEquals(0.0, sideways.x, 1e-4)
        assertEquals(0.0, sideways.y, 1e-4)
        assertEquals(PI / 2.0, sideways.yaw, 1e-4)
    }

    @Test
    fun `candidate selection keeps lock on tracked person over closer passerby`() {
        // Person 0 is closer to robot (1.0m) but far from last known target (3.0m).
        // Person 1 is farther from robot (2.2m) but right next to last known target (0.4m).
        val chosen = FollowHumanTool.selectCandidateIndex(
            distancesToLastKnown = listOf(3.0, 0.4),
            distancesToRobot = listOf(1.0, 2.2)
        )
        assertEquals(1, chosen)

        // When no one is within reacquire radius, falls back to closest to robot.
        val fallback = FollowHumanTool.selectCandidateIndex(
            distancesToLastKnown = listOf(2.5, 4.0),
            distancesToRobot = listOf(2.8, 1.4)
        )
        assertEquals(1, fallback)
    }

    @Test
    fun `melody synthesizer uses reduced amplitude well below full scale`() {
        assertTrue("Base amplitude should be <= 0.35 to match speech loudness", ToneGenerator.BASE_AMPLITUDE <= 0.35)
        assertTrue("Base amplitude should remain audible", ToneGenerator.BASE_AMPLITUDE >= 0.15)
    }

    @Test
    fun `search turn spins toward the side where the person exited view`() {
        // Exited to the left (+yaw)
        assertTrue(FollowHumanTool.computeSearchTurnYaw(0.45, 0.0) > 0.5)
        // Exited to the right (-yaw)
        assertTrue(FollowHumanTool.computeSearchTurnYaw(-0.45, 0.0) < -0.5)
        // Centered last pose, but moving briskly right -> turn right
        assertTrue(FollowHumanTool.computeSearchTurnYaw(0.02, -0.15) < -0.5)
        // Stationary straight ahead -> no blind spin
        assertEquals(0.0, FollowHumanTool.computeSearchTurnYaw(0.0, 0.0), 1e-6)
    }
}
