package com.example

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.example.data.local.DroidLinkDatabase
import com.example.data.prefs.SettingsPreferences
import com.example.data.remote.CloudHttpClient
import com.example.data.remote.VercelRelayClient
import com.example.data.remote.WebsiteSyncManager
import com.example.data.repository.DroidLinkRepository
import com.example.service.DeviceTelemetryHelper
import com.example.service.NotificationHelper
import com.example.service.PhoneCallMonitor
import com.example.service.RemoteSessionWatchdog
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DroidLinkApp : Application() {

    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("DroidLinkApp", "Unhandled background coroutine error", err)
        }
    )
    private var startedActivityCount = 0
    private var resumedActivityCount = 0

    companion object {
        private const val CRASH_DIAG_PREFS = "droidlink_crash_diag"
        private const val KEY_LAST_CRASH = "last_crash_summary"

        fun peekLastCrashReport(context: Context): String? {
            return runCatching {
                context.applicationContext
                    .getSharedPreferences(CRASH_DIAG_PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LAST_CRASH, null)
            }.getOrNull()
        }

        fun clearLastCrashReport(context: Context) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(CRASH_DIAG_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_LAST_CRASH)
                    .apply()
            }
        }
    }

    lateinit var repository: DroidLinkRepository
        private set

    lateinit var phoneCallMonitor: PhoneCallMonitor
        private set

    lateinit var webRtcHost: com.example.webrtc.WebRtcHostManager
        private set

    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val summary = "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}\n" +
                    throwable.stackTrace.take(8).joinToString("\n") { "  at $it" }
                getSharedPreferences(CRASH_DIAG_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, summary)
                    .commit()
                Log.e("DroidLinkCrash", "Uncaught on ${thread.name}: $summary", throwable)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }

        runCatching { NotificationHelper.ensureChannel(this) }
        runCatching { com.example.shizuku.ShizukuManager.init(this) }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
                ServiceStateBus.setAppInForeground(startedActivityCount > 0 || resumedActivityCount > 0)
            }
            override fun onActivityResumed(activity: Activity) {
                resumedActivityCount++
                ServiceStateBus.setAppInForeground(startedActivityCount > 0 || resumedActivityCount > 0)
                if (WebPortalService.isServiceActive && ServiceStateBus.state.value.isPortalRunning) {
                    WebPortalService.refreshPrivilegedCapabilities(this@DroidLinkApp)
                } else if (ServiceStateBus.keepAlwaysOnCached && !WebPortalService.isServiceActive) {
                    appScope.launch {
                        val s = runCatching { repository.getSettings() }.getOrNull() ?: return@launch
                        val hasSession = s.loggedInAccountEmail.isNotBlank() ||
                            s.pairedAccountEmail.isNotBlank() ||
                            s.vercelRelayUrl.isNotBlank() ||
                            runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                        if (s.keepAlwaysOn && hasSession && !WebPortalService.isServiceActive) {
                            WebPortalService.start(this@DroidLinkApp, fromBackground = false)
                        }
                    }
                }
            }
            override fun onActivityPaused(activity: Activity) {
                resumedActivityCount = (resumedActivityCount - 1).coerceAtLeast(0)
                ServiceStateBus.setAppInForeground(startedActivityCount > 0 || resumedActivityCount > 0)
            }
            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                ServiceStateBus.setAppInForeground(startedActivityCount > 0 || resumedActivityCount > 0)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        val db = DroidLinkDatabase.getInstance(this)
        val prefs = SettingsPreferences(this)
        val syncManager = WebsiteSyncManager(this, db.callRecordingDao())
        val authManager = com.example.data.auth.AuthManager(db.userAccountDao())
        repository = DroidLinkRepository(this, db.callRecordingDao(), prefs, syncManager, authManager)
        phoneCallMonitor = PhoneCallMonitor(this, repository)
        webRtcHost = com.example.webrtc.WebRtcHostManager(this)

        appScope.launch {
            runCatching {
                repository.ensureDeviceIdentity()
                val s = repository.getSettings()
                ServiceStateBus.setKeepAlwaysOnCached(s.keepAlwaysOn)
                ServiceStateBus.setRemoteControlEnabled(s.remoteControlEnabled)
                NotificationHelper.setNotificationsHiddenSync(this@DroidLinkApp, s.hideMobileNotifications)
                runCatching { syncManager.recoverStuckRecordings(ServiceStateBus.state.value.isCallRecording) }
                if (s.autoRecordPhoneCalls &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        this@DroidLinkApp,
                        android.Manifest.permission.READ_PHONE_STATE
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    phoneCallMonitor.startMonitoring()
                }
                val hasSession = s.loggedInAccountEmail.isNotBlank() ||
                    s.pairedAccountEmail.isNotBlank() ||
                    s.vercelRelayUrl.isNotBlank() ||
                    runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                if (s.keepAlwaysOn) {
                    WebPortalService.scheduleKeepaliveAlarm(this@DroidLinkApp)
                }
                if (s.keepAlwaysOn &&
                    hasSession &&
                    !ServiceStateBus.state.value.isPortalRunning &&
                    !WebPortalService.isServiceActive
                ) {
                    if (WebPortalService.canStartForegroundFromBackground(this@DroidLinkApp)) {
                        WebPortalService.start(
                            context = this@DroidLinkApp,
                            fromBackground = !ServiceStateBus.state.value.isAppInForeground
                        )
                    } else if (syncManager.isNetworkAvailable() && s.vercelRelayUrl.isNotBlank()) {
                        VercelRelayClient.performSingleMaintenanceSync(
                            context = this@DroidLinkApp,
                            repository = repository,
                            webRtcHost = webRtcHost
                        )
                    }
                }
                val firebaseSignedIn = runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                if (firebaseSignedIn) {
                    com.example.data.remote.DirectPairHostBridge.ensureStarted(this@DroidLinkApp, repository)
                }
                if (s.autoUploadAfterCall &&
                    syncManager.isNetworkAvailable() &&
                    (s.websiteUploadUrl.isNotBlank() || s.vercelRelayUrl.isNotBlank())
                ) {
                    repository.syncAllPending()
                }
            }
        }
        runCatching { ServiceStateBus.setHideMobileNotifications(NotificationHelper.isNotificationsHidden(this)) }
        runCatching {
            val online = syncManager.isNetworkAvailable()
            val transport = DeviceTelemetryHelper.readNetworkTransportName(this)
            ServiceStateBus.updateNetworkStatus(online, transport, bumpEpoch = false)
        }

        runCatching {
            syncManager.registerNetworkAutoSync {
                val online = syncManager.isNetworkAvailable()
                val transport = DeviceTelemetryHelper.readNetworkTransportName(this)
                CloudHttpClient.onNetworkChanged()
                RemoteSessionWatchdog.markNetworkHandover()
                webRtcHost.onNetworkHandover()
                ServiceStateBus.updateNetworkStatus(online, transport, bumpEpoch = true)
                if (WebPortalService.isServiceActive && ServiceStateBus.state.value.isPortalRunning) {
                    WebPortalService.refreshPortalEndpoint(this)
                    NotificationHelper.refreshActivePortalNotification(this)
                }
                VercelRelayClient.wakeActiveRelay()
                com.example.data.remote.DirectPairHostBridge.wakeNow()
                appScope.launch {
                    runCatching {
                        val settings = repository.getSettings()
                        ServiceStateBus.setKeepAlwaysOnCached(settings.keepAlwaysOn)
                        val hasSession = settings.loggedInAccountEmail.isNotBlank() ||
                            settings.pairedAccountEmail.isNotBlank() ||
                            settings.vercelRelayUrl.isNotBlank() ||
                            runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                        if (settings.keepAlwaysOn) {
                            WebPortalService.scheduleKeepaliveAlarm(this@DroidLinkApp)
                        }
                        if (settings.keepAlwaysOn &&
                            hasSession &&
                            !WebPortalService.isServiceActive
                        ) {
                            if (WebPortalService.canStartForegroundFromBackground(this@DroidLinkApp)) {
                                WebPortalService.start(
                                    context = this@DroidLinkApp,
                                    fromBackground = !ServiceStateBus.state.value.isAppInForeground
                                )
                            } else if (online && settings.vercelRelayUrl.isNotBlank()) {
                                VercelRelayClient.performSingleMaintenanceSync(
                                    context = this@DroidLinkApp,
                                    repository = repository,
                                    webRtcHost = webRtcHost
                                )
                            }
                        }
                        VercelRelayClient.wakeActiveRelay()
                        com.example.data.remote.DirectPairHostBridge.wakeNow()
                        delay(700L)
                        VercelRelayClient.wakeActiveRelay()
                        com.example.data.remote.DirectPairHostBridge.wakeNow()
                    }
                    runCatching {
                        DeviceTelemetryHelper.refreshDeviceTelemetry(
                            this@DroidLinkApp,
                            forcePublicIpLookup = true
                        )
                    }
                    runCatching {
                        val settings = repository.getSettings()
                        if (settings.autoUploadAfterCall &&
                            (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank())
                        ) {
                            val count = repository.syncAllPending()
                            if (count > 0) {
                                VercelRelayClient.wakeActiveRelay()
                            }
                        }
                    }
                }
            }
        }
    }
}
