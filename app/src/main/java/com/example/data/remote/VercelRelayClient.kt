package com.example.data.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import com.example.service.AntiTheftSirenManager
import com.example.service.CallRecorderService
import com.example.service.DeviceTelemetryHelper
import com.example.service.DroidLinkDeviceAdminReceiver
import com.example.service.EmiLockManager
import com.example.service.GeofenceMonitor
import com.example.service.NotificationHelper
import com.example.service.RemoteBridgeActivity
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.RemoteSessionWatchdog
import com.example.service.RemoteVolumeManager
import com.example.service.ScreenConsentActivity
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.service.SimChangeMonitor
import com.example.service.StorageFileManager
import com.example.service.WebPortalService
import com.example.webrtc.WebRtcHostManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class VercelRelayClient(
    private val context: Context,
    private val repository: DroidLinkRepository,
    private val webRtcHost: WebRtcHostManager
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("VercelRelayClient", "Unhandled relay coroutine error", err)
        }
    )
    companion object {
        @Volatile
        private var activeInstance: VercelRelayClient? = null

        fun wakeActiveRelay() {
            activeInstance?.wakeNow()
        }
    }

    private var loopJob: Job? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    fun wakeNow() {
        wakeSignal.trySend(Unit)
    }

    fun start() {
        activeInstance = this
        if (loopJob?.isActive == true) {
            wakeNow()
            return
        }
        loopJob = scope.launch {
            while (isActive) {
                repository.ensureDeviceIdentity()
                val settings = repository.getSettings()
                val baseUrl = normalizeOrigin(settings.vercelRelayUrl)
                val email = settings.pairedAccountEmail
                    .ifBlank { settings.loggedInAccountEmail }
                    .trim()
                    .lowercase()
                val pin = settings.pairingPin.trim()
                val deviceId = settings.deviceId.trim()
                val deviceName = settings.deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" }

                if (!baseUrl.startsWith("http") || email.isBlank() || deviceId.isBlank()) {
                    val reason = when {
                        !baseUrl.startsWith("http") -> "Set Vercel Website URL in Connect Account / Settings"
                        email.isBlank() -> "Set paired Gmail in Connect Account"
                        else -> "Initializing device ID..."
                    }
                    ServiceStateBus.updateVercelRelayState(false, baseUrl.ifBlank { null }, reason)
                    withTimeoutOrNull(4000L) { wakeSignal.receive() }
                    continue
                }

                var hadActivity = false
                try {
                    DroidLinkDeviceAdminReceiver.refreshBusStatus(context)
                    DeviceTelemetryHelper.refreshDeviceTelemetry(context, forcePublicIpLookup = false)
                    val state = ServiceStateBus.state.value
                    val (batteryPct, charging) = readBatteryInfo()
                    val payload = JSONObject().apply {
                        put("email", email)
                        put("pairCode", pin)
                        put("deviceId", deviceId)
                        put("deviceName", deviceName)
                        put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                        put("androidVersion", "Android ${Build.VERSION.RELEASE}")
                        val batteryOpt = DeviceTelemetryHelper.readBatteryOptimizationSnapshot(context)
                        put("batteryPercent", batteryPct)
                        put("isCharging", charging)
                        put("batteryUnrestricted", batteryOpt.batteryUnrestricted)
                        put("powerSaveMode", batteryOpt.powerSaveMode)
                        put("ecoBatteryOptimization", settings.ecoBatteryOptimizationEnabled)
                        put("networkTransport", state.networkTransport)
                        put("networkEpoch", state.networkEpoch)
                        put("localIp", state.localIpAddress)
                        put("publicIp", state.publicIp)
                        put("ipCountry", state.publicIpCountry)
                        put("ipCity", state.publicIpCity)
                        put("ipIsp", state.publicIpIsp)
                        if (state.publicIpLat != null) put("ipLat", state.publicIpLat)
                        if (state.publicIpLon != null) put("ipLon", state.publicIpLon)
                        if (state.gpsLat != null) put("gpsLat", state.gpsLat)
                        if (state.gpsLon != null) put("gpsLon", state.gpsLon)
                        if (state.gpsAccuracyMeters != null) put("gpsAccuracy", state.gpsAccuracyMeters.toDouble())
                        put("gpsProvider", state.gpsProvider ?: "")
                        put("gpsUpdatedAt", state.gpsUpdatedAt ?: 0L)
                        put("locationPermission", DeviceTelemetryHelper.hasLocationPermission(context))
                        put("simCards", DeviceTelemetryHelper.simListToJsonArray(state.simCards))
                        put("cameraStreaming", state.isCameraStreaming)
                        put("cameraLens", if (state.cameraLensFacing == 0) "FRONT" else "BACK")
                        put("screenMonitoring", state.isScreenMonitoring)
                        put("screenProjectionArmed", state.isScreenProjectionArmed)
                        put("backgroundCameraArmed", state.isBackgroundCameraArmed)
                        put("backgroundMicArmed", state.isBackgroundMicArmed)
                        val a11yBound = RemoteControlAccessibilityService.isServiceBound()
                        val a11yInSettings = RemoteControlAccessibilityService.isEnabledInSystem(context)
                        ServiceStateBus.setAccessibilityEnabled(a11yBound)
                        put("accessibilityReady", a11yBound)
                        put("accessibilityNeedsRebind", !a11yBound && a11yInSettings)
                        put("remoteControlEnabled", settings.remoteControlEnabled)
                        put("callRecording", state.isCallRecording)
                        put("micActive", state.isMicExchangeActive)
                        put("micMuted", state.isMicMuted)
                        put("speakerphoneOn", state.isSpeakerphoneOn)
                        put("webrtcMicConnected", state.webrtcMicConnected)
                        put("cameraPermission", hasPerm(Manifest.permission.CAMERA))
                        put("micPermission", hasPerm(Manifest.permission.RECORD_AUDIO))
                        put("phonePermission", hasPerm(Manifest.permission.READ_PHONE_STATE))
                        put("lastWebEvent", state.lastWebEvent ?: "")
                        put("deviceAdminActive", state.isDeviceAdminActive)
                        put("deviceOwner", state.isDeviceOwner)
                        put("uninstallBlocked", state.isUninstallBlocked)
                        put("factoryResetBlocked", state.isFactoryResetBlocked)
                        put("antiBypassLocked", state.isAntiBypassLocked)
                        put("lockScreenMessage", state.lockScreenMessage)
                        put("adminAuditLogs", JSONArray(state.adminAuditLogs))
                        put("enterpriseProvisionCmd", DroidLinkDeviceAdminReceiver.enterpriseProvisionCommand(context))
                        EmiLockManager.syncBusFromSettings(settings)
                        val emiBus = ServiceStateBus.state.value
                        put("emiEnabled", settings.emiEnabled)
                        put("emiLocked", settings.emiLocked)
                        put("emiStatus", emiBus.emiStatus)
                        put("emiCustomerName", settings.emiCustomerName)
                        put("emiImei", settings.emiImei)
                        put("emiDueDate", settings.emiDueDate)
                        put("emiDueAmount", settings.emiDueAmount)
                        put("emiPaymentDetails", settings.emiPaymentDetails)
                        put("emiSupportPhone", settings.emiSupportPhone)
                        put("emiLastPaymentAt", settings.emiLastPaymentAt)
                        GeofenceMonitor.syncBusFromSettings(settings)
                        val geoBus = ServiceStateBus.state.value
                        put("geofenceEnabled", settings.geofenceEnabled)
                        put("geofenceConfigured", settings.geofenceConfigured)
                        put("geofenceName", settings.geofenceName)
                        put("geofenceLat", settings.geofenceLat)
                        put("geofenceLon", settings.geofenceLon)
                        put("geofenceRadiusMeters", settings.geofenceRadiusMeters)
                        put("geofenceInside", geoBus.geofenceInside)
                        if (geoBus.geofenceDistanceMeters != null) {
                            put("geofenceDistanceMeters", geoBus.geofenceDistanceMeters)
                        }
                        put("geofenceBreached", geoBus.geofenceBreached)
                        put("geofenceLastAlertAt", geoBus.geofenceLastAlertAt)
                        put("geofenceLastAlertMessage", geoBus.geofenceLastAlertMessage)
                        put("geofenceAlerts", JSONArray(geoBus.geofenceAlerts))
                        val trailArr = JSONArray()
                        geoBus.gpsTrail.forEach { pt ->
                            trailArr.put(
                                JSONObject()
                                    .put("lat", pt.lat)
                                    .put("lon", pt.lon)
                                    .put("ts", pt.ts)
                            )
                        }
                        put("gpsTrail", trailArr)
                        SimChangeMonitor.syncBusFromSettings(context, settings, state.simCards)
                        val simBus = ServiceStateBus.state.value
                        put("simWatchEnabled", settings.simWatchEnabled)
                        put("trustedSimSummary", simBus.trustedSimSummary)
                        put("currentSimSummary", simBus.currentSimSummary)
                        put("simChangeAlertActive", simBus.simChangeAlertActive)
                        put("simChangeLastAlertAt", simBus.simChangeLastAlertAt)
                        put("simChangeLastAlertMessage", simBus.simChangeLastAlertMessage)
                        put("simChangeAlerts", JSONArray(simBus.simChangeAlerts))
                        put("sirenActive", simBus.sirenActive)
                        put("sirenStartedAt", simBus.sirenStartedAt)
                        put("hideMobileNotifications", settings.hideMobileNotifications)
                        val fileFoldersCount = StorageFileManager.refreshBusFileManagerCount(context)
                        put("fileManagerFoldersCount", fileFoldersCount)
                        put("fileManagerReady", fileFoldersCount > 0)
                        val volSnap = RemoteVolumeManager.refreshBusVolume(context)
                        put("masterVolumePercent", volSnap.masterPercent)
                        put("mediaVolumePercent", volSnap.mediaPercent)
                        put("notificationVolumePercent", volSnap.notificationPercent)
                    }

                    val req = Request.Builder()
                        .url("$baseUrl/api/device?action=heartbeat")
                        .header("Authorization", "Bearer $pin")
                        .header("X-DroidLink-Email", email)
                        .header("X-DroidLink-Device-Id", deviceId)
                        .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()

                    CloudHttpClient.executeWithFallback { httpClient ->
                        httpClient.newCall(req).execute().use { resp ->
                            val raw = resp.body?.string().orEmpty()
                            val json = runCatching { JSONObject(raw) }.getOrNull()
                            if (resp.isSuccessful) {
                                ServiceStateBus.updateVercelRelayState(true, baseUrl, "Connected (Live)")
                                json?.optJSONArray("iceServers")?.let { arr ->
                                    webRtcHost.updateExternalIceServers(arr)
                                }
                                val cmds = json?.optJSONArray("commands") ?: JSONArray()
                                if (cmds.length() > 0) {
                                    hadActivity = true
                                    RemoteSessionWatchdog.onCloudViewerActivity()
                                } else if (json?.optBoolean("viewerActive", false) == true ||
                                    json?.optBoolean("websiteActive", false) == true ||
                                    json?.optBoolean("hasActiveViewer", false) == true ||
                                    json?.optInt("activeViewers", 0) ?: 0 > 0
                                ) {
                                    RemoteSessionWatchdog.onCloudViewerActivity()
                                }
                                for (i in 0 until cmds.length()) {
                                    val cmd = cmds.optJSONObject(i) ?: continue
                                    dispatchCommand(baseUrl, email, pin, deviceId, cmd)
                                }
                                val viewerExplicitlyInactive = when {
                                    json == null -> false
                                    json.has("viewerActive") && !json.optBoolean("viewerActive", true) -> true
                                    json.has("websiteActive") && !json.optBoolean("websiteActive", true) -> true
                                    json.has("hasActiveViewer") && !json.optBoolean("hasActiveViewer", true) -> true
                                    json.has("activeViewers") && json.optInt("activeViewers", 1) <= 0 -> true
                                    else -> false
                                }
                                if (viewerExplicitlyInactive && RemoteSessionWatchdog.hasActiveRemoteMedia()) {
                                    RemoteSessionWatchdog.onExplicitDisconnect(
                                        context,
                                        "Website closed — camera & mic stopped automatically"
                                    )
                                }
                            } else {
                                val errMsg = json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                                ServiceStateBus.updateVercelRelayState(false, baseUrl, errMsg)
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (RemoteSessionWatchdog.hasActiveRemoteMedia()) {
                        RemoteSessionWatchdog.markNetworkHandover()
                    }
                    val err = e.localizedMessage?.take(60) ?: "Network error"
                    ServiceStateBus.updateVercelRelayState(false, baseUrl, "Offline: $err")
                }

                val live = ServiceStateBus.state.value
                val ecoThrottle = DeviceTelemetryHelper.shouldThrottleForBattery(
                    context = context,
                    ecoSettingEnabled = settings.ecoBatteryOptimizationEnabled
                )
                val nextDelay = when {
                    hadActivity -> 900L
                    live.isCameraStreaming || live.isScreenMonitoring || live.isMicExchangeActive || live.webrtcControlConnected -> 1500L
                    ecoThrottle -> 9000L
                    else -> 3200L
                }
                withTimeoutOrNull(nextDelay) { wakeSignal.receive() }
            }
        }
    }

    fun stop() {
        if (activeInstance === this) {
            activeInstance = null
        }
        loopJob?.cancel()
        loopJob = null
        ServiceStateBus.updateVercelRelayState(false, null, "Stopped")
    }

    private fun normalizeOrigin(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return trimmed
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return trimmed
        val scheme = uri.scheme ?: return trimmed
        val authority = uri.authority ?: return trimmed
        return "$scheme://$authority"
    }

    private fun dispatchCommand(baseUrl: String, email: String, pin: String, deviceId: String, cmd: JSONObject) {
        when (cmd.optString("type")) {
            "webrtc_offer" -> {
                RemoteSessionWatchdog.onCloudViewerActivity()
                val channel = cmd.optString("channel", "control")
                val sdp = cmd.optString("sdp", "")
                val includeAudio = cmd.optBoolean("audio", false)
                val iceServersJson = cmd.optJSONArray("iceServers")
                if (sdp.isNotBlank()) {
                    scope.launch {
                        runCatching {
                            val answer = webRtcHost.handleOffer(channel, sdp, includeAudio, iceServersJson)
                            postSignal(
                                baseUrl,
                                email,
                                pin,
                                deviceId,
                                JSONObject()
                                    .put("type", "webrtc_answer")
                                    .put("channel", channel)
                                    .put("sessionId", answer.sessionId)
                                    .put("sdp", answer.sdp)
                            )
                            repeat(28) { step ->
                                if (step > 0) {
                                    delay(350L)
                                }
                                val candidates = webRtcHost.drainLocalIceCandidates(answer.sessionId)
                                for (idx in 0 until candidates.length()) {
                                    val c = candidates.getJSONObject(idx)
                                    postSignal(
                                        baseUrl,
                                        email,
                                        pin,
                                        deviceId,
                                        JSONObject()
                                            .put("type", "webrtc_ice")
                                            .put("channel", channel)
                                            .put("sessionId", answer.sessionId)
                                            .put("candidate", c.optString("candidate"))
                                            .put("sdpMid", c.optString("sdpMid"))
                                            .put("sdpMLineIndex", c.optInt("sdpMLineIndex", 0))
                                    )
                                }
                                if (step >= 6 && !webRtcHost.hasActiveSessionFor(channel)) {
                                    return@repeat
                                }
                            }
                        }.onFailure { err ->
                            ServiceStateBus.setLastWebEvent("WebRTC $channel error: ${err.localizedMessage ?: "failed"}")
                        }
                    }
                }
            }

            "webrtc_ice" -> {
                RemoteSessionWatchdog.onCloudViewerActivity()
                val sid = cmd.optString("sessionId", "")
                val cand = cmd.optString("candidate", "")
                val mid = cmd.optString("sdpMid", "")
                val idx = cmd.optInt("sdpMLineIndex", 0)
                if (sid.isNotBlank() && cand.isNotBlank()) {
                    webRtcHost.addRemoteIceCandidate(sid, cand, mid, idx)
                }
            }

            "webrtc_close" -> {
                val ch = cmd.optString("channel", "")
                if (ch.isNotBlank()) {
                    webRtcHost.closeChannel(ch)
                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(context, ch, "", permanent = true)
                } else {
                    RemoteSessionWatchdog.onExplicitDisconnect(
                        context,
                        "Website closed — camera & mic stopped automatically"
                    )
                }
            }

            "viewer_disconnect", "website_closed", "session_disconnect", "viewer_closed" -> {
                RemoteSessionWatchdog.onExplicitDisconnect(
                    context,
                    "Website closed — camera & mic stopped automatically"
                )
                wakeNow()
            }

            "camera_start" -> {
                if (hasPerm(Manifest.permission.CAMERA)) {
                    RemoteBridgeActivity.launchViaBridgeOrDirect(
                        context = context,
                        action = RemoteBridgeActivity.ACTION_CAMERA
                    )
                } else {
                    ServiceStateBus.setLastWebEvent("Camera permission needed on phone")
                }
            }

            "camera_stop" -> RemoteCameraService.stop(context)
            "camera_switch" -> RemoteCameraService.switchLens(context)
            "camera_torch" -> RemoteCameraService.toggleTorch(context)

            "screen_start" -> {
                if (!ServiceStateBus.state.value.isScreenMonitoring) {
                    if (ScreenConsentActivity.launch(context)) {
                        ServiceStateBus.setLastWebEvent("Screen share consent requested")
                    }
                }
            }

            "screen_stop" -> ScreenMonitorService.stop(context)

            "open_accessibility" -> {
                RemoteBridgeActivity.launchViaBridgeOrDirect(
                    context = context,
                    action = RemoteBridgeActivity.ACTION_ACCESSIBILITY
                )
            }

            "open_battery_settings" -> {
                RemoteBridgeActivity.launchViaBridgeOrDirect(
                    context = context,
                    action = RemoteBridgeActivity.ACTION_BATTERY_OPTIMIZATION
                )
            }

            "set_battery_optimization" -> {
                val enabled = cmd.optBoolean("enabled", false)
                scope.launch {
                    repository.setEcoBatteryOptimizationEnabled(enabled)
                    DeviceTelemetryHelper.updateLocationTrackingInterval(context, enabled)
                    ServiceStateBus.setLastWebEvent(
                        if (enabled) "Eco Battery Optimization enabled from Cloud"
                        else "High-performance mode restored from Cloud"
                    )
                    wakeNow()
                }
            }

            "rec_start" -> {
                if (hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    val modeStr = cmd.optString("mode", CallMode.ONLINE_VOIP.name)
                    val mode = runCatching { CallMode.valueOf(modeStr) }.getOrDefault(CallMode.ONLINE_VOIP)
                    RemoteSessionWatchdog.markWebRecordingStarted()
                    RemoteBridgeActivity.launchViaBridgeOrDirect(
                        context = context,
                        action = RemoteBridgeActivity.ACTION_RECORDING,
                        callMode = mode.name
                    )
                } else {
                    ServiceStateBus.setLastWebEvent("Microphone permission needed on phone")
                }
            }

            "rec_stop" -> {
                RemoteSessionWatchdog.clearWebRecordingFlag()
                CallRecorderService.stop(context)
            }

            "mic_start" -> {
                if (hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    RemoteBridgeActivity.launchViaBridgeOrDirect(
                        context = context,
                        action = RemoteBridgeActivity.ACTION_MIC
                    )
                } else {
                    ServiceStateBus.setLastWebEvent("Microphone permission needed on phone")
                }
            }

            "mic_stop" -> RemoteMicService.stop(context)

            "mic_mute" -> {
                if (ServiceStateBus.state.value.isMicExchangeActive) {
                    RemoteMicService.toggleMute(context)
                }
            }

            "mic_speaker" -> {
                if (ServiceStateBus.state.value.isMicExchangeActive) {
                    RemoteMicService.toggleSpeaker(context)
                }
            }

            "mic_volume" -> {
                RemoteVolumeManager.applyVolumeCommand(context, cmd)
                wakeNow()
            }

            "toggle_remote_control" -> {
                val enabled = cmd.optBoolean("enabled", !ServiceStateBus.state.value.isRemoteControlEnabled)
                ServiceStateBus.setRemoteControlEnabled(enabled)
                ServiceStateBus.setLastWebEvent(
                    if (enabled) "DroidLink Remote Control turned ON" else "DroidLink Remote Control turned OFF"
                )
                scope.launch {
                    repository.setRemoteControlEnabled(enabled)
                }
                wakeNow()
            }

            "tap" -> {
                val svc = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc == null) {
                    ServiceStateBus.setLastWebEvent("Enable DroidLink Accessibility Service on device")
                } else {
                    svc.performTap(
                        cmd.optDouble("x", 0.5).toFloat(),
                        cmd.optDouble("y", 0.5).toFloat()
                    )
                }
            }

            "swipe" -> {
                val svc = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc == null) {
                    ServiceStateBus.setLastWebEvent("Enable DroidLink Accessibility Service on device")
                } else {
                    svc.performSwipe(
                        normX1 = cmd.optDouble("x1", 0.5).toFloat(),
                        normY1 = cmd.optDouble("y1", 0.7).toFloat(),
                        normX2 = cmd.optDouble("x2", 0.5).toFloat(),
                        normY2 = cmd.optDouble("y2", 0.3).toFloat(),
                        durationMs = cmd.optLong("duration", 260L)
                    )
                }
            }

            "action" -> {
                val svc = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc == null) {
                    ServiceStateBus.setLastWebEvent("Enable DroidLink Accessibility Service on device")
                } else {
                    svc.performGlobalNav(cmd.optString("action", "HOME"))
                }
            }

            "rename_device" -> {
                val newName = cmd.optString("name", "").trim()
                if (newName.isNotBlank()) {
                    scope.launch {
                        repository.updateDeviceName(newName)
                        ServiceStateBus.setLastWebEvent("Renamed to $newName")
                    }
                }
            }

            "admin_lock" -> {
                if (!DroidLinkDeviceAdminReceiver.lockDeviceNow(context)) {
                    ServiceStateBus.setLastWebEvent("Activate Device Admin on phone to allow remote lock")
                } else {
                    ServiceStateBus.setLastWebEvent("Screen locked from Cloud Admin")
                }
            }

            "admin_activate_prompt" -> {
                RemoteBridgeActivity.launchViaBridgeOrDirect(
                    context = context,
                    action = RemoteBridgeActivity.ACTION_ADMIN
                )
            }

            "admin_uninstall_block" -> {
                val blocked = cmd.optBoolean("blocked", true)
                DroidLinkDeviceAdminReceiver.setUninstallBlocked(context, blocked)
                    .onFailure { err ->
                        ServiceStateBus.setLastWebEvent(err.message ?: "Enterprise Device Owner required")
                    }
            }

            "admin_reset_block" -> {
                val blocked = cmd.optBoolean("blocked", true)
                DroidLinkDeviceAdminReceiver.setFactoryResetBlocked(context, blocked)
                    .onFailure { err ->
                        ServiceStateBus.setLastWebEvent(err.message ?: "Enterprise Device Owner required")
                    }
            }

            "admin_anti_bypass" -> {
                val enabled = cmd.optBoolean("enabled", true)
                DroidLinkDeviceAdminReceiver.setAntiBypassLock(context, enabled)
                    .onSuccess {
                        ServiceStateBus.setLastWebEvent(
                            if (enabled) "Anti-Bypass EMI Lock enabled" else "Anti-Bypass EMI Lock cleared"
                        )
                    }
                    .onFailure { err ->
                        ServiceStateBus.setLastWebEvent(err.message ?: "Enterprise Device Owner required")
                    }
            }

            "admin_lock_notice" -> {
                val notice = cmd.optString("notice", "")
                DroidLinkDeviceAdminReceiver.setLockScreenNotice(context, notice)
                    .onSuccess {
                        ServiceStateBus.setLastWebEvent(
                            if (notice.isBlank()) "Lock screen notice cleared" else "Lock screen notice updated"
                        )
                    }
                    .onFailure { err ->
                        ServiceStateBus.setLastWebEvent(err.message ?: "Enterprise Device Owner required")
                    }
            }

            "admin_stop_all" -> {
                val st = ServiceStateBus.state.value
                if (st.isCallRecording) CallRecorderService.stop(context)
                if (st.isCameraStreaming) RemoteCameraService.stop(context)
                if (st.isScreenMonitoring) ScreenMonitorService.stop(context)
                if (st.isMicExchangeActive) RemoteMicService.stop(context)
                ServiceStateBus.addAdminAudit("Stopped all remote sessions from Cloud Admin")
                ServiceStateBus.setLastWebEvent("All sessions stopped by Cloud Admin")
            }

            "admin_sync_now" -> {
                scope.launch {
                    val count = repository.syncAllPending()
                    ServiceStateBus.addAdminAudit("Cloud Admin synced $count recording(s)")
                    ServiceStateBus.setLastWebEvent("Synced $count recording(s)")
                }
            }

            "admin_restart_host" -> {
                WebPortalService.start(context)
                ServiceStateBus.addAdminAudit("Host service refreshed by Cloud Admin")
                ServiceStateBus.setLastWebEvent("Host service refreshed")
            }

            "refresh_location" -> {
                DeviceTelemetryHelper.refreshDeviceTelemetry(context, forcePublicIpLookup = true)
                ServiceStateBus.setLastWebEvent("Location, SIM & Public IP refreshed")
            }

            "admin_emi_save" -> {
                val enabled = cmd.optBoolean("enabled", true)
                val customerName = cmd.optString("customerName", "").trim()
                val imei = cmd.optString("imei", "").trim()
                val dueDate = cmd.optString("dueDate", "").trim()
                val dueAmount = cmd.optString("dueAmount", "").trim()
                val paymentDetails = cmd.optString("paymentDetails", "").trim()
                val supportPhone = cmd.optString("supportPhone", "").trim()
                if (!enabled || dueDate.isBlank() || EmiLockManager.isValidDueDate(dueDate)) {
                    scope.launch {
                        repository.saveEmiConfig(
                            enabled = enabled,
                            customerName = customerName,
                            imei = imei,
                            dueDate = dueDate,
                            dueAmount = dueAmount,
                            paymentDetails = paymentDetails,
                            supportPhone = supportPhone,
                            status = if (enabled) "ACTIVE" else "INACTIVE",
                            locked = enabled && EmiLockManager.isDueDatePassed(dueDate)
                        )
                        EmiLockManager.evaluateAndEnforce(context)
                        ServiceStateBus.addAdminAudit("EMI contract updated from Cloud Admin")
                        ServiceStateBus.setLastWebEvent("EMI contract saved from Cloud Admin")
                        wakeNow()
                    }
                } else {
                    ServiceStateBus.setLastWebEvent("Invalid EMI due date (use YYYY-MM-DD)")
                }
            }

            "admin_emi_lock" -> {
                scope.launch {
                    EmiLockManager.triggerManualKioskLock(context)
                    wakeNow()
                }
            }

            "admin_emi_paid" -> {
                val nextDueDate = cmd.optString("nextDueDate", "").trim().ifBlank { null }
                scope.launch {
                    EmiLockManager.markPaidAndUnlock(context, nextDueDate)
                    wakeNow()
                }
            }

            "geofence_save" -> {
                val enabled = cmd.optBoolean("enabled", true)
                val name = cmd.optString("name", "Safe Zone").trim().ifBlank { "Safe Zone" }
                val lat = cmd.optDouble("lat", Double.NaN)
                val lon = cmd.optDouble("lon", Double.NaN)
                val radiusMeters = cmd.optInt("radiusMeters", 500).coerceIn(50, 100_000)
                if (!lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    scope.launch {
                        repository.saveGeofenceConfig(
                            enabled = enabled,
                            name = name,
                            lat = lat,
                            lon = lon,
                            radiusMeters = radiusMeters
                        )
                        GeofenceMonitor.resetTrackingState()
                        val updated = repository.getSettings()
                        GeofenceMonitor.syncBusFromSettings(updated)
                        val cur = ServiceStateBus.state.value
                        if (cur.gpsLat != null && cur.gpsLon != null) {
                            GeofenceMonitor.evaluate(context, cur.gpsLat, cur.gpsLon)
                        }
                        ServiceStateBus.addAdminAudit("Geofence '$name' (${radiusMeters}m) updated from Cloud")
                        ServiceStateBus.setLastWebEvent("Geofence '$name' updated from Cloud")
                        wakeNow()
                    }
                }
            }

            "geofence_clear_alerts" -> {
                ServiceStateBus.clearGeofenceAlerts()
                NotificationHelper.cancelGeofenceAlertNotification(context)
                GeofenceMonitor.resetTrackingState()
                ServiceStateBus.setLastWebEvent("Geofence alerts cleared from Cloud")
                wakeNow()
            }

            "admin_siren_start" -> {
                val durationSec = cmd.optInt("durationSec", 120).coerceIn(10, 300)
                AntiTheftSirenManager.startSiren(
                    context = context,
                    reason = "Cloud Website",
                    durationSec = durationSec
                )
                wakeNow()
            }

            "admin_siren_stop" -> {
                AntiTheftSirenManager.stopSiren(context, reason = "Cloud Website")
                wakeNow()
            }

            "admin_sim_watch" -> {
                val enabled = cmd.optBoolean("enabled", true)
                scope.launch {
                    repository.setSimWatchEnabled(enabled)
                    val updated = repository.getSettings()
                    SimChangeMonitor.syncBusFromSettings(context, updated)
                    if (enabled) {
                        SimChangeMonitor.evaluate(context)
                    }
                    ServiceStateBus.addAdminAudit(
                        if (enabled) "SIM Watch enabled from Cloud" else "SIM Watch disabled from Cloud"
                    )
                    ServiceStateBus.setLastWebEvent(
                        if (enabled) "SIM Change Alert Watch enabled" else "SIM Change Alert Watch disabled"
                    )
                    wakeNow()
                }
            }

            "admin_sim_trust" -> {
                scope.launch {
                    SimChangeMonitor.trustCurrentSims(context)
                    wakeNow()
                }
            }

            "admin_sim_clear_alerts" -> {
                SimChangeMonitor.clearAlerts(context)
                wakeNow()
            }

            "admin_hide_notifications" -> {
                val hidden = cmd.optBoolean("hidden", true)
                NotificationHelper.setNotificationsHiddenSync(context, hidden)
                scope.launch {
                    repository.setHideMobileNotifications(hidden)
                    ServiceStateBus.addAdminAudit(
                        if (hidden) "Mobile notifications hidden from Cloud Admin"
                        else "Mobile notifications enabled from Cloud Admin"
                    )
                    ServiceStateBus.setLastWebEvent(
                        if (hidden) "Mobile notifications hidden" else "Mobile notifications enabled"
                    )
                    wakeNow()
                }
            }

            "file_op" -> {
                scope.launch {
                    val result = StorageFileManager.executeRpcCommand(context, cmd)
                    postFileResponse(baseUrl, email, pin, deviceId, result)
                    wakeNow()
                }
            }

            "files_request_grant" -> {
                RemoteBridgeActivity.launchViaBridgeOrDirect(
                    context = context,
                    action = RemoteBridgeActivity.ACTION_FILES
                )
                wakeNow()
            }
        }
    }

    private fun postFileResponse(baseUrl: String, email: String, pin: String, deviceId: String, body: JSONObject) {
        postRelayJsonWithRetry("$baseUrl/api/files?action=respond", email, pin, deviceId, body)
    }

    private fun postSignal(baseUrl: String, email: String, pin: String, deviceId: String, body: JSONObject) {
        postRelayJsonWithRetry("$baseUrl/api/device?action=signal", email, pin, deviceId, body)
    }

    private fun postRelayJsonWithRetry(
        url: String,
        email: String,
        pin: String,
        deviceId: String,
        body: JSONObject
    ) {
        body.put("deviceId", deviceId)
        val rawBody = body.toString()
        repeat(2) { attempt ->
            val delivered = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $pin")
                    .header("X-DroidLink-Email", email)
                    .header("X-DroidLink-Device-Id", deviceId)
                    .post(rawBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                CloudHttpClient.executeWithFallback { httpClient ->
                    httpClient.newCall(req).execute().use { it.isSuccessful }
                }
            }.getOrDefault(false)
            if (delivered) return
            if (attempt == 0) {
                runCatching { Thread.sleep(300L) }
            }
        }
    }

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun readBatteryInfo(): Pair<Int, Boolean> {
        val statusIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }
}
