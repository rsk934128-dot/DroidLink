package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import com.example.BuildConfig
import com.example.service.RemoteControlAccessibilityService
import com.example.service.ServiceStateBus
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

data class ShizukuStatus(
    val installed: Boolean = false,
    val running: Boolean = false,
    val granted: Boolean = false,
    val serviceBound: Boolean = false,
    val uid: Int = -1,
    val version: Int = -1,
    val lastBoostSummary: String = ""
) {
    val modeLabel: String
        get() = when {
            uid == 0 -> "Root (UID 0)"
            uid == 2000 -> "ADB Shell (UID 2000)"
            granted && running -> "Ready"
            running -> "Permission Needed"
            installed -> "Not Running"
            else -> "Not Installed"
        }

    val isPrivilegedActive: Boolean
        get() = running && granted && serviceBound
}

object ShizukuManager {
    private const val TAG = "ShizukuManager"
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE_SHIZUKU = 7401
    private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
    private const val PREFS_NAME = "droidlink_shizuku_prefs"
    private const val KEY_WAS_EVER_ACTIVE = "was_ever_active"

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var listenersRegistered = false

    @Volatile
    private var shellService: IShizukuShellService? = null

    @Volatile
    private var bindInProgress = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        appContext?.let { ctx ->
            refreshStatus(ctx)
            if (isPermissionGrantedSafe()) {
                bindUserServiceIfNeeded(ctx, autoBoostAfterBind = true)
            }
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        bindInProgress = false
        appContext?.let { refreshStatus(it) }
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val ctx = appContext ?: return@OnRequestPermissionResultListener
                refreshStatus(ctx)
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bindUserServiceIfNeeded(ctx, autoBoostAfterBind = true)
                }
            }
        }

    @Volatile
    private var pendingAutoBoost = false

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bindInProgress = false
            val svc = if (binder != null && binder.pingBinder()) {
                IShizukuShellService.Stub.asInterface(binder)
            } else {
                null
            }
            shellService = svc
            val ctx = appContext
            if (svc != null && ctx != null) {
                markPreviouslyActive(ctx)
                com.example.service.NotificationHelper.cancelShizukuRestartNotification(ctx)
                if (pendingAutoBoost) {
                    pendingAutoBoost = false
                    Thread {
                        runCatching {
                            val res = svc.applyKeepAliveBoost(ctx.packageName)
                            updateLastSummary(ctx, res)
                        }
                    }.start()
                }
                refreshStatus(ctx)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindInProgress = false
            shellService = null
            appContext?.let { refreshStatus(it) }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!listenersRegistered) {
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
                listenersRegistered = true
            }.onFailure { err ->
                Log.w(TAG, "Shizuku listener init skipped: ${err.message}")
            }
        }
        refreshStatus(ctx)
        if (isRunningSafe() && isPermissionGrantedSafe()) {
            bindUserServiceIfNeeded(ctx, autoBoostAfterBind = false)
        }
    }

    fun isInstalled(context: Context): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun isRunningSafe(): Boolean {
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun isPermissionGrantedSafe(): Boolean {
        if (!isRunningSafe()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun refreshStatus(context: Context): ShizukuStatus {
        val installed = isInstalled(context)
        val running = isRunningSafe()
        val granted = if (running) isPermissionGrantedSafe() else false
        val version = if (running) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
        val svc = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
        if (svc == null && shellService != null) {
            shellService = null
        }
        val uid = if (svc != null) {
            runCatching { svc.uid }.getOrDefault(-1)
        } else if (running && granted) {
            runCatching { Shizuku.getUid() }.getOrDefault(-1)
        } else {
            -1
        }
        val next = ShizukuStatus(
            installed = installed,
            running = running,
            granted = granted,
            serviceBound = svc != null,
            uid = uid,
            version = version,
            lastBoostSummary = _status.value.lastBoostSummary
        )
        _status.value = next
        ServiceStateBus.updateShizukuStatus(
            installed = next.installed,
            running = next.running,
            granted = next.granted,
            serviceBound = next.serviceBound,
            uid = next.uid,
            version = next.version
        )
        return next
    }

    fun requestPermission(context: Context): Boolean {
        appContext = context.applicationContext
        if (!isRunningSafe()) return false
        if (isPermissionGrantedSafe()) {
            bindUserServiceIfNeeded(context.applicationContext, autoBoostAfterBind = true)
            refreshStatus(context.applicationContext)
            return true
        }
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            true
        }.getOrDefault(false)
    }

    fun openShizukuApp(context: Context) {
        val launch = runCatching {
            context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        }.getOrNull()
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launch) }
            return
        }
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD_URL)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun openWirelessDebuggingSettings(context: Context) {
        val intent = com.example.service.NotificationHelper.buildWirelessDebuggingIntent(context)
        runCatching { context.startActivity(intent) }
    }

    fun wasPreviouslyActive(context: Context): Boolean {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_WAS_EVER_ACTIVE, false)
        }.getOrDefault(false)
    }

    private fun markPreviouslyActive(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_WAS_EVER_ACTIVE, true)
                .apply()
        }
    }

    fun bindUserServiceIfNeeded(context: Context, autoBoostAfterBind: Boolean = false) {
        appContext = context.applicationContext
        if (!isRunningSafe() || !isPermissionGrantedSafe()) return
        val existing = shellService
        if (existing != null && runCatching { existing.asBinder().pingBinder() }.getOrDefault(false)) {
            if (autoBoostAfterBind) {
                Thread {
                    runCatching {
                        val res = existing.applyKeepAliveBoost(context.packageName)
                        updateLastSummary(context, res)
                    }
                }.start()
            }
            return
        }
        if (bindInProgress) return
        bindInProgress = true
        pendingAutoBoost = autoBoostAfterBind
        runCatching {
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShizukuUserService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("shizuku_shell")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE)
            Shizuku.bindUserService(args, userServiceConnection)
        }.onFailure { err ->
            bindInProgress = false
            pendingAutoBoost = false
            Log.w(TAG, "Failed to bind ShizukuUserService: ${err.message}")
        }
    }

    fun applyKeepAliveBoost(context: Context): Result<String> {
        val svc = getActiveServiceOrBind(context)
            ?: return Result.failure(IllegalStateException("Shizuku service not active yet"))
        return runCatching {
            val summary = svc.applyKeepAliveBoost(context.packageName)
            updateLastSummary(context, summary)
            summary
        }
    }

    fun applyMaxPerformanceAndPermissions(context: Context): Result<String> {
        val svc = getActiveServiceOrBind(context)
            ?: return Result.failure(IllegalStateException("Shizuku service not active yet"))
        val component = "${context.packageName}/${RemoteControlAccessibilityService::class.java.name}"
        return runCatching {
            val summary = svc.applyMaxPerformanceAndPermissions(context.packageName, component)
            updateLastSummary(context, summary)
            refreshStatus(context)
            summary
        }
    }

    fun injectNormalizedTap(context: Context, normX: Float, normY: Float): Boolean {
        val svc = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
            ?: run {
                bindUserServiceIfNeeded(context, autoBoostAfterBind = false)
                return false
            }
        val (w, h) = readDisplayDimensions(context)
        val px = (normX.coerceIn(0f, 1f) * w).toInt()
        val py = (normY.coerceIn(0f, 1f) * h).toInt()
        return runCatching { svc.injectTap(px, py) }.getOrDefault(false)
    }

    fun injectNormalizedSwipe(
        context: Context,
        normX1: Float,
        normY1: Float,
        normX2: Float,
        normY2: Float,
        durationMs: Long = 280L
    ): Boolean {
        val svc = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
            ?: run {
                bindUserServiceIfNeeded(context, autoBoostAfterBind = false)
                return false
            }
        val (w, h) = readDisplayDimensions(context)
        return runCatching {
            svc.injectSwipe(
                (normX1.coerceIn(0f, 1f) * w).toInt(),
                (normY1.coerceIn(0f, 1f) * h).toInt(),
                (normX2.coerceIn(0f, 1f) * w).toInt(),
                (normY2.coerceIn(0f, 1f) * h).toInt(),
                durationMs.coerceIn(50L, 5000L).toInt()
            )
        }.getOrDefault(false)
    }

    fun injectNav(action: String): Boolean {
        val svc = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
            ?: return false
        val keyCode = when (action.uppercase()) {
            "HOME" -> KeyEvent.KEYCODE_HOME
            "BACK" -> KeyEvent.KEYCODE_BACK
            "RECENTS" -> KeyEvent.KEYCODE_APP_SWITCH
            "NOTIFICATIONS" -> KeyEvent.KEYCODE_NOTIFICATION
            "LOCK" -> KeyEvent.KEYCODE_SLEEP
            "WAKE" -> KeyEvent.KEYCODE_WAKEUP
            "POWER" -> KeyEvent.KEYCODE_POWER
            "VOL_UP" -> KeyEvent.KEYCODE_VOLUME_UP
            "VOL_DOWN" -> KeyEvent.KEYCODE_VOLUME_DOWN
            "MUTE" -> KeyEvent.KEYCODE_VOLUME_MUTE
            "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return false
        }
        return runCatching { svc.injectKeyEvent(keyCode) }.getOrDefault(false)
    }

    fun injectText(context: Context, text: String): Boolean {
        val cleaned = sanitizePrintableAscii(text) ?: return false
        val svc = getActiveServiceOrBind(context) ?: return false
        return runCatching { svc.injectText(cleaned) }.getOrDefault(false)
    }

    fun setScreenBrightnessPercent(context: Context, percent: Int): Boolean {
        val clamped = percent.coerceIn(0, 100)
        val level = (5 + ((clamped / 100f) * 250f)).toInt().coerceIn(5, 255)
        val svc = getActiveServiceOrBind(context) ?: return false
        return runCatching { svc.setScreenBrightness(level) }.getOrDefault(false)
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        val pkg = packageName.trim()
        if (!SAFE_PACKAGE_RE.matches(pkg)) return false
        val svc = getActiveServiceOrBind(context) ?: return false
        return runCatching { svc.launchApp(pkg) }.getOrDefault(false)
    }

    fun runSafeDiagnostic(context: Context, commandKey: String, argument: String = ""): Result<String> {
        val svc = getActiveServiceOrBind(context)
            ?: return Result.failure(IllegalStateException("Shizuku service not active"))
        return runCatching {
            svc.runSafeDiagnostic(commandKey, argument)
        }
    }

    internal fun sanitizePrintableAscii(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 240) return null
        if (trimmed.any { it.code < 0x20 || it.code > 0x7E }) return null
        return trimmed
    }

    private val SAFE_PACKAGE_RE = Regex("^[a-zA-Z0-9._]{3,120}$")

    private val screenshotInFlight = AtomicBoolean(false)

    fun captureScreenshotPng(): ByteArray? {
        val svc = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
            ?: return null
        return runCatching { svc.captureScreenshotPng() }.getOrNull()
    }

    fun captureScreenshotJpeg(
        maxWidth: Int = 540,
        quality: Int = 56,
        maxBytes: Int = 145_000
    ): ByteArray? {
        if (!screenshotInFlight.compareAndSet(false, true)) return null
        return try {
            val png = captureScreenshotPng() ?: return null
            val bmp = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
            val targetW = maxWidth.coerceIn(240, 1080)
            val scaled = if (bmp.width > targetW) {
                val targetH = ((bmp.height.toFloat() / bmp.width.toFloat()) * targetW)
                    .toInt()
                    .coerceAtLeast(160)
                Bitmap.createScaledBitmap(bmp, targetW, targetH, true).also {
                    if (it !== bmp) bmp.recycle()
                }
            } else {
                bmp
            }
            try {
                var q = quality.coerceIn(30, 85)
                var outBytes = ByteArray(0)
                while (q >= 30) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                    outBytes = out.toByteArray()
                    if (outBytes.size <= maxBytes) break
                    q -= 12
                }
                if (outBytes.isNotEmpty() && outBytes.size <= maxBytes + 20_000) outBytes else null
            } finally {
                scaled.recycle()
            }
        } catch (_: Throwable) {
            null
        } finally {
            screenshotInFlight.set(false)
        }
    }

    private fun getActiveServiceOrBind(context: Context): IShizukuShellService? {
        val existing = shellService?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }
        if (existing != null) return existing
        bindUserServiceIfNeeded(context, autoBoostAfterBind = false)
        return null
    }

    private fun updateLastSummary(context: Context, summary: String) {
        _status.value = _status.value.copy(lastBoostSummary = summary)
        ServiceStateBus.setLastWebEvent("Shizuku: $summary")
        refreshStatus(context)
    }

    private fun readDisplayDimensions(context: Context): Pair<Int, Int> {
        val state = ServiceStateBus.state.value
        if (state.screenWidth > 100 && state.screenHeight > 100) {
            return state.screenWidth to state.screenHeight
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        return if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealMetrics(dm)
            val w = dm.widthPixels.takeIf { it > 0 } ?: 1080
            val h = dm.heightPixels.takeIf { it > 0 } ?: 2400
            w to h
        }
    }
}
