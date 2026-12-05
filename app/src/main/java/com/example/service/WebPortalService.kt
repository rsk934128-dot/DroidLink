package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.DroidLinkApp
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

class WebPortalService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.PORTAL_START"
        const val ACTION_STOP = "com.example.action.PORTAL_STOP"

        fun start(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WebPortalService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private var webServer: LocalWebPortalServer? = null
    private var vercelRelay: VercelRelayClient? = null
    private var watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var emiWatchdogJob: Job? = null
    private var explicitlyStopped = false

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
        // If user swipes the app UI away from Recents, keep host service running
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
            val fgsTypes = if (hasLoc) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            runCatching {
                startForeground(
                    NotificationHelper.NOTIF_ID_WEB_PORTAL,
                    notification,
                    fgsTypes
                )
            }.onFailure {
                startForeground(
                    NotificationHelper.NOTIF_ID_WEB_PORTAL,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }
        } else {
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
        DeviceTelemetryHelper.stopLiveLocationTracking(this)
        vercelRelay?.stop()
        vercelRelay = null
        webServer?.stop()
        webServer = null
        (application as? DroidLinkApp)?.webRtcHost?.closeAll()
        super.onDestroy()
    }
}
