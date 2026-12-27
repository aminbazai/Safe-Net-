package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.GeoHelper
import com.example.data.model.LocationPoint
import com.example.data.model.SafeZone
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * Interactive relative coordinate map/radar showing the child's live pin,
 * recent location breadcrumbs, and active safe-zone geofence circles.
 */
@Composable
fun SafeZoneRadarMap(
    childLat: Double?,
    childLon: Double?,
    zones: List<SafeZone>,
    history: List<LocationPoint>,
    modifier: Modifier = Modifier,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val zoneColor = MaterialTheme.colorScheme.secondary
    val pinColor = MaterialTheme.colorScheme.primary
    val trailColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = surfaceColor,
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp),
    ) {
        if (childLat == null || childLon == null) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Waiting for first GPS check-in",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tap 'Check In Now' on the Child phone to share live coordinates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val center = Offset(w / 2f, h / 2f)

                    // Subtle radar grid
                    val rings = 3
                    val maxR = minOf(w, h) * 0.44f
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                    for (i in 1..rings) {
                        drawCircle(
                            color = gridColor,
                            radius = maxR * (i / rings.toFloat()),
                            center = center,
                            style = Stroke(width = 1.5f, pathEffect = dash),
                        )
                    }
                    drawLine(gridColor, Offset(center.x, 12f), Offset(center.x, h - 12f), strokeWidth = 1f)
                    drawLine(gridColor, Offset(12f, center.y), Offset(w - 12f, center.y), strokeWidth = 1f)

                    // Compute max span meters so child + zones fit nicely
                    val zoneMaxDist = zones.filter { it.active }.maxOfOrNull {
                        GeoHelper.distanceMeters(childLat, childLon, it.latitude, it.longitude) + it.radiusMeters
                    } ?: 0.0
                    val histMaxDist = history.take(10).maxOfOrNull {
                        GeoHelper.distanceMeters(childLat, childLon, it.latitude, it.longitude)
                    } ?: 0.0
                    val spanMeters = max(500.0, max(zoneMaxDist, histMaxDist) * 1.15)
                    val metersPerPx = spanMeters / maxR

                    fun toCanvasOffset(lat: Double, lon: Double): Offset {
                        val dyMeters = (lat - childLat) * 111_320.0
                        val dxMeters = (lon - childLon) * 111_320.0 * cos(Math.toRadians(childLat))
                        val x = center.x + (dxMeters / metersPerPx).toFloat()
                        val y = center.y - (dyMeters / metersPerPx).toFloat()
                        return Offset(x.coerceIn(18f, w - 18f), y.coerceIn(18f, h - 18f))
                    }

                    // Draw safe zones
                    zones.filter { it.active }.forEach { zone ->
                        val zOffset = toCanvasOffset(zone.latitude, zone.longitude)
                        val radiusPx = (zone.radiusMeters / metersPerPx).toFloat().coerceIn(14f, maxR * 0.9f)
                        drawCircle(
                            color = zoneColor.copy(alpha = 0.16f),
                            radius = radiusPx,
                            center = zOffset,
                        )
                        drawCircle(
                            color = zoneColor,
                            radius = radiusPx,
                            center = zOffset,
                            style = Stroke(width = 2.5f),
                        )
                    }

                    // Draw recent trail
                    val trailPts = history.take(10).map { toCanvasOffset(it.latitude, it.longitude) }
                    for (i in 0 until trailPts.lastIndex) {
                        drawLine(
                            color = trailColor.copy(alpha = 0.5f),
                            start = trailPts[i],
                            end = trailPts[i + 1],
                            strokeWidth = 3f,
                        )
                        drawCircle(
                            color = trailColor,
                            radius = 4.5f,
                            center = trailPts[i],
                        )
                    }

                    // Child live marker at center
                    drawCircle(color = pinColor.copy(alpha = 0.2f), radius = 26f, center = center)
                    drawCircle(color = Color.White, radius = 14f, center = center)
                    drawCircle(color = pinColor, radius = 10f, center = center)
                }

                // Coordinate overlay pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = GeoHelper.formatCoords(childLat, childLon),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "${zones.count { it.active }} active zones",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

fun formatRelativeTimestamp(ts: Timestamp?): String {
    val date = ts?.toDate() ?: return "Just now"
    val diffSec = ((System.currentTimeMillis() - date.time) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "Just now"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86_400 -> "${diffSec / 3600}h ago"
        else -> SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(date)
    }
}

fun formatClock(ts: Timestamp?): String {
    val date = ts?.toDate() ?: Date()
    return SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(date)
}
