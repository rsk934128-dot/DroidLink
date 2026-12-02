package com.example

import android.app.Application
import com.example.data.local.DroidLinkDatabase
import com.example.data.prefs.SettingsPreferences
import com.example.data.remote.WebsiteSyncManager
import com.example.data.repository.DroidLinkRepository
import com.example.service.NotificationHelper
import com.example.service.PhoneCallMonitor
import com.example.service.ServiceStateBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DroidLinkApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: DroidLinkRepository
        private set

    lateinit var phoneCallMonitor: PhoneCallMonitor
        private set

    lateinit var webRtcHost: com.example.webrtc.WebRtcHostManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)

        val db = DroidLinkDatabase.getInstance(this)
        val prefs = SettingsPreferences(this)
        val syncManager = WebsiteSyncManager(this, db.callRecordingDao())
        val authManager = com.example.data.auth.AuthManager(db.userAccountDao())
        repository = DroidLinkRepository(this, db.callRecordingDao(), prefs, syncManager, authManager)
        phoneCallMonitor = PhoneCallMonitor(this, repository)
        webRtcHost = com.example.webrtc.WebRtcHostManager(this)

        appScope.launch { repository.ensureDeviceIdentity() }
        ServiceStateBus.setOnlineState(syncManager.isNetworkAvailable())

        syncManager.registerNetworkAutoSync {
            ServiceStateBus.setOnlineState(true)
            appScope.launch {
                val settings = repository.getSettings()
                if (settings.autoUploadAfterCall && settings.websiteUploadUrl.isNotBlank()) {
                    repository.syncAllPending()
                }
            }
        }
    }
}
