package com.example.data.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import com.example.data.repository.DroidLinkRepository
import com.example.service.AdminCommandRunner
import com.example.service.AntiTheftSirenManager
import com.example.service.CallRecorderService
import com.example.service.DeviceTelemetryHelper
import com.example.service.DroidLinkDeviceAdminReceiver
import com.example.service.RemoteBridgeActivity
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.RemoteSessionWatchdog
import com.example.service.ScreenConsentActivity
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import com.example.shizuku.ShizukuManager
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Direct Vercel-free Firestore bridge for Host phones.
 * Publishes the Host's hashed Pairing PIN directory entry, mirrors live controllerUids
 * to the Host device doc, and executes incoming direct commands in real time.
 */
class DirectPairHostBridge(
    private val context: Context,
    private val repository: DroidLinkRepository
) {
    private val appCtx = context.applicationContext
    private val pairRepo by lazy { DirectPairRepository(appCtx) }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w(TAG, "DirectPairHostBridge error", err)
        }
    )

    private var mainJob: Job? = null
    private var cmdListenerJob: Job? = null
    private var linkListenerJob: Job? = null
    private var liveRelayJob: Job? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var activeUid: String? = null

    @Volatile
    private var publishedPinHash: String = ""

    @Volatile
    private var activeControllerUids: List<String> = emptyList()

    @Volatile
    private var lastLinkPublishError: String = ""

    @Volatile
    private var relayEcoMode: Boolean = false

    @Volatile
    private var streamQualityMode: String = "AUTO" // "AUTO" | "ECO" | "HD"

    @Volatile
    private var viewerExplicitlyPaused: Boolean = false

    @Volatile
    private var lastViewerActivityAtMs: Long = 0L

    @Volatile
    private var lastWifiAlertAtMs: Long = 0L

    @Volatile
    private var lastP2pViewerSeenAtMs: Long = 0L

    @Volatile
    private var lastRelayedScreenSeq: Long = -1L

    @Volatile
    private var lastRelayedCameraSeq: Long = -1L

    @Volatile
    private var forceScreenSnapshotOnce: Boolean = false

    @Volatile
    private var forceCameraSnapshotOnce: Boolean = false

    @Volatile
    private var lastScreenPushActive: Boolean = false

    @Volatile
    private var lastCameraPushActive: Boolean = false

    private var micRelayJob: Job? = null
    private var alertRelayJob: Job? = null
    private val micCapturer = DirectMicChunkCapturer()

    @Volatile
    private var lastSimAlertStamp: Long = 0L

    @Volatile
    private var lastGeofenceAlertStamp: Long = 0L

    @Volatile
    private var lastBatteryAlertAt: Long = 0L

    @Volatile
    private var lastSirenAlertActive: Boolean = false

    @Volatile
    private var lastEmiAlertLocked: Boolean = false

    private val processedCmdIds = object : LinkedHashSet<String>() {
        override fun add(element: String): Boolean {
            val added = super.add(element)
            while (size > 120) {
                val it = iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            return added
        }
    }

    companion object {
        private const val TAG = "DirectPairHostBridge"

        @Volatile
        private var activeInstance: DirectPairHostBridge? = null

        fun ensureStarted(context: Context, repository: DroidLinkRepository): DirectPairHostBridge {
            activeInstance?.let { existing ->
                existing.start()
                return existing
            }
            return synchronized(this) {
                activeInstance?.let { existing ->
                    existing.start()
                    existing
                } ?: DirectPairHostBridge(context.applicationContext, repository).also { created ->
                    activeInstance = created
                    created.start()
                }
            }
        }

        fun wakeNow() {
            activeInstance?.triggerWake()
        }

        fun emitSystemAlert(
            category: String,
            severity: String,
            title: String,
            message: String,
            debounceKey: String = ""
        ) {
            activeInstance?.pushSystemAlertInternal(category, severity, title, message, debounceKey)
        }

        fun lastPublishError(): String = activeInstance?.lastLinkPublishError.orEmpty()

        private val _activeControllers = MutableStateFlow<List<String>>(emptyList())
        val activeControllersFlow: StateFlow<List<String>> = _activeControllers.asStateFlow()

        fun kickSingleController(pin: String, targetUid: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
            val inst = activeInstance ?: run {
                onResult(false, "Host bridge is not running.")
                return
            }
            inst.scope.launch {
                val res = inst.pairRepo.removeSingleController(pin, targetUid)
                if (res.isSuccess) {
                    val updated = inst.activeControllerUids.filter { it != targetUid }
                    inst.activeControllerUids = updated
                    _activeControllers.value = updated
                    HostAuditLogStore.record(
                        context = inst.appCtx,
                        senderUid = inst.activeUid.orEmpty(),
                        senderEmail = "Host",
                        commandType = "kick_viewer",
                        outcome = "OK",
                        detail = "Kicked viewer ${targetUid.take(8)}",
                        isOwner = true
                    )
                    inst.triggerWake()
                    onResult(true, "Viewer kicked.")
                } else {
                    onResult(false, res.exceptionOrNull()?.localizedMessage ?: "Failed to kick viewer.")
                }
            }
        }

        fun revokeAllControllers(pin: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
            val inst = activeInstance ?: run {
                onResult(false, "Host bridge is not running.")
                return
            }
            inst.scope.launch {
                val res = inst.pairRepo.revokePairLinkControllers(pin, keepActive = true)
                if (res.isSuccess) {
                    inst.activeControllerUids = emptyList()
                    _activeControllers.value = emptyList()
                    HostAuditLogStore.record(
                        context = inst.appCtx,
                        senderUid = inst.activeUid.orEmpty(),
                        senderEmail = "Host",
                        commandType = "revoke_all_viewers",
                        outcome = "OK",
                        detail = "Revoked all paired controllers",
                        isOwner = true
                    )
                    inst.triggerWake()
                    onResult(true, "All paired controllers revoked.")
                } else {
                    onResult(false, res.exceptionOrNull()?.localizedMessage ?: "Failed to revoke controllers.")
                }
            }
        }

        fun markP2pViewerActive() {
            activeInstance?.lastP2pViewerSeenAtMs = System.currentTimeMillis()
        }

        fun isP2pViewerActive(windowMs: Long = 8_000L): Boolean {
            val inst = activeInstance ?: return false
            val seen = inst.lastP2pViewerSeenAtMs
            return seen > 0L && (System.currentTimeMillis() - seen) <= windowMs
        }

        /**
         * Executes any remote command directly over Tailscale/LAN P2P without burning Firestore quota.
         * Enforces the exact same per-feature paired permission checks and records every action in HostAuditLogStore.
         */
        suspend fun executeP2pCommand(
            type: String,
            commandText: String,
            senderUid: String,
            senderEmail: String?,
            isOwner: Boolean
        ): Pair<Boolean, String> {
            val inst = activeInstance ?: return false to "Host bridge not ready."
            inst.lastP2pViewerSeenAtMs = System.currentTimeMillis()
            inst.lastViewerActivityAtMs = System.currentTimeMillis()
            val cleanType = type.trim()
            val cmdTypeLower = cleanType.lowercase()
            val settings = inst.repository.getSettings()
            val blockedMsg = inst.permissionBlockedReason(cmdTypeLower, isOwner, settings)
            if (blockedMsg != null) {
                HostAuditLogStore.record(
                    context = inst.appCtx,
                    senderUid = senderUid,
                    senderEmail = senderEmail,
                    commandType = cleanType,
                    outcome = "BLOCKED",
                    detail = "[P2P] $blockedMsg",
                    isOwner = false
                )
                ServiceStateBus.setLastWebEvent("P2P blocked '$cleanType'")
                return false to blockedMsg
            }
            if (cmdTypeLower != "viewer_pause") {
                inst.viewerExplicitlyPaused = false
            }
            val (ok, output) = runCatching {
                inst.dispatchDirectCommand(cleanType, commandText.trim())
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Command failed")
            }
            if (cmdTypeLower !in setOf("viewer_pause", "viewer_resume")) {
                HostAuditLogStore.record(
                    context = inst.appCtx,
                    senderUid = senderUid,
                    senderEmail = senderEmail,
                    commandType = cleanType,
                    outcome = if (ok) "OK" else "ERROR",
                    detail = "[P2P] $output",
                    isOwner = isOwner
                )
            }
            ServiceStateBus.setLastWebEvent("P2P '$cleanType': ${if (ok) "OK" else "ERR"}")
            inst.triggerWake()
            return ok to output
        }
    }

    private fun effectiveEcoMode(): Boolean {
        return when (streamQualityMode) {
            "ECO" -> true
            "HD" -> false
            else -> {
                val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val metered = runCatching { cm?.isActiveNetworkMetered == true }.getOrDefault(false)
                relayEcoMode || metered || DeviceTelemetryHelper.shouldThrottleForBattery(appCtx, false)
            }
        }
    }

    private fun pushSystemAlertInternal(
        category: String,
        severity: String,
        title: String,
        message: String,
        debounceKey: String
    ) {
        val now = System.currentTimeMillis()
        if (debounceKey == "wifi_off") {
            if (now - lastWifiAlertAtMs < 30_000L) return
            lastWifiAlertAtMs = now
        }
        scope.launch {
            val deviceId = runCatching { repository.getSettings().deviceId }.getOrDefault("")
            if (deviceId.isBlank() || pairRepo.currentUserId().isNullOrBlank()) return@launch
            pairRepo.pushAlert(
                deviceId = deviceId,
                category = category,
                severity = severity,
                title = title,
                message = message,
                ts = now
            )
        }
    }

    fun triggerWake() {
        wakeSignal.trySend(Unit)
    }

    fun start() {
        activeInstance = this
        if (mainJob?.isActive == true) {
            triggerWake()
            return
        }
        val auth = runCatching { Firebase.auth }.getOrNull()
        if (auth != null && authListener == null) {
            val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                val newUid = firebaseAuth.currentUser?.uid
                if (newUid != activeUid) {
                    activeUid = newUid
                    publishedPinHash = ""
                    activeControllerUids = emptyList()
                    cmdListenerJob?.cancel()
                    linkListenerJob?.cancel()
                    triggerWake()
                }
            }
            authListener = listener
            runCatching { auth.addAuthStateListener(listener) }
        }
        mainJob = scope.launch {
            while (isActive) {
                val uid = pairRepo.currentUserId()
                if (uid.isNullOrBlank()) {
                    stopListeners()
                    activeUid = null
                    withTimeoutOrNull(10_000L) { wakeSignal.receive() }
                    continue
                }
                if (uid != activeUid) {
                    activeUid = uid
                    publishedPinHash = ""
                    activeControllerUids = emptyList()
                    stopListeners()
                }
                runCatching {
                    repository.ensureDeviceIdentity()
                    val settings = repository.getSettings()
                    var pin = DirectPairRepository.normalizePin(settings.pairingPin)
                    if (!DirectPairRepository.isValidPin(pin)) {
                        pin = DirectPairRepository.normalizePin(repository.regeneratePin())
                    }
                    if (DirectPairRepository.isValidPin(pin)) {
                        val nextHash = DirectPairRepository.hashPairingPin(pin)
                        if (nextHash != publishedPinHash) {
                            if (publishedPinHash.isNotBlank()) {
                                pairRepo.deactivatePairLinkByHash(publishedPinHash)
                            }
                            val ownerEmail = pairRepo.currentUserEmail()
                            val ownerName = settings.deviceName.ifBlank { pairRepo.currentUserName() }
                            var res = pairRepo.publishHostPairLink(
                                pin = pin,
                                ownerEmail = ownerEmail,
                                ownerName = ownerName,
                                active = true
                            )
                            var activeHash = nextHash
                            var rotatedForCollision = false
                            if (res.exceptionOrNull()?.message == "PIN_ALREADY_IN_USE") {
                                val newPin = DirectPairRepository.normalizePin(repository.regeneratePin())
                                if (DirectPairRepository.isValidPin(newPin) && newPin != pin) {
                                    pin = newPin
                                    activeHash = DirectPairRepository.hashPairingPin(newPin)
                                    rotatedForCollision = true
                                    res = pairRepo.publishHostPairLink(
                                        pin = newPin,
                                        ownerEmail = ownerEmail,
                                        ownerName = ownerName,
                                        active = true
                                    )
                                }
                            }
                            res.onSuccess { record ->
                                publishedPinHash = activeHash
                                activeControllerUids = record.controllerUids
                                lastLinkPublishError = ""
                                if (rotatedForCollision) {
                                    Log.i(TAG, "Auto-rotated colliding pairing PIN to unique PIN")
                                    ServiceStateBus.setLastWebEvent("Pairing PIN auto-updated to avoid collision")
                                }
                                startPairLinkListener(activeHash)
                            }.onFailure { err ->
                                val msg = err.message ?: err.javaClass.simpleName
                                if (msg != lastLinkPublishError) {
                                    Log.w(TAG, "publishHostPairLink failed: $msg")
                                    ServiceStateBus.setLastWebEvent("Pairing link error: $msg")
                                }
                                lastLinkPublishError = msg
                            }
                        } else if (linkListenerJob?.isActive != true) {
                            startPairLinkListener(publishedPinHash)
                        }
                    }
                    if (cmdListenerJob?.isActive != true) {
                        startCommandListener(uid)
                    }
                    if (liveRelayJob?.isActive != true) {
                        startLiveFrameRelay()
                    }
                    pushTelemetrySnapshot(settings.deviceId, settings.deviceName, settings.vercelRelayUrl)
                }
                withTimeoutOrNull(30_000L) { wakeSignal.receive() }
            }
        }
    }

    private fun startPairLinkListener(pinHash: String) {
        linkListenerJob?.cancel()
        linkListenerJob = scope.launch {
            runCatching {
                pairRepo.observeHostPairLink(pinHash).collectLatest { link ->
                    if (link != null) {
                        val changed = link.controllerUids != activeControllerUids
                        activeControllerUids = link.controllerUids
                        _activeControllers.value = link.controllerUids
                        if (changed) {
                            val settings = repository.getSettings()
                            pushTelemetrySnapshot(settings.deviceId, settings.deviceName, settings.vercelRelayUrl)
                        }
                    }
                }
            }
        }
    }

    private fun startCommandListener(hostUid: String) {
        cmdListenerJob?.cancel()
        cmdListenerJob = scope.launch {
            runCatching {
                pairRepo.observePendingCommands(hostUid).collectLatest { commands ->
                    if (commands.isEmpty()) return@collectLatest
                    val settings = repository.getSettings()
                    val myDeviceId = settings.deviceId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    for (cmd in commands) {
                        if (cmd.id.isBlank()) continue
                        val targetMatch = cmd.deviceId.isBlank() ||
                            cmd.deviceId == "ALL" ||
                            cmd.deviceId == myDeviceId
                        if (!targetMatch) continue
                        val isNew = synchronized(processedCmdIds) { processedCmdIds.add(cmd.id) }
                        if (!isNew) continue
                        scope.launch {
                            executeAndAck(hostUid, cmd)
                        }
                    }
                }
            }
        }
    }

    private fun permissionBlockedReason(
        cmdTypeLower: String,
        isOwner: Boolean,
        settings: com.example.data.prefs.AppSettings
    ): String? {
        if (isOwner) return null
        return when {
            !settings.allowPairedScreen && cmdTypeLower in setOf(
                "screen_start", "screen_stop", "capture_screen", "tap", "swipe", "home", "back", "recents", "wake"
            ) -> "Blocked by Host: Screen & touch permission is disabled for paired devices."
            !settings.allowPairedCamera && cmdTypeLower in setOf(
                "camera_start", "camera_stop", "camera_switch", "camera_torch", "capture_camera"
            ) -> "Blocked by Host: Camera permission is disabled for paired devices."
            !settings.allowPairedMic && cmdTypeLower in setOf(
                "mic_start", "mic_stop", "recordings_list"
            ) -> "Blocked by Host: Microphone/audio permission is disabled for paired devices."
            !settings.allowPairedFiles && cmdTypeLower.startsWith("files_") ->
                "Blocked by Host: File access permission is disabled for paired devices."
            !settings.allowPairedAdmin && cmdTypeLower in setOf(
                "admin_lock", "lock", "admin_stop_all", "admin_run_cmd", "siren_on", "siren_off", "emi_lock", "emi_unlock", "clear_alerts"
            ) -> "Blocked by Host: Admin permission is disabled for paired devices."
            else -> null
        }
    }

    private suspend fun executeAndAck(hostUid: String, cmd: DirectCommandRecord) {
        val cmdTypeLower = cmd.type.trim().lowercase()
        val isOwner = cmd.senderUid.isBlank() || cmd.senderUid == hostUid
        val settings = repository.getSettings()
        val blockedMsg = permissionBlockedReason(cmdTypeLower, isOwner, settings)
        if (blockedMsg != null) {
            HostAuditLogStore.record(
                context = appCtx,
                senderUid = cmd.senderUid,
                senderEmail = cmd.senderEmail,
                commandType = cmd.type.trim(),
                outcome = "BLOCKED",
                detail = blockedMsg,
                isOwner = false
            )
            ServiceStateBus.setLastWebEvent("Blocked '${cmd.type}' (paired perm)")
            pairRepo.completeCommand(hostUid, cmd.id, false, blockedMsg)
            return
        }
        lastViewerActivityAtMs = System.currentTimeMillis()
        if (cmdTypeLower != "viewer_pause") {
            viewerExplicitlyPaused = false
        }
        val (ok, output) = runCatching {
            dispatchDirectCommand(cmd.type.trim(), cmd.commandText.orEmpty().trim())
        }.getOrElse { err ->
            false to (err.localizedMessage ?: "Command failed")
        }
        if (cmdTypeLower !in setOf("viewer_pause", "viewer_resume")) {
            HostAuditLogStore.record(
                context = appCtx,
                senderUid = cmd.senderUid,
                senderEmail = cmd.senderEmail,
                commandType = cmd.type.trim(),
                outcome = if (ok) "OK" else "ERROR",
                detail = output,
                isOwner = isOwner
            )
        }
        ServiceStateBus.setLastWebEvent("Direct '${cmd.type}': ${if (ok) "OK" else "ERR"}")
        pairRepo.completeCommand(hostUid, cmd.id, ok, output)
        runCatching {
            val s = repository.getSettings()
            pushTelemetrySnapshot(s.deviceId, s.deviceName, s.vercelRelayUrl)
        }
    }

    private suspend fun dispatchDirectCommand(type: String, commandText: String): Pair<Boolean, String> {
        return when (type.lowercase()) {
            "siren_on" -> {
                AntiTheftSirenManager.startSiren(appCtx, reason = "DirectPair", durationSec = 120)
                true to "Alarm siren started (120s)."
            }
            "siren_off" -> {
                AntiTheftSirenManager.stopSiren(appCtx, reason = "DirectPair")
                true to "Alarm siren stopped."
            }
            "refresh_location", "locate" -> {
                DeviceTelemetryHelper.refreshDeviceTelemetry(appCtx, forcePublicIpLookup = true)
                val st = ServiceStateBus.state.value
                val gps = if (st.gpsLat != null && st.gpsLon != null) {
                    "GPS: %.5f, %.5f".format(st.gpsLat, st.gpsLon)
                } else {
                    "GPS unavailable"
                }
                true to "$gps | IP: ${st.localIpAddress}"
            }
            "admin_lock", "lock" -> {
                val locked = DroidLinkDeviceAdminReceiver.lockDeviceNow(appCtx)
                if (locked) true to "Screen locked."
                else if (ShizukuManager.injectNav("LOCK")) true to "Screen locked via Shizuku."
                else false to "Enable Device Admin or Shizuku on Host phone to lock remotely."
            }
            "wake" -> {
                val ok = ShizukuManager.injectNav("WAKE")
                ok to if (ok) "Wake sent." else "Shizuku inactive on Host phone."
            }
            "home" -> performNav("HOME")
            "back" -> performNav("BACK")
            "recents" -> performNav("RECENTS")
            "camera_start" -> {
                if (hasPerm(Manifest.permission.CAMERA)) {
                    lastRelayedCameraSeq = -1L
                    forceCameraSnapshotOnce = true
                    RemoteBridgeActivity.launchViaBridgeOrDirect(appCtx, RemoteBridgeActivity.ACTION_CAMERA)
                    triggerWake()
                    true to "Camera service started."
                } else {
                    false to "Camera permission missing on Host phone."
                }
            }
            "camera_stop" -> {
                forceCameraSnapshotOnce = false
                RemoteCameraService.stop(appCtx)
                triggerWake()
                true to "Camera service stopped."
            }
            "camera_switch" -> {
                lastRelayedCameraSeq = -1L
                forceCameraSnapshotOnce = true
                RemoteCameraService.switchLens(appCtx)
                triggerWake()
                true to "Camera lens switched."
            }
            "camera_torch" -> {
                lastRelayedCameraSeq = -1L
                RemoteCameraService.toggleTorch(appCtx)
                triggerWake()
                true to "Flashlight toggled."
            }
            "screen_start" -> {
                lastRelayedScreenSeq = -1L
                forceScreenSnapshotOnce = true
                when {
                    ScreenMonitorService.hasActiveGrant -> {
                        RemoteControlAccessibilityService.isA11yLiveScreenActive = false
                        ScreenMonitorService.resume(appCtx)
                        triggerWake()
                        true to "Live screen resumed."
                    }
                    RemoteControlAccessibilityService.canTakeScreenshots() -> {
                        RemoteControlAccessibilityService.setLiveScreenMode(true)
                        val settings = repository.getSettings()
                        val shot = RemoteControlAccessibilityService.captureScreenshotJpegSuspend(
                            maxWidth = if (relayEcoMode) 420 else 580,
                            quality = if (relayEcoMode) 46 else 58,
                            maxBytes = if (relayEcoMode) 95_000 else 155_000,
                            minIntervalMs = 0L,
                            publishToBus = true
                        )
                        if (shot != null) {
                            pushScreenSnapshotNow(settings.deviceId, highClarity = false)
                        }
                        triggerWake()
                        true to "Live screen started via Accessibility (no popup needed)."
                    }
                    ShizukuManager.status.value.isPrivilegedActive -> {
                        val settings = repository.getSettings()
                        ServiceStateBus.updateScreenMonitorState(true, 720, 1280)
                        pushScreenSnapshotNow(settings.deviceId, highClarity = false)
                        triggerWake()
                        true to "Live screen started via Shizuku."
                    }
                    ScreenConsentActivity.launch(appCtx) -> {
                        triggerWake()
                        true to "Screen share consent requested on Host phone."
                    }
                    else -> {
                        false to "Enable Accessibility (OFF/ON once after update) or tap Screen Share on Host phone."
                    }
                }
            }
            "screen_stop" -> {
                RemoteControlAccessibilityService.setLiveScreenMode(false)
                ScreenMonitorService.stop(appCtx)
                forceScreenSnapshotOnce = false
                triggerWake()
                true to "Screen share stopped."
            }
            "capture_screen" -> {
                val settings = repository.getSettings()
                if (!ScreenMonitorService.hasActiveGrant && RemoteControlAccessibilityService.canTakeScreenshots()) {
                    RemoteControlAccessibilityService.captureScreenshotJpegSuspend(
                        maxWidth = 720,
                        quality = 68,
                        maxBytes = 195_000,
                        minIntervalMs = 800L,
                        publishToBus = true
                    )
                }
                val ok = pushScreenSnapshotNow(settings.deviceId, highClarity = true)
                forceScreenSnapshotOnce = !ok
                if (ok) true to "Screen snapshot sent."
                else false to "No live screen frame yet. Toggle Accessibility OFF/ON, start Screen Share, or enable Shizuku."
            }
            "capture_camera" -> {
                val settings = repository.getSettings()
                val ok = pushCameraSnapshotNow(settings.deviceId, highClarity = true)
                forceCameraSnapshotOnce = !ok
                if (ok) true to "Camera snapshot sent."
                else false to "No live camera frame yet. Start Camera first."
            }
            "stream_quality" -> {
                when (commandText.trim().lowercase()) {
                    "eco" -> {
                        streamQualityMode = "ECO"
                        relayEcoMode = true
                    }
                    "hd" -> {
                        streamQualityMode = "HD"
                        relayEcoMode = false
                    }
                    else -> {
                        streamQualityMode = "AUTO"
                        relayEcoMode = false
                    }
                }
                lastRelayedScreenSeq = -1L
                lastRelayedCameraSeq = -1L
                triggerWake()
                true to "Stream quality set to $streamQualityMode."
            }
            "viewer_pause" -> {
                viewerExplicitlyPaused = true
                true to "Cloud live relay paused to save CPU & quota."
            }
            "viewer_resume" -> {
                viewerExplicitlyPaused = false
                lastViewerActivityAtMs = System.currentTimeMillis()
                lastRelayedScreenSeq = -1L
                lastRelayedCameraSeq = -1L
                triggerWake()
                true to "Cloud live relay resumed."
            }
            "refresh_endpoint" -> {
                WebPortalService.refreshPortalEndpoint(appCtx)
                val diag = DeviceTelemetryHelper.inspectNetworkDiagnostics()
                val s = repository.getSettings()
                pushTelemetrySnapshot(s.deviceId, s.deviceName, s.vercelRelayUrl)
                triggerWake()
                val tsPart = diag.tailscaleIp?.let { " | Tailscale: $it" }.orEmpty()
                true to "LAN: ${diag.lanIp ?: ServiceStateBus.state.value.localIpAddress}$tsPart"
            }
            "tap" -> {
                val parts = commandText.split(",").mapNotNull { it.trim().toFloatOrNull() }
                if (parts.size < 2) {
                    false to "Invalid tap coordinates."
                } else {
                    val nx = parts[0].coerceIn(0f, 1f)
                    val ny = parts[1].coerceIn(0f, 1f)
                    val ok = RemoteControlAccessibilityService.instance?.performTap(nx, ny) == true ||
                        ShizukuManager.injectNormalizedTap(appCtx, nx, ny)
                    if (ok) {
                        if (RemoteControlAccessibilityService.isA11yLiveScreenActive) {
                            scope.launch {
                                delay(320L)
                                forceScreenSnapshotOnce = true
                                triggerWake()
                            }
                        } else {
                            forceScreenSnapshotOnce = true
                        }
                        true to "Tap (%.2f, %.2f)".format(nx, ny)
                    } else {
                        false to "Enable Accessibility or Shizuku on Host phone for remote touch."
                    }
                }
            }
            "swipe" -> {
                val parts = commandText.split(",").mapNotNull { it.trim().toFloatOrNull() }
                if (parts.size < 4) {
                    false to "Invalid swipe coordinates."
                } else {
                    val x1 = parts[0].coerceIn(0f, 1f)
                    val y1 = parts[1].coerceIn(0f, 1f)
                    val x2 = parts[2].coerceIn(0f, 1f)
                    val y2 = parts[3].coerceIn(0f, 1f)
                    val dur = parts.getOrNull(4)?.toLong()?.coerceIn(80L, 1500L) ?: 280L
                    val ok = RemoteControlAccessibilityService.instance?.performSwipe(x1, y1, x2, y2, dur) == true ||
                        ShizukuManager.injectNormalizedSwipe(appCtx, x1, y1, x2, y2, dur)
                    if (ok) {
                        if (RemoteControlAccessibilityService.isA11yLiveScreenActive) {
                            scope.launch {
                                delay(400L)
                                forceScreenSnapshotOnce = true
                                triggerWake()
                            }
                        } else {
                            forceScreenSnapshotOnce = true
                        }
                        true to "Swipe sent."
                    } else {
                        false to "Enable Accessibility or Shizuku on Host phone for remote swipe."
                    }
                }
            }
            "mic_start" -> {
                if (hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    RemoteBridgeActivity.launchViaBridgeOrDirect(appCtx, RemoteBridgeActivity.ACTION_MIC)
                    true to "Remote mic started."
                } else {
                    false to "Microphone permission missing on Host phone."
                }
            }
            "mic_stop" -> {
                RemoteMicService.stop(appCtx)
                true to "Remote mic stopped."
            }
            "admin_stop_all" -> {
                val st = ServiceStateBus.state.value
                RemoteControlAccessibilityService.setLiveScreenMode(false)
                if (st.isCallRecording) CallRecorderService.stop(appCtx)
                if (st.isCameraStreaming) RemoteCameraService.stop(appCtx)
                if (st.isScreenMonitoring) ScreenMonitorService.stop(appCtx)
                if (st.isMicExchangeActive) RemoteMicService.stop(appCtx)
                AntiTheftSirenManager.stopSiren(appCtx, reason = "DirectPairStopAll")
                true to "All active sessions stopped."
            }
            "admin_run_cmd" -> {
                val raw = commandText.ifBlank { "status" }
                val res = AdminCommandRunner.execute(
                    context = appCtx,
                    rawCommand = raw,
                    origin = "DirectPair",
                    onSyncNow = { scope.launch { repository.syncAllPending() } },
                    onRestartHost = { WebPortalService.start(appCtx) },
                    onSirenControl = { start ->
                        if (start) AntiTheftSirenManager.startSiren(appCtx, reason = "DirectPair", durationSec = 120)
                        else AntiTheftSirenManager.stopSiren(appCtx, reason = "DirectPair")
                    }
                )
                res.ok to res.output
            }
            "clear_alerts" -> {
                val devId = repository.getSettings().deviceId
                val res = pairRepo.clearAlerts(devId)
                res.isSuccess to if (res.isSuccess) "Alerts cleared." else "Failed to clear alerts."
            }
            else -> {
                val toolRes = DirectHostToolHandlers.handleToolCommand(
                    type = type,
                    commandText = commandText,
                    appCtx = appCtx,
                    repository = repository,
                    scope = scope
                )
                if (toolRes != null) {
                    toolRes
                } else {
                    val raw = if (commandText.isNotBlank()) "$type $commandText" else type
                    val res = AdminCommandRunner.execute(
                        context = appCtx,
                        rawCommand = raw,
                        origin = "DirectPair",
                        onSyncNow = { scope.launch { repository.syncAllPending() } },
                        onRestartHost = { WebPortalService.start(appCtx) },
                        onSirenControl = { start ->
                            if (start) AntiTheftSirenManager.startSiren(appCtx, reason = "DirectPair", durationSec = 120)
                            else AntiTheftSirenManager.stopSiren(appCtx, reason = "DirectPair")
                        }
                    )
                    res.ok to res.output
                }
            }
        }
    }

    private fun performNav(action: String): Pair<Boolean, String> {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null && svc.performGlobalNav(action)) return true to "Sent $action."
        if (ShizukuManager.injectNav(action)) return true to "Sent $action via Shizuku."
        return false to "Enable Accessibility or Shizuku on Host phone."
    }

    private suspend fun pushTelemetrySnapshot(deviceId: String, deviceName: String, vercelUrl: String) {
        if (deviceId.isBlank()) return
        val st = ServiceStateBus.state.value
        val netDiag = DeviceTelemetryHelper.inspectNetworkDiagnostics()
        val bestLocalIp = netDiag.lanIp?.takeIf { it.isNotBlank() && it != "0.0.0.0" } ?: st.localIpAddress
        val tailscaleIp = netDiag.tailscaleIp.orEmpty()
        val batPct = readBatteryPercent()
        val a11yReady = RemoteControlAccessibilityService.isServiceBound()
        val shizukuActive = runCatching { ShizukuManager.status.value.isPrivilegedActive }.getOrDefault(false)
        pairRepo.syncHostDeviceTelemetry(
            DirectDeviceTelemetry(
                deviceId = deviceId,
                deviceName = deviceName.ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" },
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                androidVersion = "Android ${Build.VERSION.RELEASE}",
                online = true,
                batteryPercent = batPct,
                accessibilityReady = a11yReady,
                vercelUrl = vercelUrl,
                controllerUids = activeControllerUids,
                localIp = bestLocalIp,
                tailscaleIp = tailscaleIp,
                lastEvent = st.lastWebEvent.orEmpty(),
                sirenActive = st.sirenActive,
                cameraStreaming = st.isCameraStreaming,
                screenMonitoring = st.isScreenMonitoring,
                micActive = st.isMicExchangeActive,
                emiLocked = st.isEmiLocked,
                shizukuReady = shizukuActive,
                gpsLat = st.gpsLat,
                gpsLon = st.gpsLon
            )
        )
    }

    private fun readBatteryPercent(): Int {
        return runCatching {
            val sticky = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100)
            else {
                val bm = appCtx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 100
            }
        }.getOrDefault(100)
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appCtx, permission) == PackageManager.PERMISSION_GRANTED

    private fun startLiveFrameRelay() {
        liveRelayJob?.cancel()
        startMicAudioRelay()
        startAlertFeedRelay()
        liveRelayJob = scope.launch {
            var lastScreenPushAt = 0L
            var lastCameraPushAt = 0L
            var cachedDeviceId = ""
            var lastDeviceLookupAt = 0L
            var cameraActiveSinceMs = 0L
            var screenActiveSinceMs = 0L
            var lastNoFrameDiagMs = 0L
            var prevCameraStreaming = false
            var prevScreenMonitoring = false
            var viewerPausedSinceMs = 0L
            while (isActive) {
                if (pairRepo.currentUserId().isNullOrBlank()) break
                val now = System.currentTimeMillis()
                if (cachedDeviceId.isBlank() || now - lastDeviceLookupAt > 15_000L) {
                    cachedDeviceId = runCatching { repository.getSettings().deviceId }.getOrDefault("")
                    lastDeviceLookupAt = now
                }
                if (cachedDeviceId.isNotBlank()) {
                    val st = ServiceStateBus.state.value
                    if (st.isCameraStreaming != prevCameraStreaming) {
                        prevCameraStreaming = st.isCameraStreaming
                        cameraActiveSinceMs = if (st.isCameraStreaming) now else 0L
                        triggerWake()
                    }
                    if (st.isScreenMonitoring != prevScreenMonitoring) {
                        prevScreenMonitoring = st.isScreenMonitoring
                        screenActiveSinceMs = if (st.isScreenMonitoring) now else 0L
                        triggerWake()
                    }

                    // Auto-stop active camera/mic/screen hardware so Android 16-17 indicators never stay stuck ON
                    val anyActiveMedia = st.isCameraStreaming ||
                        WebPortalService.isInlineCameraActive ||
                        st.isMicExchangeActive ||
                        WebPortalService.isInlineMicActive ||
                        st.isScreenMonitoring
                    if (viewerExplicitlyPaused) {
                        if (viewerPausedSinceMs == 0L) viewerPausedSinceMs = now
                    } else {
                        viewerPausedSinceMs = 0L
                    }
                    if (anyActiveMedia && !forceScreenSnapshotOnce && !forceCameraSnapshotOnce) {
                        val rtcHost = (appCtx as? com.example.DroidLinkApp)?.webRtcHost
                        val hasRtcPeer = rtcHost?.hasAnyConnectedSession() == true
                        val hasWebViewer = RemoteSessionWatchdog.hasRecentLocalWebActivity()
                        val hasP2pViewer = isP2pViewerActive(windowMs = 15_000L)
                        val lastDirectViewerMs = maxOf(lastViewerActivityAtMs, lastP2pViewerSeenAtMs)
                        val pausedTooLong = viewerExplicitlyPaused &&
                            viewerPausedSinceMs > 0L &&
                            (now - viewerPausedSinceMs) >= 10_000L
                        val idleTooLong = !hasRtcPeer &&
                            !hasWebViewer &&
                            !hasP2pViewer &&
                            !RemoteSessionWatchdog.isWithinHandoverGrace(now) &&
                            lastDirectViewerMs > 0L &&
                            (now - lastDirectViewerMs) >= 45_000L
                        if (pausedTooLong || idleTooLong) {
                            viewerPausedSinceMs = 0L
                            RemoteSessionWatchdog.stopAllRemoteMedia(
                                appCtx,
                                if (pausedTooLong) {
                                    "Viewer paused — camera & mic stopped automatically"
                                } else {
                                    "Viewer idle — camera & mic stopped automatically"
                                }
                            )
                            delay(1500L)
                            continue
                        }
                    }

                    val ecoNow = effectiveEcoMode()
                    val minInterval = if (ecoNow) 3200L else 1250L
                    if (viewerExplicitlyPaused && !forceScreenSnapshotOnce && !forceCameraSnapshotOnce) {
                        delay(1500L)
                        continue
                    }
                    // When a viewer is actively pulling frames directly over Tailscale/LAN P2P,
                    // skip redundant Firestore Base64 uploads to save up to 95% cloud quota.
                    if (isP2pViewerActive() && !forceScreenSnapshotOnce && !forceCameraSnapshotOnce) {
                        delay(1400L)
                        continue
                    }

                    // --- Screen live relay ---
                    if (st.isScreenMonitoring || RemoteControlAccessibilityService.isA11yLiveScreenActive || forceScreenSnapshotOnce) {
                        if (ScreenMonitorService.hasActiveGrant && RemoteControlAccessibilityService.isA11yLiveScreenActive) {
                            RemoteControlAccessibilityService.isA11yLiveScreenActive = false
                        }
                        if (!ScreenMonitorService.hasActiveGrant &&
                            RemoteControlAccessibilityService.isA11yLiveScreenActive &&
                            (forceScreenSnapshotOnce || now - lastScreenPushAt >= minInterval)
                        ) {
                            RemoteControlAccessibilityService.captureScreenshotJpegSuspend(
                                maxWidth = if (forceScreenSnapshotOnce) 720 else if (ecoNow) 420 else 580,
                                quality = if (forceScreenSnapshotOnce) 68 else if (ecoNow) 44 else 56,
                                maxBytes = if (forceScreenSnapshotOnce) 195_000 else if (ecoNow) 95_000 else 155_000,
                                minIntervalMs = 1050L,
                                publishToBus = true
                            )
                        }
                        val seq = ServiceStateBus.screenFrameSeq.get()
                        val shouldPush = forceScreenSnapshotOnce ||
                            !lastScreenPushActive ||
                            (now - lastScreenPushAt >= minInterval && seq != lastRelayedScreenSeq) ||
                            (now - lastScreenPushAt >= 2800L && ServiceStateBus.latestScreenFrame == null && (st.shizukuServiceBound || RemoteControlAccessibilityService.canTakeScreenshots()))
                        if (shouldPush) {
                            val ok = pushScreenSnapshotNow(cachedDeviceId, highClarity = forceScreenSnapshotOnce)
                            if (ok) {
                                lastScreenPushAt = now
                                val wasActive = lastScreenPushActive
                                lastScreenPushActive = st.isScreenMonitoring || RemoteControlAccessibilityService.isA11yLiveScreenActive
                                forceScreenSnapshotOnce = false
                                if (!wasActive && lastScreenPushActive) triggerWake()
                            } else if (!st.isScreenMonitoring && !st.shizukuServiceBound && !RemoteControlAccessibilityService.canTakeScreenshots()) {
                                forceScreenSnapshotOnce = false
                            } else if (st.isScreenMonitoring &&
                                ServiceStateBus.latestScreenFrame == null &&
                                screenActiveSinceMs > 0L &&
                                now - screenActiveSinceMs >= 5_500L &&
                                now - lastNoFrameDiagMs >= 8_000L
                            ) {
                                lastNoFrameDiagMs = now
                                ServiceStateBus.setLastWebEvent("Screen share active but no frame captured yet")
                                triggerWake()
                            }
                        }
                    } else if (lastScreenPushActive) {
                        pairRepo.pushLiveFrame(
                            deviceId = cachedDeviceId,
                            channel = "screen",
                            frameBase64 = "",
                            width = 0,
                            height = 0,
                            seq = lastRelayedScreenSeq.coerceAtLeast(0L),
                            ts = now,
                            lens = "",
                            source = "stopped",
                            active = false
                        )
                        lastScreenPushActive = false
                        triggerWake()
                    }

                    // --- Camera live relay ---
                    if (st.isCameraStreaming || forceCameraSnapshotOnce) {
                        val seq = ServiceStateBus.cameraFrameSeq.get()
                        val shouldPush = forceCameraSnapshotOnce ||
                            !lastCameraPushActive ||
                            (now - lastCameraPushAt >= minInterval && seq != lastRelayedCameraSeq)
                        if (shouldPush) {
                            val ok = pushCameraSnapshotNow(cachedDeviceId, highClarity = forceCameraSnapshotOnce)
                            if (ok) {
                                lastCameraPushAt = now
                                val wasActive = lastCameraPushActive
                                lastCameraPushActive = st.isCameraStreaming
                                forceCameraSnapshotOnce = false
                                if (!wasActive && st.isCameraStreaming) triggerWake()
                            } else if (!st.isCameraStreaming) {
                                // Keep armed briefly while CameraX finishes launching from bridge
                                if (now - lastCameraPushAt > 12_000L && lastCameraPushAt > 0L) {
                                    forceCameraSnapshotOnce = false
                                }
                            } else if (ServiceStateBus.latestCameraFrame == null &&
                                cameraActiveSinceMs > 0L &&
                                now - cameraActiveSinceMs >= 5_500L &&
                                now - lastNoFrameDiagMs >= 8_000L
                            ) {
                                lastNoFrameDiagMs = now
                                val curEvent = ServiceStateBus.state.value.lastWebEvent.orEmpty()
                                if (!curEvent.contains("error", ignoreCase = true) && !curEvent.contains("fail", ignoreCase = true)) {
                                    ServiceStateBus.setLastWebEvent("Camera opened but no frames yet — retrying compatible lens")
                                }
                                triggerWake()
                            }
                        }
                    } else if (lastCameraPushActive) {
                        pairRepo.pushLiveFrame(
                            deviceId = cachedDeviceId,
                            channel = "camera",
                            frameBase64 = "",
                            width = 0,
                            height = 0,
                            seq = lastRelayedCameraSeq.coerceAtLeast(0L),
                            ts = now,
                            lens = if (st.cameraLensFacing == CameraSelector.LENS_FACING_FRONT) "front" else "back",
                            source = "stopped",
                            active = false
                        )
                        lastCameraPushActive = false
                        triggerWake()
                    }
                }
                val stNow = ServiceStateBus.state.value
                val anyMedia = stNow.isScreenMonitoring ||
                    stNow.isCameraStreaming ||
                    stNow.isMicExchangeActive ||
                    RemoteControlAccessibilityService.isA11yLiveScreenActive
                delay(
                    when {
                        !anyMedia -> 1200L
                        effectiveEcoMode() -> 850L
                        else -> 400L
                    }
                )
            }
        }
    }

    private suspend fun pushScreenSnapshotNow(deviceId: String, highClarity: Boolean): Boolean {
        if (deviceId.isBlank()) return false
        val rawSeq = ServiceStateBus.screenFrameSeq.get()
        val liveBytes = ServiceStateBus.latestScreenFrame
        val ecoNow = effectiveEcoMode()
        val (source, bytes) = if (liveBytes != null && liveBytes.isNotEmpty()) {
            val src = if (RemoteControlAccessibilityService.isA11yLiveScreenActive && !ScreenMonitorService.hasActiveGrant) "accessibility" else "screen_share"
            src to liveBytes
        } else {
            val a11yJpeg = if (RemoteControlAccessibilityService.canTakeScreenshots()) {
                RemoteControlAccessibilityService.captureScreenshotJpegSuspend(
                    maxWidth = if (highClarity) 720 else if (ecoNow) 420 else 580,
                    quality = if (highClarity) 68 else if (ecoNow) 44 else 56,
                    maxBytes = if (highClarity) 195_000 else if (ecoNow) 95_000 else 155_000,
                    minIntervalMs = 1050L,
                    publishToBus = true
                )
            } else null
            if (a11yJpeg != null && a11yJpeg.isNotEmpty()) {
                "accessibility" to a11yJpeg
            } else {
                val shizukuJpeg = ShizukuManager.captureScreenshotJpeg(
                    maxWidth = if (highClarity) 720 else if (ecoNow) 420 else 580,
                    quality = if (highClarity) 68 else if (ecoNow) 44 else 56,
                    maxBytes = if (highClarity) 195_000 else 145_000
                )
                if (shizukuJpeg != null && shizukuJpeg.isNotEmpty()) {
                    "shizuku" to shizukuJpeg
                } else {
                    return false
                }
            }
        }
        val maxW = if (highClarity) 720 else if (ecoNow) 420 else 580
        val quality = if (highClarity) 68 else if (ecoNow) 44 else 56
        val maxBytes = if (highClarity) 195_000 else if (ecoNow) 95_000 else 155_000
        val encoded = encodeRelayJpeg(bytes, maxW, quality, maxBytes) ?: return false
        val seqToStore = if (source == "shizuku" || source == "accessibility") System.currentTimeMillis() else rawSeq
        val res = pairRepo.pushLiveFrame(
            deviceId = deviceId,
            channel = "screen",
            frameBase64 = encoded.first,
            width = encoded.second,
            height = encoded.third,
            seq = seqToStore,
            ts = System.currentTimeMillis(),
            lens = "",
            source = source,
            active = ServiceStateBus.state.value.isScreenMonitoring || source == "shizuku" || source == "accessibility"
        )
        if (res.isSuccess) {
            lastRelayedScreenSeq = rawSeq
            return true
        }
        val err = res.exceptionOrNull()
        Log.w(TAG, "pushLiveFrame(screen) failed", err)
        ServiceStateBus.setLastWebEvent("Screen upload error: ${err?.localizedMessage ?: "network"}")
        return false
    }

    private suspend fun pushCameraSnapshotNow(deviceId: String, highClarity: Boolean): Boolean {
        if (deviceId.isBlank()) return false
        val rawSeq = ServiceStateBus.cameraFrameSeq.get()
        val liveBytes = ServiceStateBus.latestCameraFrame ?: return false
        if (liveBytes.isEmpty()) return false
        val ecoNow = effectiveEcoMode()
        val maxW = if (highClarity) 720 else if (ecoNow) 400 else 560
        val quality = if (highClarity) 68 else if (ecoNow) 44 else 56
        val maxBytes = if (highClarity) 195_000 else if (ecoNow) 90_000 else 150_000
        val encoded = encodeRelayJpeg(liveBytes, maxW, quality, maxBytes) ?: return false
        val lens = if (ServiceStateBus.state.value.cameraLensFacing == CameraSelector.LENS_FACING_FRONT) "front" else "back"
        val res = pairRepo.pushLiveFrame(
            deviceId = deviceId,
            channel = "camera",
            frameBase64 = encoded.first,
            width = encoded.second,
            height = encoded.third,
            seq = rawSeq,
            ts = System.currentTimeMillis(),
            lens = lens,
            source = "camera",
            active = ServiceStateBus.state.value.isCameraStreaming
        )
        if (res.isSuccess) {
            lastRelayedCameraSeq = rawSeq
            return true
        }
        val err = res.exceptionOrNull()
        Log.w(TAG, "pushLiveFrame(camera) failed", err)
        ServiceStateBus.setLastWebEvent("Camera upload error: ${err?.localizedMessage ?: "network"}")
        return false
    }

    private fun encodeRelayJpeg(
        rawBytes: ByteArray,
        maxWidth: Int,
        initialQuality: Int,
        maxRawBytes: Int
    ): Triple<String, Int, Int>? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sample = 1
            while ((srcW / sample) > maxWidth * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return null

            val targetW = maxWidth.coerceIn(240, 1080)
            val scaled = if (decoded.width > targetW) {
                val targetH = ((decoded.height.toFloat() / decoded.width.toFloat()) * targetW)
                    .toInt()
                    .coerceAtLeast(160)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
            try {
                var q = initialQuality.coerceIn(28, 82)
                var outBytes = ByteArray(0)
                while (q >= 24) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                    outBytes = out.toByteArray()
                    if (outBytes.size <= maxRawBytes) break
                    q -= 10
                }
                if (outBytes.isEmpty()) return null
                val b64 = Base64.encodeToString(outBytes, Base64.NO_WRAP)
                if (b64.length > 345_000) return null
                Triple(b64, scaled.width, scaled.height)
            } finally {
                scaled.recycle()
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun startMicAudioRelay() {
        micRelayJob?.cancel()
        micRelayJob = scope.launch {
            var seq = 1L
            var wasActive = false
            var cachedDeviceId = ""
            var lastLookupAt = 0L
            try {
                while (isActive) {
                    if (pairRepo.currentUserId().isNullOrBlank()) break
                    val now = System.currentTimeMillis()
                    if (cachedDeviceId.isBlank() || now - lastLookupAt > 15_000L) {
                        cachedDeviceId = runCatching { repository.getSettings().deviceId }.getOrDefault("")
                        lastLookupAt = now
                    }
                    val st = ServiceStateBus.state.value
                    if (cachedDeviceId.isNotBlank() && st.isMicExchangeActive && !st.isMicMuted && hasPerm(Manifest.permission.RECORD_AUDIO)) {
                        val chunk = micCapturer.captureNextChunk()
                        if (chunk != null) {
                            seq++
                            pairRepo.pushLiveFrame(
                                deviceId = cachedDeviceId,
                                channel = "mic",
                                frameBase64 = chunk.base64Pcm,
                                width = chunk.rmsLevel,
                                height = chunk.sampleRateHz,
                                seq = seq,
                                ts = System.currentTimeMillis(),
                                lens = "",
                                source = "mic_pcm8k",
                                active = true
                            )
                            wasActive = true
                        } else {
                            delay(600L)
                        }
                    } else {
                        if (wasActive) {
                            micCapturer.release()
                            if (cachedDeviceId.isNotBlank()) {
                                pairRepo.pushLiveFrame(
                                    deviceId = cachedDeviceId,
                                    channel = "mic",
                                    frameBase64 = "",
                                    width = 0,
                                    height = DirectMicAudioEngine.SAMPLE_RATE_HZ,
                                    seq = seq,
                                    ts = now,
                                    lens = "",
                                    source = "stopped",
                                    active = false
                                )
                            }
                            wasActive = false
                        }
                        delay(700L)
                    }
                }
            } finally {
                micCapturer.release()
            }
        }
    }

    private fun startAlertFeedRelay() {
        alertRelayJob?.cancel()
        alertRelayJob = scope.launch {
            var cachedDeviceId = ""
            var lastLookupAt = 0L
            while (isActive) {
                if (pairRepo.currentUserId().isNullOrBlank()) break
                val now = System.currentTimeMillis()
                if (cachedDeviceId.isBlank() || now - lastLookupAt > 20_000L) {
                    cachedDeviceId = runCatching { repository.getSettings().deviceId }.getOrDefault("")
                    lastLookupAt = now
                }
                if (cachedDeviceId.isNotBlank()) {
                    val st = ServiceStateBus.state.value
                    // SIM Change Alert
                    if (st.simChangeAlertActive && st.simChangeLastAlertAt > 0L && st.simChangeLastAlertAt != lastSimAlertStamp) {
                        lastSimAlertStamp = st.simChangeLastAlertAt
                        pairRepo.pushAlert(
                            deviceId = cachedDeviceId,
                            category = "sim",
                            severity = "critical",
                            title = "SIM Card Changed",
                            message = st.simChangeLastAlertMessage.ifBlank { "Host phone SIM changed." },
                            ts = st.simChangeLastAlertAt
                        )
                    }
                    // Geofence Breach Alert
                    if (st.geofenceBreached && st.geofenceLastAlertAt > 0L && st.geofenceLastAlertAt != lastGeofenceAlertStamp) {
                        lastGeofenceAlertStamp = st.geofenceLastAlertAt
                        pairRepo.pushAlert(
                            deviceId = cachedDeviceId,
                            category = "geofence",
                            severity = "critical",
                            title = "Geofence Alert",
                            message = st.geofenceLastAlertMessage.ifBlank { "Host exited safe zone." },
                            ts = st.geofenceLastAlertAt
                        )
                    }
                    // Siren Activated
                    if (st.sirenActive && !lastSirenAlertActive) {
                        pairRepo.pushAlert(
                            deviceId = cachedDeviceId,
                            category = "siren",
                            severity = "critical",
                            title = "Alarm Siren Active",
                            message = "Emergency anti-theft siren started on Host phone.",
                            ts = now
                        )
                    }
                    lastSirenAlertActive = st.sirenActive

                    // EMI Kiosk Lock Activated
                    if (st.isEmiLocked && !lastEmiAlertLocked) {
                        pairRepo.pushAlert(
                            deviceId = cachedDeviceId,
                            category = "emi",
                            severity = "warning",
                            title = "EMI Kiosk Locked",
                            message = "Host phone entered EMI payment lock screen.",
                            ts = now
                        )
                    }
                    lastEmiAlertLocked = st.isEmiLocked

                    // Low Battery Alert (cooldown 30 min)
                    val batPct = readBatteryPercent()
                    if (batPct in 1..20 && now - lastBatteryAlertAt > 30 * 60_000L) {
                        lastBatteryAlertAt = now
                        pairRepo.pushAlert(
                            deviceId = cachedDeviceId,
                            category = "battery",
                            severity = "warning",
                            title = "Low Battery ($batPct%)",
                            message = "Host phone battery dropped to $batPct%. Charge soon.",
                            ts = now
                        )
                    }
                }
                delay(4000L)
            }
        }
    }

    private fun stopListeners() {
        cmdListenerJob?.cancel()
        cmdListenerJob = null
        linkListenerJob?.cancel()
        linkListenerJob = null
        liveRelayJob?.cancel()
        liveRelayJob = null
        micRelayJob?.cancel()
        micRelayJob = null
        alertRelayJob?.cancel()
        alertRelayJob = null
        micCapturer.release()
    }

    fun stop() {
        if (activeInstance === this) activeInstance = null
        authListener?.let { listener ->
            runCatching { Firebase.auth.removeAuthStateListener(listener) }
        }
        authListener = null
        stopListeners()
        mainJob?.cancel()
        mainJob = null
        scope.cancel()
    }
}
