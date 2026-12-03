package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    const val CHANNEL_ID = "droidlink_active_session"
    const val ALERT_CHANNEL_ID = "droidlink_remote_prompts"
    const val NOTIF_ID_CALL_RECORDER = 1001
    const val NOTIF_ID_REMOTE_CAMERA = 1002
    const val NOTIF_ID_SCREEN_MONITOR = 1003
    const val NOTIF_ID_WEB_PORTAL = 1004
    const val NOTIF_ID_RESUME_PROMPT = 1005
    const val NOTIF_ID_REMOTE_MIC = 1006
    const val NOTIF_ID_REMOTE_ACTION = 1007

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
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

    fun buildSessionNotification(
        context: Context,
        title: String,
        text: String,
        stopIntent: Intent,
        requestCode: Int
    ): Notification {
        ensureChannel(context)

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
    ) {
        ensureChannel(context)
        val targetIntent = if (actionType == RemoteBridgeActivity.ACTION_SCREEN) {
            Intent(context, ScreenConsentActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        } else {
            RemoteBridgeActivity.createIntent(context, actionType, callMode)
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIF_ID_REMOTE_ACTION + actionType.hashCode(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(android.R.drawable.ic_media_play, "Start Now", pending)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIF_ID_REMOTE_ACTION, notification) }
    }

    fun cancelRemoteActionNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.cancel(NOTIF_ID_REMOTE_ACTION) }
    }

    fun showResumeHostNotification(context: Context) {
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
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIF_ID_RESUME_PROMPT, notification)
    }
}
