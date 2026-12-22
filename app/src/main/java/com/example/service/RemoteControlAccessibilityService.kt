package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.remote.VercelRelayClient
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class RemoteControlAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("RemoteCtrlA11y", "Unhandled accessibility coroutine error", err)
        }
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private var watchdogJob: Job? = null

    companion object {
        @Volatile
        var instance: RemoteControlAccessibilityService? = null
            private set

        @Volatile
        var isA11yLiveScreenActive: Boolean = false

        private val screenshotExecutor = Executors.newSingleThreadExecutor()
        private val screenshotInFlight = AtomicBoolean(false)

        @Volatile
        private var lastScreenshotAttemptMs: Long = 0L

        @Volatile
        private var lastScreenshotErrorLogMs: Long = 0L

        fun isServiceBound(): Boolean = instance != null

        fun canTakeScreenshots(): Boolean {
            val svc = instance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
            val caps = runCatching { svc.serviceInfo?.capabilities ?: 0 }.getOrDefault(0)
            return (caps and AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) != 0
        }

        fun setLiveScreenMode(active: Boolean) {
            isA11yLiveScreenActive = active && canTakeScreenshots()
            if (isA11yLiveScreenActive) {
                val (w, h) = instance?.screenDimensions() ?: (720 to 1280)
                ServiceStateBus.updateScreenMonitorState(true, w, h)
                ServiceStateBus.setLastWebEvent("Accessibility live screen active (${w}x${h})")
            } else if (!ScreenMonitorService.hasActiveGrant) {
                ServiceStateBus.updateScreenMonitorState(false)
            }
        }

        suspend fun captureScreenshotJpegSuspend(
            maxWidth: Int = 580,
            quality: Int = 56,
            maxBytes: Int = 150_000,
            minIntervalMs: Long = 1050L,
            publishToBus: Boolean = true
        ): ByteArray? {
            val svc = instance ?: return null
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !canTakeScreenshots()) return null
            val now = System.currentTimeMillis()
            if (now - lastScreenshotAttemptMs < minIntervalMs) {
                return ServiceStateBus.latestScreenFrame
            }
            if (!screenshotInFlight.compareAndSet(false, true)) {
                return null
            }
            lastScreenshotAttemptMs = now
            return try {
                withTimeoutOrNull(3500L) {
                    suspendCancellableCoroutine<ByteArray?> { cont ->
                        try {
                            svc.takeScreenshot(
                                Display.DEFAULT_DISPLAY,
                                screenshotExecutor,
                                object : TakeScreenshotCallback {
                                    override fun onSuccess(screenshotResult: ScreenshotResult) {
                                        val jpeg = extractJpegFromResult(screenshotResult, maxWidth, quality, maxBytes)
                                        if (jpeg != null && jpeg.isNotEmpty() && publishToBus) {
                                            val hadFrame = ServiceStateBus.latestScreenFrame != null
                                            ServiceStateBus.updateScreenFrame(jpeg)
                                            if (!hadFrame) {
                                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                                            }
                                        }
                                        if (cont.isActive) cont.resume(jpeg)
                                    }

                                    override fun onFailure(errorCode: Int) {
                                        val ts = System.currentTimeMillis()
                                        if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                                            if (ts - lastScreenshotErrorLogMs > 6000L) {
                                                lastScreenshotErrorLogMs = ts
                                                ServiceStateBus.setLastWebEvent("Screen is protected (FLAG_SECURE)")
                                            }
                                        } else if (errorCode != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                            if (ts - lastScreenshotErrorLogMs > 6000L) {
                                                lastScreenshotErrorLogMs = ts
                                                Log.w("RemoteCtrlA11y", "takeScreenshot failed code=$errorCode")
                                                ServiceStateBus.setLastWebEvent("Accessibility screenshot error ($errorCode)")
                                            }
                                        }
                                        if (cont.isActive) cont.resume(null)
                                    }
                                }
                            )
                        } catch (err: Throwable) {
                            Log.w("RemoteCtrlA11y", "takeScreenshot threw", err)
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
            } finally {
                screenshotInFlight.set(false)
            }
        }

        fun captureScreenshotJpegBlocking(
            maxWidth: Int = 720,
            quality: Int = 62,
            maxBytes: Int = 185_000
        ): ByteArray? {
            if (Looper.myLooper() == Looper.getMainLooper()) return null
            if (!canTakeScreenshots()) return null
            return runCatching {
                runBlocking {
                    captureScreenshotJpegSuspend(
                        maxWidth = maxWidth,
                        quality = quality,
                        maxBytes = maxBytes,
                        minIntervalMs = 1050L,
                        publishToBus = true
                    )
                }
            }.getOrNull()
        }

        @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
        private fun extractJpegFromResult(
            screenshotResult: ScreenshotResult,
            maxWidth: Int,
            quality: Int,
            maxBytes: Int
        ): ByteArray? {
            return try {
                val hwBuffer = screenshotResult.hardwareBuffer
                try {
                    val hwBmp = Bitmap.wrapHardwareBuffer(hwBuffer, screenshotResult.colorSpace)
                        ?: return null
                    val softBmp = try {
                        hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                    } finally {
                        hwBmp.recycle()
                    } ?: return null
                    encodeBitmapToJpeg(softBmp, maxWidth, quality, maxBytes)
                } finally {
                    runCatching { hwBuffer.close() }
                }
            } catch (err: Throwable) {
                Log.w("RemoteCtrlA11y", "takeScreenshot encode failed", err)
                null
            }
        }

        private fun encodeBitmapToJpeg(
            source: Bitmap,
            maxWidth: Int,
            initialQuality: Int,
            maxBytes: Int
        ): ByteArray? {
            val targetW = maxWidth.coerceIn(240, 1080)
            val scaled = if (source.width > targetW) {
                val targetH = ((source.height.toFloat() / source.width.toFloat()) * targetW)
                    .toInt()
                    .coerceAtLeast(160)
                Bitmap.createScaledBitmap(source, targetW, targetH, true).also {
                    if (it !== source) source.recycle()
                }
            } else {
                source
            }
            return try {
                var q = initialQuality.coerceIn(28, 85)
                var outBytes = ByteArray(0)
                while (q >= 24) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                    outBytes = out.toByteArray()
                    if (outBytes.size <= maxBytes) break
                    q -= 10
                }
                if (outBytes.isNotEmpty() && outBytes.size <= maxBytes + 25_000) outBytes else null
            } finally {
                scaled.recycle()
            }
        }

        fun isEnabledInSystem(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, RemoteControlAccessibilityService::class.java)
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val enabledByAm = runCatching {
                am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    ?.any { info ->
                        val si = info.resolveInfo?.serviceInfo
                        si != null && si.packageName == expected.packageName && si.name == expected.className
                    } == true
            }.getOrDefault(false)
            if (enabledByAm) return true

            val enabledServices = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            }.getOrNull().orEmpty()
            if (enabledServices.isBlank()) return false

            return enabledServices.split(':').any { raw ->
                val trimmed = raw.trim()
                val parsed = ComponentName.unflattenFromString(trimmed)
                (parsed != null &&
                    parsed.packageName.equals(expected.packageName, ignoreCase = true) &&
                    parsed.className.equals(expected.className, ignoreCase = true)) ||
                    trimmed.equals(expected.flattenToString(), ignoreCase = true) ||
                    trimmed.equals(expected.flattenToShortString(), ignoreCase = true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceStateBus.setAccessibilityEnabled(true)
        ServiceStateBus.setLastWebEvent("Accessibility Remote Control connected")
        val app = application as? com.example.DroidLinkApp
        if (app != null) {
            watchdogJob?.cancel()
            watchdogJob = serviceScope.launch {
                var cycleCount = 0
                while (isActive && isServiceBound()) {
                    runCatching {
                        val settings = app.repository.getSettings()
                        ServiceStateBus.setKeepAlwaysOnCached(settings.keepAlwaysOn)
                        NotificationHelper.setNotificationsHiddenSync(
                            applicationContext,
                            settings.hideMobileNotifications
                        )
                        val phonePerm = ContextCompat.checkSelfPermission(
                            applicationContext,
                            Manifest.permission.READ_PHONE_STATE
                        ) == PackageManager.PERMISSION_GRANTED
                        if (settings.autoRecordPhoneCalls && phonePerm) {
                            runCatching { app.phoneCallMonitor.startMonitoring() }
                        }
                        if (cycleCount % 2 == 0) {
                            runCatching { EmiLockManager.evaluateAndEnforce(applicationContext) }
                        }
                        val hasSession = settings.loggedInAccountEmail.isNotBlank() ||
                            settings.pairedAccountEmail.isNotBlank() ||
                            settings.vercelRelayUrl.isNotBlank() ||
                            runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                        if (settings.keepAlwaysOn && hasSession && !WebPortalService.isServiceActive) {
                            runCatching {
                                WebPortalService.start(
                                    context = applicationContext,
                                    fromBackground = !ServiceStateBus.state.value.isAppInForeground
                                )
                            }
                        } else if (WebPortalService.isServiceActive) {
                            if (cycleCount == 0) {
                                runCatching { WebPortalService.refreshPrivilegedCapabilities(applicationContext) }
                            }
                            VercelRelayClient.wakeActiveRelay()
                        }
                        if (settings.autoUploadAfterCall &&
                            (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank()) &&
                            app.repository.syncManager.isNetworkAvailable() &&
                            app.repository.getUnsyncedRecordingsForStatus().isNotEmpty()
                        ) {
                            runCatching { app.repository.syncAllPending() }
                        }
                    }
                    cycleCount++
                    delay(45_000L)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener — gestures are dispatched only when requested from the Web Console
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        watchdogJob?.cancel()
        watchdogJob = null
        isA11yLiveScreenActive = false
        instance = null
        ServiceStateBus.setAccessibilityEnabled(false)
        if (!ScreenMonitorService.hasActiveGrant) {
            ServiceStateBus.updateScreenMonitorState(false)
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        watchdogJob?.cancel()
        watchdogJob = null
        isA11yLiveScreenActive = false
        instance = null
        ServiceStateBus.setAccessibilityEnabled(false)
        if (!ScreenMonitorService.hasActiveGrant) {
            ServiceStateBus.updateScreenMonitorState(false)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun screenDimensions(): Pair<Int, Int> {
        runCatching {
            val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                display.getRealMetrics(metrics)
                if (metrics.widthPixels > 1 && metrics.heightPixels > 1) {
                    return metrics.widthPixels to metrics.heightPixels
                }
            }
        }
        runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                if (bounds.width() > 1 && bounds.height() > 1) {
                    return bounds.width() to bounds.height()
                }
            }
        }
        val resDm = resources.displayMetrics
        return resDm.widthPixels to resDm.heightPixels
    }

    private fun dispatchOnMain(gesture: GestureDescription, label: String): Boolean {
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                ServiceStateBus.recordRemoteCommand(label)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                ServiceStateBus.setLastWebEvent("Gesture blocked by current screen/lockscreen ($label)")
            }
        }
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { dispatchGesture(gesture, callback, mainHandler) }.getOrDefault(false)
        } else {
            mainHandler.post {
                runCatching { dispatchGesture(gesture, callback, mainHandler) }
            }
            true
        }
    }

    fun performTap(normX: Float, normY: Float): Boolean {
        if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
            ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
            return false
        }
        val (w, h) = screenDimensions()
        if (w <= 1 || h <= 1) return false
        val x = (normX.coerceIn(0f, 1f) * w).coerceIn(1f, (w - 1).toFloat())
        val y = (normY.coerceIn(0f, 1f) * h).coerceIn(1f, (h - 1).toFloat())

        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchOnMain(gesture, "Tap (${x.toInt()}, ${y.toInt()})")
    }

    fun performSwipe(normX1: Float, normY1: Float, normX2: Float, normY2: Float, durationMs: Long = 280L): Boolean {
        if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
            ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
            return false
        }
        val (w, h) = screenDimensions()
        if (w <= 1 || h <= 1) return false
        val x1 = (normX1.coerceIn(0f, 1f) * w).coerceIn(1f, (w - 1).toFloat())
        val y1 = (normY1.coerceIn(0f, 1f) * h).coerceIn(1f, (h - 1).toFloat())
        val x2 = (normX2.coerceIn(0f, 1f) * w).coerceIn(1f, (w - 1).toFloat())
        val y2 = (normY2.coerceIn(0f, 1f) * h).coerceIn(1f, (h - 1).toFloat())

        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 1200L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchOnMain(gesture, "Swipe (${x1.toInt()},${y1.toInt()})→(${x2.toInt()},${y2.toInt()})")
    }

    fun performGlobalNav(action: String): Boolean {
        if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
            ServiceStateBus.setLastWebEvent("DroidLink Remote Control is turned OFF")
            return false
        }
        val code = when (action.uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            val ok = runCatching { performGlobalAction(code) }.getOrDefault(false)
            if (ok) ServiceStateBus.recordRemoteCommand("Nav: $action")
            ok
        } else {
            mainHandler.post {
                val ok = runCatching { performGlobalAction(code) }.getOrDefault(false)
                if (ok) ServiceStateBus.recordRemoteCommand("Nav: $action")
            }
            true
        }
    }
}
