package ch.fhnw.pepper_realtime.tools.navigation

import android.util.Log
import ch.fhnw.pepper_realtime.robot.MotionValidation
import ch.fhnw.pepper_realtime.robot.RobotSafetyGuard
import ch.fhnw.pepper_realtime.service.PerceptionService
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
import kotlin.math.sign
import kotlin.math.sin

/**
 * Tool for making Pepper continuously follow a human at a specified distance.
 *
 * Uses smooth 10 Hz velocity control via Pepper's head NAOqi ALMotion service (with built-in
 * laser collision protection and dead-man watchdog) combined with dual-source tracking
 * (QiSDK HumanAwareness + head-server perception fallback) and a parallel QiSDK HEAD_ONLY LookAt.
 * Falls back cleanly to QiSDK GoTo if the head motion endpoint is unavailable.
 */
class FollowHumanTool : Tool {

    internal data class FollowTarget(
        val x: Double,
        val y: Double,
        val yaw: Double,
        val shouldMove: Boolean
    )

    internal data class VelocityCommand(
        val vx: Double,
        val vtheta: Double
    )

    private data class TrackedObservation(
        val x: Double,
        val y: Double,
        val headFrame: Frame?,
        val source: String
    )

    companion object {
        private const val TAG = "FollowHumanTool"
        internal const val DEFAULT_DISTANCE_M = 1.0
        internal const val DEFAULT_SPEED_MPS = 0.50

        // Velocity mode (10 Hz smooth ALMotion.move via head server)
        internal const val VELOCITY_TICK_MS = 100L
        internal const val VELOCITY_TTL_MS = 600
        internal const val YAW_VEL_DEADZONE_RAD = 0.10 // ~6 degrees
        internal const val DIST_VEL_DEADZONE_M = 0.18
        internal const val KP_YAW = 1.45
        internal const val KP_DIST = 0.65
        internal const val MIN_TURN_SPEED_RAD_S = 0.22
        internal const val MAX_TURN_SPEED_RAD_S = 0.90 // ~52 deg/s
        internal const val MIN_LINEAR_SPEED_MPS = 0.08
        internal const val TURN_IN_PLACE_YAW_RAD = 0.96 // ~55 degrees
        internal const val MAX_VX_ACCEL_PER_TICK = 0.12
        internal const val MAX_VX_DECEL_PER_TICK = 0.25
        internal const val MAX_VTHETA_DELTA_PER_TICK = 0.35
        internal const val SEARCH_VELOCITY_RAD_S = 0.72 // ~41 deg/s smooth spin
        internal const val SEARCH_MAX_DURATION_MS = 3500L
        internal const val MAX_CONSECUTIVE_VELOCITY_ERRORS = 3

        // Shared tracking / recovery constants
        internal const val LOST_TIMEOUT_MS = 6000L
        internal const val SEARCH_START_DELAY_MS = 250L
        internal const val HEAD_TRACK_MAX_AGE_MS = 1000L
        internal const val REACQUIRE_RADIUS_M = 1.5
        internal const val LOOK_AT_RESTART_COOLDOWN_MS = 500L
        internal const val DEFAULT_HEAD_HEIGHT_M = 1.45

        // QiSDK GoTo fallback constants
        internal const val GOTO_TICK_MS = 150L
        internal const val SEARCH_TURN_STEP_RAD = 0.96 // ~55 degrees per search turn step
        internal const val MAX_SEARCH_SPINS = 2
        internal const val SEARCH_TURN_SPEED = 0.55f
        internal const val DISTANCE_DEADZONE_M = 0.25
        internal const val TURN_DEADZONE_RAD = 0.21 // ~12 degrees
        internal const val TARGET_UPDATE_THRESHOLD_M = 0.20
        internal const val TARGET_UPDATE_YAW_RAD = 0.20
        internal const val REPLAN_DIST_THRESHOLD_M = 0.80
        internal const val REPLAN_YAW_THRESHOLD_RAD = 0.52 // ~30 degrees
        internal const val GOTO_CANCEL_WAIT_MS = 600L
        internal const val MAX_CONSECUTIVE_OBSTACLE_FAILURES = 2

        private val stateLock = Any()
        private val shouldStop = AtomicBoolean(false)
        private val headMotionClient = HeadMotionClient()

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

        // Head-side autonomous 15 Hz follow monitor constants
        internal const val HEAD_FOLLOW_POLL_MS = 500L
        internal const val HEAD_FOLLOW_HEARTBEAT_S = 4.0
        internal const val MAX_HEAD_FOLLOW_POLL_FAILURES = 4

        @Volatile
        private var usingHeadFollow: Boolean = false

        @Volatile
        private var usingHeadVelocity: Boolean = false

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
            val stopHeadLoop: Boolean
            val stopVelocity: Boolean
            synchronized(stateLock) {
                if (!isFollowing || (owner != null && activeContext !== owner)) {
                    return false
                }

                Log.i(TAG, "Stopping follow action")
                shouldStop.set(true)
                activeGoToFuture?.requestCancellation()
                activeLookAtFuture?.requestCancellation()
                stopHeadLoop = usingHeadFollow
                stopVelocity = usingHeadVelocity
            }
            if (stopHeadLoop || stopVelocity) {
                Thread {
                    if (stopHeadLoop) headMotionClient.stopHeadFollow()
                    if (stopVelocity) headMotionClient.stopMove()
                }.apply {
                    isDaemon = true
                    start()
                }
            }
            return true
        }

