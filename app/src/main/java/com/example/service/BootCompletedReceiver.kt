package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.DroidLinkApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_RESTART_PORTAL_HOST = "com.example.action.RESTART_PORTAL_HOST"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_RESTART_PORTAL_HOST
        ) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? DroidLinkApp ?: return@launch
                val settings = app.repository.getSettings()
                if (settings.autoRecordPhoneCalls) {
                    app.phoneCallMonitor.startMonitoring()
                }
                runCatching {
                    EmiLockManager.evaluateAndEnforce(context.applicationContext)
                }
                runCatching {
                    SimChangeMonitor.evaluate(context.applicationContext)
                }
                if (settings.keepAlwaysOn) {
                    try {
                        WebPortalService.start(context.applicationContext)
                    } catch (_: Exception) {
                        // Android 15+ may restrict starting certain FGS types directly from BOOT_COMPLETED;
                        // surface a transparent tap-to-resume notification as fallback.
                        NotificationHelper.showResumeHostNotification(context.applicationContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
