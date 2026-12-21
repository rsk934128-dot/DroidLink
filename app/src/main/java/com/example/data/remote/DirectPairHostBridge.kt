package com.example.data.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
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

        fun wakeNow() {
            activeInstance?.triggerWake()
        }

        fun lastPublishError(): String = activeInstance?.lastLinkPublishError.orEmpty()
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
                    val pin = DirectPairRepository.normalizePin(settings.pairingPin)
                    if (DirectPairRepository.isValidPin(pin)) {
                        val nextHash = DirectPairRepository.hashPairingPin(pin)
                        if (nextHash != publishedPinHash) {
                            if (publishedPinHash.isNotBlank()) {
                                pairRepo.deactivatePairLinkByHash(publishedPinHash)
                            }
                            val res = pairRepo.publishHostPairLink(
                                pin = pin,
                                ownerEmail = pairRepo.currentUserEmail(),
                                ownerName = settings.deviceName.ifBlank { pairRepo.currentUserName() },
                                active = true
                            )
                            res.onSuccess { record ->
                                publishedPinHash = nextHash
                                activeControllerUids = record.controllerUids
                                lastLinkPublishError = ""
                                startPairLinkListener(nextHash)
                            }.onFailure { err ->
                                lastLinkPublishError = err.message.orEmpty()
                            }
                        } else if (linkListenerJob?.isActive != true) {
                            startPairLinkListener(publishedPinHash)
                        }
                    }
                    if (cmdListenerJob?.isActive != true) {
                        startCommandListener(uid)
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

    private suspend fun executeAndAck(hostUid: String, cmd: DirectCommandRecord) {
        val (ok, output) = runCatching {
            dispatchDirectCommand(cmd.type.trim(), cmd.commandText.orEmpty().trim())
        }.getOrElse { err ->
            false to (err.localizedMessage ?: "Command failed")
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
                    RemoteBridgeActivity.launchViaBridgeOrDirect(appCtx, RemoteBridgeActivity.ACTION_CAMERA)
                    true to "Camera service started."
                } else {
                    false to "Camera permission missing on Host phone."
                }
            }
            "camera_stop" -> {
                RemoteCameraService.stop(appCtx)
                true to "Camera service stopped."
            }
            "camera_switch" -> {
                RemoteCameraService.switchLens(appCtx)
                true to "Camera lens switched."
            }
            "camera_torch" -> {
                RemoteCameraService.toggleTorch(appCtx)
                true to "Flashlight toggled."
            }
            "screen_start" -> {
                if (ScreenConsentActivity.launch(appCtx)) true to "Screen share consent requested."
                else false to "Could not start screen share."
            }
            "screen_stop" -> {
                ScreenMonitorService.stop(appCtx)
                true to "Screen share stopped."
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
            else -> {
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

    private fun performNav(action: String): Pair<Boolean, String> {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null && svc.performGlobalNav(action)) return true to "Sent $action."
        if (ShizukuManager.injectNav(action)) return true to "Sent $action via Shizuku."
        return false to "Enable Accessibility or Shizuku on Host phone."
    }

    private suspend fun pushTelemetrySnapshot(deviceId: String, deviceName: String, vercelUrl: String) {
        if (deviceId.isBlank()) return
        val st = ServiceStateBus.state.value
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
                localIp = st.localIpAddress,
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

    private fun stopListeners() {
        cmdListenerJob?.cancel()
        cmdListenerJob = null
        linkListenerJob?.cancel()
        linkListenerJob = null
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
