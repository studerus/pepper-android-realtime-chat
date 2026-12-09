package ch.fhnw.pepper_realtime.tools.navigation

import android.util.Log
import ch.fhnw.pepper_realtime.robot.MotionValidation
import ch.fhnw.pepper_realtime.robot.RobotSafetyGuard
import ch.fhnw.pepper_realtime.tools.Tool
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.startRobotAction
import com.aldebaran.qi.Future
import com.aldebaran.qi.sdk.QiContext
import com.aldebaran.qi.sdk.builder.GoToBuilder
import com.aldebaran.qi.sdk.builder.LookAtBuilder
import com.aldebaran.qi.sdk.builder.TransformBuilder
import com.aldebaran.qi.sdk.`object`.actuation.Frame
import com.aldebaran.qi.sdk.`object`.actuation.FreeFrame
import com.aldebaran.qi.sdk.`object`.actuation.GoTo
import com.aldebaran.qi.sdk.`object`.actuation.LookAt
import com.aldebaran.qi.sdk.`object`.actuation.LookAtMovementPolicy
import com.aldebaran.qi.sdk.`object`.actuation.OrientationPolicy
import com.aldebaran.qi.sdk.`object`.geometry.Quaternion
import com.aldebaran.qi.sdk.`object`.geometry.Transform
import com.aldebaran.qi.sdk.`object`.geometry.Vector3
import com.aldebaran.qi.sdk.`object`.human.Human
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Tool for making Pepper continuously follow a human at a specified distance.
 *
 * Improvements over naive attached-frame GoTo:
 * - Target point is computed along the robot->human line (works even when the person walks away
 *   with their back turned, instead of projecting ahead of the person's face).
 * - Runs a parallel HEAD_ONLY LookAt on a world-anchored FreeFrame so Pepper keeps the person
 *   in the camera view around turns.
 * - Uses configurable higher GoTo max speed (default 0.50 m/s) with dynamic FreeFrame updates
 *   instead of stop-and-go blocking + 500 ms sleeps.
 * - Maintains target continuity (prefers the person closest to the last tracked world position)
 *   and allows up to 6 seconds of recovery while continuing toward the last known location.
 */
class FollowHumanTool : Tool {

    internal data class FollowTarget(
        val x: Double,
        val y: Double,
        val yaw: Double,
        val shouldMove: Boolean
    )

    companion object {
        private const val TAG = "FollowHumanTool"
        internal const val DEFAULT_DISTANCE_M = 1.0
        internal const val DEFAULT_SPEED_MPS = 0.50
        internal const val LOOP_TICK_MS = 150L
        internal const val LOST_TIMEOUT_MS = 6000L
        internal const val SEARCH_START_DELAY_MS = 350L
        internal const val SEARCH_TURN_STEP_RAD = 0.96 // ~55 degrees per search turn step
        internal const val MAX_SEARCH_SPINS = 2
        internal const val SEARCH_TURN_SPEED = 0.55f
        internal const val DISTANCE_DEADZONE_M = 0.25
        internal const val TURN_DEADZONE_RAD = 0.21 // ~12 degrees so base rotates early
        internal const val REACQUIRE_RADIUS_M = 1.5
        internal const val TARGET_UPDATE_THRESHOLD_M = 0.20
        internal const val TARGET_UPDATE_YAW_RAD = 0.20
        internal const val REPLAN_DIST_THRESHOLD_M = 0.80
        internal const val REPLAN_YAW_THRESHOLD_RAD = 0.52 // ~30 degrees -> cancel stale GoTo and turn immediately
        internal const val MAX_CONSECUTIVE_OBSTACLE_FAILURES = 2

        private val stateLock = Any()
        private val shouldStop = AtomicBoolean(false)

        @Volatile
        private var activeGoToFuture: Future<Void>? = null

        @Volatile
        private var activeGoTo: GoTo? = null

        @Volatile
        private var activeLookAtFuture: Future<Void>? = null

        @Volatile
        private var activeLookAt: LookAt? = null

        @Volatile
        private var isFollowing: Boolean = false

        @Volatile
        private var activeContext: ToolContext? = null

        @Volatile
        private var activeQiContext: QiContext? = null

        @Volatile
        private var followDistance: Double = DEFAULT_DISTANCE_M

        @Volatile
        private var followSpeed: Double = DEFAULT_SPEED_MPS

        /**
         * Check if currently following a human (thread-safe)
         */
        fun isCurrentlyFollowing(): Boolean {
            synchronized(stateLock) {
                return isFollowing
            }
        }

        /**
         * Stop the active following action (thread-safe)
         * @return true if stopped successfully, false if not following
         */
        fun stopFollowing(owner: ToolContext? = null): Boolean {
            synchronized(stateLock) {
                if (!isFollowing || (owner != null && activeContext !== owner)) {
                    return false
                }

                Log.i(TAG, "Stopping follow action")
                shouldStop.set(true)
                activeGoToFuture?.requestCancellation()
                activeLookAtFuture?.requestCancellation()
                return true
            }
        }

        private fun cleanup() {
            synchronized(stateLock) {
                activeGoTo?.removeAllOnStartedListeners()
                activeGoToFuture?.requestCancellation()
                activeGoTo = null
                activeGoToFuture = null

                activeLookAt?.removeAllOnStartedListeners()
                activeLookAtFuture?.requestCancellation()
                activeLookAt = null
                activeLookAtFuture = null

                isFollowing = false
                activeContext = null
                activeQiContext = null
            }
        }

        /**
         * Computes the robot-relative target pose along the robot->human line, stopping
         * [followDistance] meters in front of the human from Pepper's point of view.
         * Independent of the human's head/body orientation.
         */
        internal fun computeFollowTarget(
            humanX: Double,
            humanY: Double,
            followDistance: Double
        ): FollowTarget {
            val dist = hypot(humanX, humanY)
            if (dist < 1e-4) {
                return FollowTarget(0.0, 0.0, 0.0, shouldMove = false)
            }
            val yaw = atan2(humanY, humanX)
            if (dist > followDistance + DISTANCE_DEADZONE_M) {
                val moveDist = dist - followDistance
                val scale = moveDist / dist
                return FollowTarget(
                    x = humanX * scale,
                    y = humanY * scale,
                    yaw = yaw,
                    shouldMove = true
                )
            }
            if (abs(yaw) > TURN_DEADZONE_RAD) {
                return FollowTarget(
                    x = 0.0,
                    y = 0.0,
                    yaw = yaw,
                    shouldMove = true
                )
            }
            return FollowTarget(0.0, 0.0, yaw, shouldMove = false)
        }

        /**
         * Picks the best candidate index: prefers the person closest to the last tracked
         * world position within [reacquireRadius], falling back to the person closest to the robot.
         */
        internal fun selectCandidateIndex(
            distancesToLastKnown: List<Double?>,
            distancesToRobot: List<Double>,
            reacquireRadius: Double = REACQUIRE_RADIUS_M
        ): Int? {
            if (distancesToRobot.isEmpty()) return null

            var bestTrackedIndex: Int? = null
            var bestTrackedDist = Double.MAX_VALUE
            for (i in distancesToLastKnown.indices) {
                val d = distancesToLastKnown[i] ?: continue
                if (d.isFinite() && d <= reacquireRadius && d < bestTrackedDist) {
                    bestTrackedDist = d
                    bestTrackedIndex = i
                }
            }
            if (bestTrackedIndex != null) return bestTrackedIndex

            var bestRobotIndex: Int? = null
            var bestRobotDist = Double.MAX_VALUE
            for (i in distancesToRobot.indices) {
                val d = distancesToRobot[i]
                if (d.isFinite() && d < bestRobotDist) {
                    bestRobotDist = d
                    bestRobotIndex = i
                }
            }
            return bestRobotIndex
        }

        /**
         * Determines the in-place search turn angle (radians, +left / -right) toward the side
         * where the tracked person exited the camera's field of view.
         */
        internal fun computeSearchTurnYaw(
            lastSeenYaw: Double,
            lastYawDelta: Double,
            stepRad: Double = SEARCH_TURN_STEP_RAD
        ): Double {
            val dir = when {
                abs(lastSeenYaw) >= 0.12 -> if (lastSeenYaw > 0.0) 1.0 else -1.0
                abs(lastYawDelta) >= 0.05 -> if (lastYawDelta > 0.0) 1.0 else -1.0
                else -> 0.0
            }
            return dir * stepRad
        }
    }

    override fun getName(): String = "follow_human"

    // Suppress duplicate confirmation if the model already announced following before calling the tool
    override val skipResponseIfAnnounced: Boolean = true

    override fun getDefinition(): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("name", getName())
            put(
                "description",
                "Make Pepper continuously follow the nearest human at a specified distance. " +
                    "The robot will keep following until stop_follow_human is called or the person is lost. " +
                    "Use this when the user wants Pepper to follow them around."
            )
            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put(
                        "distance",
                        JSONObject()
                            .put("type", "number")
                            .put("description", "Distance to maintain from the human in meters (0.5-3.0)")
                            .put("minimum", 0.5)
                            .put("maximum", 3.0)
                            .put("default", DEFAULT_DISTANCE_M)
                    )
                    put(
                        "speed",
                        JSONObject()
                            .put("type", "number")
                            .put("description", "Optional maximum following speed in m/s (0.1-0.55)")
                            .put("minimum", 0.1)
                            .put("maximum", 0.55)
                            .put("default", DEFAULT_SPEED_MPS)
                    )
                })
            })
        }
    }

    override fun execute(args: JSONObject, context: ToolContext): String {
        val distance: Double
        val speed: Double
        try {
            distance = MotionValidation.number(args, "distance", DEFAULT_DISTANCE_M)
            MotionValidation.range("Distance (meters)", distance, 0.5, 3.0)
            speed = MotionValidation.number(args, "speed", DEFAULT_SPEED_MPS)
            MotionValidation.speed(speed)
        } catch (e: IllegalArgumentException) {
            return JSONObject().put("error", e.message).toString()
        }

        if (context.isQiContextNotReady()) {
            return JSONObject().put("error", "Robot not ready").toString()
        }

        val qiContext = context.qiContext as QiContext
        val safety = RobotSafetyGuard.evaluateMovementSafety(qiContext)
        if (!safety.isOk()) {
            val message = safety.message ?: "Follow blocked by safety check"
            return JSONObject().put("error", message).toString()
        }

        val perceptionService = context.perceptionService
        if (!perceptionService.isInitialized) {
            return JSONObject()
                .put("error", "Human detection service not available. Please wait for robot to initialize.")
                .toString()
        }

        val humans = perceptionService.getDetectedHumans()
        if (humans.isEmpty()) {
            return JSONObject()
                .put("error", "No human found nearby to follow. Make sure someone is visible to the robot.")
                .toString()
        }

        synchronized(stateLock) {
            if (isFollowing) {
                return JSONObject()
                    .put("error", "Already following a human. Call stop_follow_human first.")
                    .toString()
            }

            Log.i(TAG, String.format(Locale.US, "Starting follow human - distance: %.1fm, speed: %.2fm/s", distance, speed))
            shouldStop.set(false)
            activeContext = context
            activeQiContext = qiContext
            followDistance = distance
            followSpeed = speed
            isFollowing = true
        }

        lateinit var cancellation: java.io.Closeable
        val worker = Thread {
            try {
                followLoop(context, qiContext)
            } finally {
                cancellation.close()
            }
        }
        cancellation = context.onCancel { stopFollowing(context); worker.interrupt() }
        worker.start()

        return JSONObject().apply {
            put("status", "following_started")
            put("distance", distance)
            put("speed", speed)
            put(
                "message",
                String.format(
                    Locale.US,
                    "Pepper is now following the nearest person at %.1f meters distance. " +
                        "Call stop_follow_human to stop.",
                    distance
                )
            )
        }.toString()
    }

    private fun followLoop(context: ToolContext, qiContext: QiContext) {
        Log.i(TAG, "Follow loop started (speed=%.2f m/s, distance=%.2f m)".format(Locale.US, followSpeed, followDistance))

        val actuation = qiContext.actuation
        val mapping = qiContext.mapping
        val robotFrame = actuation.robotFrame()
        val gazeFreeFrame: FreeFrame = mapping.makeFreeFrame()
        val navFreeFrame: FreeFrame = mapping.makeFreeFrame()

        var hasGazeAnchor = false
        var hasNavAnchor = false
        var lookAtStarted = false
        var lostSinceMs = 0L
        var consecutiveObstacleFailures = 0
        var lastGoToFuture: Future<Void>? = null
        var lastSeenYaw = 0.0
        var lastYawDelta = 0.0
        var hasSeenYaw = false
        var isSearching = false
        var searchSpinsAttempted = 0

        try {
            while (context.isActive && !shouldStop.get() && isCurrentlyFollowing()) {
                try {
                    // Inspect completed GoTo without blocking the tracking loop.
                    val runningGoTo = lastGoToFuture
                    if (runningGoTo != null && runningGoTo.isDone) {
                        lastGoToFuture = null
                        if (runningGoTo.hasError() && !shouldStop.get()) {
                            val errorMsg = runningGoTo.errorMessage ?: "Unknown error"
                            Log.w(TAG, "GoTo completed with error: $errorMsg")
                            if (isObstacleError(errorMsg)) {
                                consecutiveObstacleFailures++
                                if (consecutiveObstacleFailures >= MAX_CONSECUTIVE_OBSTACLE_FAILURES) {
                                    context.sendAsyncUpdate(
                                        "[FOLLOW BLOCKED] Path to person is obstructed. Pepper cannot continue following.",
                                        true
                                    )
                                    break
                                }
                            }
                        } else if (!runningGoTo.isCancelled) {
                            consecutiveObstacleFailures = 0
                        }
                    }

                    val humans = context.perceptionService.getDetectedHumans()
                    val targetHuman = if (humans.isNotEmpty()) {
                        selectTargetHuman(humans, robotFrame, if (hasGazeAnchor) gazeFreeFrame.frame() else null)
                    } else null

                    if (targetHuman == null) {
                        val now = System.currentTimeMillis()
                        if (lostSinceMs == 0L) {
                            lostSinceMs = now
                            Log.w(TAG, String.format(Locale.US, "Human lost (lastYaw=%.0f°, delta=%.0f°)",
                                Math.toDegrees(lastSeenYaw), Math.toDegrees(lastYawDelta)))
                        }
                        val lostDurationMs = now - lostSinceMs
                        if (lostDurationMs >= LOST_TIMEOUT_MS) {
                            Log.e(TAG, "Lost track of human for ${lostDurationMs}ms - stopping follow")
                            context.sendAsyncUpdate(
                                "[FOLLOW INTERRUPTED] Pepper has lost track of the person. Ask the user if they want to restart following.",
                                true
                            )
                            break
                        }

                        // Actively spin head + base toward the direction where the person left the FOV.
                        val searchYaw = if (hasSeenYaw) computeSearchTurnYaw(lastSeenYaw, lastYawDelta) else 0.0
                        val currentRunning = lastGoToFuture != null && !lastGoToFuture!!.isDone
                        if (lostDurationMs >= SEARCH_START_DELAY_MS &&
                            searchYaw != 0.0 &&
                            searchSpinsAttempted < MAX_SEARCH_SPINS &&
                            (!isSearching || !currentRunning)
                        ) {
                            if (currentRunning) {
                                lastGoToFuture?.requestCancellation()
                                lastGoToFuture = null
                            }
                            searchSpinsAttempted++
                            isSearching = true

                            // Sweep head ahead in the search direction
                            val gazeX = 2.0 * cos(searchYaw)
                            val gazeY = 2.0 * sin(searchYaw)
                            gazeFreeFrame.update(
                                robotFrame,
                                TransformBuilder.create().fromTranslation(Vector3(gazeX, gazeY, 1.2)),
                                0L
                            )
                            hasGazeAnchor = true
                            if (!lookAtStarted) {
                                lookAtStarted = startHeadTracking(context, qiContext, gazeFreeFrame.frame())
                            }

                            // Spin base quickly in place toward the exit side
                            navFreeFrame.update(robotFrame, create2DTransform(0.0, 0.0, searchYaw), 0L)
                            hasNavAnchor = true
                            val spinGoTo = GoToBuilder.with(qiContext)
                                .withFrame(navFreeFrame.frame())
                                .withMaxSpeed(SEARCH_TURN_SPEED)
                                .withFinalOrientationPolicy(OrientationPolicy.ALIGN_X)
                                .build()
                            val future = context.startRobotAction { spinGoTo.async().run() }
                            lastGoToFuture = future
                            synchronized(stateLock) {
                                activeGoTo?.removeAllOnStartedListeners()
                                activeGoTo = spinGoTo
                                activeGoToFuture = future
                            }
                            Log.i(
                                TAG,
                                String.format(
                                    Locale.US,
                                    "Search spin %d/%d toward %.0f°",
                                    searchSpinsAttempted, MAX_SEARCH_SPINS, Math.toDegrees(searchYaw)
                                )
                            )
                        }
                        Thread.sleep(LOOP_TICK_MS)
                        continue
                    }

                    // Person is visible again -> abort any ongoing search spin immediately.
                    lostSinceMs = 0L
                    searchSpinsAttempted = 0
                    if (isSearching) {
                        isSearching = false
                        if (lastGoToFuture != null && !lastGoToFuture!!.isDone) {
                            lastGoToFuture?.requestCancellation()
                            lastGoToFuture = null
                        }
                    }

                    // 1. Update world-anchored gaze frame and ensure HEAD_ONLY LookAt is active
                    val headFrame = targetHuman.headFrame
                    gazeFreeFrame.update(headFrame, TransformBuilder.create().fromXTranslation(0.0), 0L)
                    hasGazeAnchor = true
                    if (!lookAtStarted) {
                        lookAtStarted = startHeadTracking(context, qiContext, gazeFreeFrame.frame())
                    }

                    // 2. Compute robot-relative target along robot->human line
                    val humanInRobot = try {
                        headFrame.computeTransform(robotFrame).transform.translation
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to compute human transform", e)
                        Thread.sleep(LOOP_TICK_MS)
                        continue
                    }

                    val currentYaw = atan2(humanInRobot.y, humanInRobot.x)
                    if (hasSeenYaw) {
                        lastYawDelta = atan2(sin(currentYaw - lastSeenYaw), cos(currentYaw - lastSeenYaw))
                    }
                    lastSeenYaw = currentYaw
                    hasSeenYaw = true

                    val target = computeFollowTarget(humanInRobot.x, humanInRobot.y, followDistance)
                    val targetTransform = create2DTransform(target.x, target.y, target.yaw)

                    var goToRunning = lastGoToFuture != null && !lastGoToFuture!!.isDone
                    if (target.shouldMove) {
                        val (distDelta, yawDelta) = if (hasNavAnchor) {
                            measureTargetDelta(navFreeFrame.frame(), robotFrame, target)
                        } else {
                            Double.MAX_VALUE to Double.MAX_VALUE
                        }

                        // If the person moved sharply sideways or far off the active GoTo path,
                        // cancel the stale GoTo so Pepper turns immediately instead of finishing the old path.
                        val needsImmediateReplan = goToRunning && (
                            distDelta >= REPLAN_DIST_THRESHOLD_M ||
                                yawDelta >= REPLAN_YAW_THRESHOLD_RAD
                            )
                        if (needsImmediateReplan) {
                            Log.d(
                                TAG,
                                String.format(
                                    Locale.US,
                                    "Replanning GoTo immediately (distDelta=%.2fm, yawDelta=%.0f°)",
                                    distDelta, Math.toDegrees(yawDelta)
                                )
                            )
                            lastGoToFuture?.requestCancellation()
                            lastGoToFuture = null
                            goToRunning = false
                        }

                        val shouldUpdateNavFrame = !hasNavAnchor || !goToRunning ||
                            distDelta >= TARGET_UPDATE_THRESHOLD_M ||
                            yawDelta >= TARGET_UPDATE_YAW_RAD

                        if (shouldUpdateNavFrame) {
                            navFreeFrame.update(robotFrame, targetTransform, 0L)
                            hasNavAnchor = true
                        }

                        if (!goToRunning) {
                            val goTo = GoToBuilder.with(qiContext)
                                .withFrame(navFreeFrame.frame())
                                .withMaxSpeed(followSpeed.toFloat())
                                .withFinalOrientationPolicy(OrientationPolicy.ALIGN_X)
                                .build()

                            val future = context.startRobotAction { goTo.async().run() }
                            lastGoToFuture = future
                            synchronized(stateLock) {
                                activeGoTo?.removeAllOnStartedListeners()
                                activeGoTo = goTo
                                activeGoToFuture = future
                            }
                            Log.d(
                                TAG,
                                String.format(
                                    Locale.US,
                                    "Started GoTo -> (%.2f, %.2f, yaw=%.0f°) at %.2f m/s",
                                    target.x, target.y, Math.toDegrees(target.yaw), followSpeed
                                )
                            )
                        }
                    }

                    Thread.sleep(LOOP_TICK_MS)
                } catch (e: InterruptedException) {
                    Log.i(TAG, "Follow loop interrupted")
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "Error in follow loop", e)
                    if (!shouldStop.get()) {
                        context.sendAsyncUpdate(
                            "[FOLLOW INTERRUPTED] Pepper stopped following due to an error. Ask the user if they want to restart.",
                            true
                        )
                    }
                    break
                }
            }
        } finally {
            Log.i(TAG, "Follow loop ended")
            cleanup()
        }
    }

    private fun startHeadTracking(context: ToolContext, qiContext: QiContext, targetFrame: Frame): Boolean {
        return try {
            val lookAt = LookAtBuilder.with(qiContext)
                .withFrame(targetFrame)
                .build()
            lookAt.policy = LookAtMovementPolicy.HEAD_ONLY
            val future = context.startRobotAction { lookAt.async().run() }
            synchronized(stateLock) {
                activeLookAt = lookAt
                activeLookAtFuture = future
            }
            Log.i(TAG, "Started parallel HEAD_ONLY LookAt for follow tracking")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start parallel LookAt (continuing without head tracking): ${e.message}")
            false
        }
    }

    private fun selectTargetHuman(
        humans: List<Human>,
        robotFrame: Frame,
        lastKnownFrame: Frame?
    ): Human? {
        if (humans.isEmpty()) return null

        val distancesToLast = humans.map { human ->
            if (lastKnownFrame == null) null else try {
                val t = human.headFrame.computeTransform(lastKnownFrame).transform.translation
                hypot(t.x, t.y)
            } catch (_: Exception) {
                null
            }
        }

        val distancesToRobot = humans.map { human ->
            try {
                val t = human.headFrame.computeTransform(robotFrame).transform.translation
                hypot(t.x, t.y)
            } catch (_: Exception) {
                Double.MAX_VALUE
            }
        }

        val idx = selectCandidateIndex(distancesToLast, distancesToRobot) ?: return null
        return humans[idx]
    }

    private fun measureTargetDelta(
        currentNavFrame: Frame,
        robotFrame: Frame,
        newTarget: FollowTarget
    ): Pair<Double, Double> {
        return try {
            val cur = currentNavFrame.computeTransform(robotFrame).transform
            val dx = newTarget.x - cur.translation.x
            val dy = newTarget.y - cur.translation.y
            val distDelta = hypot(dx, dy)
            val curYaw = atan2(
                2.0 * (cur.rotation.w * cur.rotation.z + cur.rotation.x * cur.rotation.y),
                1.0 - 2.0 * (cur.rotation.y * cur.rotation.y + cur.rotation.z * cur.rotation.z)
            )
            val yawDelta = abs(atan2(sin(newTarget.yaw - curYaw), cos(newTarget.yaw - curYaw)))
            distDelta to yawDelta
        } catch (_: Exception) {
            Double.MAX_VALUE to Double.MAX_VALUE
        }
    }

    private fun create2DTransform(x: Double, y: Double, yawRad: Double): Transform {
        val half = yawRad / 2.0
        val rotation = Quaternion(0.0, 0.0, sin(half), cos(half))
        return Transform(rotation, Vector3(x, y, 0.0))
    }

    private fun isObstacleError(errorMsg: String): Boolean =
        errorMsg.contains("obstacle", ignoreCase = true) ||
            errorMsg.contains("blocked", ignoreCase = true) ||
            errorMsg.contains("unreachable", ignoreCase = true)
}
