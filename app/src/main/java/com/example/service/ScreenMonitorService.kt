package com.example.service

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.example.DroidLinkApp
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import java.io.ByteArrayOutputStream

class ScreenMonitorService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.SCREEN_START"
        const val ACTION_ARM_STANDBY = "com.example.action.SCREEN_ARM_STANDBY"
        const val ACTION_PAUSE = "com.example.action.SCREEN_PAUSE"
        const val ACTION_RESUME = "com.example.action.SCREEN_RESUME"
        const val ACTION_STOP = "com.example.action.SCREEN_STOP"
        const val ACTION_STOP_HARD = "com.example.action.SCREEN_STOP_HARD"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_ARM_STANDBY = "extra_arm_standby"

        @Volatile
        var hasActiveGrant: Boolean = false
            private set

        @Volatile
        private var cachedResultCode: Int = Activity.RESULT_CANCELED

        @Volatile
        private var cachedResultData: Intent? = null

        fun cacheConsent(resultCode: Int, data: Intent) {
            if (resultCode == Activity.RESULT_OK) {
                cachedResultCode = resultCode
                cachedResultData = Intent(data)
            }
        }

        fun hasCachedConsent(): Boolean {
            return cachedResultCode == Activity.RESULT_OK && cachedResultData != null
        }

        fun clearCachedConsent() {
            cachedResultCode = Activity.RESULT_CANCELED
            cachedResultData = null
        }

        fun startWithCachedConsent(context: Context): Boolean {
            val data = cachedResultData ?: return false
            if (cachedResultCode != Activity.RESULT_OK) return false
            start(context, cachedResultCode, Intent(data))
            return true
        }

        fun start(context: Context, resultCode: Int, data: Intent) {
            if (resultCode != Activity.RESULT_OK) return
            cacheConsent(resultCode, data)
            val intent = Intent(context, ScreenMonitorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_ARM_STANDBY, false)
            }
            if (ServiceStateBus.state.value.isAppInForeground) {
                runCatching { context.startService(intent) }
                    .recoverCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
        }

        fun armStandby(context: Context, resultCode: Int, data: Intent) {
            if (resultCode != Activity.RESULT_OK) return
            cacheConsent(resultCode, data)
            val intent = Intent(context, ScreenMonitorService::class.java).apply {
                action = ACTION_ARM_STANDBY
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_ARM_STANDBY, true)
            }
            if (ServiceStateBus.state.value.isAppInForeground) {
                runCatching { context.startService(intent) }
                    .recoverCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
        }

        fun resume(context: Context) {
            if (!hasActiveGrant && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !hasCachedConsent())) {
                ScreenConsentActivity.launch(context.applicationContext)
                return
            }
            val intent = Intent(context, ScreenMonitorService::class.java).apply {
                action = ACTION_RESUME
            }
            runCatching { context.startService(intent) }
                .recoverCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenMonitorService::class.java).apply {
                action = if (hasActiveGrant) ACTION_PAUSE else ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun hardStop(context: Context) {
            hasActiveGrant = false
            clearCachedConsent()
            val intent = Intent(context, ScreenMonitorService::class.java).apply {
                action = ACTION_STOP_HARD
            }
            runCatching { context.startService(intent) }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var projectionSurface: Surface? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile
    private var isStreamingActive: Boolean = false
    @Volatile
    private var fullScreenWidth: Int = 720
    @Volatile
    private var fullScreenHeight: Int = 1280
    @Volatile
    private var lastJpegEmitMs: Long = 0L

    private var captureWidth: Int = 720
    private var captureHeight: Int = 1280
    private var captureDpi: Int = DisplayMetrics.DENSITY_DEFAULT

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            hasActiveGrant = false
            clearCachedConsent()
            stopScreenCapture()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 0 && height > 0) {
                val scale = (720f / width.toFloat()).coerceAtMost(1f)
                val targetW = ((width * scale).toInt().coerceAtLeast(320)) and 1.inv()
                val targetH = ((height * scale).toInt().coerceAtLeast(480)) and 1.inv()
                if (targetW != captureWidth || targetH != captureHeight) {
                    captureWidth = targetW
                    captureHeight = targetH
                    recreateVirtualDisplay()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                isStreamingActive = false
                (application as? DroidLinkApp)?.webRtcHost?.closeChannel("screen")
                ServiceStateBus.updateScreenMonitorState(false)
                ServiceStateBus.clearScreenFrame()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                if (mediaProjection != null && virtualDisplay != null) {
                    isStreamingActive = true
                    hasActiveGrant = true
                    ServiceStateBus.updateScreenMonitorState(true, fullScreenWidth, fullScreenHeight)
                    ServiceStateBus.setLastWebEvent("Screen Monitor active (${fullScreenWidth}x${fullScreenHeight})")
                    com.example.data.remote.DirectPairHostBridge.wakeNow()
                } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasCachedConsent()) {
                    if (!startForegroundInternal()) {
                        stopScreenCapture()
                        return START_NOT_STICKY
                    }
                    val data = cachedResultData
                    if (data != null) {
                        startProjection(cachedResultCode, Intent(data))
                    } else {
                        hasActiveGrant = false
                        stopScreenCapture()
                    }
                } else {
                    hasActiveGrant = false
                    stopScreenCapture()
                    ScreenConsentActivity.launch(applicationContext)
                }
                return START_NOT_STICKY
            }
            ACTION_STOP, ACTION_STOP_HARD -> {
                if (intent.action == ACTION_STOP_HARD) {
                    clearCachedConsent()
                }
                stopScreenCapture()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_ARM_STANDBY -> {
                if (!startForegroundInternal()) {
                    stopScreenCapture()
                    return START_NOT_STICKY
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopScreenCapture()
                    return START_NOT_STICKY
                }
                val standbyOnly = intent.action == ACTION_ARM_STANDBY ||
                    intent.getBooleanExtra(EXTRA_ARM_STANDBY, false)
                startProjection(resultCode, resultData, standbyOnly)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal(): Boolean {
        val stopIntent = Intent(this, ScreenMonitorService::class.java).apply { action = ACTION_STOP_HARD }
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Screen Monitor",
            text = "WebRTC screen sharing is active for Web Console",
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_SCREEN_MONITOR
        )
        val fallbackNotification by lazy {
            NotificationHelper.buildMinimalFallbackNotification(
                context = this,
                title = "DroidLink Screen Monitor",
                text = "Screen sharing active"
            )
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val primaryOk = runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_SCREEN_MONITOR,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                }.isSuccess
                if (!primaryOk) {
                    startForeground(
                        NotificationHelper.NOTIF_ID_SCREEN_MONITOR,
                        fallbackNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                }
            } else {
                val primaryOk = runCatching {
                    startForeground(NotificationHelper.NOTIF_ID_SCREEN_MONITOR, notification)
                }.isSuccess
                if (!primaryOk) {
                    startForeground(NotificationHelper.NOTIF_ID_SCREEN_MONITOR, fallbackNotification)
                }
            }
            true
        } catch (e: Exception) {
            hasActiveGrant = false
            ServiceStateBus.updateScreenMonitorState(false)
            ServiceStateBus.setLastWebEvent("Screen Share FGS blocked: ${e.localizedMessage ?: e.javaClass.simpleName}")
            false
        }
    }

    private fun startProjection(resultCode: Int, data: Intent, standbyOnly: Boolean = false) {
        releaseCaptureResources()
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                ?: throw IllegalStateException("MediaProjectionManager unavailable")
            val projection = manager.getMediaProjection(resultCode, data) ?: run {
                ServiceStateBus.setLastWebEvent("Screen Share token unavailable")
                stopScreenCapture()
                return
            }
            mediaProjection = projection

            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                ?: throw IllegalStateException("WindowManager unavailable")
            val (fullW, fullH, dpi) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                Triple(bounds.width(), bounds.height(), resources.configuration.densityDpi)
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
            }

            val scale = (720f / fullW.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
            fullScreenWidth = fullW
            fullScreenHeight = fullH
            captureWidth = ((fullW * scale).toInt().coerceAtLeast(360)) and 1.inv()
            captureHeight = ((fullH * scale).toInt().coerceAtLeast(640)) and 1.inv()
            captureDpi = dpi

            val thread = HandlerThread("ScreenMonitorThread").apply { start() }
            val threadHandler = Handler(thread.looper)
            handlerThread = thread
            handler = threadHandler

            // Android 14+ (SDK 34+) strictly requires registering MediaProjection.Callback BEFORE createVirtualDisplay()
            projection.registerCallback(projectionCallback, threadHandler)

            val webRtcHost = (application as? DroidLinkApp ?: applicationContext as? DroidLinkApp)?.webRtcHost
                ?: run {
                    stopScreenCapture()
                    return
                }
            val sth = webRtcHost.createSurfaceTextureHelper("DroidLinkScreenSTH")
            surfaceTextureHelper = sth
            sth.setTextureSize(captureWidth, captureHeight)
            hasActiveGrant = true
            isStreamingActive = !standbyOnly
            ServiceStateBus.setScreenProjectionArmed(true)
            sth.startListening { frame ->
                if (!isStreamingActive) return@startListening
                webRtcHost.pushScreenFrame(frame)
                val now = System.currentTimeMillis()
                if (now - lastJpegEmitMs >= 130L) {
                    lastJpegEmitMs = now
                    encodeI420FrameToJpeg(frame)?.let { jpeg ->
                        val hadFrame = ServiceStateBus.latestScreenFrame != null
                        ServiceStateBus.updateScreenFrame(jpeg)
                        if (!hadFrame) {
                            com.example.data.remote.DirectPairHostBridge.wakeNow()
                        }
                    }
                }
            }

            val surface = Surface(sth.surfaceTexture)
            projectionSurface = surface
            virtualDisplay = projection.createVirtualDisplay(
                "DroidLinkScreenMirror",
                captureWidth,
                captureHeight,
                captureDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                threadHandler
            )
            if (standbyOnly) {
                ServiceStateBus.updateScreenMonitorState(false)
                ServiceStateBus.setLastWebEvent("Screen Share armed in standby — website ready without touching phone")
            } else {
                RemoteControlAccessibilityService.isA11yLiveScreenActive = false
                ServiceStateBus.updateScreenMonitorState(true, fullW, fullH)
                ServiceStateBus.setLastWebEvent("Screen Monitor active (${fullW}x${fullH})")
                com.example.data.remote.DirectPairHostBridge.wakeNow()
                val keepAliveRunnable = object : Runnable {
                    override fun run() {
                        if (!isStreamingActive) return
                        val cachedJpeg = ServiceStateBus.latestScreenFrame
                        if (cachedJpeg != null && cachedJpeg.isNotEmpty() && webRtcHost.hasActiveSessionFor("screen")) {
                            val lastMs = lastJpegEmitMs
                            if (System.currentTimeMillis() - lastMs >= 1600L) {
                                Thread {
                                    webRtcHost.pushScreenJpegFrame(cachedJpeg)
                                }.start()
                            }
                        } else if (cachedJpeg == null && RemoteControlAccessibilityService.canTakeScreenshots()) {
                            Thread {
                                val shot = RemoteControlAccessibilityService.captureScreenshotJpegBlocking(
                                    maxWidth = 580,
                                    quality = 58,
                                    maxBytes = 155_000
                                )
                                if (shot != null && shot.isNotEmpty()) {
                                    webRtcHost.pushScreenJpegFrame(shot)
                                }
                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                            }.start()
                        } else if (cachedJpeg == null) {
                            ServiceStateBus.setLastWebEvent("Screen share started — move screen once or enable Accessibility")
                        }
                        handler?.postDelayed(this, 1800L)
                    }
                }
                threadHandler.postDelayed(keepAliveRunnable, 1800L)
            }
        } catch (e: Exception) {
            hasActiveGrant = false
            isStreamingActive = false
            ServiceStateBus.setScreenProjectionArmed(false)
            clearCachedConsent()
            ServiceStateBus.setLastWebEvent("Screen projection failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
            stopScreenCapture()
        }
    }

    private fun encodeI420FrameToJpeg(frame: VideoFrame): ByteArray? {
        val i420 = runCatching { frame.buffer.toI420() }.getOrNull() ?: return null
        return try {
            val w = i420.width and 1.inv()
            val h = i420.height and 1.inv()
            if (w <= 0 || h <= 0) return null
            val ySize = w * h
            val nv21 = ByteArray(ySize + ySize / 2)

            val yBuf = i420.dataY.duplicate()
            val uBuf = i420.dataU.duplicate()
            val vBuf = i420.dataV.duplicate()
            val yStride = i420.strideY
            val uStride = i420.strideU
            val vStride = i420.strideV

            for (row in 0 until h) {
                yBuf.position(row * yStride)
                yBuf.get(nv21, row * w, w)
            }
            val cw = w / 2
            val ch = h / 2
            var uvIdx = ySize
            for (row in 0 until ch) {
                val uRowStart = row * uStride
                val vRowStart = row * vStride
                for (col in 0 until cw) {
                    nv21[uvIdx++] = vBuf.get(vRowStart + col)
                    nv21[uvIdx++] = uBuf.get(uRowStart + col)
                }
            }

            val out = ByteArrayOutputStream()
            YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 62, out)
            out.toByteArray()
        } catch (err: Exception) {
            android.util.Log.w("ScreenMonitorService", "encodeI420FrameToJpeg failed", err)
            ServiceStateBus.setLastWebEvent("Screen frame encode error: ${err.javaClass.simpleName}")
            null
        } finally {
            i420.release()
        }
    }

    private fun recreateVirtualDisplay() {
        handler?.post {
            val sth = surfaceTextureHelper ?: return@post
            sth.setTextureSize(captureWidth, captureHeight)
            virtualDisplay?.resize(captureWidth, captureHeight, captureDpi)
        }
    }

    private fun releaseCaptureResources() {
        isStreamingActive = false
        hasActiveGrant = false
        ServiceStateBus.setScreenProjectionArmed(false)
        runCatching { surfaceTextureHelper?.stopListening() }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { projectionSurface?.release() }
        projectionSurface = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        handler = null
    }

    private fun stopScreenCapture() {
        releaseCaptureResources()
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("screen")
        ServiceStateBus.setScreenProjectionArmed(false)
        ServiceStateBus.updateScreenMonitorState(false)
        ServiceStateBus.clearScreenFrame()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopScreenCapture()
        super.onDestroy()
    }
}
