package com.example.data.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import com.example.service.AntiTheftSirenManager
import com.example.service.BatteryHistoryTracker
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
    private data class CycleOutcome(
        val credentialsReady: Boolean,
        val hadActivity: Boolean,
        val ecoThrottle: Boolean,
        val success: Boolean
    )

    companion object {
        @Volatile
        private var activeInstance: VercelRelayClient? = null

        @Volatile
        private var pendingMacrosPush: Boolean = false

        @Volatile
        private var pendingSchedulesPush: Boolean = false

        fun wakeActiveRelay() {
            activeInstance?.wakeNow()
        }

        fun requestMacrosPush() {
            pendingMacrosPush = true
            activeInstance?.wakeNow()
        }

        fun requestSchedulesPush() {
            pendingSchedulesPush = true
            activeInstance?.wakeNow()
        }

        internal fun computeNextHeartbeatDelayMs(
            negotiating: Boolean,
            hadActivity: Boolean,
            mediaOrControlActive: Boolean,
            ecoThrottle: Boolean,
            consecutiveFailures: Int
        ): Long = when {
            negotiating -> 450L
            hadActivity -> 750L
            consecutiveFailures > 0 -> {
                val shift = (consecutiveFailures - 1).coerceIn(0, 2)
                (2000L shl shift).coerceAtMost(8000L)
            }
            mediaOrControlActive -> 1400L
            ecoThrottle -> 6000L
            else -> 2400L
        }

        suspend fun performSingleMaintenanceSync(
            context: Context,
            repository: DroidLinkRepository,
            webRtcHost: WebRtcHostManager
        ): Boolean {
            val active = activeInstance
            if (active != null && active.loopJob?.isActive == true) {
                active.wakeNow()
                return true
            }
            val appCtx = context.applicationContext
            val client = VercelRelayClient(appCtx, repository, webRtcHost)
            return runCatching {
                client.executeSingleCycle(forceBatteryHistory = true, inlineAutoSync = true).success
            }.getOrDefault(false)
        }
    }

    private var loopJob: Job? = null
    private var camRelayJob: Job? = null
    private var screenRelayJob: Job? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var latestProof: String = ""

    @Volatile
    private var lastBatteryHistorySyncMs: Long = 0L

    @Volatile
    private var wasRelayOnline: Boolean = false

    @Volatile
    private var lastAutoSyncAttemptMs: Long = 0L

    @Volatile
    private var consecutiveSyncFailures: Int = 0

    @Volatile
    private var activeNegotiationUntilMs: Long = 0L

    @Volatile
    private var consecutiveHeartbeatFailures: Int = 0

    @Volatile
    private var screenFallbackActiveUntilMs: Long = 0L

    private fun markNegotiationActive(durationMs: Long = 18_000L) {
        val target = System.currentTimeMillis() + durationMs
        if (target > activeNegotiationUntilMs) {
            activeNegotiationUntilMs = target
        }
        wakeNow()
    }

    fun wakeNow() {
        consecutiveHeartbeatFailures = 0
        wakeSignal.trySend(Unit)
    }

    fun start() {
        activeInstance = this
        ensureCameraFrameRelayLoop()
        ensureScreenFrameRelayLoop()
        if (loopJob?.isActive == true) {
            wakeNow()
            return
        }
        loopJob = scope.launch {
            while (isActive) {
                val outcome = executeSingleCycle(forceBatteryHistory = false, inlineAutoSync = false)
                if (!outcome.credentialsReady) {
                    withTimeoutOrNull(4000L) { wakeSignal.receive() }
                    continue
                }
                if (outcome.success) {
                    consecutiveHeartbeatFailures = 0
                } else {
                    consecutiveHeartbeatFailures = (consecutiveHeartbeatFailures + 1).coerceAtMost(5)
                }
                val live = ServiceStateBus.state.value
                val negotiating = System.currentTimeMillis() < activeNegotiationUntilMs || webRtcHost.hasConnectingSession()
                val mediaOrControlActive = live.isCameraStreaming ||
                    live.isScreenMonitoring ||
                    live.isMicExchangeActive ||
                    live.webrtcControlConnected ||
                    System.currentTimeMillis() < screenFallbackActiveUntilMs
                val nextDelay = computeNextHeartbeatDelayMs(
                    negotiating = negotiating,
                    hadActivity = outcome.hadActivity,
                    mediaOrControlActive = mediaOrControlActive,
                    ecoThrottle = outcome.ecoThrottle,
                    consecutiveFailures = consecutiveHeartbeatFailures
                )
                withTimeoutOrNull(nextDelay) { wakeSignal.receive() }
            }
        }
    }

    private suspend fun executeSingleCycle(
        forceBatteryHistory: Boolean,
        inlineAutoSync: Boolean
    ): CycleOutcome {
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
        val accountProof = settings.cloudAccountProof.trim()
        latestProof = accountProof
        webRtcHost.setCustomTurnConfig(
            urls = settings.customTurnUrls,
            username = settings.customTurnUsername,
            credential = settings.customTurnCredential,
            forceRelay = settings.forceTurnRelay
        )

        if (!baseUrl.startsWith("http") || email.isBlank() || deviceId.isBlank()) {
            val reason = when {
                !baseUrl.startsWith("http") -> "Set Vercel Website URL in Connect Account / Settings"
                email.isBlank() -> "Set paired Gmail in Connect Account"
                else -> "Initializing device ID..."
            }
            ServiceStateBus.updateVercelRelayState(false, baseUrl.ifBlank { null }, reason)
            return CycleOutcome(credentialsReady = false, hadActivity = false, ecoThrottle = false, success = false)
        }

        var hadActivity = false
        var success = false
        try {
            runCatching { DroidLinkDeviceAdminReceiver.refreshBusStatus(context) }
            runCatching {
                DeviceTelemetryHelper.refreshDeviceTelemetry(
                    context = context,
                    forcePublicIpLookup = false,
                    allowBlockingNetworkLookup = false
                )
            }
            val state = ServiceStateBus.state.value
            val (batteryPct, charging) = runCatching { readBatteryInfo() }.getOrDefault(100 to false)
            val payload = JSONObject().apply {
                put("email", email)
                put("pairCode", pin)
                put("deviceId", deviceId)
                put("deviceName", deviceName)
                put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("androidVersion", "Android ${Build.VERSION.RELEASE}")
                val batteryOpt = runCatching { DeviceTelemetryHelper.readBatteryOptimizationSnapshot(context) }
                    .getOrDefault(com.example.service.BatteryOptimizationSnapshot(batteryUnrestricted = true, powerSaveMode = false))
                put("batteryPercent", batteryPct)
                put("isCharging", charging)
                val nowMs = System.currentTimeMillis()
                if (forceBatteryHistory || lastBatteryHistorySyncMs == 0L || nowMs - lastBatteryHistorySyncMs >= 120_000L) {
                    lastBatteryHistorySyncMs = nowMs
                    val bhArr = runCatching { BatteryHistoryTracker.toJsonArray(context, maxPoints = 288, nowMs = nowMs) }
                        .getOrDefault(JSONArray())
                    put("batteryHistory", bhArr)
                }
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
                put("autoRecordPhoneCalls", settings.autoRecordPhoneCalls)
                put("autoUploadAfterCall", settings.autoUploadAfterCall)
                val pendingRows = runCatching { repository.getUnsyncedRecordingsForStatus() }.getOrDefault(emptyList())
                put("pendingRecordingsCount", pendingRows.size)
                val pendingArr = JSONArray()
                pendingRows.take(10).forEach { rec ->
                    pendingArr.put(
                        JSONObject()
                            .put("id", rec.id)
                            .put("title", rec.title)
                            .put("phoneNumber", rec.phoneNumber)
                            .put("callMode", rec.callMode)
                            .put("durationMs", rec.durationMs)
                            .put("fileSizeBytes", rec.fileSizeBytes)
                            .put("createdAt", rec.createdAt)
                            .put("syncStatus", rec.syncStatus)
                            .put("errorMessage", rec.errorMessage ?: "")
                    )
                }
                put("pendingRecordings", pendingArr)
                put("micActive", state.isMicExchangeActive)
                put("micMuted", state.isMicMuted)
                put("speakerphoneOn", state.isSpeakerphoneOn)
                put("webrtcControlConnected", state.webrtcControlConnected)
                put("webrtcScreenConnected", state.webrtcScreenConnected)
                put("webrtcCameraConnected", state.webrtcCameraConnected)
                put("webrtcMicConnected", state.webrtcMicConnected)
                put("webrtcIcePath", state.webrtcIcePath)
                put("webrtcHasTurn", state.webrtcHasTurn)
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
                state.lastAdminCmdResult?.let { res ->
                    put(
                        "lastAdminCmdResult",
                        JSONObject().apply {
                            put("id", res.id)
                            put("command", res.command)
                            put("ok", res.ok)
                            put("source", res.source)
                            put("output", res.output)
                            put("timestampMs", res.timestampMs)
                        }
                    )
                }
                val cmdHistArr = JSONArray()
                state.adminCmdHistory.take(8).forEach { res ->
                    cmdHistArr.put(
                        JSONObject().apply {
                            put("id", res.id)
                            put("command", res.command)
                            put("ok", res.ok)
                            put("source", res.source)
                            put("output", res.output)
                            put("timestampMs", res.timestampMs)
                        }
                    )
                }
                put("adminCmdHistory", cmdHistArr)
                val localMacros = com.example.service.AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                put("adminMacros", com.example.service.AdminMacroStore.toJsonArray(localMacros))
                if (pendingMacrosPush) {
                    put("pushAdminMacros", true)
                }
                val localSchedules = com.example.service.MacroScheduleStore.parseFromJson(settings.macroSchedulesJson)
                put("macroSchedules", com.example.service.MacroScheduleStore.toJsonArray(localSchedules))
                if (pendingSchedulesPush) {
                    put("pushMacroSchedules", true)
                }
                val shizuku = com.example.shizuku.ShizukuManager.refreshStatus(context)
                put("shizukuInstalled", shizuku.installed)
                put("shizukuRunning", shizuku.running)
                put("shizukuGranted", shizuku.granted)
                put("shizukuServiceBound", shizuku.serviceBound)
                put("shizukuUid", shizuku.uid)
                put("shizukuVersion", shizuku.version)
                put("shizukuMode", shizuku.modeLabel)
                put("enterpriseProvisionCmd", runCatching { DroidLinkDeviceAdminReceiver.enterpriseProvisionCommand(context) }.getOrDefault(""))
                runCatching { EmiLockManager.syncBusFromSettings(settings) }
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
                runCatching { GeofenceMonitor.syncBusFromSettings(settings) }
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
                runCatching { SimChangeMonitor.syncBusFromSettings(context, settings, state.simCards) }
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
                val fileFoldersCount = runCatching { StorageFileManager.refreshBusFileManagerCount(context) }.getOrDefault(0)
                put("fileManagerFoldersCount", fileFoldersCount)
                put("fileManagerReady", fileFoldersCount > 0)
                val volSnap = runCatching { RemoteVolumeManager.refreshBusVolume(context) }.getOrNull()
                put("masterVolumePercent", volSnap?.masterPercent ?: state.masterVolumePercent)
                put("mediaVolumePercent", volSnap?.mediaPercent ?: state.mediaVolumePercent)
                put("notificationVolumePercent", volSnap?.notificationPercent ?: state.notificationVolumePercent)
            }

            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/device?action=heartbeat")
                .header("Authorization", "Bearer $pin")
                .header("X-DroidLink-Email", email)
                .header("X-DroidLink-Device-Id", deviceId)
            if (accountProof.isNotBlank()) {
                reqBuilder.header("X-DroidLink-Account-Proof", accountProof)
            }
            val req = reqBuilder
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            CloudHttpClient.executeWithFallback { httpClient ->
                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (resp.isSuccessful) {
                        success = true
                        val storageMode = json?.optString("storageMode").orEmpty()
                        val relayStatus = if (storageMode.isNotBlank() && storageMode != "vercel-kv" && storageMode != "postgres") {
                            "Connected (Relay OK — Website needs Postgres or Vercel KV: $storageMode)"
                        } else {
                            "Connected (Live)"
                        }
                        ServiceStateBus.updateVercelRelayState(true, baseUrl, relayStatus)
                        json?.optJSONArray("iceServers")?.let { arr ->
                            webRtcHost.updateExternalIceServers(arr)
                        }
                        if (json != null && json.has("forceTurnRelay")) {
                            webRtcHost.setCloudForceTurnRelay(json.optBoolean("forceTurnRelay", false))
                        }
                        if (payload.optBoolean("pushAdminMacros", false)) {
                            pendingMacrosPush = false
                        } else {
                            val cloudMacrosArr = json?.optJSONArray("adminMacros")
                            if (cloudMacrosArr != null && cloudMacrosArr.length() > 0) {
                                val sanitizedCloud = com.example.service.AdminMacroStore.parseFromJson(cloudMacrosArr.toString())
                                val cloudJson = com.example.service.AdminMacroStore.toJsonString(sanitizedCloud)
                                if (cloudJson != settings.adminMacrosJson) {
                                    repository.saveAdminMacrosJson(cloudJson)
                                }
                            }
                        }
                        if (payload.optBoolean("pushMacroSchedules", false)) {
                            pendingSchedulesPush = false
                        } else {
                            val cloudSchArr = json?.optJSONArray("macroSchedules")
                            if (cloudSchArr != null) {
                                val sanitizedSch = com.example.service.MacroScheduleStore.parseFromJson(cloudSchArr.toString())
                                val cloudSchJson = com.example.service.MacroScheduleStore.toJsonString(sanitizedSch)
                                if (cloudSchJson != settings.macroSchedulesJson &&
                                    !(cloudSchArr.length() == 0 && settings.macroSchedulesJson.isBlank())
                                ) {
                                    repository.saveMacroSchedulesJson(cloudSchJson)
                                }
                            }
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
                        val nowMs = System.currentTimeMillis()
                        val pendingCount = payload.optInt("pendingRecordingsCount", 0)
                        val justReconnected = !wasRelayOnline
                        wasRelayOnline = true
                        if (settings.autoUploadAfterCall && pendingCount > 0) {
                            if (inlineAutoSync) {
                                val synced = runCatching { repository.syncAllPending() }.getOrDefault(0)
                                if (synced > 0) {
                                    ServiceStateBus.setLastWebEvent("Synced $synced offline call recording(s) to website")
                                }
                            } else {
                                val shift = consecutiveSyncFailures.coerceIn(0, 3)
                                val cooldownMs = if (justReconnected) 0L else (12_000L shl shift).coerceAtMost(60_000L)
                                if (nowMs - lastAutoSyncAttemptMs >= cooldownMs) {
                                    lastAutoSyncAttemptMs = nowMs
                                    scope.launch {
                                        val synced = runCatching { repository.syncAllPending() }.getOrDefault(0)
                                        if (synced > 0) {
                                            consecutiveSyncFailures = 0
                                            ServiceStateBus.setLastWebEvent("Synced $synced offline call recording(s) to website")
                                            wakeNow()
                                        } else {
                                            val stillPending = runCatching {
                                                repository.getUnsyncedRecordingsForStatus().isNotEmpty()
                                            }.getOrDefault(false)
                                            if (stillPending) {
                                                consecutiveSyncFailures = (consecutiveSyncFailures + 1).coerceAtMost(4)
                                            } else {
                                                consecutiveSyncFailures = 0
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (pendingCount == 0) {
                            consecutiveSyncFailures = 0
                        }
                    } else {
                        wasRelayOnline = false
                        val errorCode = json?.optString("errorCode").orEmpty()
                        val errMsg = when (errorCode) {
                            "PIN_MISMATCH" -> "PIN mismatch — match 6-digit PIN from Website"
                            "ACCOUNT_NOT_FOUND" -> "Account not registered on Website — open Website & register/login"
                            else -> json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                        }
                        ServiceStateBus.updateVercelRelayState(false, baseUrl, errMsg)
                    }
                }
            }
        } catch (e: Exception) {
            wasRelayOnline = false
            if (RemoteSessionWatchdog.hasActiveRemoteMedia()) {
                RemoteSessionWatchdog.markNetworkHandover()
            }
            val err = e.localizedMessage?.take(60) ?: "Network error"
            ServiceStateBus.updateVercelRelayState(false, baseUrl, "Offline: $err")
        }

        val ecoThrottle = DeviceTelemetryHelper.shouldThrottleForBattery(
            context = context,
            ecoSettingEnabled = settings.ecoBatteryOptimizationEnabled
        )
        return CycleOutcome(
            credentialsReady = true,
            hadActivity = hadActivity,
            ecoThrottle = ecoThrottle,
            success = success
        )
    }

    fun stop() {
        if (activeInstance === this) {
            activeInstance = null
        }
        camRelayJob?.cancel()
        camRelayJob = null
        screenRelayJob?.cancel()
        screenRelayJob = null
        loopJob?.cancel()
        loopJob = null
        ServiceStateBus.updateVercelRelayState(false, null, "Stopped")
    }

    private fun ensureCameraFrameRelayLoop() {
        if (camRelayJob?.isActive == true) return
        camRelayJob = scope.launch {
            var lastSentSeq = -1L
            while (isActive) {
                val st = ServiceStateBus.state.value
                if (!st.isCameraStreaming || st.webrtcCameraConnected) {
                    if (!st.isCameraStreaming) lastSentSeq = -1L
                    delay(900L)
                    continue
                }
                val settings = runCatching { repository.getSettings() }.getOrNull()
                val baseUrl = normalizeOrigin(settings?.vercelRelayUrl.orEmpty())
                val email = (settings?.pairedAccountEmail?.ifBlank { settings.loggedInAccountEmail } ?: "")
                    .trim()
                    .lowercase()
                val pin = settings?.pairingPin?.trim().orEmpty()
                val deviceId = settings?.deviceId?.trim().orEmpty()
                val proof = settings?.cloudAccountProof?.trim().orEmpty()
                if (proof.isNotBlank()) latestProof = proof

                val seq = ServiceStateBus.cameraFrameSeq.get()
                val frameBytes = ServiceStateBus.latestCameraFrame
                if (baseUrl.startsWith("http") &&
                    email.isNotBlank() &&
                    deviceId.isNotBlank() &&
                    frameBytes != null &&
                    frameBytes.isNotEmpty() &&
                    seq != lastSentSeq
                ) {
                    val compactJpeg = compressFrameForCloudRelay(frameBytes)
                    if (compactJpeg != null && compactJpeg.isNotEmpty()) {
                        val b64 = Base64.encodeToString(compactJpeg, Base64.NO_WRAP)
                        if (b64.length <= 200_000) {
                            val bodyJson = JSONObject()
                                .put("deviceId", deviceId)
                                .put("lens", if (st.cameraLensFacing == 0) "FRONT" else "BACK")
                                .put("ts", System.currentTimeMillis())
                                .put("frameBase64", b64)
                            val reqBuilder = Request.Builder()
                                .url("$baseUrl/api/device?action=camframe")
                                .header("Authorization", "Bearer $pin")
                                .header("X-DroidLink-Email", email)
                                .header("X-DroidLink-Device-Id", deviceId)
                            if (proof.isNotBlank()) {
                                reqBuilder.header("X-DroidLink-Account-Proof", proof)
                            }
                            val req = reqBuilder
                                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                                .build()
                            val ok = runCatching {
                                CloudHttpClient.executeWithFallback { httpClient ->
                                    httpClient.newCall(req).execute().use { it.isSuccessful }
                                }
                            }.getOrDefault(false)
                            if (ok) {
                                lastSentSeq = seq
                            }
                        }
                    }
                }
                delay(320L)
            }
        }
    }

    private fun compressFrameForCloudRelay(rawJpeg: ByteArray): ByteArray? {
        if (rawJpeg.size <= 38_000) return rawJpeg
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return@runCatching rawJpeg
            val maxW = 480
            val scaled = if (bmp.width > maxW) {
                val targetH = ((bmp.height.toFloat() / bmp.width.toFloat()) * maxW).toInt().coerceAtLeast(160)
                Bitmap.createScaledBitmap(bmp, maxW, targetH, true).also {
                    if (it !== bmp) bmp.recycle()
                }
            } else {
                bmp
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 55, out)
            scaled.recycle()
            out.toByteArray()
        }.getOrDefault(rawJpeg)
    }

    private fun ensureScreenFrameRelayLoop() {
        if (screenRelayJob?.isActive == true) return
        screenRelayJob = scope.launch {
            var lastSentSeq = -1L
            var lastShizukuShotMs = 0L
            while (isActive) {
                val st = ServiceStateBus.state.value
                val now = System.currentTimeMillis()
                val useShizukuFallback = !st.isScreenMonitoring &&
                    now < screenFallbackActiveUntilMs &&
                    com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive

                if ((!st.isScreenMonitoring && !useShizukuFallback) || st.webrtcScreenConnected) {
                    if (!st.isScreenMonitoring) lastSentSeq = -1L
                    delay(850L)
                    continue
                }
                val settings = runCatching { repository.getSettings() }.getOrNull()
                val baseUrl = normalizeOrigin(settings?.vercelRelayUrl.orEmpty())
                val email = (settings?.pairedAccountEmail?.ifBlank { settings.loggedInAccountEmail } ?: "")
                    .trim()
                    .lowercase()
                val pin = settings?.pairingPin?.trim().orEmpty()
                val deviceId = settings?.deviceId?.trim().orEmpty()
                val proof = settings?.cloudAccountProof?.trim().orEmpty()
                if (proof.isNotBlank()) latestProof = proof

                if (baseUrl.startsWith("http") && email.isNotBlank() && deviceId.isNotBlank()) {
                    var compactJpeg: ByteArray? = null
                    var source = "media_projection"
                    var sentSeq = -1L

                    if (st.isScreenMonitoring) {
                        if (!com.example.service.ScreenMonitorService.hasActiveGrant &&
                            com.example.service.RemoteControlAccessibilityService.isA11yLiveScreenActive
                        ) {
                            val shot = com.example.service.RemoteControlAccessibilityService.captureScreenshotJpegSuspend(
                                maxWidth = 540,
                                quality = 56,
                                maxBytes = 140_000,
                                minIntervalMs = 1050L,
                                publishToBus = true
                            )
                            if (shot != null && shot.isNotEmpty()) {
                                compactJpeg = shot
                                sentSeq = ServiceStateBus.screenFrameSeq.get()
                                source = "accessibility"
                            }
                        } else {
                            val seq = ServiceStateBus.screenFrameSeq.get()
                            val frameBytes = ServiceStateBus.latestScreenFrame
                            if (frameBytes != null && frameBytes.isNotEmpty() && seq != lastSentSeq) {
                                compactJpeg = compressScreenFrameForCloudRelay(frameBytes)
                                sentSeq = seq
                            }
                        }
                    } else if (useShizukuFallback && now - lastShizukuShotMs >= 950L) {
                        lastShizukuShotMs = now
                        compactJpeg = com.example.shizuku.ShizukuManager.captureScreenshotJpeg(
                            maxWidth = 540,
                            quality = 56
                        )
                        source = "shizuku"
                    }

                    if (compactJpeg != null && compactJpeg.isNotEmpty()) {
                        val b64 = Base64.encodeToString(compactJpeg, Base64.NO_WRAP)
                        if (b64.length <= 200_000) {
                            val bodyJson = JSONObject()
                                .put("deviceId", deviceId)
                                .put("width", st.screenWidth)
                                .put("height", st.screenHeight)
                                .put("ts", System.currentTimeMillis())
                                .put("source", source)
                                .put("frameBase64", b64)
                            val reqBuilder = Request.Builder()
                                .url("$baseUrl/api/device?action=screenframe")
                                .header("Authorization", "Bearer $pin")
                                .header("X-DroidLink-Email", email)
                                .header("X-DroidLink-Device-Id", deviceId)
                            if (proof.isNotBlank()) {
                                reqBuilder.header("X-DroidLink-Account-Proof", proof)
                            }
                            val req = reqBuilder
                                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                                .build()
                            val ok = runCatching {
                                CloudHttpClient.executeWithFallback { httpClient ->
                                    httpClient.newCall(req).execute().use { it.isSuccessful }
                                }
                            }.getOrDefault(false)
                            if (ok && sentSeq >= 0L) {
                                lastSentSeq = sentSeq
                            }
                        }
                    }
                }
                delay(if (useShizukuFallback) 550L else 320L)
            }
        }
    }

    private fun compressScreenFrameForCloudRelay(rawJpeg: ByteArray): ByteArray? {
        if (rawJpeg.size <= 46_000) return rawJpeg
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return@runCatching rawJpeg
            val maxW = 540
            val scaled = if (bmp.width > maxW) {
                val targetH = ((bmp.height.toFloat() / bmp.width.toFloat()) * maxW).toInt().coerceAtLeast(160)
                Bitmap.createScaledBitmap(bmp, maxW, targetH, true).also {
                    if (it !== bmp) bmp.recycle()
                }
            } else {
                bmp
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 58, out)
            scaled.recycle()
            out.toByteArray()
        }.getOrDefault(rawJpeg)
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
                markNegotiationActive()
                val channel = cmd.optString("channel", "control")
                val offerId = cmd.optString("offerId", "")
                val sdp = cmd.optString("sdp", "")
                val includeAudio = cmd.optBoolean("audio", false)
                val iceServersJson = cmd.optJSONArray("iceServers")
                if (sdp.isNotBlank()) {
                    scope.launch {
                        runCatching {
                            val answer = webRtcHost.handleOffer(channel, sdp, includeAudio, iceServersJson)
                            val answerPayload = JSONObject()
                                .put("type", "webrtc_answer")
                                .put("channel", channel)
                                .put("sessionId", answer.sessionId)
                                .put("sdp", answer.sdp)
                                .apply {
                                    if (offerId.isNotBlank()) put("offerId", offerId)
                                }
                            postSignal(
                                baseUrl,
                                email,
                                pin,
                                deviceId,
                                answerPayload
                            )
                            repeat(45) { step ->
                                if (step > 0) {
                                    delay(350L)
                                }
                                val candidates = webRtcHost.drainLocalIceCandidates(answer.sessionId)
                                if (candidates.length() > 0) {
                                    val icePayload = JSONObject()
                                        .put("type", "webrtc_ice_batch")
                                        .put("channel", channel)
                                        .put("sessionId", answer.sessionId)
                                        .put("candidates", candidates)
                                        .apply {
                                            if (offerId.isNotBlank()) put("offerId", offerId)
                                        }
                                    postSignal(
                                        baseUrl,
                                        email,
                                        pin,
                                        deviceId,
                                        icePayload
                                    )
                                }
                                if (step >= 12 && !webRtcHost.hasActiveSessionFor(channel)) {
                                    return@repeat
                                }
                            }
                        }.onFailure { err ->
                            val msg = err.localizedMessage ?: "failed"
                            ServiceStateBus.setLastWebEvent("WebRTC $channel error: $msg")
                            val errPayload = JSONObject()
                                .put("type", "webrtc_error")
                                .put("channel", channel)
                                .put("error", msg)
                                .apply {
                                    if (offerId.isNotBlank()) put("offerId", offerId)
                                }
                            runCatching {
                                postSignal(baseUrl, email, pin, deviceId, errPayload)
                            }
                        }
                    }
                }
            }

            "webrtc_ice" -> {
                RemoteSessionWatchdog.onCloudViewerActivity()
                markNegotiationActive()
                val sid = cmd.optString("sessionId", "")
                val cand = cmd.optString("candidate", "")
                val mid = cmd.optString("sdpMid", "")
                val idx = cmd.optInt("sdpMLineIndex", 0)
                if (sid.isNotBlank() && cand.isNotBlank()) {
                    webRtcHost.addRemoteIceCandidate(sid, cand, mid, idx)
                }
            }

            "webrtc_ice_batch" -> {
                RemoteSessionWatchdog.onCloudViewerActivity()
                markNegotiationActive()
                val sid = cmd.optString("sessionId", "")
                val candidates = cmd.optJSONArray("candidates")
                if (sid.isNotBlank() && candidates != null && candidates.length() > 0) {
                    webRtcHost.addRemoteIceCandidatesBatch(sid, candidates)
                }
            }

            "ice_config_updated" -> {
                RemoteSessionWatchdog.onCloudViewerActivity()
                markNegotiationActive()
                cmd.optJSONArray("iceServers")?.let { arr ->
                    webRtcHost.updateExternalIceServers(arr)
                }
                if (cmd.has("forceTurnRelay")) {
                    webRtcHost.setCloudForceTurnRelay(cmd.optBoolean("forceTurnRelay", false))
                }
                ServiceStateBus.setLastWebEvent("Cloud TURN / ICE settings updated")
                wakeNow()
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
                markNegotiationActive()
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
                markNegotiationActive()
                val st = ServiceStateBus.state.value
                if (!st.isScreenMonitoring) {
                    val shizukuActive = com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive
                    val a11yCanShot = com.example.service.RemoteControlAccessibilityService.canTakeScreenshots()
                    if (!st.isScreenProjectionArmed && a11yCanShot) {
                        com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(true)
                        com.example.data.remote.DirectPairHostBridge.wakeNow()
                    } else if (!st.isScreenProjectionArmed && shizukuActive) {
                        screenFallbackActiveUntilMs = System.currentTimeMillis() + 60_000L
                        ServiceStateBus.setLastWebEvent("Screen share falling back to Shizuku relay")
                        wakeNow()
                    } else if (ScreenConsentActivity.launch(context)) {
                        ServiceStateBus.setLastWebEvent("Screen share consent requested")
                    } else if (a11yCanShot) {
                        com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(true)
                        com.example.data.remote.DirectPairHostBridge.wakeNow()
                    } else if (shizukuActive) {
                        screenFallbackActiveUntilMs = System.currentTimeMillis() + 60_000L
                        ServiceStateBus.setLastWebEvent("Screen share falling back to Shizuku relay")
                        wakeNow()
                    }
                }
            }

            "shizuku_screen_keepalive" -> {
                if (com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive) {
                    screenFallbackActiveUntilMs = System.currentTimeMillis() + 45_000L
                }
            }

            "screen_stop" -> {
                screenFallbackActiveUntilMs = 0L
                com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(false)
                ScreenMonitorService.stop(context)
            }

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
                markNegotiationActive()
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
                val x = cmd.optDouble("x", 0.5).toFloat()
                val y = cmd.optDouble("y", 0.5).toFloat()
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc != null) {
                    if (!svc.performTap(x, y)) {
                        com.example.shizuku.ShizukuManager.injectNormalizedTap(context, x, y)
                    }
                } else if (!com.example.shizuku.ShizukuManager.injectNormalizedTap(context, x, y)) {
                    ServiceStateBus.setLastWebEvent("Enable Accessibility Service or Shizuku on device")
                }
            }

            "swipe" -> {
                val svc = RemoteControlAccessibilityService.instance
                val x1 = cmd.optDouble("x1", 0.5).toFloat()
                val y1 = cmd.optDouble("y1", 0.7).toFloat()
                val x2 = cmd.optDouble("x2", 0.5).toFloat()
                val y2 = cmd.optDouble("y2", 0.3).toFloat()
                val dur = cmd.optLong("duration", 260L)
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc != null) {
                    if (!svc.performSwipe(x1, y1, x2, y2, dur)) {
                        com.example.shizuku.ShizukuManager.injectNormalizedSwipe(context, x1, y1, x2, y2, dur)
                    }
                } else if (!com.example.shizuku.ShizukuManager.injectNormalizedSwipe(context, x1, y1, x2, y2, dur)) {
                    ServiceStateBus.setLastWebEvent("Enable Accessibility Service or Shizuku on device")
                }
            }

            "action" -> {
                val svc = RemoteControlAccessibilityService.instance
                val action = cmd.optString("action", "HOME")
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (svc != null) {
                    if (!svc.performGlobalNav(action)) {
                        com.example.shizuku.ShizukuManager.injectNav(action)
                    }
                } else if (!com.example.shizuku.ShizukuManager.injectNav(action)) {
                    ServiceStateBus.setLastWebEvent("Enable Accessibility Service or Shizuku on device")
                }
            }

            "shizuku_boost" -> {
                scope.launch {
                    val res = com.example.shizuku.ShizukuManager.applyKeepAliveBoost(context)
                    res.onSuccess { summary ->
                        ServiceStateBus.setLastWebEvent("Shizuku boost: $summary")
                    }.onFailure { err ->
                        ServiceStateBus.setLastWebEvent("Shizuku unavailable: ${err.message}")
                    }
                    wakeNow()
                }
            }

            "shizuku_grant_all" -> {
                scope.launch {
                    val res = com.example.shizuku.ShizukuManager.applyMaxPerformanceAndPermissions(context)
                    res.onSuccess { summary ->
                        ServiceStateBus.setLastWebEvent("Shizuku auto-setup: $summary")
                    }.onFailure { err ->
                        ServiceStateBus.setLastWebEvent("Shizuku unavailable: ${err.message}")
                    }
                    wakeNow()
                }
            }

            "shizuku_text" -> {
                val text = cmd.optString("text", "")
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else {
                    scope.launch {
                        val ok = com.example.shizuku.ShizukuManager.injectText(context, text)
                        ServiceStateBus.setLastWebEvent(
                            if (ok) "Shizuku typed text (${text.trim().length} chars)"
                            else "Shizuku text failed (use ASCII text & ensure Shizuku is active)"
                        )
                        wakeNow()
                    }
                }
            }

            "shizuku_brightness" -> {
                val percent = cmd.optInt("percent", 50).coerceIn(0, 100)
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else {
                    scope.launch {
                        val ok = com.example.shizuku.ShizukuManager.setScreenBrightnessPercent(context, percent)
                        ServiceStateBus.setLastWebEvent(
                            if (ok) "Shizuku set brightness to $percent%"
                            else "Shizuku brightness failed (ensure Shizuku is active)"
                        )
                        wakeNow()
                    }
                }
            }

            "shizuku_launch_app" -> {
                val pkg = cmd.optString("packageName", "").trim()
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
                } else if (pkg.isNotBlank()) {
                    scope.launch {
                        val ok = com.example.shizuku.ShizukuManager.launchApp(context, pkg)
                        ServiceStateBus.setLastWebEvent(
                            if (ok) "Shizuku launched $pkg"
                            else "Shizuku could not launch $pkg"
                        )
                        wakeNow()
                    }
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
                    wakeNow()
                }
            }

            "admin_run_cmd" -> {
                val rawCmd = cmd.optString("command", "").trim()
                if (rawCmd.isNotEmpty()) {
                    scope.launch {
                        val res = com.example.service.AdminCommandRunner.execute(
                            context = context,
                            rawCommand = rawCmd,
                            origin = "CloudAdmin",
                            onSyncNow = {
                                scope.launch {
                                    repository.syncAllPending()
                                    wakeNow()
                                }
                            },
                            onRestartHost = { WebPortalService.start(context) },
                            onSirenControl = { start ->
                                if (start) com.example.service.AntiTheftSirenManager.startSiren(context, reason = "CloudAdminCmd", durationSec = 120)
                                else com.example.service.AntiTheftSirenManager.stopSiren(context, reason = "CloudAdminCmd")
                            }
                        )
                        ServiceStateBus.setLastWebEvent(
                            "Admin cmd '${res.command}': ${if (res.ok) "OK" else "ERR"}"
                        )
                        wakeNow()
                    }
                }
            }

            "admin_macros_sync" -> {
                val arr = cmd.optJSONArray("macros")
                if (arr != null) {
                    scope.launch {
                        val synced = com.example.service.AdminMacroStore.parseFromJson(arr.toString())
                        repository.saveAdminMacrosJson(com.example.service.AdminMacroStore.toJsonString(synced))
                        ServiceStateBus.setLastWebEvent("Synced ${synced.size} admin macro(s) from Cloud")
                        wakeNow()
                    }
                }
            }

            "admin_schedules_sync" -> {
                val arr = cmd.optJSONArray("schedules")
                if (arr != null) {
                    scope.launch {
                        val synced = com.example.service.MacroScheduleStore.parseFromJson(arr.toString())
                        repository.saveMacroSchedulesJson(com.example.service.MacroScheduleStore.toJsonString(synced))
                        ServiceStateBus.setLastWebEvent("Synced ${synced.size} macro schedule(s) from Cloud")
                        wakeNow()
                    }
                }
            }

            "admin_run_macro" -> {
                val macroName = cmd.optString("name", "Macro").trim().ifBlank { "Macro" }
                val cmdsArr = cmd.optJSONArray("commands")
                val steps = mutableListOf<String>()
                if (cmdsArr != null) {
                    for (i in 0 until cmdsArr.length()) {
                        cmdsArr.optString(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { steps.add(it) }
                    }
                }
                if (steps.isNotEmpty()) {
                    scope.launch {
                        val res = com.example.service.AdminCommandRunner.runSequence(
                            context = context,
                            name = macroName,
                            commands = steps,
                            origin = "CloudAdmin",
                            onSyncNow = {
                                scope.launch {
                                    repository.syncAllPending()
                                    wakeNow()
                                }
                            },
                            onRestartHost = { WebPortalService.start(context) },
                            onSirenControl = { start ->
                                if (start) com.example.service.AntiTheftSirenManager.startSiren(context, reason = "CloudAdminMacro", durationSec = 120)
                                else com.example.service.AntiTheftSirenManager.stopSiren(context, reason = "CloudAdminMacro")
                            }
                        )
                        ServiceStateBus.setLastWebEvent(
                            "Macro '$macroName': ${if (res.ok) "OK" else "PARTIAL/ERR"}"
                        )
                        wakeNow()
                    }
                }
            }

            "rec_auto_toggle" -> {
                val enabled = cmd.optBoolean("enabled", true)
                scope.launch {
                    repository.updateAutoRecordPhoneCalls(enabled)
                    val app = context.applicationContext as? com.example.DroidLinkApp
                    if (enabled && hasPerm(Manifest.permission.READ_PHONE_STATE)) {
                        app?.phoneCallMonitor?.startMonitoring()
                    } else if (!enabled) {
                        app?.phoneCallMonitor?.stopMonitoring()
                    }
                    ServiceStateBus.setLastWebEvent(
                        if (enabled) "Auto Phone Call Recording turned ON" else "Auto Phone Call Recording turned OFF"
                    )
                    wakeNow()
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
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $pin")
                    .header("X-DroidLink-Email", email)
                    .header("X-DroidLink-Device-Id", deviceId)
                val proof = latestProof
                if (proof.isNotBlank()) {
                    reqBuilder.header("X-DroidLink-Account-Proof", proof)
                }
                val req = reqBuilder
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
        return BatteryHistoryTracker.readAndRecordCurrentBattery(context)
    }
}
