package ch.fhnw.pepper_realtime.tools.information

import android.content.Context
import android.util.Log
import ch.fhnw.pepper_realtime.network.HttpClientManager
import ch.fhnw.pepper_realtime.tools.ApiKeyRequirement
import ch.fhnw.pepper_realtime.tools.ApiKeyType
import ch.fhnw.pepper_realtime.tools.Tool
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.withHttpCall
import ch.fhnw.pepper_realtime.ui.ChatActivity
import ch.fhnw.pepper_realtime.ui.DirectionsOverlayState
import ch.fhnw.pepper_realtime.ui.DirectionsRouteOption
import ch.fhnw.pepper_realtime.ui.DirectionsStepItem
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Tool for calculating routes, travel times, and public transit schedules
 * using the Google Maps Platform Routes API (v2) in the Essentials tier.
 */
class GetDirectionsTool : Tool {

    companion object {
        private const val TAG = "GetDirectionsTool"
        private const val ENDPOINT = "https://routes.googleapis.com/directions/v2:computeRoutes"

        private val VALID_MODES = setOf("TRANSIT", "DRIVE", "WALK", "BICYCLE")
        private const val MAX_TRANSIT_ROUTES = 3
        private const val MAX_NON_TRANSIT_STEPS = 8

        // Strict Essentials-tier field masks (no traffic-aware routing, tolls, or polylines).
        internal const val TRANSIT_FIELD_MASK =
            "routes.duration,routes.distanceMeters,routes.localizedValues," +
                "routes.legs.duration,routes.legs.distanceMeters,routes.legs.localizedValues," +
                "routes.legs.steps.travelMode,routes.legs.steps.staticDuration," +
                "routes.legs.steps.distanceMeters,routes.legs.steps.localizedValues," +
                "routes.legs.steps.navigationInstruction,routes.legs.steps.transitDetails"

        internal const val STANDARD_FIELD_MASK =
            "routes.description,routes.duration,routes.distanceMeters,routes.localizedValues," +
                "routes.legs.duration,routes.legs.distanceMeters,routes.legs.localizedValues," +
                "routes.legs.steps.distanceMeters,routes.legs.steps.staticDuration," +
                "routes.legs.steps.localizedValues,routes.legs.steps.navigationInstruction"
    }

    internal data class ParsedDirections(
        val effectiveMode: String,
        val routes: List<DirectionsRouteOption>,
        val llmPayload: JSONObject
    )

    override fun getName(): String = "get_directions"