        private fun cleanup() {
            val stopHeadLoop: Boolean
            val stopVelocity: Boolean
            synchronized(stateLock) {
                activeGoTo?.removeAllOnStartedListeners()
                activeGoToFuture?.requestCancellation()
                activeGoTo = null
                activeGoToFuture = null

                activeLookAt?.removeAllOnStartedListeners()
                activeLookAtFuture?.requestCancellation()
                activeLookAt = null
                activeLookAtFuture = null

                stopHeadLoop = usingHeadFollow
                stopVelocity = usingHeadVelocity
                usingHeadFollow = false
                usingHeadVelocity = false
                isFollowing = false
                activeContext = null
                activeQiContext = null
            }
            if (stopHeadLoop) {
                headMotionClient.stopHeadFollow()
            }
            if (stopVelocity) {
                headMotionClient.stopMove()
            }
        }

        /**
         * Computes smooth proportional (vx, vtheta) velocity commands for 10 Hz ALMotion.move().
         * Turns immediately toward the human and scales forward speed by cos(yaw) so Pepper
         * curves smoothly when aligned and spins in place when the human steps sharply sideways.
         */
        internal fun computeFollowVelocity(
            humanX: Double,
            humanY: Double,
            followDistance: Double,
            maxSpeed: Double = DEFAULT_SPEED_MPS
        ): VelocityCommand {
            val dist = hypot(humanX, humanY)
            if (!dist.isFinite() || dist < 1e-4) {
                return VelocityCommand(0.0, 0.0)
            }
            val yaw = atan2(humanY, humanX)

            val vtheta = if (abs(yaw) <= YAW_VEL_DEADZONE_RAD) {
                0.0
            } else {
                val mag = (abs(yaw) * KP_YAW).coerceIn(MIN_TURN_SPEED_RAD_S, MAX_TURN_SPEED_RAD_S)
                sign(yaw) * mag
            }

            val distError = dist - followDistance
            val alignScale = if (abs(yaw) >= TURN_IN_PLACE_YAW_RAD) {
                0.0
            } else {
                cos(yaw).coerceAtLeast(0.0)
            }

            val vx = if (distError <= DIST_VEL_DEADZONE_M || alignScale <= 0.0) {
                0.0
            } else {
                val raw = (distError * KP_DIST * alignScale).coerceIn(0.0, maxSpeed)
                if (raw > 0.0 && raw < MIN_LINEAR_SPEED_MPS) MIN_LINEAR_SPEED_MPS else raw
            }

            return VelocityCommand(vx = vx, vtheta = vtheta)
        }

