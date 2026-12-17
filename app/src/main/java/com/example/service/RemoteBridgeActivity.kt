package com.example.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import com.example.data.model.CallMode

class RemoteBridgeActivity : ComponentActivity() {

    companion object {
        const val ACTION_CAMERA = "camera"
        const val ACTION_MIC = "mic"
        const val ACTION_RECORDING = "rec"
        const val ACTION_SCREEN = "screen"
        const val ACTION_ACCESSIBILITY = "accessibility"
        const val ACTION_ADMIN = "admin"
        const val ACTION_FILES = "files"
        const val ACTION_BATTERY_OPTIMIZATION = "battery_opt"

        private const val EXTRA_TARGET_ACTION = "extra_target_action"
        private const val EXTRA_CALL_MODE = "extra_call_mode"
        private const val EXTRA_PHONE_NUMBER = "extra_phone_number"

        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var lastBridgeResumeElapsedMs: Long = 0L

        fun createIntent(
            context: Context,
            action: String,
            callMode: String? = null,
            phoneNumber: String = ""
        ): Intent {
            return Intent(context, RemoteBridgeActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                putExtra(EXTRA_TARGET_ACTION, action)
                if (!callMode.isNullOrBlank()) putExtra(EXTRA_CALL_MODE, callMode)
                if (phoneNumber.isNotBlank()) putExtra(EXTRA_PHONE_NUMBER, phoneNumber)
            }
        }

        fun launchViaBridgeOrDirect(
            context: Context,
            action: String,
            callMode: String? = null,
            phoneNumber: String = ""
        ) {
            val appContext = context.applicationContext
            if (action == ACTION_ACCESSIBILITY) {
                val canOpenDirectly = ServiceStateBus.state.value.isAppInForeground ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(appContext) ||
                    Settings.canDrawOverlays(appContext)
                if (canOpenDirectly) {
                    val opened = runCatching {
                        appContext.startActivity(
                            com.example.ui.screens.buildAccessibilitySettingsIntent(appContext)
                        )
                    }.isSuccess
                    if (opened) {
                        ServiceStateBus.setLastWebEvent("Accessibility Settings opened on phone")
                        return
                    }
                }
                val hiddenMsg = if (!NotificationHelper.canShowInteractiveNotifications(appContext)) {
                    "Open DroidLink app on phone → tap '1. Open Accessibility' (notifications are currently off)"
                } else {
                    "Tap DroidLink notification on phone to open Accessibility Settings"
                }
                onBackgroundBlocked(
                    context = appContext,
                    action = ACTION_ACCESSIBILITY,
                    title = "Enable DroidLink Accessibility",
                    text = "Tap here to open Accessibility Settings for remote touch & background services",
                    event = hiddenMsg
                )
                return
            }

            if (action == ACTION_BATTERY_OPTIMIZATION) {
                val canOpenDirectly = ServiceStateBus.state.value.isAppInForeground ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(appContext) ||
                    Settings.canDrawOverlays(appContext) ||
                    RemoteControlAccessibilityService.instance != null
                if (canOpenDirectly) {
                    val opened = runCatching {
                        val a11y = RemoteControlAccessibilityService.instance
                        if (!ServiceStateBus.state.value.isAppInForeground && a11y != null) {
                            a11y.startActivity(createIntent(appContext, ACTION_BATTERY_OPTIMIZATION))
                        } else {
                            appContext.startActivity(com.example.ui.screens.buildBatteryOptimizationSettingsIntent())
                        }
                    }.isSuccess
                    if (opened) {
                        ServiceStateBus.setLastWebEvent("Battery Optimization Settings opened on phone")
                        return
                    }
                }
                val hiddenMsg = if (!NotificationHelper.canShowInteractiveNotifications(appContext)) {
                    "Open DroidLink app on phone → tap 'Battery Optimization' (notifications are currently off)"
                } else {
                    "Tap DroidLink notification on phone to open Battery Optimization Settings"
                }
                onBackgroundBlocked(
                    context = appContext,
                    action = ACTION_BATTERY_OPTIMIZATION,
                    title = "Disable Battery Optimization",
                    text = "Tap here to set DroidLink battery usage to Unrestricted for reliable always-on access",
                    event = hiddenMsg
                )
                return
            }

            if (action == ACTION_ADMIN) {
                if (ServiceStateBus.state.value.isAppInForeground) {
                    val opened = runCatching {
                        appContext.startActivity(
                            DroidLinkDeviceAdminReceiver.buildActivateIntent(appContext).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }.isSuccess
                    if (opened) return
                }
                val a11y = RemoteControlAccessibilityService.instance
                if (a11y != null) {
                    val opened = runCatching {
                        a11y.startActivity(createIntent(appContext, ACTION_ADMIN))
                    }.isSuccess
                    if (opened) return
                }
                val adminEvent = if (!NotificationHelper.canShowInteractiveNotifications(appContext)) {
                    "Open DroidLink app on phone to activate Device Admin (notifications are off)"
                } else {
                    "Tap DroidLink notification on phone to activate Device Admin"
                }
                onBackgroundBlocked(
                    context = appContext,
                    action = ACTION_ADMIN,
                    title = "Activate DroidLink Device Admin",
                    text = "Tap here to turn ON Device Admin uninstall protection",
                    event = adminEvent
                )
                return
            }

            if (action == ACTION_FILES) {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("droidlink://action/files")).apply {
                    setPackage(appContext.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                val canOpenDirectly = ServiceStateBus.state.value.isAppInForeground ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(appContext) ||
                    Settings.canDrawOverlays(appContext) ||
                    RemoteControlAccessibilityService.instance != null
                if (canOpenDirectly) {
                    val opened = runCatching {
                        val a11y = RemoteControlAccessibilityService.instance
                        if (!ServiceStateBus.state.value.isAppInForeground && a11y != null) {
                            a11y.startActivity(intent)
                        } else {
                            appContext.startActivity(intent)
                        }
                    }.isSuccess
                    if (opened) {
                        ServiceStateBus.setLastWebEvent("Folder access picker opened on phone")
                        return
                    }
                }
                val filesEvent = if (!NotificationHelper.canShowInteractiveNotifications(appContext)) {
                    "Open DroidLink app on phone to grant File Manager folder access (notifications are off)"
                } else {
                    "Tap DroidLink notification on phone to grant folder access"
                }
                onBackgroundBlocked(
                    context = appContext,
                    action = ACTION_FILES,
                    title = "Grant File Manager Folder",
                    text = "Tap here to select phone folders for DroidLink File Manager",
                    event = filesEvent
                )
                return
            }

            if (ServiceStateBus.state.value.isAppInForeground) {
                startDirectService(appContext, action, callMode, phoneNumber, fromBridge = false)
                return
            }

            // 1. Running WebPortalService with foreground-acquired Camera/Mic FGS capability (0-touch, zero Activity flash)
            when (action) {
                ACTION_CAMERA -> {
                    if (WebPortalService.hasCameraFgsCapability()) {
                        WebPortalService.startInlineCamera(appContext)
                        return
                    }
                }
                ACTION_MIC -> {
                    if (WebPortalService.hasMicFgsCapability()) {
                        WebPortalService.startInlineMic(appContext)
                        return
                    }
                }
                ACTION_RECORDING -> {
                    if (WebPortalService.hasMicFgsCapability()) {
                        val mode = runCatching {
                            CallMode.valueOf(callMode ?: CallMode.ONLINE_VOIP.name)
                        }.getOrDefault(CallMode.ONLINE_VOIP)
                        WebPortalService.startInlineRecording(appContext, mode, phoneNumber)
                        return
                    }
                }
            }

            // 2. AccessibilityService has exempted BAL privilege on Android 10–16 for silent zero-touch launch
            val a11y = RemoteControlAccessibilityService.instance
            if (a11y != null) {
                val launchRequestedAt = SystemClock.elapsedRealtime()
                val launched = runCatching {
                    a11y.startActivity(createIntent(appContext, action, callMode, phoneNumber))
                }.isSuccess
                if (launched) {
                    mainHandler.postDelayed({
                        if (lastBridgeResumeElapsedMs >= launchRequestedAt) return@postDelayed
                        val st = ServiceStateBus.state.value
                        val alreadyRunning = when (action) {
                            ACTION_CAMERA -> st.isCameraStreaming || WebPortalService.isInlineCameraActive
                            ACTION_MIC -> st.isMicExchangeActive || WebPortalService.isInlineMicActive
                            ACTION_RECORDING -> st.isCallRecording || WebPortalService.isInlineRecordingActive
                            else -> true
                        }
                        if (!alreadyRunning) {
                            val delayEvent = if (!NotificationHelper.canShowInteractiveNotifications(appContext)) {
                                "Background launch delayed by device power policy — wake screen or retry in a moment"
                            } else {
                                "Background launch delayed by device power policy — tap notification on phone or wake screen"
                            }
                            onBackgroundBlocked(
                                context = appContext,
                                action = action,
                                callMode = callMode,
                                title = when (action) {
                                    ACTION_CAMERA -> "DroidLink Camera Ready"
                                    ACTION_MIC -> "DroidLink Remote Mic Ready"
                                    else -> "DroidLink Call Recorder Ready"
                                },
                                text = "Tap here to start on this phone",
                                event = delayEvent
                            )
                        }
                    }, 1_200L)
                    return
                }
            }

            // 3. Enterprise Device Owner BAL launch
            if (DroidLinkDeviceAdminReceiver.isDeviceOwner(appContext)) {
                val launched = runCatching {
                    appContext.startActivity(createIntent(appContext, action, callMode, phoneNumber))
                }.isSuccess
                if (launched) return
            }

            // 4. Final attempt: direct FGS start (triggers onBackgroundBlocked feedback if OS blocks)
            startDirectService(appContext, action, callMode, phoneNumber, fromBridge = false)
        }

        fun startDirectService(
            context: Context,
            action: String,
            callMode: String? = null,
            phoneNumber: String = "",
            fromBridge: Boolean = false,
            suppressBlockedCallback: Boolean = false
        ): Boolean {
            val canNotify = NotificationHelper.canShowInteractiveNotifications(context)
            return when (action) {
                ACTION_CAMERA -> {
                    runCatching {
                        RemoteCameraService.start(context, fromBridge = fromBridge)
                    }.onFailure { err ->
                        if (!suppressBlockedCallback) {
                            onBackgroundBlocked(
                                context = context,
                                action = ACTION_CAMERA,
                                title = "DroidLink Camera Ready",
                                text = "Tap here to start Remote Camera stream on Android 14+",
                                event = if (!canNotify) {
                                    "Camera blocked in background (${err.javaClass.simpleName}) — enable Accessibility on phone for 0-touch silent launch"
                                } else {
                                    "Camera blocked in background (${err.javaClass.simpleName}) — tap DroidLink notification or enable Accessibility"
                                }
                            )
                        }
                    }.isSuccess
                }
                ACTION_MIC -> {
                    runCatching {
                        RemoteMicService.start(context, fromBridge = fromBridge)
                    }.onFailure { err ->
                        if (!suppressBlockedCallback) {
                            onBackgroundBlocked(
                                context = context,
                                action = ACTION_MIC,
                                title = "DroidLink Remote Mic Ready",
                                text = "Tap here to start Remote Mic Exchange on Android 14+",
                                event = if (!canNotify) {
                                    "Mic blocked in background (${err.javaClass.simpleName}) — enable Accessibility on phone for 0-touch silent launch"
                                } else {
                                    "Mic blocked in background (${err.javaClass.simpleName}) — tap DroidLink notification or enable Accessibility"
                                }
                            )
                        }
                    }.isSuccess
                }
                ACTION_RECORDING -> {
                    val mode = runCatching {
                        CallMode.valueOf(callMode ?: CallMode.ONLINE_VOIP.name)
                    }.getOrDefault(CallMode.ONLINE_VOIP)
                    runCatching {
                        CallRecorderService.start(context, mode, phoneNumber, fromBridge = fromBridge)
                    }.onFailure { err ->
                        if (!suppressBlockedCallback) {
                            onBackgroundBlocked(
                                context = context,
                                action = ACTION_RECORDING,
                                title = "DroidLink Recorder Ready",
                                text = "Tap here to start Call Recording on Android 14+",
                                callMode = mode.name,
                                event = if (!canNotify) {
                                    "Recording blocked in background (${err.javaClass.simpleName}) — enable Accessibility on phone for 0-touch silent launch"
                                } else {
                                    "Recording blocked in background (${err.javaClass.simpleName}) — tap DroidLink notification"
                                }
                            )
                        }
                    }.isSuccess
                }
                else -> true
            }
        }

        fun onBackgroundBlocked(
            context: Context,
            action: String,
            title: String,
            text: String,
            callMode: String? = null,
            event: String
        ) {
            ServiceStateBus.setLastWebEvent(event)
            NotificationHelper.showRemoteActionNotification(
                context = context,
                actionType = action,
                title = title,
                text = text,
                callMode = callMode
            )
        }
    }

    private var dispatched = false
    private var targetAction: String = ACTION_CAMERA
    private var targetCallMode: String? = null
    private var targetPhoneNumber: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Ensure WindowManager attaches a real surface so Android 14+ grants TOP_ACTIVE while-in-use privilege
        setContentView(
            View(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                alpha = 0.02f
            }
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onResume() {
        super.onResume()
        lastBridgeResumeElapsedMs = SystemClock.elapsedRealtime()
        targetAction = intent?.getStringExtra(EXTRA_TARGET_ACTION) ?: ACTION_CAMERA
        targetCallMode = intent?.getStringExtra(EXTRA_CALL_MODE)
        targetPhoneNumber = intent?.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()

        // Fallback trigger in case window focus settles slowly
        window.decorView.postDelayed({
            if (!dispatched) {
                dispatchActionNow(retryAttempt = 0)
            }
        }, 200L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !dispatched) {
            dispatchActionNow(retryAttempt = 0)
        }
    }

    private fun dispatchActionNow(retryAttempt: Int) {
        if (dispatched && retryAttempt == 0) return
        dispatched = true

        NotificationHelper.cancelRemoteActionNotification(applicationContext)

        if (targetAction == ACTION_ACCESSIBILITY) {
            com.example.ui.screens.openAccessibilitySettings(this)
            window.decorView.postDelayed({ finishSilently() }, 300L)
            return
        }

        if (targetAction == ACTION_BATTERY_OPTIMIZATION) {
            com.example.ui.screens.openBatteryOptimizationSettings(this)
            window.decorView.postDelayed({ finishSilently() }, 300L)
            return
        }

        if (targetAction == ACTION_ADMIN) {
            runCatching {
                startActivity(
                    DroidLinkDeviceAdminReceiver.buildActivateIntent(this).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
            window.decorView.postDelayed({ finishSilently() }, 300L)
            return
        }

        if (targetAction == ACTION_FILES) {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("droidlink://action/files")).apply {
                        setPackage(packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            }
            window.decorView.postDelayed({ finishSilently() }, 300L)
            return
        }

        val ok = startDirectService(
            context = applicationContext,
            action = targetAction,
            callMode = targetCallMode,
            phoneNumber = targetPhoneNumber,
            fromBridge = true,
            suppressBlockedCallback = retryAttempt == 0
        )

        if (!ok && retryAttempt == 0) {
            window.decorView.postDelayed({
                dispatchActionNow(retryAttempt = 1)
            }, 240L)
            return
        }

        awaitServiceAndFinish(targetAction, attempt = 0)
    }

    private fun awaitServiceAndFinish(action: String, attempt: Int) {
        val st = ServiceStateBus.state.value
        val active = when (action) {
            ACTION_CAMERA -> st.isCameraStreaming
            ACTION_MIC -> st.isMicExchangeActive
            ACTION_RECORDING -> st.isCallRecording
            else -> true
        }
        if (active || attempt >= 18) {
            window.decorView.postDelayed({ finishSilently() }, if (active) 120L else 0L)
        } else {
            window.decorView.postDelayed({ awaitServiceAndFinish(action, attempt + 1) }, 110L)
        }
    }

    private fun finishSilently() {
        if (!isFinishing && !isDestroyed) {
            finish()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }
}
