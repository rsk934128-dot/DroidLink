package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.service.DeviceHealthSample
import com.example.service.DeviceHealthTracker
import com.example.service.SmartHealthAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HealthMetric { BATTERY, TEMP, SIGNAL }

@Composable
fun HealthTrendChartsCard(
    useBengali: Boolean,
    lowBatteryThreshold: Int = 20,
    offlineDeviceNames: List<String> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedMetric by remember { mutableStateOf(HealthMetric.BATTERY) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var samples by remember { mutableStateOf<List<DeviceHealthSample>>(emptyList()) }

    LaunchedEffect(refreshNonce) {
        samples = withContext(Dispatchers.IO) {
            DeviceHealthTracker.captureAndRecord(context, force = refreshNonce > 0)
        }
    }

    val latest = samples.lastOrNull()
    val alerts = remember(latest, lowBatteryThreshold, offlineDeviceNames) {
        DeviceHealthTracker.evaluateSmartAlerts(
            latest = latest,
            lowBatteryThreshold = lowBatteryThreshold,
            offlineDeviceNames = offlineDeviceNames
        )
    }

    val values: List<Float> = remember(samples, selectedMetric) {
        when (selectedMetric) {
            HealthMetric.BATTERY -> samples.map { it.batteryPct.toFloat() }
            HealthMetric.TEMP -> samples.map { it.tempCelsius }.filter { it > 0f }
            HealthMetric.SIGNAL -> samples.map { it.signalPct.toFloat() }
        }
    }

    val accentColor = when (selectedMetric) {
        HealthMetric.BATTERY -> MaterialTheme.colorScheme.primary
        HealthMetric.TEMP -> if ((latest?.tempCelsius ?: 0f) >= 40f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
        HealthMetric.SIGNAL -> MaterialTheme.colorScheme.secondary
    }

    val metricUnit = when (selectedMetric) {
        HealthMetric.BATTERY -> "%"
        HealthMetric.TEMP -> "°C"
        HealthMetric.SIGNAL -> "%"
    }

    val currentText = when (selectedMetric) {
        HealthMetric.BATTERY -> latest?.let { "${it.batteryPct}%${if (it.charging) " ⚡" else ""}" } ?: "--"
        HealthMetric.TEMP -> latest?.takeIf { it.tempCelsius > 0f }?.let { String.format(Locale.US, "%.1f°C", it.tempCelsius) } ?: "--"
        HealthMetric.SIGNAL -> latest?.let { "${it.signalPct}% • ${it.networkLabel}" } ?: "--"
    }

    ConsoleCard(
        isActive = alerts.isEmpty(),
        accentColor = if (alerts.any { it.severity == "critical" }) MaterialTheme.colorScheme.error else accentColor,
        modifier = modifier.testTag("health_trend_charts_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (useBengali) "ডিভাইস হেলথ ও স্মার্ট অ্যালার্ট" else "Device Health & Smart Alerts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (useBengali) {
                        "ব্যাটারি, তাপমাত্রা ও সিগন্যাল ট্রেন্ড (${samples.size} পয়েন্ট)"
                    } else {
                        "Live battery, temperature & signal trends (${samples.size} samples)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { refreshNonce++ },
                modifier = Modifier.testTag("health_chart_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = if (useBengali) "রিফ্রেশ" else "Refresh health",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Smart Alerts strip
        if (alerts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                alerts.forEach { alert ->
                    SmartAlertBanner(alert = alert, useBengali = useBengali)
                }
            }
        }

        // Metric Selector Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedMetric == HealthMetric.BATTERY,
                onClick = { selectedMetric = HealthMetric.BATTERY },
                label = { Text(if (useBengali) "ব্যাটারি" else "Battery", maxLines = 1) },
                leadingIcon = {
                    Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("health_tab_battery")
            )
            FilterChip(
                selected = selectedMetric == HealthMetric.TEMP,
                onClick = { selectedMetric = HealthMetric.TEMP },
                label = { Text(if (useBengali) "তাপমাত্রা" else "Temp", maxLines = 1) },
                leadingIcon = {
                    Icon(Icons.Filled.DeviceThermostat, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("health_tab_temp")
            )
            FilterChip(
                selected = selectedMetric == HealthMetric.SIGNAL,
                onClick = { selectedMetric = HealthMetric.SIGNAL },
                label = { Text(if (useBengali) "সিগন্যাল" else "Signal", maxLines = 1) },
                leadingIcon = {
                    Icon(Icons.Filled.SignalCellularAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("health_tab_signal")
            )
        }

        // KPI Summary Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val minVal = values.minOrNull()
            val maxVal = values.maxOrNull()
            HealthStatPill(
                label = if (useBengali) "বর্তমান" else "Now",
                value = currentText,
                accent = accentColor,
                modifier = Modifier.weight(1.3f)
            )
            HealthStatPill(
                label = if (useBengali) "সর্বনিম্ন" else "Min",
                value = minVal?.let { formatMetricValue(it, metricUnit) } ?: "--",
                accent = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.85f)
            )
            HealthStatPill(
                label = if (useBengali) "সর্বোচ্চ" else "Max",
                value = maxVal?.let { formatMetricValue(it, metricUnit) } ?: "--",
                accent = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.85f)
            )
        }

        // Canvas Sparkline / Area Trend Chart
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (values.size < 2) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (useBengali) "ট্রেন্ড ডেটা সংগ্রহ হচ্ছে..." else "Collecting live trend samples...",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (useBengali) {
                            "কমপক্ষে ২টি স্যাম্পল এলেই গ্রাফ দেখা যাবে — রিফ্রেশ বাটনে ট্যাপ করুন।"
                        } else {
                            "Graph appears once 2+ real samples are recorded — tap refresh to sample now."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                val firstTime = samples.firstOrNull()?.ts?.let { timeFmt.format(Date(it)) }.orEmpty()
                val lastTime = samples.lastOrNull()?.ts?.let { timeFmt.format(Date(it)) }.orEmpty()
                val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                val rangePair = when (selectedMetric) {
                    HealthMetric.BATTERY -> 0f to 100f
                    HealthMetric.SIGNAL -> 0f to 100f
                    HealthMetric.TEMP -> {
                        val lo = (values.minOrNull() ?: 20f).coerceAtMost(25f) - 2f
                        val hi = (values.maxOrNull() ?: 45f).coerceAtLeast(40f) + 2f
                        lo to hi
                    }
                }
                Column(modifier = Modifier.padding(12.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .testTag("health_trend_canvas")
                    ) {
                        val w = size.width
                        val h = size.height
                        val padY = 8.dp.toPx()
                        val usableH = (h - padY * 2f).coerceAtLeast(1f)
                        val minR = rangePair.first
                        val span = (rangePair.second - minR).coerceAtLeast(1f)

                        // Horizontal reference lines
                        for (step in 0..2) {
                            val y = padY + usableH * (step / 2f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        val linePath = Path()
                        val fillPath = Path()
                        val pts = values.mapIndexed { idx, v ->
                            val x = if (values.size <= 1) 0f else (idx.toFloat() / (values.size - 1)) * w
                            val norm = ((v - minR) / span).coerceIn(0f, 1f)
                            val y = padY + (1f - norm) * usableH
                            Offset(x, y)
                        }

                        pts.forEachIndexed { idx, p ->
                            if (idx == 0) {
                                linePath.moveTo(p.x, p.y)
                                fillPath.moveTo(p.x, h)
                                fillPath.lineTo(p.x, p.y)
                            } else {
                                linePath.lineTo(p.x, p.y)
                                fillPath.lineTo(p.x, p.y)
                            }
                        }
                        fillPath.lineTo(pts.last().x, h)
                        fillPath.close()

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent)
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = accentColor,
                            style = Stroke(
                                width = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                        val endPt = pts.last()
                        drawCircle(color = accentColor, radius = 5.dp.toPx(), center = endPt)
                        drawCircle(color = Color.White, radius = 2.dp.toPx(), center = endPt)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(firstTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(lastTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartAlertBanner(
    alert: SmartHealthAlert,
    useBengali: Boolean
) {
    val isCritical = alert.severity == "critical"
    val bg = if (isCritical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val accent = if (isCritical) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (alert.id == "low_battery") Icons.Filled.BatteryAlert else Icons.Filled.Warning,
                contentDescription = if (useBengali) alert.titleBn else alert.titleEn,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (useBengali) alert.titleBn else alert.titleEn,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (useBengali) alert.messageBn else alert.messageEn,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HealthStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun formatMetricValue(v: Float, unit: String): String {
    return if (unit == "°C") String.format(Locale.US, "%.1f°C", v) else "${v.toInt()}%"
}
