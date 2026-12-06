package com.example.service

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.DroidLinkApp
import com.example.data.model.CallMode
import com.example.data.remote.VercelRelayClient
import com.example.web.LocalWebPortalServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class WebPortalService : Service(), LifecycleOwner {

    companion object {
        const val ACTION_START = "com.example.action.PORTAL_START"
        const val ACTION_STOP = "com.example.action.PORTAL_STOP"
        const val ACTION_REFRESH_CAPS = "com.example.action.PORTAL_REFRESH_CAPS"
        const val ACTION_INLINE_CAMERA_START = "com.example.action.INLINE_CAMERA_START"
        const val ACTION_INLINE_CAMERA_STOP = "com.example.action.INLINE_CAMERA_STOP"
        const val ACTION_INLINE_CAMERA_SWITCH = "com.example.action.INLINE_CAMERA_SWITCH"
        const val ACTION_INLINE_CAMERA_TORCH = "com.example.action.INLINE_CAMERA_TORCH"
        const val ACTION_INLINE_MIC_START = "com.example.action.INLINE_MIC_START"
        const val ACTION_INLINE_MIC_STOP = "com.example.action.INLINE_MIC_STOP"
        const val ACTION_INLINE_MIC_MUTE = "com.example.action.INLINE_MIC_MUTE"
        const val ACTION_INLINE_MIC_SPEAKER = "com.example.action.INLINE_MIC_SPEAKER"
        const val ACTION_INLINE_REC_START = "com.example.action.INLINE_REC_START"
        const val ACTION_INLINE_REC_STOP = "com.example.action.INLINE_REC_STOP"

        private const val EXTRA_CALL_MODE = "extra_inline_call_mode"
        private const val EXTRA_PHONE_NUMBER = "extra_inline_phone_number"

        @Volatile
        var activeCameraFgsCapability: Boolean = false
            private set

        @Volatile
        var activeMicFgsCapability: Boolean = false
            private set

        @Volatile
        var isInlineCameraActive: Boolean = false
            private set

        @Volatile
        var isInlineMicActive: Boolean = false
            private set

        @Volatile
        var isInlineRecordingActive: Boolean = false
            private set

        fun hasCameraFgsCapability(): Boolean =
            ServiceStateBus.state.value.isPortalRunning && activeCameraFgsCapability

        fun hasMicFgsCapability(): Boolean =
            ServiceStateBus.state.value.isPortalRunning && activeMicFgsCapability

        fun start(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun refreshPrivilegedCapabilities(context: Context) {
            if (!ServiceStateBus.state.value.isPortalRunning) return
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_REFRESH_CAPS
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }

        fun startInlineCamera(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_CAMERA_START
            }
            runCatching { context.startService(intent) }
        }

        fun stopInlineCamera(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_CAMERA_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun switchInlineCamera(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_CAMERA_SWITCH
            }
            runCatching { context.startService(intent) }
        }

        fun toggleInlineTorch(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_CAMERA_TORCH
            }
            runCatching { context.startService(intent) }
        }

        fun startInlineMic(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_MIC_START
            }
            runCatching { context.startService(intent) }
        }

        fun stopInlineMic(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_MIC_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun toggleInlineMicMute(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_MIC_MUTE
            }
            runCatching { context.startService(intent) }
        }

        fun toggleInlineMicSpeaker(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_MIC_SPEAKER
            }
            runCatching { context.startService(intent) }
        }

        fun startInlineRecording(context: Context, mode: CallMode, phoneNumber: String = "") {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_REC_START
                putExtra(EXTRA_CALL_MODE, mode.name)
                putExtra(EXTRA_PHONE_NUMBER, phoneNumber)
            }
            runCatching { context.startService(intent) }
        }

        fun stopInlineRecording(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_INLINE_REC_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private lateinit var lifecycleRegistry: LifecycleRegistry
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private var webServer: LocalWebPortalServer? = null
    private var vercelRelay: VercelRelayClient? = null
    private var watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var emiWatchdogJob: Job? = null
    private var explicitlyStopped = false

    private var inlineCamera: InlineCameraController? = null
    private var inlineMic: InlineMicController? = null
    private var inlineRecorder: InlineCallRecorderController? = null

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry = LifecycleRegistry(this)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        val app = application as DroidLinkApp
        inlineCamera = InlineCameraController(app, this)
        inlineMic = InlineMicController(app)
        inlineRecorder = InlineCallRecorderController(app)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                explicitlyStopped = true
                emiWatchdogJob?.cancel()
                emiWatchdogJob = null
                GeofenceMonitor.onBreachUrgentSync = null
                SimChangeMonitor.onUrgentSync = null
                AntiTheftSirenManager.onUrgentSync = null
                SimChangeMonitor.unregisterSystemCallbacks(this)
                AntiTheftSirenManager.stopSiren(this, "Service stopped")
                inlineCamera?.stop(shutdownExecutor = true)
                inlineMic?.stop()
                inlineRecorder?.stop()
                isInlineCameraActive = false
                isInlineMicActive = false
                isInlineRecordingActive = false
                activeCameraFgsCapability = false
                activeMicFgsCapability = false
                ServiceStateBus.updateBackgroundMediaCapabilities(false, false)
                ScreenMonitorService.hardStop(this)
                DeviceTelemetryHelper.stopLiveLocationTracking(this)
                vercelRelay?.stop()
                vercelRelay = null
                webServer?.stop()
                webServer = null
                (application as? DroidLinkApp)?.webRtcHost?.closeAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INLINE_CAMERA_START -> {
                lifecycleRegistry.currentState = Lifecycle.State.STARTED
                lifecycleRegistry.currentState = Lifecycle.State.RESUMED
                isInlineCameraActive = true
                inlineCamera?.start {
                    isInlineCameraActive = false
                }
            }
            ACTION_INLINE_CAMERA_STOP -> {
                inlineCamera?.stop()
                isInlineCameraActive = false
            }
            ACTION_INLINE_CAMERA_SWITCH -> {
                inlineCamera?.switchLens()
            }
            ACTION_INLINE_CAMERA_TORCH -> {
                inlineCamera?.toggleTorch()
            }
            ACTION_INLINE_MIC_START -> {
                isInlineMicActive = true
                inlineMic?.start {
                    isInlineMicActive = false
                }
            }
            ACTION_INLINE_MIC_STOP -> {
                inlineMic?.stop()
                isInlineMicActive = false
            }
            ACTION_INLINE_MIC_MUTE -> {
                inlineMic?.toggleMute()
            }
            ACTION_INLINE_MIC_SPEAKER -> {
                inlineMic?.toggleSpeaker()
            }
            ACTION_INLINE_REC_START -> {
                val modeName = intent.getStringExtra(EXTRA_CALL_MODE) ?: CallMode.ONLINE_VOIP.name
                val mode = runCatching { CallMode.valueOf(modeName) }.getOrDefault(CallMode.ONLINE_VOIP)
                val phoneNumber = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
                isInlineRecordingActive = true
                inlineRecorder?.start(mode, phoneNumber) {
                    isInlineRecordingActive = false
                }
            }
            ACTION_INLINE_REC_STOP -> {
                inlineRecorder?.stop {
                    isInlineRecordingActive = false
                }
            }
            ACTION_REFRESH_CAPS -> {
                val url = ServiceStateBus.state.value.portalUrl
                    ?: "http://${ServiceStateBus.state.value.localIpAddress}:8080"
                startForegroundInternal(url)
            }
            ACTION_START, null -> {
                explicitlyStopped = false
                val app = application as DroidLinkApp
                val loadedSettings = runBlocking { app.repository.getSettings() }
                NotificationHelper.setNotificationsHiddenSync(this, loadedSettings.hideMobileNotifications)
                val port = loadedSettings.portalPort
                val existingServer = webServer
                val url = if (existingServer != null) {
                    ServiceStateBus.state.value.portalUrl ?: "http://${ServiceStateBus.state.value.localIpAddress}:$port"
                } else {
                    val server = LocalWebPortalServer(this, app.repository, app.webRtcHost).also {
                        webServer = it
                    }
                    try {
                        server.start(port)
                    } catch (_: Exception) {
                        server.start(port + 1)
                    }
                }
                val relay = vercelRelay ?: VercelRelayClient(this, app.repository, app.webRtcHost).also {
                    vercelRelay = it
                }
                GeofenceMonitor.onBreachUrgentSync = { relay.wakeNow() }
                SimChangeMonitor.onUrgentSync = { relay.wakeNow() }
                AntiTheftSirenManager.onUrgentSync = { relay.wakeNow() }
                SimChangeMonitor.registerSystemCallbacks(this)
                SimChangeMonitor.evaluateAsync(this)
                relay.start()
                DeviceTelemetryHelper.startLiveLocationTracking(this)
                startEmiWatchdog()
                startForegroundInternal(url)
            }
        }
        return START_STICKY
    }

    private fun startEmiWatchdog() {
        if (emiWatchdogJob?.isActive == true) return
        emiWatchdogJob = watchdogScope.launch {
            while (isActive) {
                runCatching { EmiLockManager.evaluateAndEnforce(this@WebPortalService) }
                delay(15_000L)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as? DroidLinkApp
        val alwaysOn = app?.let { runBlocking { it.repository.getSettings().keepAlwaysOn } } ?: false
        if (alwaysOn && !explicitlyStopped) {
            val restartIntent = Intent(applicationContext, BootCompletedReceiver::class.java).apply {
                action = BootCompletedReceiver.ACTION_RESTART_PORTAL_HOST
            }
            val pending = PendingIntent.getBroadcast(
                applicationContext,
                7070,
                restartIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.set(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + 1200L,
                pending
            )
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startForegroundInternal(url: String) {
        val stopIntent = Intent(this, WebPortalService::class.java).apply { action = ACTION_STOP }
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Host Active",
            text = "Web Console ready: $url",
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_WEB_PORTAL
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasLoc = DeviceTelemetryHelper.hasLocationPermission(this)
            val hasCam = hasPerm(Manifest.permission.CAMERA)
            val hasMic = hasPerm(Manifest.permission.RECORD_AUDIO)
            val eligibleForWhileInUse = ServiceStateBus.state.value.isAppInForeground ||
                RemoteControlAccessibilityService.isServiceBound() ||
                DroidLinkDeviceAdminReceiver.isDeviceOwner(this) ||
                activeCameraFgsCapability ||
                activeMicFgsCapability

            var fullMask = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (hasLoc) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            val wantCam = eligibleForWhileInUse && hasCam
            val wantMic = eligibleForWhileInUse && hasMic
            if (wantCam) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (wantMic) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

            val upgraded = runCatching {
                startForeground(
                    NotificationHelper.NOTIF_ID_WEB_PORTAL,
                    notification,
                    fullMask
                )
            }.isSuccess

            if (upgraded) {
                activeCameraFgsCapability = wantCam
                activeMicFgsCapability = wantMic
            } else {
                val baseLocMask = if (hasLoc) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_WEB_PORTAL,
                        notification,
                        baseLocMask
                    )
                }.onFailure {
                    startForeground(
                        NotificationHelper.NOTIF_ID_WEB_PORTAL,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                }
                activeCameraFgsCapability = false
                activeMicFgsCapability = false
            }
            ServiceStateBus.updateBackgroundMediaCapabilities(
                cameraArmed = activeCameraFgsCapability,
                micArmed = activeMicFgsCapability
            )
        } else {
            activeCameraFgsCapability = hasPerm(Manifest.permission.CAMERA)
            activeMicFgsCapability = hasPerm(Manifest.permission.RECORD_AUDIO)
            ServiceStateBus.updateBackgroundMediaCapabilities(
                cameraArmed = activeCameraFgsCapability,
                micArmed = activeMicFgsCapability
            )
            startForeground(NotificationHelper.NOTIF_ID_WEB_PORTAL, notification)
        }
    }

    override fun onDestroy() {
        emiWatchdogJob?.cancel()
        emiWatchdogJob = null
        watchdogScope.cancel()
        GeofenceMonitor.onBreachUrgentSync = null
        SimChangeMonitor.onUrgentSync = null
        AntiTheftSirenManager.onUrgentSync = null
        SimChangeMonitor.unregisterSystemCallbacks(this)
        AntiTheftSirenManager.stopSiren(this, "Service destroyed")
        inlineCamera?.stop(shutdownExecutor = true)
        inlineMic?.stop()
        inlineRecorder?.destroy()
        isInlineCameraActive = false
        isInlineMicActive = false
        isInlineRecordingActive = false
        activeCameraFgsCapability = false
        activeMicFgsCapability = false
        ServiceStateBus.updateBackgroundMediaCapabilities(false, false)
        if (::lifecycleRegistry.isInitialized) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        DeviceTelemetryHelper.stopLiveLocationTracking(this)
        vercelRelay?.stop()
        vercelRelay = null
        webServer?.stop()
        webServer = null
        (application as? DroidLinkApp)?.webRtcHost?.closeAll()
        super.onDestroy()
    }
}
