package ch.fhnw.pepper_realtime.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.fhnw.pepper_realtime.ui.DirectionsOverlayState
import ch.fhnw.pepper_realtime.ui.DirectionsRouteOption
import ch.fhnw.pepper_realtime.ui.DirectionsStepItem

private object DirectionsColors {
    val CardBackground = Color(0xFFFFFFFF)
    val SurfaceTint = Color(0xFFF4F6FA)
    val SelectedTint = Color(0xFFE8F0FE)
    val AccentPrimary = Color(0xFF1A73E8)
    val BorderLight = Color(0xFFE0E5EC)
    val TextPrimary = Color(0xFF1F2937)
    val TextSecondary = Color(0xFF5F6B7A)
}

/**
 * Lightweight Compose overlay for displaying public transit connections or
 * driving/walking/bicycling directions without WebView/Maps SDK overhead.
 */
@Composable
fun DirectionsOverlay(
    state: DirectionsOverlayState,
    onSelectRoute: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isVisible || state.routes.isEmpty()) return
    BackHandler(onBack = onDismiss)

    val selectedIndex = state.selectedRouteIndex.coerceIn(0, state.routes.lastIndex)
    val selectedRoute = state.routes[selectedIndex]

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .heightIn(max = 560.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(20.dp),
            color = DirectionsColors.CardBackground,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = DirectionsColors.SelectedTint
                            ) {
                                Text(
                                    text = modeLabel(state.travelMode),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DirectionsColors.AccentPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }

                            val metaText = state.fallbackNote
                                ?: if (selectedRoute.isTransit && state.routes.size > 1) {
                                    "${state.routes.size} connections"
                                } else if (selectedRoute.description.isNotBlank()) {
                                    "via ${selectedRoute.description}"
                                } else {
                                    null
                                }
                            if (metaText != null) {
                                Text(
                                    text = metaText,
                                    fontSize = 12.sp,
                                    color = DirectionsColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "${state.origin} → ${state.destination}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = DirectionsColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(34.dp)
                            .background(DirectionsColors.SurfaceTint, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close directions",
                            tint = DirectionsColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Scrollable route body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (selectedRoute.isTransit) {
                        TransitConnectionsContent(
                            routes = state.routes,
                            selectedIndex = selectedIndex,
                            onSelectRoute = onSelectRoute
                        )
                    } else {
                        StandardRouteContent(route = selectedRoute)
                    }
                }
            }
        }
    }
}

@Composable
private fun TransitConnectionsContent(
    routes: List<DirectionsRouteOption>,
    selectedIndex: Int,
    onSelectRoute: (Int) -> Unit
) {
    if (routes.size > 1) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            routes.forEachIndexed { idx, route ->
                val isSelected = idx == selectedIndex
                val timeHeader = if (route.departureTime != null && route.arrivalTime != null) {
                    "${route.departureTime} – ${route.arrivalTime}"
                } else {
                    route.durationText
                }
                val transferLabel = when (val t = route.transferCount ?: 0) {
                    0 -> "Direct"
                    1 -> "1 transfer"
                    else -> "$t transfers"
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectRoute(idx) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) DirectionsColors.SelectedTint else DirectionsColors.SurfaceTint,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) DirectionsColors.AccentPrimary else DirectionsColors.BorderLight
                    )
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = timeHeader,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = DirectionsColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = listOf(route.durationText, transferLabel)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            fontSize = 12.sp,
                            color = DirectionsColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        val route = routes[selectedIndex]
        RouteSummaryMetrics(
            durationText = route.durationText,
            secondaryLabel = if (route.departureTime != null && route.arrivalTime != null) "Schedule" else "Distance",
            secondaryValue = if (route.departureTime != null && route.arrivalTime != null) {
                "${route.departureTime} – ${route.arrivalTime}"
            } else {
                route.distanceText
            }
        )
    }

    val selectedRoute = routes[selectedIndex]
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = DirectionsColors.SurfaceTint,
        border = BorderStroke(1.dp, DirectionsColors.BorderLight)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            selectedRoute.steps.forEachIndexed { idx, step ->
                TransitStepRow(step = step)
                if (idx < selectedRoute.steps.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = DirectionsColors.BorderLight
                    )
                }
            }
        }
    }
}

@Composable
private fun TransitStepRow(step: DirectionsStepItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = step.time ?: "",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = DirectionsColors.TextSecondary,
            modifier = Modifier.width(46.dp)
        )

        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (step.isTransit) DirectionsColors.AccentPrimary else Color.White,
            border = if (step.isTransit) null else BorderStroke(1.dp, DirectionsColors.BorderLight),
            modifier = Modifier.widthIn(min = 52.dp)
        ) {
            Text(
                text = step.badge,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (step.isTransit) Color.White else DirectionsColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = step.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = DirectionsColors.TextPrimary
            )
            if (step.subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = step.subtitle,
                    fontSize = 12.sp,
                    color = DirectionsColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun StandardRouteContent(route: DirectionsRouteOption) {
    RouteSummaryMetrics(
        durationText = route.durationText,
        secondaryLabel = "Distance",
        secondaryValue = route.distanceText
    )

    if (route.steps.isNotEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = DirectionsColors.SurfaceTint,
            border = BorderStroke(1.dp, DirectionsColors.BorderLight)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                route.steps.forEachIndexed { idx, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${idx + 1}. ${step.title}",
                            fontSize = 14.sp,
                            color = DirectionsColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        val dist = step.distanceText
                        if (!dist.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = dist,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = DirectionsColors.TextSecondary
                            )
                        }
                    }
                    if (idx < route.steps.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = DirectionsColors.BorderLight
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteSummaryMetrics(
    durationText: String,
    secondaryLabel: String,
    secondaryValue: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = DirectionsColors.SurfaceTint,
            border = BorderStroke(1.dp, DirectionsColors.BorderLight)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = "Duration",
                    fontSize = 12.sp,
                    color = DirectionsColors.TextSecondary
                )
                Text(
                    text = durationText.ifBlank { "—" },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = DirectionsColors.TextPrimary
                )
            }
        }
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = DirectionsColors.SurfaceTint,
            border = BorderStroke(1.dp, DirectionsColors.BorderLight)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = secondaryLabel,
                    fontSize = 12.sp,
                    color = DirectionsColors.TextSecondary
                )
                Text(
                    text = secondaryValue.ifBlank { "—" },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = DirectionsColors.TextPrimary
                )
            }
        }
    }
}

private fun modeLabel(travelMode: String): String = when (travelMode.uppercase()) {
    "TRANSIT" -> "🚆 Public Transit"
    "DRIVE" -> "🚗 Drive"
    "WALK" -> "🚶 Walk"
    "BICYCLE" -> "🚲 Bicycle"
    else -> "📍 Route"
}
