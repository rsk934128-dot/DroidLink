package com.example.service

import android.content.Context
import android.location.Location
import android.util.Log
import com.example.DroidLinkApp
import com.example.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object GeofenceMonitor {
    private const val ALERT_COOLDOWN_MS = 60_000L
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("GeofenceMonitor", "Unhandled geofence error", err)
        }
    )

    @Volatile
    private var lastInsideState: Boolean? = null

    @Volatile
    private var lastAlertSentAt: Long = 0L

    @Volatile
    var onBreachUrgentSync: (() -> Unit)? = null

    fun syncBusFromSettings(settings: AppSettings) {
        ServiceStateBus.updateGeofenceConfig(
            enabled = settings.geofenceEnabled,
            configured = settings.geofenceConfigured,
            name = settings.geofenceName,
            lat = settings.geofenceLat,
            lon = settings.geofenceLon,
            radiusMeters = settings.geofenceRadiusMeters
        )
    }

    fun evaluateAsync(context: Context, lat: Double?, lon: Double?) {
        if (lat == null || lon == null) return
        scope.launch {
            runCatching { evaluate(context, lat, lon) }
        }
    }

    suspend fun evaluate(context: Context, lat: Double, lon: Double) {
        val app = context.applicationContext as? DroidLinkApp ?: return
        val settings = app.repository.getSettings()
        syncBusFromSettings(settings)

        if (!settings.geofenceEnabled || !settings.geofenceConfigured) {
            lastInsideState = null
            ServiceStateBus.updateGeofenceEvaluation(
                inside = true,
                distanceMeters = null,
                breached = false
            )
            return
        }

        val distance = distanceBetweenMeters(
            settings.geofenceLat,
            settings.geofenceLon,
            lat,
            lon
        )
        val inside = distance <= settings.geofenceRadiusMeters.toDouble()
        val now = System.currentTimeMillis()
        val prevInside = lastInsideState

        if (!inside) {
            val shouldAlert = (prevInside != false) || (now - lastAlertSentAt >= ALERT_COOLDOWN_MS)
            if (shouldAlert) {
                lastAlertSentAt = now
                val zone = settings.geofenceName.ifBlank { "Safe Zone" }
                val distRounded = distance.toInt()
                val msg = if (settings.useBengaliUi) {
                    "জিওফেন্স অ্যালার্ট: ফোন '$zone' (${settings.geofenceRadiusMeters}m) এলাকার বাইরে গেছে (${distRounded}m দূরে)"
                } else {
                    "GEOFENCE ALERT: Device exited '$zone' (${settings.geofenceRadiusMeters}m limit, now ${distRounded}m away)"
                }
                ServiceStateBus.updateGeofenceEvaluation(
                    inside = false,
                    distanceMeters = distance,
                    breached = true,
                    alertMessage = msg,
                    alertTimeMs = now
                )
                ServiceStateBus.addAdminAudit(msg)
                ServiceStateBus.setLastWebEvent("Geofence Breach: $zone (${distRounded}m)")
                NotificationHelper.showGeofenceAlertNotification(
                    context = app,
                    title = if (settings.useBengaliUi) "জিওফেন্স অ্যালার্ট!" else "Geofence Alert!",
                    text = msg
                )
                onBreachUrgentSync?.invoke()
            } else {
                ServiceStateBus.updateGeofenceEvaluation(
                    inside = false,
                    distanceMeters = distance,
                    breached = true
                )
            }
        } else {
            if (prevInside == false) {
                val zone = settings.geofenceName.ifBlank { "Safe Zone" }
                val msg = if (settings.useBengaliUi) {
                    "ফোন আবার '$zone' এলাকার ভেতরে ফিরেছে (${distance.toInt()}m)"
                } else {
                    "Geofence restored: Device back inside '$zone' (${distance.toInt()}m)"
                }
                ServiceStateBus.addAdminAudit(msg)
                ServiceStateBus.setLastWebEvent(msg)
                NotificationHelper.cancelGeofenceAlertNotification(app)
                NotificationHelper.showGeofenceAlertNotification(
                    context = app,
                    title = if (settings.useBengaliUi) "জিওফেন্স আপডেট: ফিরে এসেছে" else "Geofence Arrival",
                    text = msg
                )
                onBreachUrgentSync?.invoke()
            }
            ServiceStateBus.updateGeofenceEvaluation(
                inside = true,
                distanceMeters = distance,
                breached = false
            )
        }
        lastInsideState = inside
    }

    fun resetTrackingState() {
        lastInsideState = null
        lastAlertSentAt = 0L
    }

    fun distanceBetweenMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, out)
        return out[0].toDouble()
    }
}
