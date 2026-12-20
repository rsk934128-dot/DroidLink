package com.example.service

import androidx.camera.core.CameraSelector
import com.example.data.model.CallMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

data class GpsTrailPoint(
    val lat: Double,
    val lon: Double,
    val ts: Long
)

data class AdminCommandResult(
    val id: String,
    val command: String,
    val ok: Boolean,
    val source: String,
    val output: String,
    val timestampMs: Long
)

data class LiveSessionState(
    val isPortalRunning: Boolean = false,
    val portalUrl: String? = null,
    val localIpAddress: String = "0.0.0.0",
    val isCameraStreaming: Boolean = false,
    val cameraLensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val isTorchEnabled: Boolean = false,
    val isScreenMonitoring: Boolean = false,
    val isScreenProjectionArmed: Boolean = false,
    val isBackgroundCameraArmed: Boolean = false,
    val isBackgroundMicArmed: Boolean = false,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val isCallRecording: Boolean = false,
    val recordingCallMode: CallMode? = null,
    val recordingElapsedMs: Long = 0L,
    val activeRecordingTitle: String? = null,
    val isAccessibilityEnabled: Boolean = false,
    val isRemoteControlEnabled: Boolean = true,
    val remoteControlCommandCount: Int = 0,
    val lastWebEvent: String? = null,
    val isOnline: Boolean = true,
    val webrtcControlConnected: Boolean = false,
    val webrtcScreenConnected: Boolean = false,
    val webrtcCameraConnected: Boolean = false,
    val webrtcRttMs: Long? = null,
    val webrtcIcePath: String = "Standby",
    val webrtcHasTurn: Boolean = false,
    val vercelConnected: Boolean = false,
    val vercelRelayHost: String? = null,
    val vercelStatusMessage: String? = null,
    val isMicExchangeActive: Boolean = false,
    val isMicMuted: Boolean = false,
    val isSpeakerphoneOn: Boolean = true,
    val webrtcMicConnected: Boolean = false,
    val isAppInForeground: Boolean = false,
    val isDeviceAdminActive: Boolean = false,
    val isDeviceOwner: Boolean = false,
    val isUninstallBlocked: Boolean = false,
    val isFactoryResetBlocked: Boolean = false,
    val isAntiBypassLocked: Boolean = false,
    val lockScreenMessage: String = "",
    val adminAuditLogs: List<String> = emptyList(),
    val simCards: List<SimCardInfo> = emptyList(),
    val publicIp: String = "",
    val publicIpCountry: String = "",
    val publicIpCity: String = "",
    val publicIpIsp: String = "",
    val publicIpLat: Double? = null,
    val publicIpLon: Double? = null,
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val gpsProvider: String? = null,
    val gpsUpdatedAt: Long? = null,
    val emiEnabled: Boolean = false,
    val isEmiLocked: Boolean = false,
    val emiStatus: String = "ACTIVE",
    val emiCustomerName: String = "",
    val emiImei: String = "",
    val emiDueDate: String = "",
    val emiDueAmount: String = "",
    val emiPaymentDetails: String = "",
    val emiSupportPhone: String = "",
    val emiLastPaymentAt: Long = 0L,
    val gpsTrail: List<GpsTrailPoint> = emptyList(),
    val geofenceEnabled: Boolean = false,
    val geofenceConfigured: Boolean = false,
    val geofenceName: String = "Safe Zone",
    val geofenceLat: Double = 0.0,
    val geofenceLon: Double = 0.0,
    val geofenceRadiusMeters: Int = 500,
    val geofenceInside: Boolean = true,
    val geofenceDistanceMeters: Double? = null,
    val geofenceBreached: Boolean = false,
    val geofenceLastAlertAt: Long = 0L,
    val geofenceLastAlertMessage: String = "",
    val geofenceAlerts: List<String> = emptyList(),
    val simWatchEnabled: Boolean = true,
    val trustedSimSummary: String = "",
    val currentSimSummary: String = "",
    val simChangeAlertActive: Boolean = false,
    val simChangeLastAlertAt: Long = 0L,
    val simChangeLastAlertMessage: String = "",
    val simChangeAlerts: List<String> = emptyList(),
    val sirenActive: Boolean = false,
    val sirenStartedAt: Long = 0L,
    val hideMobileNotifications: Boolean = true,
    val fileManagerFoldersCount: Int = 0,
    val masterVolumePercent: Int = 50,
    val mediaVolumePercent: Int = 50,
    val notificationVolumePercent: Int = 50,
    val networkTransport: String = "Unknown",
    val networkEpoch: Long = 0L,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val shizukuServiceBound: Boolean = false,
    val shizukuUid: Int = -1,
    val shizukuVersion: Int = -1,
    val lastAdminCmdResult: AdminCommandResult? = null,
    val adminCmdHistory: List<AdminCommandResult> = emptyList()
)

