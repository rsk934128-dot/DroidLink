package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

class RemoteControlAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: RemoteControlAccessibilityService? = null
            private set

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
        val app = application as? com.example.DroidLinkApp
        if (app != null && !ServiceStateBus.state.value.isPortalRunning) {
            val alwaysOn = kotlinx.coroutines.runBlocking { app.repository.getSettings().keepAlwaysOn }
            if (alwaysOn) {
                runCatching { WebPortalService.start(applicationContext) }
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
        instance = null
        ServiceStateBus.setAccessibilityEnabled(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        ServiceStateBus.setAccessibilityEnabled(false)
        super.onDestroy()
    }

    private fun screenDimensions(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    fun performTap(normX: Float, normY: Float): Boolean {
        val (w, h) = screenDimensions()
        val x = (normX.coerceIn(0f, 1f) * w).coerceIn(1f, (w - 1).toFloat())
        val y = (normY.coerceIn(0f, 1f) * h).coerceIn(1f, (h - 1).toFloat())

        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, null, null)
        if (dispatched) {
            ServiceStateBus.recordRemoteCommand("Tap (${x.toInt()}, ${y.toInt()})")
        }
        return dispatched
    }

    fun performSwipe(normX1: Float, normY1: Float, normX2: Float, normY2: Float, durationMs: Long = 280L): Boolean {
        val (w, h) = screenDimensions()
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
        val dispatched = dispatchGesture(gesture, null, null)
        if (dispatched) {
            ServiceStateBus.recordRemoteCommand("Swipe (${x1.toInt()},${y1.toInt()})→(${x2.toInt()},${y2.toInt()})")
        }
        return dispatched
    }

    fun performGlobalNav(action: String): Boolean {
        val code = when (action.uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        val ok = performGlobalAction(code)
        if (ok) {
            ServiceStateBus.recordRemoteCommand("Nav: $action")
        }
        return ok
    }
}
