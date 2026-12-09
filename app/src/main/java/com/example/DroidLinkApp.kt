package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.example.data.local.DroidLinkDatabase
import com.example.data.prefs.SettingsPreferences
import com.example.data.remote.WebsiteSyncManager
import com.example.data.repository.DroidLinkRepository
import com.example.service.NotificationHelper
import com.example.service.PhoneCallMonitor
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DroidLinkApp : Application() {

    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("DroidLinkApp", "Unhandled background coroutine error", err)
        }
    )
    private var resumedActivityCount = 0

    lateinit var repository: DroidLinkRepository
        private set

    lateinit var phoneCallMonitor: PhoneCallMonitor
        private set

    lateinit var webRtcHost: com.example.webrtc.WebRtcHostManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                resumedActivityCount++
                ServiceStateBus.setAppInForeground(resumedActivityCount > 0)
                if (WebPortalService.isServiceActive && ServiceStateBus.state.value.isPortalRunning) {
                    WebPortalService.refreshPrivilegedCapabilities(this@DroidLinkApp)
                }
            }
            override fun onActivityPaused(activity: Activity) {
                resumedActivityCount = (resumedActivityCount - 1).coerceAtLeast(0)
                ServiceStateBus.setAppInForeground(resumedActivityCount > 0)
            }
            override fun onActivityStopped(activity: Activity) {}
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
                NotificationHelper.setNotificationsHiddenSync(this@DroidLinkApp, s.hideMobileNotifications)
            }
        }
        ServiceStateBus.setHideMobileNotifications(NotificationHelper.isNotificationsHidden(this))
        ServiceStateBus.setOnlineState(syncManager.isNetworkAvailable())

        syncManager.registerNetworkAutoSync {
            ServiceStateBus.setOnlineState(true)
            appScope.launch {
                runCatching {
                    val settings = repository.getSettings()
                    if (settings.autoUploadAfterCall &&
                        (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank())
                    ) {
                        repository.syncAllPending()
                    }
                }
            }
        }
    }
}
