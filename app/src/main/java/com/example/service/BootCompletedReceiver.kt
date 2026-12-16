package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.DroidLinkApp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        val handler = CoroutineExceptionHandler { _, err ->
            Log.w("BootCompletedReceiver", "Unhandled receiver coroutine error", err)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                val appCtx = context.applicationContext
                val app = appCtx as? DroidLinkApp ?: return@launch
                val settings = app.repository.getSettings()
                ServiceStateBus.setKeepAlwaysOnCached(settings.keepAlwaysOn)
                if (settings.autoRecordPhoneCalls) {
                    runCatching { app.phoneCallMonitor.startMonitoring() }
                }
                runCatching {
                    EmiLockManager.evaluateAndEnforce(appCtx)
                }
                runCatching {
                    SimChangeMonitor.evaluate(appCtx)
                }
                if (settings.keepAlwaysOn) {
                    WebPortalService.start(appCtx, fromBackground = true)
                    com.example.data.remote.VercelRelayClient.wakeActiveRelay()
                }
                if (settings.autoUploadAfterCall &&
                    (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank())
                ) {
                    runCatching {
                        val synced = app.repository.syncAllPending()
                        if (synced > 0) {
                            com.example.data.remote.VercelRelayClient.wakeActiveRelay()
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w("BootCompletedReceiver", "Boot/restart task warning", t)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }
}
