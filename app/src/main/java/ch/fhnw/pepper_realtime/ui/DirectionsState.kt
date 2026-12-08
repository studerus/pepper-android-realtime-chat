package ch.fhnw.pepper_realtime.ui

/**
 * Immutable UI state for the lightweight Directions & Public Transit overlay.
 */
data class DirectionsOverlayState(
    val isVisible: Boolean = false,
    val origin: String = "",
    val destination: String = "",
    val travelMode: String = "TRANSIT",
    val fallbackNote: String? = null,
    val routes: List<DirectionsRouteOption> = emptyList(),
    val selectedRouteIndex: Int = 0
)

data class DirectionsRouteOption(
    val durationText: String,
    val distanceText: String,
    val description: String = "",
    val departureTime: String? = null,
    val arrivalTime: String? = null,
    val transferCount: Int? = null,
    val isTransit: Boolean = false,
    val steps: List<DirectionsStepItem> = emptyList()
)

data class DirectionsStepItem(
    val isTransit: Boolean,
    val badge: String,
    val time: String? = null,
    val title: String,
    val subtitle: String = "",
    val distanceText: String? = null
)
