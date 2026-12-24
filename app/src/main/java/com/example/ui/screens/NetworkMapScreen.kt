package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.service.GpsTrailPoint
import com.example.service.LiveSessionState
import com.example.ui.LocalizedText
import com.example.ui.NetworkSearchState
import com.example.ui.PermissionSnapshot

@Composable
fun NetworkMapScreen(
    strings: LocalizedText,
    liveState: LiveSessionState,
    settings: AppSettings,
    permissions: PermissionSnapshot,
    searchState: NetworkSearchState,
    onRequestLocationPermission: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onSearchIp: (String) -> Unit,
    onSearchSim: (String) -> Unit,
    onSaveGeofence: (Boolean, String, Double, Double, Int) -> Unit,
    onClearGeofenceAlerts: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var ipInput by remember(searchState.ipQuery) { mutableStateOf(searchState.ipQuery) }
    var simInput by remember(searchState.numberQuery) { mutableStateOf(searchState.numberQuery) }
    var geoEnabled by remember(settings.geofenceEnabled) { mutableStateOf(settings.geofenceEnabled) }
    var geoName by remember(settings.geofenceName) { mutableStateOf(settings.geofenceName) }
    var geoLatText by remember(settings.geofenceLat, settings.geofenceConfigured) {
        mutableStateOf(if (settings.geofenceConfigured) "%.5f".format(settings.geofenceLat) else "")
    }
    var geoLonText by remember(settings.geofenceLon, settings.geofenceConfigured) {
        mutableStateOf(if (settings.geofenceConfigured) "%.5f".format(settings.geofenceLon) else "")
    }
    var geoRadiusText by remember(settings.geofenceRadiusMeters) {
        mutableStateOf(settings.geofenceRadiusMeters.toString())
    }
    var showGpsTrail by rememberSaveable { mutableStateOf(true) }

    val deviceLat = liveState.gpsLat ?: liveState.publicIpLat
    val deviceLon = liveState.gpsLon ?: liveState.publicIpLon

    fun openInGoogleMaps(lat: Double, lon: Double, label: String) {
        val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/maps?q=$lat,$lon")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(fallback) }.onFailure {
                onShowMessage("No Maps app found")
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Phone GPS, Public IP & Google Maps Integration
            item {
                ConsoleCard(
                    isActive = liveState.gpsLat != null || liveState.publicIp.isNotBlank(),
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.LocationOn,
                        title = strings.networkMapTitle,
                        subtitle = strings.networkMapSubtitle,
                        isActive = liveState.gpsLat != null,
                        activeLabel = "GPS LIVE",
                        inactiveLabel = if (permissions.location) "IP GEO" else "SETUP",
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TelemetryRow("Local / Wi-Fi IP", liveState.localIpAddress)
                            TelemetryRow(
                                "Public IP",
                                if (liveState.publicIp.isNotBlank()) {
                                    "${liveState.publicIp} (${liveState.publicIpCountry})"
                                } else {
                                    "--"
                                }
                            )
                            TelemetryRow("ISP / Network", liveState.publicIpIsp.ifBlank { "--" })
                            TelemetryRow(
                                "GPS Coordinates",
                                if (liveState.gpsLat != null && liveState.gpsLon != null) {
                                    "${"%.5f".format(liveState.gpsLat)}, ${"%.5f".format(liveState.gpsLon)} (±${liveState.gpsAccuracyMeters?.toInt() ?: 0}m)"
                                } else if (liveState.publicIpLat != null && liveState.publicIpLon != null) {
                                    "IP Est: ${"%.4f".format(liveState.publicIpLat)}, ${"%.4f".format(liveState.publicIpLon)}"
                                } else {
                                    "--"
                                }
                            )
                            TelemetryRow(strings.gpsTrailPointsLbl, "${liveState.gpsTrail.size} pts")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.showGpsTrailLbl,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = showGpsTrail,
                            onCheckedChange = { showGpsTrail = it },
                            modifier = Modifier.testTag("live_map_gps_trail_switch")
                        )
                    }

                    AnimatedVisibility(visible = showGpsTrail) {
                        GpsTrailPolylinePreview(
                            trail = liveState.gpsTrail,
                            title = strings.gpsTrailPreviewTitle,
                            emptyHint = strings.gpsTrailEmptyHint
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onRefreshTelemetry,
                            enabled = !searchState.isRefreshingTelemetry,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("network_refresh_telemetry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = strings.refreshTelemetryBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.refreshTelemetryBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!permissions.location) {
                            FilledTonalButton(
                                onClick = onRequestLocationPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("network_grant_location_button")
                            ) {
                                Text(
                                    text = strings.grantLocationBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (deviceLat != null && deviceLon != null) {
                            FilledTonalButton(
                                onClick = { openInGoogleMaps(deviceLat, deviceLon, "DroidLink Phone") },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("network_open_maps_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Map,
                                    contentDescription = strings.openGoogleMapsBtn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.openGoogleMapsBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 1B. Live GPS Geofencing & Admin Alert Card
            item {
                val geofenceAccent = when {
                    liveState.geofenceBreached -> MaterialTheme.colorScheme.error
                    liveState.geofenceEnabled && liveState.geofenceConfigured -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.secondary
                }
                val geofenceActiveLabel = if (liveState.geofenceBreached) {
                    strings.geofenceBreachBadge
                } else {
                    strings.geofenceInsideBadge
                }

                ConsoleCard(
                    isActive = liveState.geofenceEnabled || liveState.geofenceBreached,
                    accentColor = geofenceAccent
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Shield,
                        title = strings.geofenceCardTitle,
                        subtitle = strings.geofenceCardSub,
                        isActive = liveState.geofenceEnabled && liveState.geofenceConfigured,
                        activeLabel = geofenceActiveLabel,
                        inactiveLabel = "OFF",
                        accentColor = geofenceAccent
                    )

                    AnimatedVisibility(
                        visible = liveState.geofenceBreached && liveState.geofenceLastAlertMessage.isNotBlank(),
                        enter = fadeIn(animationSpec = tween(240)) + expandVertically(animationSpec = tween(260)),
                        exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(animationSpec = tween(200))
                    ) {
                        val geoPulseTransition = rememberInfiniteTransition(label = "geofenceBannerPulse")
                        val geoPulseProgress by geoPulseTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "geofencePulseProgress"
                        )
                        val bannerColor = lerp(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.26f),
                            geoPulseProgress * 0.6f
                        )
                        val bannerBorder = BorderStroke(
                            width = (1.2f + 0.8f * geoPulseProgress).dp,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.45f + 0.50f * geoPulseProgress)
                        )

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = bannerColor,
                            border = bannerBorder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("geofence_breach_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsActive,
                                    contentDescription = strings.geofenceBreachBadge,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.graphicsLayer {
                                        val s = 1f + 0.14f * geoPulseProgress
                                        scaleX = s
                                        scaleY = s
                                        alpha = 0.70f + 0.30f * geoPulseProgress
                                    }
                                )
                                Text(
                                    text = liveState.geofenceLastAlertMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    val radarCenterLat = geoLatText.toDoubleOrNull() ?: settings.geofenceLat
                    val radarCenterLon = geoLonText.toDoubleOrNull() ?: settings.geofenceLon
                    val radarRadius = geoRadiusText.toIntOrNull()?.coerceIn(50, 50_000) ?: settings.geofenceRadiusMeters
                    if (liveState.geofenceConfigured || (radarCenterLat != 0.0 || radarCenterLon != 0.0)) {
                        GeofenceRadarView(
                            useBengali = settings.useBengaliUi,
                            zoneName = geoName.ifBlank { liveState.geofenceName },
                            centerLat = radarCenterLat,
                            centerLon = radarCenterLon,
                            radiusMeters = radarRadius,
                            deviceLat = liveState.gpsLat,
                            deviceLon = liveState.gpsLon,
                            distanceMeters = liveState.geofenceDistanceMeters,
                            breached = liveState.geofenceBreached,
                            onQuickSelectRadius = { preset ->
                                geoRadiusText = preset.toString()
                            }
                        )
                    }

                    if (liveState.geofenceConfigured && liveState.geofenceDistanceMeters != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TelemetryRow(
                                    "Safe Zone",
                                    "${liveState.geofenceName} (${liveState.geofenceRadiusMeters}m)"
                                )
                                TelemetryRow(
                                    "Distance from Center",
                                    "${liveState.geofenceDistanceMeters.toInt()} m"
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.geofenceEnableSwitch,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = geoEnabled,
                            onCheckedChange = { geoEnabled = it },
                            modifier = Modifier.testTag("geofence_enable_switch")
                        )
                    }

                    OutlinedTextField(
                        value = geoName,
                        onValueChange = { geoName = it },
                        label = { Text(strings.geofenceZoneNameLbl) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("geofence_name_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = geoLatText,
                            onValueChange = { geoLatText = it },
                            label = { Text(strings.geofenceLatLbl) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("geofence_lat_input")
                        )
                        OutlinedTextField(
                            value = geoLonText,
                            onValueChange = { geoLonText = it },
                            label = { Text(strings.geofenceLonLbl) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("geofence_lon_input")
                        )
                    }

                    OutlinedTextField(
                        value = geoRadiusText,
                        onValueChange = { geoRadiusText = it.filter { c -> c.isDigit() } },
                        label = { Text(strings.geofenceRadiusLbl) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("geofence_radius_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(200, 500, 1000, 3000).forEach { preset ->
                            FilterChip(
                                selected = geoRadiusText == preset.toString(),
                                onClick = { geoRadiusText = preset.toString() },
                                label = { Text(if (preset >= 1000) "${preset / 1000}km" else "${preset}m") },
                                modifier = Modifier.testTag("geofence_preset_${preset}_chip")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (deviceLat != null && deviceLon != null) {
                                    geoLatText = "%.5f".format(deviceLat)
                                    geoLonText = "%.5f".format(deviceLon)
                                } else {
                                    onRefreshTelemetry()
                                    onShowMessage("Refresh GPS or grant location permission first")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("geofence_use_phone_gps_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = strings.geofenceUsePhoneGpsBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.geofenceUsePhoneGpsBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = {
                                val lat = geoLatText.trim().toDoubleOrNull() ?: deviceLat
                                val lon = geoLonText.trim().toDoubleOrNull() ?: deviceLon
                                val rad = geoRadiusText.trim().toIntOrNull() ?: 500
                                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                                    onShowMessage("Enter valid Latitude & Longitude or tap Use Phone GPS")
                                } else {
                                    geoLatText = "%.5f".format(lat)
                                    geoLonText = "%.5f".format(lon)
                                    onSaveGeofence(geoEnabled, geoName, lat, lon, rad)
                                }
                            },
                            colors = if (liveState.geofenceBreached) {
                                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("geofence_save_button")
                        ) {
                            Text(
                                text = strings.geofenceSaveBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (liveState.geofenceAlerts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.geofenceAlertsTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedButton(
                                onClick = onClearGeofenceAlerts,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("geofence_clear_alerts_button")
                            ) {
                                Text(strings.geofenceClearAlertsBtn)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                liveState.geofenceAlerts.take(6).forEach { entry ->
                                    Text(
                                        text = entry,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. IP Number Geolocation Search
            item {
                ConsoleCard(
                    isActive = searchState.ipResult?.success == true,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Public,
                        title = strings.ipSearchCardTitle,
                        subtitle = strings.ipSearchHint,
                        isActive = searchState.ipResult?.success == true,
                        activeLabel = "FOUND",
                        inactiveLabel = "SEARCH",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = { ipInput = it },
                        label = { Text(strings.ipSearchHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ip_search_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSearchIp(ipInput) },
                            enabled = !searchState.isSearchingIp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ip_search_submit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = strings.searchIpBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.searchIpBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                ipInput = liveState.publicIp
                                onSearchIp(liveState.publicIp)
                            },
                            enabled = !searchState.isSearchingIp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ip_search_my_ip_button")
                        ) {
                            Text(
                                text = strings.usePhonePublicIpBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    searchState.ipResult?.let { r ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!r.success) {
                                    Text(
                                        text = r.error.ifBlank { "IP lookup failed" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    TelemetryRow("IP Address", r.ip)
                                    TelemetryRow("Country", listOf(r.country, r.countryCode).filter { it.isNotBlank() }.joinToString(" • "))
                                    TelemetryRow("Region / City", listOf(r.city, r.region, r.postal).filter { it.isNotBlank() }.joinToString(", "))
                                    TelemetryRow("ISP / Org", listOf(r.isp, r.org).filter { it.isNotBlank() }.joinToString(" / "))
                                    TelemetryRow("ASN / Timezone", listOf(r.asn, r.timezone).filter { it.isNotBlank() }.joinToString(" • "))
                                    if (r.latitude != null && r.longitude != null) {
                                        TelemetryRow("Coordinates", "${"%.5f".format(r.latitude)}, ${"%.5f".format(r.longitude)}")
                                        Spacer(modifier = Modifier.height(4.dp))
                                        FilledTonalButton(
                                            onClick = { openInGoogleMaps(r.latitude, r.longitude, "IP ${r.ip}") },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("ip_result_open_map_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Map,
                                                contentDescription = strings.openGoogleMapsBtn,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(strings.openGoogleMapsBtn)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SIM & Phone Number Search + Active SIM Slots
            item {
                ConsoleCard(
                    isActive = liveState.simCards.isNotEmpty(),
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.SimCard,
                        title = strings.simSearchCardTitle,
                        subtitle = strings.simSearchHint,
                        isActive = liveState.simCards.isNotEmpty(),
                        activeLabel = "${liveState.simCards.size} SIM",
                        inactiveLabel = "0 SIM",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )

                    OutlinedTextField(
                        value = simInput,
                        onValueChange = { simInput = it },
                        label = { Text(strings.simSearchHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sim_search_input")
                    )

                    Button(
                        onClick = { onSearchSim(simInput) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sim_search_submit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = strings.searchSimBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.searchSimBtn)
                    }

                    searchState.numberPrefixInfo?.let { info ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "${info.carrier} • ${info.country}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${info.normalized} • ${info.networkNote}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (searchState.matchingSims.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    searchState.matchingSims.forEach { sim ->
                                        Text(
                                            text = "Matched SIM ${sim.slotIndex}: ${sim.carrierName} (${sim.phoneNumber.ifBlank { "Carrier hidden" }})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = strings.activeSimsCardTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (liveState.simCards.isEmpty()) {
                        Text(
                            text = if (permissions.phoneState) "No active SIM card detected"
                            else "Grant Phone permission in Permissions tab to read SIM slots",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        liveState.simCards.forEach { sim ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TelemetryRow(
                                        "SIM ${sim.slotIndex}",
                                        sim.carrierName.ifBlank { sim.displayName.ifBlank { "Carrier" } }
                                    )
                                    TelemetryRow("Phone Number", sim.phoneNumber.ifBlank { "Carrier hidden" })
                                    TelemetryRow(
                                        "Network / MCC-MNC",
                                        listOf(
                                            sim.networkType,
                                            listOf(sim.mcc, sim.mnc).filter { it.isNotBlank() }.joinToString("/"),
                                            sim.countryIso
                                        ).filter { it.isNotBlank() }.joinToString(" • ")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value.ifBlank { "--" },
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GpsTrailPolylinePreview(
    trail: List<GpsTrailPoint>,
    title: String,
    emptyHint: String
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val waypointColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_map_gps_trail_preview")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${trail.size} pts",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (trail.size < 2) {
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    val pad = 18.dp.toPx()
                    val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - pad * 2f).coerceAtLeast(1f)

                    for (i in 1..3) {
                        val y = pad + plotH * (i / 4f)
                        drawLine(
                            color = gridColor.copy(alpha = 0.4f),
                            start = Offset(pad, y),
                            end = Offset(size.width - pad, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    val minLat = trail.minOf { it.lat }
                    val maxLat = trail.maxOf { it.lat }
                    val minLon = trail.minOf { it.lon }
                    val maxLon = trail.maxOf { it.lon }
                    val latSpan = (maxLat - minLat).takeIf { it > 1e-6 } ?: 0.001
                    val lonSpan = (maxLon - minLon).takeIf { it > 1e-6 } ?: 0.001

                    val points = trail.map { pt ->
                        val nx = ((pt.lon - minLon) / lonSpan).toFloat().coerceIn(0f, 1f)
                        val ny = (1f - ((pt.lat - minLat) / latSpan).toFloat()).coerceIn(0f, 1f)
                        Offset(pad + nx * plotW, pad + ny * plotH)
                    }

                    val path = Path().apply {
                        points.forEachIndexed { idx, offset ->
                            if (idx == 0) moveTo(offset.x, offset.y) else lineTo(offset.x, offset.y)
                        }
                    }

                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                        )
                    )

                    points.forEachIndexed { idx, pt ->
                        when (idx) {
                            0 -> drawCircle(color = waypointColor, radius = 4.5.dp.toPx(), center = pt)
                            points.lastIndex -> {
                                drawCircle(color = lineColor.copy(alpha = 0.25f), radius = 10.dp.toPx(), center = pt)
                                drawCircle(color = lineColor, radius = 5.5.dp.toPx(), center = pt)
                            }
                            else -> drawCircle(color = lineColor.copy(alpha = 0.7f), radius = 2.5.dp.toPx(), center = pt)
                        }
                    }
                }
            }
        }
    }
}
