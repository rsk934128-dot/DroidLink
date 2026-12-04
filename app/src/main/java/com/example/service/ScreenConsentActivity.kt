package com.example.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class ScreenConsentActivity : ComponentActivity() {

    companion object {
        fun launch(context: Context): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (ServiceStateBus.state.value.isAppInForeground) {
                return runCatching {
                    appContext.startActivity(intent)
                }.isSuccess
            }
            val a11y = RemoteControlAccessibilityService.instance
            if (a11y != null) {
                val ok = runCatching { a11y.startActivity(intent) }.isSuccess
                if (ok) return true
            }
            val notifGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    appContext,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val eventMsg = if (notifGranted) {
                "Tap DroidLink notification on phone to approve Screen Share"
            } else {
                "Tap Approve Screen Share button below or grant Notification / Accessibility in DroidLink app"
            }
            // On Android 14+, background startActivity without Accessibility BAL is blocked;
            // post a heads-up notification (if permitted) and let the website show a direct deep-link button.
            RemoteBridgeActivity.onBackgroundBlocked(
                context = appContext,
                action = RemoteBridgeActivity.ACTION_SCREEN,
                title = "DroidLink Screen Share Request",
                text = "Tap here to approve Screen Share for Web Console",
                event = eventMsg
            )
            return false
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenMonitorService.start(applicationContext, result.resultCode, result.data!!)
            ServiceStateBus.setLastWebEvent("Screen Monitor started")
        } else {
            ServiceStateBus.setLastWebEvent("Screen share consent declined")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.cancelRemoteActionNotification(applicationContext)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }
}
