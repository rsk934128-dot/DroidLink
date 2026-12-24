package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Offline-safe interactive Geofence Radar Map showing the Safe Zone circle,
 * current device bearing/distance from center, arrival/exit state, and quick radius presets.
 */
@Composable
fun GeofenceRadarView(
    useBengali: Boolean,
    zoneName: String,
    centerLat: Double,
    centerLon: Double,
    radiusMeters: Int,
    deviceLat: Double?,
    deviceLon: Double?,
    distanceMeters: Double?,
    breached: Boolean,
    onQuickSelectRadius: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeRadius = radiusMeters.coerceAtLeast(50).toFloat()
    val statusColor = if (breached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val ringColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("geofence_radar_view")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = zoneName.ifBlank { if (useBengali) "সেফ জোন রাডার" else "Safe Zone Radar" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                StatusPill(
                    text = when {
                        deviceLat == null || deviceLon == null -> if (useBengali) "GPS অপেক্ষমান" else "GPS WAIT"
                        breached -> if (useBengali) "বাইরে (${distanceMeters?.toInt() ?: 0}m)" else "OUT (${distanceMeters?.toInt() ?: 0}m)"
                        else -> if (useBengali) "ভেতরে (${distanceMeters?.toInt() ?: 0}m)" else "IN (${distanceMeters?.toInt() ?: 0}m)"
                    },
                    active = deviceLat != null && !breached,
                    accentColor = statusColor
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(168.dp)
                    .testTag("geofence_radar_canvas")
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxPlotR = (minOf(size.width, size.height) / 2f) - 14.dp.toPx()
                val safeCircleR = maxPlotR * 0.68f

                // Outer dashed boundary (1.5x radius)
                drawCircle(
                    color = ringColor.copy(alpha = 0.55f),
                    radius = maxPlotR,
                    center = center,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                    )
                )

                // Safe Zone filled circle + stroke
                drawCircle(
                    color = statusColor.copy(alpha = 0.14f),
                    radius = safeCircleR,
                    center = center
                )
                drawCircle(
                    color = statusColor.copy(alpha = 0.85f),
                    radius = safeCircleR,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                // Crosshairs
                drawLine(
                    color = ringColor.copy(alpha = 0.45f),
                    start = Offset(center.x - maxPlotR, center.y),
                    end = Offset(center.x + maxPlotR, center.y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = ringColor.copy(alpha = 0.45f),
                    start = Offset(center.x, center.y - maxPlotR),
                    end = Offset(center.x, center.y + maxPlotR),
                    strokeWidth = 1.dp.toPx()
                )

                // Zone center pin
                drawCircle(
                    color = statusColor,
                    radius = 4.dp.toPx(),
                    center = center
                )

                // Plot live device dot relative to Safe Zone center
                if (deviceLat != null && deviceLon != null) {
                    val latRad = Math.toRadians(centerLat)
                    val dyMeters = ((deviceLat - centerLat) * 111_320.0).toFloat()
                    val dxMeters = ((deviceLon - centerLon) * 111_320.0 * cos(latRad)).toFloat()
                    val computedDist = distanceMeters?.toFloat() ?: hypot(dxMeters, dyMeters)
                    val ratio = (computedDist / safeRadius).coerceIn(0f, 1.45f)
                    val angle = kotlin.math.atan2(dyMeters.toDouble(), dxMeters.toDouble())
                    val rPx = ratio * safeCircleR
                    val dot = Offset(
                        x = center.x + (cos(angle) * rPx).toFloat(),
                        y = center.y - (sin(angle) * rPx).toFloat()
                    )

                    drawLine(
                        color = statusColor.copy(alpha = 0.5f),
                        start = center,
                        end = dot,
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawCircle(color = statusColor.copy(alpha = 0.28f), radius = 12.dp.toPx(), center = dot)
                    drawCircle(color = statusColor, radius = 6.dp.toPx(), center = dot)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(100, 250, 500, 1000).forEach { preset ->
                    FilterChip(
                        selected = radiusMeters == preset,
                        onClick = { onQuickSelectRadius(preset) },
                        label = {
                            Text(
                                text = if (preset >= 1000) "1 km" else "${preset}m",
                                maxLines = 1
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("geofence_preset_${preset}m")
                    )
                }
            }
        }
    }
}