object ServiceStateBus {
    private val _state = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    @Volatile
    var latestCameraFrame: ByteArray? = null
        private set

    val cameraFrameSeq = AtomicLong(0L)

    @Volatile
    var latestScreenFrame: ByteArray? = null
        private set

    val screenFrameSeq = AtomicLong(0L)

    @Volatile
    var keepAlwaysOnCached: Boolean = true
        private set

    fun setKeepAlwaysOnCached(enabled: Boolean) {
        keepAlwaysOnCached = enabled
    }

    fun updateCameraFrame(bytes: ByteArray) {
        latestCameraFrame = bytes
        cameraFrameSeq.incrementAndGet()
    }

    fun clearCameraFrame() {
        latestCameraFrame = null
    }

    fun updateScreenFrame(bytes: ByteArray) {
        latestScreenFrame = bytes
        screenFrameSeq.incrementAndGet()
    }

    fun clearScreenFrame() {
        latestScreenFrame = null
    }

    fun updatePortalState(running: Boolean, url: String?, ip: String) {
        _state.update {
            it.copy(
                isPortalRunning = running,
                portalUrl = url,
                localIpAddress = ip
            )
        }
    }

    fun updateCameraState(streaming: Boolean, lensFacing: Int? = null, torch: Boolean? = null) {
        _state.update {
            it.copy(
                isCameraStreaming = streaming,
                cameraLensFacing = lensFacing ?: it.cameraLensFacing,
                isTorchEnabled = torch ?: if (!streaming) false else it.isTorchEnabled
            )
        }
    }

    fun updateScreenMonitorState(active: Boolean, width: Int = 0, height: Int = 0) {
        _state.update {
            it.copy(
                isScreenMonitoring = active,
                screenWidth = if (active) width else 0,
                screenHeight = if (active) height else 0
            )
        }
    }

    fun setScreenProjectionArmed(armed: Boolean) {
        _state.update { it.copy(isScreenProjectionArmed = armed) }
    }

    fun updateBackgroundMediaCapabilities(cameraArmed: Boolean, micArmed: Boolean) {
        _state.update {
            it.copy(
                isBackgroundCameraArmed = cameraArmed,
                isBackgroundMicArmed = micArmed
            )
        }
    }

    fun updateCallRecordingState(
        recording: Boolean,
        mode: CallMode? = null,
        elapsedMs: Long = 0L,
        title: String? = null
    ) {
        _state.update {
            it.copy(
                isCallRecording = recording,
                recordingCallMode = mode,
                recordingElapsedMs = elapsedMs,
                activeRecordingTitle = title
            )
        }
    }

    fun setAccessibilityEnabled(enabled: Boolean) {
        _state.update { it.copy(isAccessibilityEnabled = enabled) }
    }

    fun setRemoteControlEnabled(enabled: Boolean) {
        _state.update { it.copy(isRemoteControlEnabled = enabled) }
    }

    fun recordRemoteCommand(description: String) {
        _state.update {
            it.copy(
                remoteControlCommandCount = it.remoteControlCommandCount + 1,
                lastWebEvent = description
            )
        }
    }

    fun setLastWebEvent(event: String?) {
        _state.update { it.copy(lastWebEvent = event) }
    }

    fun setOnlineState(online: Boolean) {
        _state.update { it.copy(isOnline = online) }
    }

    fun updateNetworkStatus(online: Boolean, transport: String, bumpEpoch: Boolean = false) {
        _state.update { cur ->
            val transportChanged = transport.isNotBlank() &&
                !transport.equals("Unknown", ignoreCase = true) &&
                cur.networkTransport != transport
            val shouldBump = bumpEpoch || (transportChanged && cur.networkEpoch > 0L)
            cur.copy(
                isOnline = online,
                networkTransport = transport.ifBlank { cur.networkTransport },
                networkEpoch = if (shouldBump) cur.networkEpoch + 1L else cur.networkEpoch
            )
        }
    }

    fun updateWebRtcChannelState(channel: String, connected: Boolean) {
        _state.update {
            when (channel) {
                "control" -> it.copy(webrtcControlConnected = connected)
                "screen" -> it.copy(webrtcScreenConnected = connected)
                "camera" -> it.copy(webrtcCameraConnected = connected)
                "mic" -> it.copy(webrtcMicConnected = connected)
                else -> it
            }
        }
    }

    fun updateWebRtcRtt(rttMs: Long?) {
        _state.update { it.copy(webrtcRttMs = rttMs) }
    }

