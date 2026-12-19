package com.example.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.DroidLinkApp
import com.example.data.remote.VercelRelayClient
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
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
                NotificationHelper.setNotificationsHiddenSync(appCtx, settings.hideMobileNotifications)

                val phoneGranted = ContextCompat.checkSelfPermission(
                    appCtx,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
                if (settings.autoRecordPhoneCalls && phoneGranted) {
                    runCatching { app.phoneCallMonitor.startMonitoring() }
                }
                runCatching {
                    EmiLockManager.evaluateAndEnforce(appCtx)
                }
                runCatching {
                    SimChangeMonitor.evaluate(appCtx)
                }
                runCatching {
                    BatteryHistoryTracker.readAndRecordCurrentBattery(appCtx)
                }
                runCatching {
                    DeviceTelemetryHelper.refreshDeviceTelemetry(appCtx, forcePublicIpLookup = false)
                }
                if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    runCatching {
                        val shizuku = com.example.shizuku.ShizukuManager
                        if (shizuku.wasPreviouslyActive(appCtx) &&
                            shizuku.isInstalled(appCtx) &&
                            !shizuku.isRunningSafe()
                        ) {
                            NotificationHelper.showShizukuRestartNotification(appCtx)
                        }
                    }
                }

                val hasSession = settings.loggedInAccountEmail.isNotBlank() ||
                    settings.pairedAccountEmail.isNotBlank() ||
                    settings.vercelRelayUrl.isNotBlank() ||
                    runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)

                if (settings.keepAlwaysOn) {
                    WebPortalService.scheduleKeepaliveAlarm(appCtx)
                    if (hasSession) {
                        WebPortalService.start(appCtx, fromBackground = true)
                    }
                    if (!WebPortalService.isServiceActive && settings.vercelRelayUrl.isNotBlank()) {
                        runCatching {
                            VercelRelayClient.performSingleMaintenanceSync(
                                context = appCtx,
                                repository = app.repository,
                                webRtcHost = app.webRtcHost
                            )
                        }
                    } else {
                        VercelRelayClient.wakeActiveRelay()
                    }
                }
                if (settings.autoUploadAfterCall &&
                    (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank())
                ) {
                    runCatching {
                        val synced = app.repository.syncAllPending()
                        if (synced > 0) {
                            VercelRelayClient.wakeActiveRelay()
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
