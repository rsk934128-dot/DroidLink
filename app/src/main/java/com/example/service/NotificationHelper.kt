package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    const val CHANNEL_ID = "droidlink_active_session"
    const val SILENT_BG_CHANNEL_ID = "droidlink_stealth_bg_v3"
    const val ALERT_CHANNEL_ID = "droidlink_remote_prompts"
    const val NOTIF_ID_CALL_RECORDER = 1001
    const val NOTIF_ID_REMOTE_CAMERA = 1002
    const val NOTIF_ID_SCREEN_MONITOR = 1003
    const val NOTIF_ID_WEB_PORTAL = 1004
    const val NOTIF_ID_RESUME_PROMPT = 1005
    const val NOTIF_ID_REMOTE_MIC = 1006
    const val NOTIF_ID_REMOTE_ACTION = 1007
    const val NOTIF_ID_EMI_LOCK = 1008
    const val NOTIF_ID_GEOFENCE_ALERT = 1009
    const val NOTIF_ID_SIM_ALERT = 1010
    const val NOTIF_ID_ANTI_THEFT_SIREN = 1011
    const val NOTIF_ID_SHIZUKU_REBOOT = 1012
    const val NOTIF_ID_CRITICAL_HOST_ALERT = 1013

    private const val STEALTH_PREFS_NAME = "droidlink_stealth_prefs"
    private const val KEY_HIDE_MOBILE_NOTIFICATIONS = "hide_mobile_notifications"

    fun isNotificationsHidden(context: Context): Boolean {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(STEALTH_PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_HIDE_MOBILE_NOTIFICATIONS, true)
        }.getOrDefault(true)
    }

    fun setNotificationsHiddenSync(context: Context, hidden: Boolean) {
        val appCtx = context.applicationContext
        runCatching {
            appCtx.getSharedPreferences(STEALTH_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_HIDE_MOBILE_NOTIFICATIONS, hidden)
                .apply()
        }
        ServiceStateBus.setHideMobileNotifications(hidden)
        if (hidden) {
            cancelAllNonServiceNotifications(appCtx)
        }
        refreshActivePortalNotification(appCtx)
    }

    fun isSystemNotificationsEnabled(context: Context): Boolean {
        val managerEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return managerEnabled && runtimeGranted
    }

    fun canShowInteractiveNotifications(context: Context): Boolean {
        return !isNotificationsHidden(context) && isSystemNotificationsEnabled(context)
    }

    private fun notificationManager(context: Context): NotificationManager? =
        runCatching { context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager }.getOrNull()

    fun cancelAllNonServiceNotifications(context: Context) {
        val manager = notificationManager(context) ?: return
        listOf(
            NOTIF_ID_RESUME_PROMPT,
            NOTIF_ID_REMOTE_ACTION,
            NOTIF_ID_EMI_LOCK,
            NOTIF_ID_GEOFENCE_ALERT,
            NOTIF_ID_SIM_ALERT,
            NOTIF_ID_ANTI_THEFT_SIREN,
            NOTIF_ID_SHIZUKU_REBOOT
        ).forEach { id ->
            runCatching { manager.cancel(id) }
        }
    }

    fun refreshActivePortalNotification(context: Context) {
        val st = ServiceStateBus.state.value
        if (!st.isPortalRunning) return
        val appCtx = context.applicationContext
        val stopIntent = Intent(appCtx, WebPortalService::class.java).apply {
            action = WebPortalService.ACTION_STOP
        }
        val notification = buildSessionNotification(
            context = appCtx,
            title = "DroidLink Host Active",
            text = "Web Console ready: ${st.portalUrl ?: "Live"}",
            stopIntent = stopIntent,
            requestCode = NOTIF_ID_WEB_PORTAL
        )
        notificationManager(appCtx)?.let { manager ->
            runCatching { manager.notify(NOTIF_ID_WEB_PORTAL, notification) }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = notificationManager(context) ?: return
            runCatching {
                if (manager.getNotificationChannel(SILENT_BG_CHANNEL_ID) == null) {
                    val silentChannel = NotificationChannel(
                        SILENT_BG_CHANNEL_ID,
                        "Background System Sync",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Minimal silent system background sync"
                        setShowBadge(false)
                        enableLights(false)
                        enableVibration(false)
                        setSound(null, null)
                        lockscreenVisibility = Notification.VISIBILITY_SECRET
                    }
                    manager.createNotificationChannel(silentChannel)
                }
            }
            runCatching {
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.notification_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = context.getString(R.string.notification_channel_desc)
                        setShowBadge(false)
                    }
                    manager.createNotificationChannel(channel)
                }
            }
            runCatching {
                if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
                    val alertChannel = NotificationChannel(
                        ALERT_CHANNEL_ID,
                        "DroidLink Remote Action Prompts",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "One-tap prompts when Android 14+ requires foreground approval for Camera, Mic, or Screen Share"
                        setShowBadge(true)
                    }
                    manager.createNotificationChannel(alertChannel)
                }
            }
        }
    }

    fun buildMinimalFallbackNotification(
        context: Context,
        title: String = "DroidLink Active",
        text: String = "Service running",
        useSilentChannel: Boolean = isNotificationsHidden(context)
    ): Notification {
        ensureChannel(context)
        val hidden = isNotificationsHidden(context)
        val quiet = hidden || useSilentChannel
        val targetChannel = if (quiet) SILENT_BG_CHANNEL_ID else CHANNEL_ID
        val builder = NotificationCompat.Builder(context, targetChannel)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle(if (hidden) "System Sync" else title)
            .setContentText(if (hidden) "Active" else text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (quiet) {
            builder
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(true)
                .setLocalOnly(true)
        }
        return builder.build()
    }

    fun buildSessionNotification(
        context: Context,
        title: String,
        text: String,
        stopIntent: Intent,
        requestCode: Int
    ): Notification {
        ensureChannel(context)

        if (isNotificationsHidden(context)) {
            return NotificationCompat.Builder(context, SILENT_BG_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentTitle("System Sync")
                .setContentText("Active")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(true)
                .setLocalOnly(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            requestCode,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            context,
            requestCode + 100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    fun showRemoteActionNotification(
        context: Context,
        actionType: String,
        title: String,
        text: String,
        callMode: String? = null
    ): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val targetIntent = when (actionType) {
            RemoteBridgeActivity.ACTION_SCREEN -> Intent(context, ScreenConsentActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            RemoteBridgeActivity.ACTION_ACCESSIBILITY -> com.example.ui.screens.buildAccessibilitySettingsIntent(context)
            RemoteBridgeActivity.ACTION_BATTERY_OPTIMIZATION -> com.example.ui.screens.buildBatteryOptimizationSettingsIntent()
            RemoteBridgeActivity.ACTION_ADMIN -> DroidLinkDeviceAdminReceiver.buildActivateIntent(context).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            else -> RemoteBridgeActivity.createIntent(context, actionType, callMode)
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_REMOTE_ACTION + actionType.hashCode(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val iconRes = when (actionType) {
            RemoteBridgeActivity.ACTION_CAMERA -> android.R.drawable.ic_menu_camera
            RemoteBridgeActivity.ACTION_MIC,
            RemoteBridgeActivity.ACTION_RECORDING -> android.R.drawable.ic_btn_speak_now
            else -> android.R.drawable.ic_menu_share
        }
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(android.R.drawable.ic_media_play, "Start Now", pending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_REMOTE_ACTION, notification) }.isSuccess
    }

    fun cancelRemoteActionNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_REMOTE_ACTION) }
    }

    fun showResumeHostNotification(context: Context) {
        if (!canShowInteractiveNotifications(context)) return
        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            NOTIF_ID_RESUME_PROMPT,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("DroidLink Host Ready")
            .setContentText("Device restarted — tap to resume Web Console service")
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        val manager = notificationManager(context) ?: return
        runCatching { manager.notify(NOTIF_ID_RESUME_PROMPT, notification) }
    }

    fun showEmiLockNotification(
        context: Context,
        title: String,
        text: String
    ): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val lockIntent = Intent(context, EmiKioskLockActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_EMI_LOCK,
            lockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_EMI_LOCK, notification) }.isSuccess
    }

    fun cancelEmiLockNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_EMI_LOCK) }
    }

    fun showGeofenceAlertNotification(
        context: Context,
        title: String,
        text: String
    ): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_GEOFENCE_ALERT,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_GEOFENCE_ALERT, notification) }.isSuccess
    }

    fun cancelGeofenceAlertNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_GEOFENCE_ALERT) }
    }

    fun showSimAlertNotification(
        context: Context,
        title: String,
        text: String
    ): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_SIM_ALERT,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_SIM_ALERT, notification) }.isSuccess
    }

    fun cancelSimAlertNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_SIM_ALERT) }
    }

    fun showAntiTheftSirenNotification(
        context: Context,
        title: String,
        text: String
    ): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_ANTI_THEFT_SIREN,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_ANTI_THEFT_SIREN, notification) }.isSuccess
    }

    fun cancelAntiTheftSirenNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_ANTI_THEFT_SIREN) }
    }

    fun buildWirelessDebuggingIntent(context: Context): Intent {
        val devIntent = Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val canResolve = runCatching {
            devIntent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
        return if (canResolve) {
            devIntent
        } else {
            Intent(android.provider.Settings.ACTION_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
    }

    fun showShizukuRestartNotification(context: Context): Boolean {
        if (!canShowInteractiveNotifications(context)) return false
        ensureChannel(context)
        val openDevSettings = buildWirelessDebuggingIntent(context)
        val devPending = PendingIntent.getActivity(
            context,
            NOTIF_ID_SHIZUKU_REBOOT,
            openDevSettings,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openShizuku = runCatching {
            context.packageManager.getLaunchIntentForPackage(com.example.shizuku.ShizukuManager.SHIZUKU_PACKAGE)
                ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        }.getOrNull() ?: openDevSettings
        val shizukuPending = PendingIntent.getActivity(
            context,
            NOTIF_ID_SHIZUKU_REBOOT + 1,
            openShizuku,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Shizuku stopped after restart")
            .setContentText("Tap Wireless Debugging to quickly re-enable Shizuku for DroidLink.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Shizuku stopped after your device restarted. Open Wireless Debugging or Shizuku to restore boosted remote control."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(devPending)
            .addAction(android.R.drawable.ic_menu_preferences, "Wireless Debugging", devPending)
            .addAction(android.R.drawable.ic_media_play, "Open Shizuku", shizukuPending)
            .build()
        val manager = notificationManager(context) ?: return false
        return runCatching { manager.notify(NOTIF_ID_SHIZUKU_REBOOT, notification) }.isSuccess
    }

    fun cancelShizukuRestartNotification(context: Context) {
        val manager = notificationManager(context) ?: return
        runCatching { manager.cancel(NOTIF_ID_SHIZUKU_REBOOT) }
    }

    fun showCriticalHostAlertNotification(
        context: Context,
        title: String,
        message: String,
        category: String = "system"
    ): Boolean {
        if (!isSystemNotificationsEnabled(context)) return false
        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_CRITICAL_HOST_ALERT + category.hashCode().and(0xFF),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title.ifBlank { "Critical Host Alert" })
            .setContentText(message.ifBlank { "Check your paired host device." })
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.ifBlank { title }))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = notificationManager(context) ?: return false
        val notifId = NOTIF_ID_CRITICAL_HOST_ALERT + category.hashCode().and(0x1F)
        return runCatching { manager.notify(notifId, notification) }.isSuccess
    }
}