    fun updateWebRtcDiagnostics(icePath: String? = null, hasTurn: Boolean? = null) {
        _state.update {
            it.copy(
                webrtcIcePath = icePath?.takeIf { p -> p.isNotBlank() } ?: it.webrtcIcePath,
                webrtcHasTurn = hasTurn ?: it.webrtcHasTurn
            )
        }
    }

    fun updateVercelRelayState(connected: Boolean, host: String?, statusMessage: String? = null) {
        _state.update {
            it.copy(
                vercelConnected = connected,
                vercelRelayHost = host,
                vercelStatusMessage = statusMessage
            )
        }
    }

    fun updateMicExchangeState(active: Boolean, muted: Boolean? = null, speakerOn: Boolean? = null) {
        _state.update {
            it.copy(
                isMicExchangeActive = active,
                isMicMuted = muted ?: if (!active) false else it.isMicMuted,
                isSpeakerphoneOn = speakerOn ?: it.isSpeakerphoneOn
            )
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        _state.update { it.copy(isAppInForeground = inForeground) }
    }

    fun updateAdminStatus(
        deviceAdminActive: Boolean,
        deviceOwner: Boolean,
        uninstallBlocked: Boolean,
        factoryResetBlocked: Boolean,
        antiBypassLocked: Boolean = false,
        lockScreenMessage: String = ""
    ) {
        _state.update {
            it.copy(
                isDeviceAdminActive = deviceAdminActive,
                isDeviceOwner = deviceOwner,
                isUninstallBlocked = uninstallBlocked,
                isFactoryResetBlocked = factoryResetBlocked,
                isAntiBypassLocked = antiBypassLocked,
                lockScreenMessage = lockScreenMessage
            )
        }
    }

    fun addAdminAudit(entry: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        val line = "$stamp • $entry"
        _state.update {
            it.copy(adminAuditLogs = (listOf(line) + it.adminAuditLogs).take(30))
        }
    }

    fun clearAdminAudits() {
        _state.update { it.copy(adminAuditLogs = emptyList()) }
    }

    fun recordAdminCmdResult(result: AdminCommandResult) {
        _state.update { st ->
            st.copy(
                lastAdminCmdResult = result,
                adminCmdHistory = (listOf(result) + st.adminCmdHistory).take(20)
            )
        }
    }

    fun clearAdminCmdHistory() {
        _state.update {
            it.copy(
                lastAdminCmdResult = null,
                adminCmdHistory = emptyList()
            )
        }
    }

    fun updateSimAndLocation(
        localIp: String,
        simCards: List<SimCardInfo>,
        gpsLat: Double?,
        gpsLon: Double?,
        gpsAccuracyMeters: Float?,
        gpsProvider: String?,
        gpsUpdatedAt: Long?
    ) {
        _state.update {
            it.copy(
                localIpAddress = localIp.ifBlank { it.localIpAddress },
                simCards = simCards,
                gpsLat = gpsLat ?: it.gpsLat,
                gpsLon = gpsLon ?: it.gpsLon,
                gpsAccuracyMeters = gpsAccuracyMeters ?: it.gpsAccuracyMeters,
                gpsProvider = gpsProvider ?: it.gpsProvider,
                gpsUpdatedAt = gpsUpdatedAt ?: it.gpsUpdatedAt
            )
        }
    }

    fun updatePublicIpGeo(geo: IpLookupResult) {
        _state.update {
            it.copy(
                publicIp = geo.ip.ifBlank { it.publicIp },
                publicIpCountry = geo.country.ifBlank { it.publicIpCountry },
                publicIpCity = listOf(geo.city, geo.region).filter { p -> p.isNotBlank() }.joinToString(", ")
                    .ifBlank { it.publicIpCity },
                publicIpIsp = geo.isp.ifBlank { geo.org }.ifBlank { it.publicIpIsp },
                publicIpLat = geo.latitude ?: it.publicIpLat,
                publicIpLon = geo.longitude ?: it.publicIpLon
            )
        }
    }

    fun updateEmiState(
        enabled: Boolean,
        locked: Boolean,
        status: String,
        customerName: String,
        imei: String,
        dueDate: String,
        dueAmount: String,
        paymentDetails: String,
        supportPhone: String,
        lastPaymentAt: Long
    ) {
        _state.update {
            it.copy(
                emiEnabled = enabled,
                isEmiLocked = locked,
                emiStatus = status,
                emiCustomerName = customerName,
                emiImei = imei,
                emiDueDate = dueDate,
                emiDueAmount = dueAmount,
                emiPaymentDetails = paymentDetails,
                emiSupportPhone = supportPhone,
                emiLastPaymentAt = lastPaymentAt
            )
        }
    }

    fun appendGpsTrailPoint(lat: Double, lon: Double, ts: Long) {
        _state.update { st ->
            val last = st.gpsTrail.lastOrNull()
            val shouldAdd = if (last == null) {
                true
            } else {
                val res = FloatArray(1)
                android.location.Location.distanceBetween(last.lat, last.lon, lat, lon, res)
                res[0] >= 12f || (ts - last.ts) >= 20_000L
            }
            if (!shouldAdd) st
            else st.copy(gpsTrail = (st.gpsTrail + GpsTrailPoint(lat, lon, ts)).takeLast(40))
        }
    }

    fun updateGeofenceConfig(
        enabled: Boolean,
        configured: Boolean,
        name: String,
        lat: Double,
        lon: Double,
        radiusMeters: Int
    ) {
        _state.update {
            it.copy(
                geofenceEnabled = enabled,
                geofenceConfigured = configured,
                geofenceName = name,
                geofenceLat = lat,
                geofenceLon = lon,
                geofenceRadiusMeters = radiusMeters,
                geofenceBreached = if (!enabled) false else it.geofenceBreached,
                geofenceInside = if (!enabled) true else it.geofenceInside
            )
        }
    }

    fun updateGeofenceEvaluation(
        inside: Boolean,
        distanceMeters: Double?,
        breached: Boolean,
        alertMessage: String? = null,
        alertTimeMs: Long? = null
    ) {
        _state.update { st ->
            val updatedAlerts = if (!alertMessage.isNullOrBlank()) {
                val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                    .format(java.util.Date(alertTimeMs ?: System.currentTimeMillis()))
                (listOf("$stamp • $alertMessage") + st.geofenceAlerts).take(25)
            } else {
                st.geofenceAlerts
            }
            st.copy(
                geofenceInside = inside,
                geofenceDistanceMeters = distanceMeters,
                geofenceBreached = breached,
                geofenceLastAlertAt = alertTimeMs ?: st.geofenceLastAlertAt,
                geofenceLastAlertMessage = alertMessage ?: st.geofenceLastAlertMessage,
                geofenceAlerts = updatedAlerts
            )
        }
    }

    fun clearGeofenceAlerts() {
        _state.update {
            it.copy(
                geofenceBreached = false,
                geofenceLastAlertMessage = "",
                geofenceAlerts = emptyList()
            )
        }
    }

    fun updateSimWatchState(
        enabled: Boolean,
        trustedSummary: String,
        currentSummary: String
    ) {
        _state.update {
            it.copy(
                simWatchEnabled = enabled,
                trustedSimSummary = trustedSummary,
                currentSimSummary = currentSummary.ifBlank { it.currentSimSummary }
            )
        }
    }

    fun recordSimChangeAlert(
        message: String,
        alertTimeMs: Long,
        currentSummary: String
    ) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date(alertTimeMs))
        _state.update { st ->
            st.copy(
                currentSimSummary = currentSummary,
                simChangeAlertActive = true,
                simChangeLastAlertAt = alertTimeMs,
                simChangeLastAlertMessage = message,
                simChangeAlerts = (listOf("$stamp • $message") + st.simChangeAlerts).take(25)
            )
        }
    }

    fun clearSimChangeAlerts(newTrustedSummary: String? = null) {
        _state.update { st ->
            st.copy(
                trustedSimSummary = newTrustedSummary ?: st.trustedSimSummary,
                simChangeAlertActive = false,
                simChangeLastAlertMessage = "",
                simChangeAlerts = emptyList()
            )
        }
    }

    fun updateSirenState(active: Boolean, startedAt: Long = 0L) {
        _state.update {
            it.copy(
                sirenActive = active,
                sirenStartedAt = if (active) startedAt else 0L
            )
        }
    }

    fun setHideMobileNotifications(hidden: Boolean) {
        _state.update { it.copy(hideMobileNotifications = hidden) }
    }

    fun updateFileManagerFoldersCount(count: Int) {
        _state.update { it.copy(fileManagerFoldersCount = count) }
    }

    fun updateVolumeState(masterPercent: Int, mediaPercent: Int, notificationPercent: Int) {
        _state.update {
            it.copy(
                masterVolumePercent = masterPercent.coerceIn(0, 100),
                mediaVolumePercent = mediaPercent.coerceIn(0, 100),
                notificationVolumePercent = notificationPercent.coerceIn(0, 100)
            )
        }
    }

    fun updateShizukuStatus(
        installed: Boolean,
        running: Boolean,
        granted: Boolean,
        serviceBound: Boolean,
        uid: Int,
        version: Int
    ) {
        _state.update {
            it.copy(
                shizukuInstalled = installed,
                shizukuRunning = running,
                shizukuGranted = granted,
                shizukuServiceBound = serviceBound,
                shizukuUid = uid,
                shizukuVersion = version
            )
        }
    }
}
