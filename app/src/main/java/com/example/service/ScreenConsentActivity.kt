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
        const val EXTRA_ARM_ONLY = "extra_arm_only"

        fun createArmIntent(context: Context): Intent {
            return Intent(context, ScreenConsentActivity::class.java).apply {
                putExtra(EXTRA_ARM_ONLY, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        fun launch(context: Context): Boolean {
            val appContext = context.applicationContext
            if (ScreenMonitorService.hasActiveGrant) {
                ScreenMonitorService.resume(appContext)
                return true
            }
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                ScreenMonitorService.hasCachedConsent()
            ) {
                if (ScreenMonitorService.startWithCachedConsent(appContext)) {
                    return true
                }
            }
            val intent = Intent(appContext, ScreenConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val a11y = RemoteControlAccessibilityService.instance
            if (a11y != null) {
                val ok = runCatching { a11y.startActivity(intent) }.isSuccess
                if (ok) return true
            }
            if (ServiceStateBus.state.value.isAppInForeground || DroidLinkDeviceAdminReceiver.isDeviceOwner(appContext)) {
                val ok = runCatching { appContext.startActivity(intent) }.isSuccess
                if (ok) return true
            } else {
                // Attempt direct BAL launch in case a recent OS grace window is open
                val graceOk = runCatching { appContext.startActivity(intent) }.isSuccess
                if (graceOk) return true
            }
            val notifHidden = NotificationHelper.isNotificationsHidden(appContext)
            val notifGranted = !notifHidden && if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    appContext,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val eventMsg = when {
                notifGranted -> "Tap DroidLink notification on phone to approve Screen Share"
                notifHidden -> "Tap '1-Time Screen Share' inside DroidLink app or enable Accessibility for 0-touch control"
                else -> "Tap Approve Screen Share button below or enable Accessibility in DroidLink app"
            }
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

    private var armOnly: Boolean = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenMonitorService.cacheConsent(result.resultCode, result.data!!)
            if (armOnly) {
                ScreenMonitorService.armStandby(applicationContext, result.resultCode, result.data!!)
            } else {
                ScreenMonitorService.start(applicationContext, result.resultCode, result.data!!)
                ServiceStateBus.setLastWebEvent("Screen Monitor started")
            }
        } else {
            ServiceStateBus.setLastWebEvent("Screen share consent declined")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        armOnly = intent?.getBooleanExtra(EXTRA_ARM_ONLY, false) == true
        NotificationHelper.cancelRemoteActionNotification(applicationContext)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager == null) {
            ServiceStateBus.setLastWebEvent("Screen capture unavailable on device")
            finish()
            return
        }
        runCatching { screenCaptureLauncher.launch(manager.createScreenCaptureIntent()) }
            .onFailure { finish() }
    }
}