        /**
         * Limits per-tick velocity changes for smooth acceleration while permitting crisp braking.
         */
        internal fun smoothVelocity(
            previous: VelocityCommand,
            desired: VelocityCommand
        ): VelocityCommand {
            val vx = when {
                desired.vx == 0.0 -> 0.0
                desired.vx > previous.vx -> (previous.vx + MAX_VX_ACCEL_PER_TICK).coerceAtMost(desired.vx)
                else -> (previous.vx - MAX_VX_DECEL_PER_TICK).coerceAtLeast(desired.vx)
            }
            val vtheta = when {
                desired.vtheta == 0.0 -> 0.0
                desired.vtheta > previous.vtheta ->
                    (previous.vtheta + MAX_VTHETA_DELTA_PER_TICK).coerceAtMost(desired.vtheta)
                else ->
                    (previous.vtheta - MAX_VTHETA_DELTA_PER_TICK).coerceAtLeast(desired.vtheta)
            }
            return VelocityCommand(vx = vx, vtheta = vtheta)
        }

        /**
         * Computes the robot-relative target pose along the robot->human line (used by GoTo fallback).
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

        val hasQiHuman = perceptionService.getDetectedHumans().isNotEmpty()
        val hasHeadHuman = perceptionService.getFreshHeadTrackedHumans(HEAD_TRACK_MAX_AGE_MS).isNotEmpty()
        if (!hasQiHuman && !hasHeadHuman) {
            return JSONObject()
                .put("error", "No human found nearby to follow. Make sure someone is visible to the robot.")
                .toString()
        }

        synchronized(stateLock) {
            if (isFollowing) {
                return JSONObject()
                    .put("error", "Already following a human.")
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
                    "Pepper is now following the nearest person at %.1f meters distance.",
                    distance
                )
            )
        }.toString()
    }

    private fun followLoop(context: ToolContext, qiContext: QiContext) {
        if (headMotionClient.startHeadFollow(followDistance, followSpeed, HEAD_FOLLOW_HEARTBEAT_S)) {
            synchronized(stateLock) {
                usingHeadFollow = true
            }
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "Follow loop delegated to 15Hz head controller (speed=%.2f m/s, distance=%.2f m)",
                    followSpeed,
                    followDistance
                )
            )
            try {
                runHeadFollowMonitor(context)
            } finally {
                Log.i(TAG, "Head follow monitor ended")
                cleanup()
            }
            return
        }

        var useVelocityControl = headMotionClient.isAvailable()
        synchronized(stateLock) {
            usingHeadVelocity = useVelocityControl
        }
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "Follow loop started (mode=%s, speed=%.2f m/s, distance=%.2f m)",
                if (useVelocityControl) "ALMotion-velocity" else "QiSDK-GoTo",
                followSpeed,
                followDistance
            )
        )

        val actuation = qiContext.actuation
        val mapping = qiContext.mapping
        val robotFrame = actuation.robotFrame()
        val gazeFreeFrame: FreeFrame = mapping.makeFreeFrame()
        val navFreeFrame: FreeFrame = mapping.makeFreeFrame()

        var hasGazeAnchor = false
        var hasNavAnchor = false
        var lastLookAtStartMs = 0L
        var lostSinceMs = 0L
        var consecutiveObstacleFailures = 0
        var consecutiveVelocityErrors = 0
        var lastGoToFuture: Future<Void>? = null
        var lastVelocity = VelocityCommand(0.0, 0.0)
        var lastSeenYaw = 0.0
        var lastYawDelta = 0.0
        var hasSeenYaw = false
        var isSearching = false
        var searchSpinsAttempted = 0

        try {
            while (context.isActive && !shouldStop.get() && isCurrentlyFollowing()) {
                val tickMs = if (useVelocityControl) VELOCITY_TICK_MS else GOTO_TICK_MS
                try {
                    if (!useVelocityControl) {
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
                    }

                    val observation = observeTargetHuman(
                        context.perceptionService,
                        robotFrame,
                        if (hasGazeAnchor) gazeFreeFrame.frame() else null
                    )

                    if (observation == null) {
                        val now = System.currentTimeMillis()
                        if (lostSinceMs == 0L) {
                            lostSinceMs = now
                            Log.w(
                                TAG,
                                String.format(
                                    Locale.US,
                                    "Human lost (lastYaw=%.0f°, delta=%.0f°)",
                                    Math.toDegrees(lastSeenYaw),
                                    Math.toDegrees(lastYawDelta)
                                )
                            )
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

                        val searchYaw = if (hasSeenYaw) computeSearchTurnYaw(lastSeenYaw, lastYawDelta) else 0.0

                        if (useVelocityControl) {
                            if (lostDurationMs >= SEARCH_START_DELAY_MS &&
                                lostDurationMs <= SEARCH_START_DELAY_MS + SEARCH_MAX_DURATION_MS &&
                                searchYaw != 0.0
                            ) {
                                if (!isSearching) {
                                    isSearching = true
                                    Log.i(
                                        TAG,
                                        String.format(
                                            Locale.US,
                                            "Smooth search spin toward %.0f°",
                                            Math.toDegrees(searchYaw)
                                        )
                                    )
                                }
                                // Sweep head ahead in the search direction
                                val gazeX = 2.0 * cos(searchYaw)
                                val gazeY = 2.0 * sin(searchYaw)
                                gazeFreeFrame.update(
                                    robotFrame,
                                    TransformBuilder.create().fromTranslation(Vector3(gazeX, gazeY, DEFAULT_HEAD_HEIGHT_M)),
                                    0L
                                )
                                hasGazeAnchor = true
                                lastLookAtStartMs = ensureHeadTracking(context, qiContext, gazeFreeFrame.frame(), lastLookAtStartMs)

                                val desired = VelocityCommand(0.0, sign(searchYaw) * SEARCH_VELOCITY_RAD_S)
                                val smoothed = smoothVelocity(lastVelocity, desired)
                                if (headMotionClient.sendVelocity(smoothed.vx, 0.0, smoothed.vtheta, VELOCITY_TTL_MS)) {
                                    lastVelocity = smoothed
                                    consecutiveVelocityErrors = 0
                                } else {
                                    consecutiveVelocityErrors++
                                }
                            } else {
                                if (lastVelocity.vx != 0.0 || lastVelocity.vtheta != 0.0) {
                                    headMotionClient.stopMove()
                                    lastVelocity = VelocityCommand(0.0, 0.0)
                                }
                            }
                            if (consecutiveVelocityErrors >= MAX_CONSECUTIVE_VELOCITY_ERRORS) {
                                Log.w(TAG, "Head velocity endpoint failed repeatedly - falling back to QiSDK GoTo")
                                headMotionClient.stopMove()
                                useVelocityControl = false
                                synchronized(stateLock) { usingHeadVelocity = false }
                            }
                        } else {
                            // QiSDK GoTo fallback search spin
                            val currentRunning = lastGoToFuture != null && !lastGoToFuture!!.isDone
                            if (lostDurationMs >= SEARCH_START_DELAY_MS &&
                                searchYaw != 0.0 &&
                                searchSpinsAttempted < MAX_SEARCH_SPINS &&
                                (!isSearching || !currentRunning)
                            ) {
                                if (currentRunning) {
                                    cancelAndWaitGoTo(lastGoToFuture)
                                    lastGoToFuture = null
                                }
                                searchSpinsAttempted++
                                isSearching = true

                                val gazeX = 2.0 * cos(searchYaw)
                                val gazeY = 2.0 * sin(searchYaw)
                                gazeFreeFrame.update(
                                    robotFrame,
                                    TransformBuilder.create().fromTranslation(Vector3(gazeX, gazeY, DEFAULT_HEAD_HEIGHT_M)),
                                    0L
                                )
                                hasGazeAnchor = true
                                lastLookAtStartMs = ensureHeadTracking(context, qiContext, gazeFreeFrame.frame(), lastLookAtStartMs)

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
                                        "Fallback search spin %d/%d toward %.0f°",
                                        searchSpinsAttempted, MAX_SEARCH_SPINS, Math.toDegrees(searchYaw)
                                    )
                                )
                            }
                        }

                        Thread.sleep(tickMs)
                        continue
                    }

                    // Person is visible again -> end search state immediately.
                    if (lostSinceMs != 0L) {
                        Log.i(
                            TAG,
                            String.format(
                                Locale.US,
                                "Human reacquired via %s (x=%.2f, y=%.2f)",
                                observation.source, observation.x, observation.y
                            )
                        )
                    }
                    lostSinceMs = 0L
                    searchSpinsAttempted = 0
                    if (isSearching) {
                        isSearching = false
                        if (!useVelocityControl && lastGoToFuture != null && !lastGoToFuture!!.isDone) {
                            cancelAndWaitGoTo(lastGoToFuture)
                            lastGoToFuture = null
                        }
                    }

                    // 1. Update world-anchored gaze frame and keep HEAD_ONLY LookAt alive
                    if (observation.headFrame != null) {
                        gazeFreeFrame.update(
                            observation.headFrame,
                            TransformBuilder.create().fromXTranslation(0.0),
                            0L
                        )
                    } else {
                        gazeFreeFrame.update(
                            robotFrame,
                            TransformBuilder.create().fromTranslation(
                                Vector3(observation.x, observation.y, DEFAULT_HEAD_HEIGHT_M)
                            ),
                            0L
                        )
                    }
                    hasGazeAnchor = true
                    lastLookAtStartMs = ensureHeadTracking(context, qiContext, gazeFreeFrame.frame(), lastLookAtStartMs)

                    // 2. Track heading + velocity
                    val currentYaw = atan2(observation.y, observation.x)
                    if (hasSeenYaw) {
                        lastYawDelta = atan2(sin(currentYaw - lastSeenYaw), cos(currentYaw - lastSeenYaw))
                    }
                    lastSeenYaw = currentYaw
                    hasSeenYaw = true

                    if (useVelocityControl) {
                        val desired = computeFollowVelocity(observation.x, observation.y, followDistance, followSpeed)
                        val smoothed = smoothVelocity(lastVelocity, desired)
                        if (smoothed.vx == 0.0 && smoothed.vtheta == 0.0) {
                            if (lastVelocity.vx != 0.0 || lastVelocity.vtheta != 0.0) {
                                headMotionClient.stopMove()
                                lastVelocity = VelocityCommand(0.0, 0.0)
                            }
                        } else {
                            if (headMotionClient.sendVelocity(smoothed.vx, 0.0, smoothed.vtheta, VELOCITY_TTL_MS)) {
                                lastVelocity = smoothed
                                consecutiveVelocityErrors = 0
                            } else {
                                consecutiveVelocityErrors++
                                if (consecutiveVelocityErrors >= MAX_CONSECUTIVE_VELOCITY_ERRORS) {
                                    Log.w(TAG, "Head velocity endpoint failed repeatedly - falling back to QiSDK GoTo")
                                    headMotionClient.stopMove()
                                    lastVelocity = VelocityCommand(0.0, 0.0)
                                    useVelocityControl = false
                                    synchronized(stateLock) { usingHeadVelocity = false }
                                }
                            }
                        }
                    } else {
                        // QiSDK GoTo fallback
                        val target = computeFollowTarget(observation.x, observation.y, followDistance)
                        val targetTransform = create2DTransform(target.x, target.y, target.yaw)

                        var goToRunning = lastGoToFuture != null && !lastGoToFuture!!.isDone
                        if (target.shouldMove) {
                            val (distDelta, yawDelta) = if (hasNavAnchor) {
                                measureTargetDelta(navFreeFrame.frame(), robotFrame, target)
                            } else {
                                Double.MAX_VALUE to Double.MAX_VALUE
                            }

                            val needsImmediateReplan = goToRunning && (
                                distDelta >= REPLAN_DIST_THRESHOLD_M ||
                                    yawDelta >= REPLAN_YAW_THRESHOLD_RAD
                                )
                            if (needsImmediateReplan) {
                                Log.d(
                                    TAG,
                                    String.format(
                                        Locale.US,
                                        "Replanning fallback GoTo (distDelta=%.2fm, yawDelta=%.0f°)",
                                        distDelta, Math.toDegrees(yawDelta)
                                    )
                                )
                                cancelAndWaitGoTo(lastGoToFuture)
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
                                        "Started fallback GoTo -> (%.2f, %.2f, yaw=%.0f°) at %.2f m/s",
                                        target.x, target.y, Math.toDegrees(target.yaw), followSpeed
                                    )
                                )
                            }
                        }
                    }

                    Thread.sleep(tickMs)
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

    private fun runHeadFollowMonitor(context: ToolContext) {
        var consecutivePollFailures = 0
        while (context.isActive && !shouldStop.get() && isCurrentlyFollowing()) {
            try {
                Thread.sleep(HEAD_FOLLOW_POLL_MS)
            } catch (_: InterruptedException) {
                Log.i(TAG, "Head follow monitor interrupted")
                break
            }
            if (!context.isActive || shouldStop.get() || !isCurrentlyFollowing()) break

            val status = headMotionClient.pollHeadFollowStatus()
            if (status == null) {
                consecutivePollFailures++
                if (consecutivePollFailures >= MAX_HEAD_FOLLOW_POLL_FAILURES) {
                    Log.e(TAG, "Lost connection to head follow controller after $consecutivePollFailures polls")
                    if (!shouldStop.get()) {
                        context.sendAsyncUpdate(
                            "[FOLLOW INTERRUPTED] Lost connection to Pepper's movement controller.",
                            true
                        )
                    }
                    break
                }
                continue
            }
            consecutivePollFailures = 0

            if (!status.active) {
                Log.i(TAG, "Head follow controller stopped (state=${status.state}, reason=${status.reason})")
                if (!shouldStop.get()) {
                    when (status.state) {
                        "lost" -> context.sendAsyncUpdate(
                            "[FOLLOW INTERRUPTED] Pepper has lost track of the person. Ask the user if they want to restart following.",
                            true
                        )
                        "error" -> context.sendAsyncUpdate(
                            "[FOLLOW INTERRUPTED] Pepper stopped following (${status.reason.ifEmpty { "safety check" }}).",
                            true
                        )
                    }
                }
                break
            }
        }
    }

    /**
     * Dual-source observation: prefers QiSDK HumanAwareness (3D headFrame, works even with back turned),
     * seamlessly falling back to the head-server YuNet face tracker whenever QiSDK drops the track.
     */
    private fun observeTargetHuman(
        perceptionService: PerceptionService,
        robotFrame: Frame,
        lastKnownFrame: Frame?
    ): TrackedObservation? {
        val qiHumans = perceptionService.getDetectedHumans()
        if (qiHumans.isNotEmpty()) {
            val selected = selectTargetHuman(qiHumans, robotFrame, lastKnownFrame)
            if (selected != null) {
                try {
                    val t = selected.headFrame.computeTransform(robotFrame).transform.translation
                    if (t.x.isFinite() && t.y.isFinite()) {
                        return TrackedObservation(t.x, t.y, selected.headFrame, "QiSDK")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to compute QiSDK human transform: ${e.message}")
                }
            }
        }

        val headTracks = perceptionService.getFreshHeadTrackedHumans(HEAD_TRACK_MAX_AGE_MS)
        if (headTracks.isNotEmpty()) {
            val lastInRobot = if (lastKnownFrame != null) {
                try {
                    val t = lastKnownFrame.computeTransform(robotFrame).transform.translation
                    t.x to t.y
                } catch (_: Exception) {
                    null
                }
            } else null

            val distancesToLast = headTracks.map { track ->
                if (lastInRobot == null) null else hypot(track.x - lastInRobot.first, track.y - lastInRobot.second)
            }
            val distancesToRobot = headTracks.map { it.distance }
            val idx = selectCandidateIndex(distancesToLast, distancesToRobot)
            if (idx != null) {
                val chosen = headTracks[idx]
                return TrackedObservation(chosen.x, chosen.y, null, "HeadTracker#${chosen.trackId}")
            }
        }

        return null
    }

    private fun ensureHeadTracking(
        context: ToolContext,
        qiContext: QiContext,
        targetFrame: Frame,
        lastStartMs: Long
    ): Long {
        val currentFuture = activeLookAtFuture
        if (currentFuture != null && !currentFuture.isDone) {
            return lastStartMs
        }
        val now = System.currentTimeMillis()
        if (now - lastStartMs < LOOK_AT_RESTART_COOLDOWN_MS) {
            return lastStartMs
        }
        return if (startHeadTracking(context, qiContext, targetFrame)) now else now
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

    private fun cancelAndWaitGoTo(future: Future<Void>?) {
        if (future == null || future.isDone) return
        future.requestCancellation()
        val deadline = System.currentTimeMillis() + GOTO_CANCEL_WAIT_MS
        while (!future.isDone && System.currentTimeMillis() < deadline && !shouldStop.get()) {
            try {
                Thread.sleep(30L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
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