    override fun getDefinition(): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("name", getName())
            put(
                "description",
                "Gets directions, travel duration, distance, and public transit departures/transfers between an origin and a destination using Google Maps Routes API. " +
                    "Use this whenever the user asks how to get from A to B, how long a trip takes, or when trains/buses/trams depart. " +
                    "If the user says 'from here' and you know the current location from context, use that location; otherwise ask briefly for the starting point."
            )
            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("origin", JSONObject()
                        .put("type", "string")
                        .put("description", "Starting address, station, or place (e.g. 'Bahnhof Brugg AG')."))
                    put("destination", JSONObject()
                        .put("type", "string")
                        .put("description", "Destination address, station, or place (e.g. 'Zürich HB')."))
                    put("travel_mode", JSONObject()
                        .put("type", "string")
                        .put("enum", JSONArray(listOf("TRANSIT", "DRIVE", "WALK", "BICYCLE")))
                        .put("description", "Mode of transport: TRANSIT (public transport, default), DRIVE, WALK, or BICYCLE."))
                    put("departure_time", JSONObject()
                        .put("type", "string")
                        .put("description", "Optional desired departure time as ISO-8601 UTC timestamp (e.g. '2026-12-08T14:30:00Z'). Omit for leaving now."))
                    put("arrival_time", JSONObject()
                        .put("type", "string")
                        .put("description", "Optional desired arrival time as ISO-8601 UTC timestamp (TRANSIT only; do not combine with departure_time)."))
                    put("alternatives", JSONObject()
                        .put("type", "boolean")
                        .put("description", "Whether to return alternative connections (default true for TRANSIT, false otherwise)."))
                })
                put("required", JSONArray().put("origin").put("destination"))
            })
        }
    }

    override val apiKeyRequirement = ApiKeyRequirement.Required(ApiKeyType.GOOGLE_MAPS)

    override fun execute(args: JSONObject, context: ToolContext): String {
        val origin = args.optString("origin", "").trim()
        val destination = args.optString("destination", "").trim()
        if (origin.isEmpty() || destination.isEmpty()) {
            return JSONObject()
                .put("error", "Missing required parameters: origin and destination")
                .toString()
        }

        if (!context.apiKeyManager.isDirectionsAvailable()) {
            return JSONObject()
                .put("error", context.apiKeyManager.directionsSetupMessage)
                .toString()
        }

        val requestedMode = normalizeTravelMode(args.optString("travel_mode", "TRANSIT"))
        val departureTime = args.optString("departure_time", "").trim().takeIf { it.isNotEmpty() }
        val arrivalTime = args.optString("arrival_time", "").trim().takeIf { it.isNotEmpty() }
        val alternatives = if (args.has("alternatives")) {
            args.optBoolean("alternatives", requestedMode == "TRANSIT")
        } else {
            requestedMode == "TRANSIT"
        }
        val languageCode = resolveLanguageCode(context)
        val apiKey = context.apiKeyManager.googleMapsApiKey

        var response = callRoutesApi(
            context = context,
            apiKey = apiKey,
            origin = origin,
            destination = destination,
            travelMode = requestedMode,
            departureTime = departureTime,
            arrivalTime = arrivalTime,
            alternatives = alternatives,
            languageCode = languageCode
        )
        if (response.error != null) {
            return JSONObject().put("error", response.error).toString()
        }

        var effectiveRequestMode = requestedMode
        var fallbackNote: String? = null

        // If TRANSIT returned no routes (e.g., short walkable distance) and no arrival_time was pinned,
        // automatically try WALK so the user gets an immediate walking route.
        val rawRoutes = response.data?.optJSONArray("routes")
        if (requestedMode == "TRANSIT" && (rawRoutes == null || rawRoutes.length() == 0) && arrivalTime == null) {
            val walkResp = callRoutesApi(
                context = context,
                apiKey = apiKey,
                origin = origin,
                destination = destination,
                travelMode = "WALK",
                departureTime = null,
                arrivalTime = null,
                alternatives = false,
                languageCode = languageCode
            )
            if (walkResp.error == null && (walkResp.data?.optJSONArray("routes")?.length() ?: 0) > 0) {
                response = walkResp
                effectiveRequestMode = "WALK"
                fallbackNote = "No public transit needed — walkable distance"
            }
        }

        val parsed = parseRoutesResponse(
            data = response.data ?: JSONObject(),
            origin = origin,
            destination = destination,
            requestedMode = effectiveRequestMode,
            fallbackNote = fallbackNote
        )

        if (parsed.routes.isNotEmpty() && context.hasUi()) {
            val activity = context.activity as? ChatActivity
            if (activity != null) {
                val overlayState = DirectionsOverlayState(
                    isVisible = true,
                    origin = origin,
                    destination = destination,
                    travelMode = parsed.effectiveMode,
                    fallbackNote = fallbackNote ?: if (requestedMode == "TRANSIT" && parsed.effectiveMode == "WALK") {
                        "Short distance — walking is fastest"
                    } else null,
                    routes = parsed.routes,
                    selectedRouteIndex = 0
                )
                context.toolHost.runOnUiThread {
                    context.operation?.let { owner ->
                        activity.viewModel.ownChatActivity("directions", owner) {
                            activity.viewModel.dismissDirections()
                        }
                    }
                    if (!activity.isFinishing) {
                        activity.viewModel.showDirections(overlayState)
                    }
                }
            }
        }

        return parsed.llmPayload.toString()
    }

    private data class ApiResult(val data: JSONObject? = null, val error: String? = null)

    private fun callRoutesApi(
        context: ToolContext,
        apiKey: String,
        origin: String,
        destination: String,
        travelMode: String,
        departureTime: String?,
        arrivalTime: String?,
        alternatives: Boolean,
        languageCode: String
    ): ApiResult {
        val client = HttpClientManager.getInstance().getQuickApiClient()
        val payload = buildRequestPayload(
            origin = origin,
            destination = destination,
            travelMode = travelMode,
            departureTime = departureTime,
            arrivalTime = arrivalTime,
            alternatives = alternatives,
            languageCode = languageCode
        )
        val fieldMask = fieldMaskFor(travelMode)
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(ENDPOINT)
            .post(body)
            .addHeader("Content-Type", "application/json")
            .addHeader("X-Goog-Api-Key", apiKey)
            .addHeader("X-Goog-FieldMask", fieldMask)
            .build()

        return try {
            context.withHttpCall(client.newCall(request)) { resp ->
                val rawBody = resp.body?.string()
                if (!resp.isSuccessful) {
                    val apiMsg = rawBody?.let {
                        runCatching { JSONObject(it).optJSONObject("error")?.optString("message") }.getOrNull()
                    }?.takeIf { it.isNotBlank() }
                    val msg = if (apiMsg != null) {
                        "Directions request failed (HTTP ${resp.code}): $apiMsg"
                    } else {
                        "Directions request failed: HTTP ${resp.code}"
                    }
                    return ApiResult(error = msg)
                }
                if (rawBody.isNullOrBlank()) {
                    return ApiResult(error = "Directions request failed: Empty response body")
                }
                ApiResult(data = JSONObject(rawBody))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting Google Routes API", e)
            ApiResult(error = e.message ?: "Failed to retrieve directions")
        }
    }

    internal fun normalizeTravelMode(raw: String?): String {
        val upper = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return if (upper in VALID_MODES) upper else "TRANSIT"
    }

    internal fun fieldMaskFor(travelMode: String): String =
        if (normalizeTravelMode(travelMode) == "TRANSIT") TRANSIT_FIELD_MASK else STANDARD_FIELD_MASK

    /**
     * Builds a Google Maps Routes API v2 payload strictly within the Essentials tier
     * (no TRAFFIC_AWARE routingPreference, no tolls, no polylines).
     */
    internal fun buildRequestPayload(
        origin: String,
        destination: String,
        travelMode: String = "TRANSIT",
        departureTime: String? = null,
        arrivalTime: String? = null,
        alternatives: Boolean = travelMode == "TRANSIT",
        languageCode: String = "en"
    ): JSONObject {
        val mode = normalizeTravelMode(travelMode)
        return JSONObject().apply {
            put("origin", JSONObject().put("address", origin))
            put("destination", JSONObject().put("address", destination))
            put("travelMode", mode)
            put("units", "METRIC")
            put("languageCode", languageCode)
            if (alternatives) {
                put("computeAlternativeRoutes", true)
            }
            // Google Routes API rejects both departureTime and arrivalTime together, and rejects arrivalTime for non-TRANSIT.
            // Only forward timestamps that look like ISO-8601.
            val cleanArrival = arrivalTime?.trim()?.takeIf { mode == "TRANSIT" && isIsoTimestamp(it) }
            val cleanDeparture = departureTime?.trim()?.takeIf { isIsoTimestamp(it) }
            if (cleanArrival != null) {
                put("arrivalTime", cleanArrival)
            } else if (cleanDeparture != null && (mode == "TRANSIT" || mode == "DRIVE")) {
                put("departureTime", cleanDeparture)
            }
        }
    }

    internal fun parseRoutesResponse(
        data: JSONObject,
        origin: String,
        destination: String,
        requestedMode: String,
        fallbackNote: String? = null
    ): ParsedDirections {
        val mode = normalizeTravelMode(requestedMode)
        val routesJson = data.optJSONArray("routes")
        if (routesJson == null || routesJson.length() == 0) {
            val emptyPayload = JSONObject().apply {
                put("origin", origin)
                put("destination", destination)
                put("travel_mode", mode)
                put("routes", JSONArray())
                put("message", "No routes found between $origin and $destination for mode $mode.")
            }
            return ParsedDirections(mode, emptyList(), emptyPayload)
        }

        val maxRoutes = if (mode == "TRANSIT") MAX_TRANSIT_ROUTES else 1
        val parsedRoutes = mutableListOf<DirectionsRouteOption>()
        var anyTransitLeg = false

        for (i in 0 until minOf(routesJson.length(), maxRoutes)) {
            val routeObj = routesJson.optJSONObject(i) ?: continue
            val option = parseSingleRoute(routeObj, mode)
            if (option.isTransit) anyTransitLeg = true
            parsedRoutes.add(option)
        }

        // If TRANSIT was requested but every returned route consists purely of walking steps,
        // treat the result cleanly as WALK.
        val effectiveMode = if (mode == "TRANSIT" && parsedRoutes.isNotEmpty() && !anyTransitLeg) {
            "WALK"
        } else {
            mode
        }
        val finalRoutes = if (effectiveMode == "WALK" && mode == "TRANSIT") {
            listOf(parsedRoutes.first())
        } else {
            parsedRoutes
        }

        val llmPayload = JSONObject().apply {
            put("origin", origin)
            put("destination", destination)
            put("travel_mode", effectiveMode)
            if (fallbackNote != null) put("note", fallbackNote)
            val routesArr = JSONArray()
            for (route in finalRoutes) {
                routesArr.put(JSONObject().apply {
                    put("duration", route.durationText)
                    put("distance", route.distanceText)
                    if (route.description.isNotBlank()) put("via", route.description)
                    route.departureTime?.let { put("departure", it) }
                    route.arrivalTime?.let { put("arrival", it) }
                    route.transferCount?.let { put("transfers", it) }
                    val stepsArr = JSONArray()
                    for (step in route.steps) {
                        stepsArr.put(JSONObject().apply {
                            if (step.isTransit) {
                                put("line", step.badge)
                                step.time?.let { put("departure", it) }
                                put("segment", step.title)
                                if (step.subtitle.isNotBlank()) put("details", step.subtitle)
                            } else {
                                put("instruction", step.title)
                                if (step.subtitle.isNotBlank()) put("details", step.subtitle)
                                step.distanceText?.let { put("distance", it) }
                            }
                        })
                    }
                    put("steps", stepsArr)
                })
            }
            put("routes", routesArr)
        }

        return ParsedDirections(effectiveMode, finalRoutes, llmPayload)
    }

    private data class RawStep(
        val item: DirectionsStepItem,
        val hasInstruction: Boolean,
        val seconds: Long,
        val meters: Int
    )

    private fun parseSingleRoute(routeObj: JSONObject, mode: String): DirectionsRouteOption {
        val localized = routeObj.optJSONObject("localizedValues")
        val durationText = localized?.optJSONObject("duration")?.optString("text")?.takeIf { it.isNotBlank() }
            ?: formatDurationSeconds(parseSeconds(routeObj.optString("duration", "")))
        val distanceText = localized?.optJSONObject("distance")?.optString("text")?.takeIf { it.isNotBlank() }
            ?: formatDistanceMeters(routeObj.optInt("distanceMeters", -1))
        val description = routeObj.optString("description", "").trim()

        val firstLeg = routeObj.optJSONArray("legs")?.optJSONObject(0)
        val stepsJson = firstLeg?.optJSONArray("steps")
        val rawSteps = mutableListOf<RawStep>()
        var transitSegmentCount = 0
        var firstDeparture: String? = null
        var lastArrival: String? = null

        if (stepsJson != null) {
            for (s in 0 until stepsJson.length()) {
                val stepObj = stepsJson.optJSONObject(s) ?: continue
                val transit = stepObj.optJSONObject("transitDetails")
                if (transit != null) {
                    transitSegmentCount++
                    val stopDetails = transit.optJSONObject("stopDetails")
                    val transitLocalized = transit.optJSONObject("localizedValues")
                    val depTime = transitLocalized?.optJSONObject("departureTime")?.optJSONObject("time")
                        ?.optString("text")?.takeIf { it.isNotBlank() }
                        ?: formatIsoToLocalTime(stopDetails?.optString("departureTime", ""))
                    val arrTime = transitLocalized?.optJSONObject("arrivalTime")?.optJSONObject("time")
                        ?.optString("text")?.takeIf { it.isNotBlank() }
                        ?: formatIsoToLocalTime(stopDetails?.optString("arrivalTime", ""))
                    if (firstDeparture == null && depTime != null) firstDeparture = depTime
                    if (arrTime != null) lastArrival = arrTime

                    val line = transit.optJSONObject("transitLine")
                    val vehicleName = line?.optJSONObject("vehicle")?.optJSONObject("name")?.optString("text")
                    val badge = line?.optString("nameShort")?.takeIf { it.isNotBlank() }
                        ?: line?.optString("name")?.takeIf { it.isNotBlank() }
                        ?: vehicleName?.takeIf { it.isNotBlank() }
                        ?: "Transit"
                    val depStop = stopDetails?.optJSONObject("departureStop")?.optString("name").orEmpty()
                    val arrStop = stopDetails?.optJSONObject("arrivalStop")?.optString("name").orEmpty()
                    val fallbackInstr = cleanInstruction(
                        stepObj.optJSONObject("navigationInstruction")?.optString("instructions", "").orEmpty()
                    )
                    val title = if (depStop.isNotBlank() && arrStop.isNotBlank()) {
                        "$depStop → $arrStop"
                    } else {
                        fallbackInstr.ifBlank { badge }
                    }
                    val headsign = transit.optString("headsign", "").trim()
                    val stopCount = transit.optInt("stopCount", 0)
                    val subtitleParts = mutableListOf<String>()
                    if (headsign.isNotBlank()) subtitleParts.add("→ $headsign")
                    if (stopCount > 0) subtitleParts.add("$stopCount ${if (stopCount == 1) "stop" else "stops"}")
                    if (arrTime != null) subtitleParts.add("arr. $arrTime")

                    rawSteps.add(
                        RawStep(
                            item = DirectionsStepItem(
                                isTransit = true,
                                badge = badge,
                                time = depTime,
                                title = title,
                                subtitle = subtitleParts.joinToString(" · ")
                            ),
                            hasInstruction = true,
                            seconds = 0L,
                            meters = 0
                        )
                    )
                } else {
                    val stepMeters = stepObj.optInt("distanceMeters", -1)
                    val stepSeconds = parseSeconds(stepObj.optString("staticDuration", ""))
                    val stepLocalized = stepObj.optJSONObject("localizedValues")
                    val stepDist = stepLocalized?.optJSONObject("distance")?.optString("text")?.takeIf { it.isNotBlank() }
                        ?: formatDistanceMeters(stepMeters).takeIf { it.isNotBlank() }
                    val stepDur = stepLocalized?.optJSONObject("staticDuration")?.optString("text")?.takeIf { it.isNotBlank() }
                        ?: formatDurationSeconds(stepSeconds).takeIf { it.isNotBlank() }
                    val instruction = cleanInstruction(
                        stepObj.optJSONObject("navigationInstruction")?.optString("instructions", "").orEmpty()
                    )
                    val isWalkStep = stepObj.optString("travelMode", "").equals("WALK", ignoreCase = true) || mode == "WALK"

                    if (instruction.isNotBlank() || isWalkStep) {
                        val sub = listOfNotNull(stepDur, stepDist).joinToString(" · ")
                        rawSteps.add(
                            RawStep(
                                item = DirectionsStepItem(
                                    isTransit = false,
                                    badge = if (isWalkStep) "Walk" else mode.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
                                    title = instruction.ifBlank { "Walk" },
                                    subtitle = sub,
                                    distanceText = stepDist
                                ),
                                hasInstruction = instruction.isNotBlank(),
                                seconds = maxOf(0L, stepSeconds),
                                meters = maxOf(0, stepMeters)
                            )
                        )
                    }
                }
            }
        }

        val isTransit = transitSegmentCount > 0
        val finalSteps = if (isTransit) {
            mergeConsecutiveWalkSteps(rawSteps)
        } else {
            val withInstructions = rawSteps.filter { it.hasInstruction }.map { it.item }
            (if (withInstructions.isNotEmpty()) withInstructions else rawSteps.map { it.item })
                .take(MAX_NON_TRANSIT_STEPS)
        }
        val transferCount = if (isTransit) maxOf(0, transitSegmentCount - 1) else null

        return DirectionsRouteOption(
            durationText = durationText,
            distanceText = distanceText,
            description = description,
            departureTime = firstDeparture,
            arrivalTime = lastArrival,
            transferCount = transferCount,
            isTransit = isTransit,
            steps = finalSteps
        )
    }

    private fun mergeConsecutiveWalkSteps(rawSteps: List<RawStep>): List<DirectionsStepItem> {
        val merged = mutableListOf<DirectionsStepItem>()
        val walkGroup = mutableListOf<RawStep>()

        fun flushWalkGroup() {
            if (walkGroup.isEmpty()) return
            if (walkGroup.size == 1) {
                val only = walkGroup.first()
                if (only.hasInstruction || only.meters >= 10) {
                    merged.add(only.item)
                }
            } else {
                val totalSeconds = walkGroup.sumOf { it.seconds }
                val totalMeters = walkGroup.sumOf { it.meters }
                val title = walkGroup.firstOrNull { it.hasInstruction }?.item?.title ?: "Walk"
                val durText = if (totalSeconds > 0) formatDurationSeconds(totalSeconds) else null
                val distText = if (totalMeters > 0) formatDistanceMeters(totalMeters) else null
                if (walkGroup.any { it.hasInstruction } || totalMeters >= 10) {
                    merged.add(
                        DirectionsStepItem(
                            isTransit = false,
                            badge = "Walk",
                            title = title,
                            subtitle = listOfNotNull(durText, distText).joinToString(" · "),
                            distanceText = distText
                        )
                    )
                }
            }
            walkGroup.clear()
        }

        for (step in rawSteps) {
            if (step.item.isTransit) {
                flushWalkGroup()
                merged.add(step.item)
            } else {
                walkGroup.add(step)
            }
        }
        flushWalkGroup()
        return merged
    }

    private fun cleanInstruction(raw: String): String =
        raw.replace(Regex("\\s*\\n+\\s*"), " · ").trim()

    private fun resolveLanguageCode(context: ToolContext): String {
        val pref = runCatching {
            context.appContext
                .getSharedPreferences("PepperDialogPrefs", Context.MODE_PRIVATE)
                .getString("preferredConversationLanguage", null)
        }.getOrNull()
        return when (pref) {
            null, "", "none" -> Locale.getDefault().language.ifBlank { "en" }
            "gsw" -> "de-CH"
            else -> pref
        }
    }

    private fun isIsoTimestamp(value: String): Boolean =
        value.matches(Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?(\.\d+)?(Z|[+-]\d{2}:\d{2})"""))

    private fun parseSeconds(durationStr: String): Long {
        if (!durationStr.endsWith("s")) return -1L
        return durationStr.dropLast(1).toDoubleOrNull()?.roundToInt()?.toLong() ?: -1L
    }

    private fun formatDurationSeconds(seconds: Long): String {
        if (seconds < 0) return ""
        val totalMinutes = maxOf(1L, (seconds + 30) / 60)
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            else -> "${mins} min"
        }
    }

    private fun formatDistanceMeters(meters: Int): String {
        if (meters < 0) return ""
        return if (meters >= 1000) {
            String.format(Locale.US, "%.1f km", meters / 1000.0)
        } else {
            "$meters m"
        }
    }

    private fun formatIsoToLocalTime(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date: Date = parser.parse(iso) ?: continue
                return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }
}
