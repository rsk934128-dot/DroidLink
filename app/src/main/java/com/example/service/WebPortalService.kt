package com.example.service

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import android.util.Log
import com.example.DroidLinkApp
import com.example.data.model.CallMode
import com.example.data.remote.DirectPairHostBridge
import com.example.data.remote.VercelRelayClient
import com.example.web.LocalWebPortalServer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WebPortalService : Service(), LifecycleOwner {

    companion object {
        const val ACTION_START = "com.example.action.PORTAL_START"
        const val ACTION_STOP = "com.example.action.PORTAL_STOP"
        const val ACTION_REFRESH_CAPS = "com.example.action.PORTAL_REFRESH_CAPS"
        const val ACTION_REFRESH_ENDPOINT = "com.example.action.PORTAL_REFRESH_ENDPOINT"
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
        var isServiceActive: Boolean = false
            private set

        @Volatile
        var isInlineRecordingActive: Boolean = false
            private set

        @Volatile
        private var lastStartRequestMs: Long = 0L
        private val startLock = Any()

        fun hasCameraFgsCapability(): Boolean =
            ServiceStateBus.state.value.isPortalRunning && activeCameraFgsCapability

        fun hasMicFgsCapability(): Boolean =
            ServiceStateBus.state.value.isPortalRunning && activeMicFgsCapability

        fun canStartForegroundFromBackground(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            if (ServiceStateBus.state.value.isAppInForeground) return true
            if (RemoteControlAccessibilityService.isServiceBound()) return true
            if (DroidLinkDeviceAdminReceiver.isDeviceOwner(context)) return true
            val pm = runCatching {
                context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            }.getOrNull()
            return pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }

        fun start(context: Context, fromBackground: Boolean = false) {
            synchronized(startLock) {
                if (isServiceActive && ServiceStateBus.state.value.isPortalRunning) {
                    VercelRelayClient.wakeActiveRelay()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (!isServiceActive && now - lastStartRequestMs < 1_500L) return
                if (fromBackground && !canStartForegroundFromBackground(context)) {
                    scheduleKeepaliveAlarm(context.applicationContext)
                    NotificationHelper.showResumeHostNotification(context.applicationContext)
                    ServiceStateBus.setLastWebEvent(
                        if (NotificationHelper.canShowInteractiveNotifications(context)) {
                            "Background host deferred until battery optimization is Unrestricted or app is opened"
                        } else {
                            "Always-On background keepalive active (notifications OFF) — enable Unrestricted Battery or Accessibility for instant FGS"
                        }
                    )
                    return
                }
                val intent = Intent(context, WebPortalService::class.java).apply { action = ACTION_START }
                if (isServiceActive) {
                    runCatching { context.startService(intent) }
                    return
                }
                lastStartRequestMs = now
                val started = if (!fromBackground && ServiceStateBus.state.value.isAppInForeground) {
                    runCatching { context.startService(intent) }
                        .recoverCatching { ContextCompat.startForegroundService(context, intent) }
                } else {
                    runCatching { ContextCompat.startForegroundService(context, intent) }
                        .recoverCatching {
                            if (ServiceStateBus.state.value.isAppInForeground) {
                                context.startService(intent)
                            } else {
                                throw it
                            }
                        }
                }
                started.onFailure { err ->
                    lastStartRequestMs = 0L
                    if (ServiceStateBus.state.value.isAppInForeground) {
                        ServiceStateBus.setLastWebEvent(
                            "Host start deferred: ${err.localizedMessage ?: "OS restriction"}"
                        )
                    } else {
                        scheduleKeepaliveAlarm(context.applicationContext)
                        NotificationHelper.showResumeHostNotification(context.applicationContext)
                        ServiceStateBus.setLastWebEvent(
                            "Host background start deferred: ${err.localizedMessage ?: "OS restriction"}"
                        )
                    }
                }
            }
        }

        private fun keepalivePendingIntent(context: Context, flags: Int): PendingIntent? {
            val appCtx = context.applicationContext
            val restartIntent = Intent(appCtx, BootCompletedReceiver::class.java).apply {
                action = BootCompletedReceiver.ACTION_RESTART_PORTAL_HOST
            }
            return PendingIntent.getBroadcast(
                appCtx,
                7071,
                restartIntent,
                flags
            )
        }

        fun scheduleKeepaliveAlarm(context: Context, delayMs: Long = 60_000L) {
            runCatching {
                val appCtx = context.applicationContext
                val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pending = keepalivePendingIntent(
                    appCtx,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ) ?: return
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(1_000L),
                    pending
                )
            }
        }

        fun cancelKeepaliveAlarm(context: Context) {
            runCatching {
                val appCtx = context.applicationContext
                val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pending = keepalivePendingIntent(
                    appCtx,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                ) ?: return
                alarmManager.cancel(pending)
                pending.cancel()
            }
        }

        fun refreshPrivilegedCapabilities(context: Context) {
            if (!isServiceActive || !ServiceStateBus.state.value.isPortalRunning) return
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_REFRESH_CAPS
            }
            runCatching { context.startService(intent) }
        }

        fun refreshPortalEndpoint(context: Context) {
            if (!isServiceActive || !ServiceStateBus.state.value.isPortalRunning) return
            val intent = Intent(context, WebPortalService::class.java).apply {
                action = ACTION_REFRESH_ENDPOINT
            }
            runCatching { context.startService(intent) }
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
    private var directPairBridge: DirectPairHostBridge? = null
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, err ->
        Log.w("WebPortalService", "Unhandled service coroutine error", err)
    }
    private var watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineExceptionHandler)
    private var emiWatchdogJob: Job? = null
    private var portalStartJob: Job? = null
    private var explicitlyStopped = false
    private var isForegroundPromoted = false

    private var inlineCamera: InlineCameraController? = null
    private var inlineMic: InlineMicController? = null
    private var inlineRecorder: InlineCallRecorderController? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var wasWifiActive: Boolean = false
    @Volatile
    private var activePortalPort: Int = 8080

    override fun onCreate() {
        super.onCreate()
        isServiceActive = true
        lifecycleRegistry = LifecycleRegistry(this)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        val app = application as? DroidLinkApp ?: applicationContext as? DroidLinkApp
        if (app != null) {
            inlineCamera = InlineCameraController(app, this)
            inlineMic = InlineMicController(app)
            inlineRecorder = InlineCallRecorderController(app)
        }
        registerNetworkWatchCallback()
    }

    private fun isWifiCurrentlyActive(cm: ConnectivityManager?): Boolean {
        if (cm == null) return false
        return runCatching {
            val activeNet = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    private fun handleNetworkTopologyChanged(checkWifiDrop: Boolean) {
        val cm = connectivityManager
        val wifiNow = isWifiCurrentlyActive(cm)
        if (checkWifiDrop && wasWifiActive && !wifiNow) {
            DirectPairHostBridge.emitSystemAlert(
                category = "system",
                severity = "warning",
                title = "Wi-Fi Disconnected",
                message = "Host switched off Wi-Fi. Routing via Tailscale / mobile data if available.",
                debounceKey = "wifi_off"
            )
            ServiceStateBus.setLastWebEvent("Wi-Fi switched off — checking Tailscale / mobile fallback")
        }
        wasWifiActive = wifiNow
        if (isServiceActive && ServiceStateBus.state.value.isPortalRunning) {
            val newIp = DeviceTelemetryHelper.getLocalIpAddress()
            val newUrl = "http://$newIp:$activePortalPort"
            ServiceStateBus.updatePortalState(true, newUrl, newIp)
            NotificationHelper.refreshActivePortalNotification(this)
        }
        DirectPairHostBridge.wakeNow()
        VercelRelayClient.wakeActiveRelay()
    }

    private fun registerNetworkWatchCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        wasWifiActive = isWifiCurrentlyActive(cm)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkTopologyChanged(checkWifiDrop = false)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                handleNetworkTopologyChanged(checkWifiDrop = true)
            }

            override fun onLost(network: Network) {
                handleNetworkTopologyChanged(checkWifiDrop = true)
            }
        }
        networkCallback = callback
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, callback)
        }.onFailure {
            networkCallback = null
        }
    }

    private fun unregisterNetworkWatchCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                explicitlyStopped = true
                cancelKeepaliveAlarm(applicationContext)
                portalStartJob?.cancel()
                portalStartJob = null
                emiWatchdogJob?.cancel()
                emiWatchdogJob = null
                GeofenceMonitor.onBreachUrgentSync = null
                SimChangeMonitor.onUrgentSync = null
                AntiTheftSirenManager.onUrgentSync = null
                SimChangeMonitor.unregisterSystemCallbacks(this)
                unregisterNetworkWatchCallback()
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
                isServiceActive = false
                isForegroundPromoted = false
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INLINE_CAMERA_START -> {
                if (!isForegroundPromoted) {
                    val url = ServiceStateBus.state.value.portalUrl
                        ?: "http://${ServiceStateBus.state.value.localIpAddress}:$activePortalPort"
                    startForegroundInternal(url)
                }
                if (!isInlineCameraActive && ServiceStateBus.state.value.isCameraStreaming) {
                    runCatching {
                        startService(Intent(this, RemoteCameraService::class.java).setAction(RemoteCameraService.ACTION_STOP))
                    }
                }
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
                if (::lifecycleRegistry.isInitialized && lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    lifecycleRegistry.currentState = Lifecycle.State.STARTED
                }
            }
            ACTION_INLINE_CAMERA_SWITCH -> {
                inlineCamera?.switchLens()
            }
            ACTION_INLINE_CAMERA_TORCH -> {
                inlineCamera?.toggleTorch()
            }
            ACTION_INLINE_MIC_START -> {
                if (!isForegroundPromoted) {
                    val url = ServiceStateBus.state.value.portalUrl
                        ?: "http://${ServiceStateBus.state.value.localIpAddress}:$activePortalPort"
                    startForegroundInternal(url)
                }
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
                if (!isForegroundPromoted) {
                    val url = ServiceStateBus.state.value.portalUrl
                        ?: "http://${ServiceStateBus.state.value.localIpAddress}:$activePortalPort"
                    startForegroundInternal(url)
                }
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
                    ?: "http://${ServiceStateBus.state.value.localIpAddress}:$activePortalPort"
                startForegroundInternal(url)
                ServiceStateBus.setAccessibilityEnabled(RemoteControlAccessibilityService.isServiceBound())
                VercelRelayClient.wakeActiveRelay()
            }
            ACTION_REFRESH_ENDPOINT -> {
                val newIp = DeviceTelemetryHelper.getLocalIpAddress()
                val existingUrl = ServiceStateBus.state.value.portalUrl
                val parsedPort = runCatching {
                    android.net.Uri.parse(existingUrl).port.takeIf { it > 0 }
                }.getOrNull() ?: activePortalPort
                activePortalPort = parsedPort
                val newUrl = "http://$newIp:$parsedPort"
                ServiceStateBus.updatePortalState(true, newUrl, newIp)
                NotificationHelper.refreshActivePortalNotification(this)
            }
            ACTION_START, null -> {
                explicitlyStopped = false
                isServiceActive = true
                val initialUrl = ServiceStateBus.state.value.portalUrl
                    ?: "http://${ServiceStateBus.state.value.localIpAddress}:8080"
                val promoted = startForegroundInternal(initialUrl)
                if (!promoted) {
                    isServiceActive = false
                    lastStartRequestMs = 0L
                    ServiceStateBus.updatePortalState(false, null, ServiceStateBus.state.value.localIpAddress)
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (portalStartJob?.isActive != true) {
                    portalStartJob = watchdogScope.launch {
                        runCatching {
                            val app = application as? DroidLinkApp ?: applicationContext as? DroidLinkApp
                                ?: return@launch
                            val loadedSettings = app.repository.getSettings()
                            ServiceStateBus.setKeepAlwaysOnCached(loadedSettings.keepAlwaysOn)
                            if (explicitlyStopped) return@launch
                            NotificationHelper.setNotificationsHiddenSync(
                                this@WebPortalService,
                                loadedSettings.hideMobileNotifications
                            )
                            val port = loadedSettings.portalPort
                            activePortalPort = port
                            val existingServer = webServer
                            val url = if (existingServer != null) {
                                ServiceStateBus.state.value.portalUrl
                                    ?: "http://${ServiceStateBus.state.value.localIpAddress}:$port"
                            } else {
                                val server = LocalWebPortalServer(
                                    this@WebPortalService,
                                    app.repository,
                                    app.webRtcHost
                                ).also {
                                    webServer = it
                                }
                                runCatching { server.start(port) }
                                    .recoverCatching { server.start(port + 1) }
                                    .recoverCatching { server.start(0) }
                                    .getOrElse {
                                        val fallbackIp = DeviceTelemetryHelper.getLocalIpAddress()
                                        val fallbackUrl = "http://$fallbackIp:$port"
                                        ServiceStateBus.updatePortalState(true, fallbackUrl, fallbackIp)
                                        fallbackUrl
                                    }
                            }
                            if (explicitlyStopped) {
                                webServer?.stop()
                                webServer = null
                                return@launch
                            }
                            val relay = vercelRelay ?: VercelRelayClient(
                                this@WebPortalService,
                                app.repository,
                                app.webRtcHost
                            ).also {
                                vercelRelay = it
                            }
                            GeofenceMonitor.onBreachUrgentSync = {
                                relay.wakeNow()
                                DirectPairHostBridge.wakeNow()
                            }
                            SimChangeMonitor.onUrgentSync = {
                                relay.wakeNow()
                                DirectPairHostBridge.wakeNow()
                            }
                            AntiTheftSirenManager.onUrgentSync = {
                                relay.wakeNow()
                                DirectPairHostBridge.wakeNow()
                            }
                            runCatching { SimChangeMonitor.registerSystemCallbacks(this@WebPortalService) }
                            SimChangeMonitor.evaluateAsync(this@WebPortalService)
                            if (loadedSettings.keepAlwaysOn) {
                                scheduleKeepaliveAlarm(applicationContext)
                            } else {
                                cancelKeepaliveAlarm(applicationContext)
                            }
                            relay.start()
                            val bridge = DirectPairHostBridge.ensureStarted(
                                applicationContext,
                                app.repository
                            )
                            directPairBridge = bridge
                            runCatching { DeviceTelemetryHelper.startLiveLocationTracking(this@WebPortalService) }
                            startEmiWatchdog()
                            NotificationHelper.refreshActivePortalNotification(this@WebPortalService)
                            ServiceStateBus.setLastWebEvent("Web Console active: $url")
                        }.onFailure { err ->
                            ServiceStateBus.setLastWebEvent(
                                "Portal setup warning: ${err.localizedMessage ?: "error"}"
                            )
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startEmiWatchdog() {
        if (emiWatchdogJob?.isActive == true) return
        var keepaliveTicks = 0
        runCatching { BatteryHistoryTracker.readAndRecordCurrentBattery(this@WebPortalService) }
        emiWatchdogJob = watchdogScope.launch {
            while (isActive) {
                runCatching { EmiLockManager.evaluateAndEnforce(this@WebPortalService) }
                runCatching { BatteryHistoryTracker.readAndRecordCurrentBattery(this@WebPortalService) }
                keepaliveTicks++
                if (keepaliveTicks % 2 == 0) {
                    val appForSch = application as? DroidLinkApp ?: applicationContext as? DroidLinkApp
                    if (appForSch != null) {
                        runCatching { MacroScheduleRunner.evaluateAndRunDue(this@WebPortalService, appForSch.repository) }
                    }
                }
                if (keepaliveTicks % 4 == 0) {
                    val app = application as? DroidLinkApp ?: applicationContext as? DroidLinkApp
                    if (app != null) {
                        val s = runCatching { app.repository.getSettings() }.getOrNull()
                        if (s?.autoRecordPhoneCalls == true && hasPerm(Manifest.permission.READ_PHONE_STATE)) {
                            runCatching { app.phoneCallMonitor.startMonitoring() }
                        }
                    }
                    if (DeviceTelemetryHelper.hasLocationPermission(this@WebPortalService)) {
                        runCatching { DeviceTelemetryHelper.startLiveLocationTracking(this@WebPortalService) }
                    }
                    if (ServiceStateBus.keepAlwaysOnCached && !explicitlyStopped) {
                        scheduleKeepaliveAlarm(applicationContext)
                        VercelRelayClient.wakeActiveRelay()
                    }
                }
                delay(15_000L)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching {
            val alwaysOn = ServiceStateBus.keepAlwaysOnCached
            if (alwaysOn && !explicitlyStopped) {
                scheduleKeepaliveAlarm(applicationContext, delayMs = 1_500L)
                if (canStartForegroundFromBackground(applicationContext)) {
                    val restartIntent = Intent(applicationContext, BootCompletedReceiver::class.java).apply {
                        action = BootCompletedReceiver.ACTION_RESTART_PORTAL_HOST
                    }
                    val pending = PendingIntent.getBroadcast(
                        applicationContext,
                        7070,
                        restartIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    alarmManager?.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + 1200L,
                        pending
                    )
                }
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startForegroundInternal(url: String): Boolean {
        val stopIntent = Intent(this, WebPortalService::class.java).apply { action = ACTION_STOP }
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Host Active",
            text = "Web Console ready: $url",
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_WEB_PORTAL
        )
        val fallbackNotification by lazy {
            NotificationHelper.buildMinimalFallbackNotification(
                context = this,
                title = "DroidLink Host Active",
                text = "Web Console ready: $url"
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasLoc = DeviceTelemetryHelper.hasLocationPermission(this)
            val hasCam = hasPerm(Manifest.permission.CAMERA)
            val hasMic = hasPerm(Manifest.permission.RECORD_AUDIO)
            val eligibleForWhileInUse = ServiceStateBus.state.value.isAppInForeground ||
                RemoteControlAccessibilityService.isServiceBound() ||
                DroidLinkDeviceAdminReceiver.isDeviceOwner(this) ||
                activeCameraFgsCapability ||
                activeMicFgsCapability

            var fullMask = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            val wantLoc = eligibleForWhileInUse && hasLoc
            val wantCam = eligibleForWhileInUse && hasCam
            val wantMic = eligibleForWhileInUse && hasMic
            if (wantLoc) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (wantCam) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (wantMic) fullMask = fullMask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

            val specialOk = runCatching {
                startForeground(
                    NotificationHelper.NOTIF_ID_WEB_PORTAL,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }.isSuccess

            val promoted = if (specialOk) {
                val wantUpgradedMask = wantLoc || wantCam || wantMic
                if (wantUpgradedMask) {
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
                        activeCameraFgsCapability = false
                        activeMicFgsCapability = false
                        if (wantLoc) {
                            runCatching {
                                startForeground(
                                    NotificationHelper.NOTIF_ID_WEB_PORTAL,
                                    notification,
                                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                                )
                            }
                        }
                    }
                } else {
                    activeCameraFgsCapability = false
                    activeMicFgsCapability = false
                }
                true
            } else {
                activeCameraFgsCapability = false
                activeMicFgsCapability = false
                val fallbackSpecial = runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_WEB_PORTAL,
                        fallbackNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                }.isSuccess
                if (fallbackSpecial) {
                    true
                } else {
                    val silentFallback = NotificationHelper.buildMinimalFallbackNotification(
                        context = this,
                        title = "DroidLink Host Active",
                        text = "Web Console ready: $url",
                        useSilentChannel = true
                    )
                    runCatching {
                        startForeground(
                            NotificationHelper.NOTIF_ID_WEB_PORTAL,
                            silentFallback,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        )
                    }.isSuccess
                }
            }
            if (promoted) isForegroundPromoted = true
            ServiceStateBus.updateBackgroundMediaCapabilities(
                cameraArmed = activeCameraFgsCapability,
                micArmed = activeMicFgsCapability
            )
            promoted || isForegroundPromoted
        } else {
            val primaryOk = runCatching {
                startForeground(NotificationHelper.NOTIF_ID_WEB_PORTAL, notification)
            }.isSuccess
            val promoted = if (primaryOk) {
                true
            } else {
                runCatching {
                    startForeground(NotificationHelper.NOTIF_ID_WEB_PORTAL, fallbackNotification)
                }.isSuccess
            }
            if (promoted) {
                isForegroundPromoted = true
                activeCameraFgsCapability = hasPerm(Manifest.permission.CAMERA)
                activeMicFgsCapability = hasPerm(Manifest.permission.RECORD_AUDIO)
            } else {
                activeCameraFgsCapability = false
                activeMicFgsCapability = false
            }
            ServiceStateBus.updateBackgroundMediaCapabilities(
                cameraArmed = activeCameraFgsCapability,
                micArmed = activeMicFgsCapability
            )
            promoted || isForegroundPromoted
        }
    }

    override fun onDestroy() {
        isServiceActive = false
        isForegroundPromoted = false
        lastStartRequestMs = 0L
        if (explicitlyStopped || !ServiceStateBus.keepAlwaysOnCached) {
            cancelKeepaliveAlarm(applicationContext)
        } else {
            scheduleKeepaliveAlarm(applicationContext)
        }
        emiWatchdogJob?.cancel()
        emiWatchdogJob = null
        watchdogScope.cancel()
        GeofenceMonitor.onBreachUrgentSync = null
        SimChangeMonitor.onUrgentSync = null
        AntiTheftSirenManager.onUrgentSync = null
        SimChangeMonitor.unregisterSystemCallbacks(this)
        unregisterNetworkWatchCallback()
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
        directPairBridge = null
        webServer?.stop()
        webServer = null
        (application as? DroidLinkApp)?.webRtcHost?.closeAll()
        super.onDestroy()
    }
}
