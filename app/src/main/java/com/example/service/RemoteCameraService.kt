package com.example.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.DroidLinkApp
import com.example.data.remote.DirectPairHostBridge
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class RemoteCameraService : Service(), LifecycleOwner {

    companion object {
        const val ACTION_START = "com.example.action.CAMERA_START"
        const val ACTION_STOP = "com.example.action.CAMERA_STOP"
        const val ACTION_SWITCH = "com.example.action.CAMERA_SWITCH"
        const val ACTION_TOGGLE_TORCH = "com.example.action.CAMERA_TORCH"
        const val EXTRA_FROM_BRIDGE = "extra_from_bridge"

        fun start(context: Context, fromBridge: Boolean = false) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ServiceStateBus.updateCameraState(false)
                ServiceStateBus.setLastWebEvent("Camera permission missing on phone")
                return
            }
            if (WebPortalService.isInlineCameraActive) {
                WebPortalService.stopInlineCamera(context.applicationContext)
            }
            if (!fromBridge && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val eligible = ServiceStateBus.state.value.isAppInForeground ||
                    RemoteControlAccessibilityService.isServiceBound() ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(context)
                if (!eligible) {
                    if (WebPortalService.hasCameraFgsCapability()) {
                        WebPortalService.startInlineCamera(context.applicationContext)
                        return
                    }
                    ServiceStateBus.updateCameraState(false)
                    val camBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(context)) {
                        "Android 14+ blocked background Camera — tap DroidLink notification or enable Accessibility"
                    } else {
                        "Android 14+ blocked background Camera — enable Accessibility on phone for 0-touch silent launch"
                    }
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_CAMERA,
                        title = "DroidLink Camera Ready",
                        text = "Tap here to start Remote Camera on Android 14+",
                        event = camBlockedMsg
                    )
                    return
                }
            }
            val intent = Intent(context, RemoteCameraService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_FROM_BRIDGE, fromBridge)
            }
            val started = if (ServiceStateBus.state.value.isAppInForeground) {
                runCatching { context.startService(intent) }
                    .recoverCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
            started.onFailure { err ->
                ServiceStateBus.updateCameraState(false)
                if (!fromBridge) {
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_CAMERA,
                        title = "DroidLink Camera Ready",
                        text = "Tap here to start Remote Camera on Android 14+",
                        event = "Camera start deferred: ${err.localizedMessage ?: "OS restriction"}"
                    )
                }
            }
        }

        fun stop(context: Context) {
            if (WebPortalService.isInlineCameraActive) {
                WebPortalService.stopInlineCamera(context)
            }
            val intent = Intent(context, RemoteCameraService::class.java).apply { action = ACTION_STOP }
            val sent = runCatching { context.startService(intent) }.isSuccess
            if (!sent) {
                runCatching { context.stopService(intent) }
                ServiceStateBus.updateCameraState(false)
                ServiceStateBus.clearCameraFrame()
            }
        }

        fun switchLens(context: Context) {
            if (WebPortalService.isInlineCameraActive) {
                WebPortalService.switchInlineCamera(context)
            } else {
                val intent = Intent(context, RemoteCameraService::class.java).apply { action = ACTION_SWITCH }
                runCatching { context.startService(intent) }
            }
        }

        fun toggleTorch(context: Context) {
            if (WebPortalService.isInlineCameraActive) {
                WebPortalService.toggleInlineTorch(context)
            } else {
                val intent = Intent(context, RemoteCameraService::class.java).apply { action = ACTION_TOGGLE_TORCH }
                runCatching { context.startService(intent) }
            }
        }
    }

    private lateinit var lifecycleRegistry: LifecycleRegistry
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private lateinit var cameraExecutor: ExecutorService
    private lateinit var jpegExecutor: ExecutorService
    private val jpegEncodeInFlight = AtomicBoolean(false)
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var boundAnalysis: ImageAnalysis? = null
    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var torchEnabled: Boolean = false
    @Volatile
    private var lastJpegEmitMs: Long = 0L
    @Volatile
    private var loggedFrameError: Boolean = false
    @Volatile
    private var firstFrameEmitted: Boolean = false
    @Volatile
    private var compatFallbackTried: Boolean = false
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var noFrameWatchdog: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry = LifecycleRegistry(this)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        cameraExecutor = Executors.newSingleThreadExecutor()
        jpegExecutor = Executors.newSingleThreadExecutor()
        (application as? DroidLinkApp)?.webRtcHost?.ensureInitialized()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCameraAndService()
                return START_NOT_STICKY
            }
            ACTION_SWITCH -> {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
                torchEnabled = false
                bindCamera()
                ServiceStateBus.setLastWebEvent("Camera switched")
            }
            ACTION_TOGGLE_TORCH -> {
                torchEnabled = !torchEnabled
                camera?.cameraControl?.enableTorch(torchEnabled)
                ServiceStateBus.updateCameraState(true, lensFacing, torchEnabled)
                ServiceStateBus.setLastWebEvent("Torch ${if (torchEnabled) "ON" else "OFF"}")
            }
            ACTION_START -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    ServiceStateBus.updateCameraState(false)
                    ServiceStateBus.setLastWebEvent("Camera permission missing on phone")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val fromBridge = intent.getBooleanExtra(EXTRA_FROM_BRIDGE, false)
                if (!startForegroundInternal(fromBridge)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                lifecycleRegistry.currentState = Lifecycle.State.STARTED
                lifecycleRegistry.currentState = Lifecycle.State.RESUMED
                startCameraProvider()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal(fromBridge: Boolean): Boolean {
        val stopIntent = Intent(this, RemoteCameraService::class.java).apply { action = ACTION_STOP }
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Remote Camera",
            text = "WebRTC live camera stream active for Web Console",
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_REMOTE_CAMERA
        )
        val fallbackNotification by lazy {
            NotificationHelper.buildMinimalFallbackNotification(
                context = this,
                title = "DroidLink Remote Camera",
                text = "Live camera stream active"
            )
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val primaryOk = runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_REMOTE_CAMERA,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    )
                }.isSuccess
                if (!primaryOk) {
                    startForeground(
                        NotificationHelper.NOTIF_ID_REMOTE_CAMERA,
                        fallbackNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    )
                }
            } else {
                val primaryOk = runCatching {
                    startForeground(NotificationHelper.NOTIF_ID_REMOTE_CAMERA, notification)
                }.isSuccess
                if (!primaryOk) {
                    startForeground(NotificationHelper.NOTIF_ID_REMOTE_CAMERA, fallbackNotification)
                }
            }
            true
        } catch (e: Exception) {
            ServiceStateBus.updateCameraState(false)
            if (!fromBridge) {
                val camBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(this)) {
                    "Android 14+ blocked background Camera — tap DroidLink notification or enable Accessibility"
                } else {
                    "Android 14+ blocked background Camera — enable Accessibility on phone for 0-touch silent launch"
                }
                RemoteBridgeActivity.onBackgroundBlocked(
                    context = applicationContext,
                    action = RemoteBridgeActivity.ACTION_CAMERA,
                    title = "DroidLink Camera Ready",
                    text = "Tap here to start Remote Camera on Android 14+",
                    event = camBlockedMsg
                )
            } else {
                ServiceStateBus.setLastWebEvent("Camera foreground error: ${e.localizedMessage ?: e.javaClass.simpleName}")
            }
            false
        }
    }

    private fun startCameraProvider() {
        ServiceStateBus.setLastWebEvent("Camera foreground active — opening lens...")
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindCamera(allowRetry = true)
            } catch (e: Exception) {
                ServiceStateBus.setLastWebEvent("Camera unavailable: ${e.localizedMessage ?: e.javaClass.simpleName}")
                stopCameraAndService()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun cancelNoFrameWatchdog() {
        noFrameWatchdog?.let { mainHandler.removeCallbacks(it) }
        noFrameWatchdog = null
    }

    private fun unbindOwnUseCase() {
        cancelNoFrameWatchdog()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { camera?.cameraControl?.enableTorch(false) }
        val old = boundAnalysis
        boundAnalysis = null
        if (old != null) {
            runCatching { cameraProvider?.unbind(old) }
        }
        torchEnabled = false
    }

    private fun resolveAvailableSelector(provider: ProcessCameraProvider): CameraSelector {
        val preferred = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val hasPreferred = runCatching { provider.hasCamera(preferred) }.getOrDefault(false)
        if (hasPreferred) return preferred
        val altFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        val alt = CameraSelector.Builder().requireLensFacing(altFacing).build()
        if (runCatching { provider.hasCamera(alt) }.getOrDefault(false)) {
            lensFacing = altFacing
            return alt
        }
        return preferred
    }

    private fun bindCamera(allowRetry: Boolean = false, compatFallback: Boolean = false) {
        val provider = cameraProvider ?: return
        if (cameraExecutor.isShutdown) {
            cameraExecutor = Executors.newSingleThreadExecutor()
        }
        if (jpegExecutor.isShutdown) {
            jpegExecutor = Executors.newSingleThreadExecutor()
        }
        if (!compatFallback) {
            compatFallbackTried = false
        }
        val selector = resolveAvailableSelector(provider)

        val analysis = if (compatFallback) {
            ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        } else {
            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(640, 480),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        }

        val webRtcHost = (application as? DroidLinkApp)?.webRtcHost
        lastJpegEmitMs = 0L
        loggedFrameError = false
        firstFrameEmitted = false

        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
            try {
                val rotation = imageProxy.imageInfo.rotationDegrees
                val nv21 = runCatching { CameraFrameConverter.yuv420ToNv21(imageProxy) }.getOrNull()

                if (nv21 != null) {
                    webRtcHost?.pushCameraNv21Frame(
                        nv21 = nv21,
                        width = imageProxy.width,
                        height = imageProxy.height,
                        rotationDegrees = rotation
                    )
                }

                val now = System.currentTimeMillis()
                val minJpegIntervalMs = if (webRtcHost?.isChannelConnected("camera") == true) 250L else 75L
                if (now - lastJpegEmitMs >= minJpegIntervalMs) {
                    if (nv21 != null) {
                        val frameW = imageProxy.width
                        val frameH = imageProxy.height
                        if (jpegEncodeInFlight.compareAndSet(false, true)) {
                            lastJpegEmitMs = now
                            runCatching {
                                jpegExecutor.execute {
                                    try {
                                        val jpeg = CameraFrameConverter.nv21ToJpeg(nv21, frameW, frameH, rotation)
                                        if (jpeg != null && jpeg.isNotEmpty()) {
                                            ServiceStateBus.updateCameraFrame(jpeg)
                                            if (!firstFrameEmitted) {
                                                firstFrameEmitted = true
                                                ServiceStateBus.setLastWebEvent("Camera live frame active (${frameW}x${frameH})")
                                                DirectPairHostBridge.wakeNow()
                                            }
                                        } else if (!loggedFrameError) {
                                            loggedFrameError = true
                                            Log.w("RemoteCameraService", "Camera frame encode returned empty (${frameW}x${frameH})")
                                            ServiceStateBus.setLastWebEvent("Camera frame encoding failed on device")
                                        }
                                    } catch (e: Throwable) {
                                        if (!loggedFrameError) {
                                            loggedFrameError = true
                                            Log.w("RemoteCameraService", "Camera JPEG encode error", e)
                                        }
                                    } finally {
                                        jpegEncodeInFlight.set(false)
                                    }
                                }
                            }.onFailure {
                                jpegEncodeInFlight.set(false)
                            }
                        }
                    } else {
                        val jpeg = CameraFrameConverter.imageProxyToJpegFallback(imageProxy, rotation)
                        if (jpeg != null && jpeg.isNotEmpty()) {
                            lastJpegEmitMs = now
                            ServiceStateBus.updateCameraFrame(jpeg)
                            if (!firstFrameEmitted) {
                                firstFrameEmitted = true
                                ServiceStateBus.setLastWebEvent("Camera live frame active (${imageProxy.width}x${imageProxy.height})")
                                DirectPairHostBridge.wakeNow()
                            }
                        } else if (!loggedFrameError) {
                            loggedFrameError = true
                            Log.w("RemoteCameraService", "Camera frame encode returned empty (fmt=${imageProxy.format}, ${imageProxy.width}x${imageProxy.height})")
                            ServiceStateBus.setLastWebEvent("Camera frame encoding failed on device format ${imageProxy.format}")
                        }
                    }
                }
            } catch (e: Throwable) {
                if (!loggedFrameError) {
                    loggedFrameError = true
                    Log.w("RemoteCameraService", "Camera analyzer frame error", e)
                    ServiceStateBus.setLastWebEvent("Camera frame error: ${e.localizedMessage ?: e.javaClass.simpleName}")
                }
            } finally {
                imageProxy.close()
            }
        }

        try {
            unbindOwnUseCase()
            boundAnalysis = analysis
            camera = provider.bindToLifecycle(this, selector, analysis)
            ServiceStateBus.updateCameraState(
                streaming = true,
                lensFacing = lensFacing,
                torch = torchEnabled
            )
            ServiceStateBus.setLastWebEvent(if (compatFallback) "Camera streaming (compatible mode)" else "Camera streaming active")
            DirectPairHostBridge.wakeNow()
            if (!compatFallbackTried) {
                val watchdog = Runnable {
                    if (!firstFrameEmitted && boundAnalysis === analysis &&
                        lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)
                    ) {
                        compatFallbackTried = true
                        Log.w("RemoteCameraService", "No camera frames after 4.5s — retrying compatible CameraX config")
                        ServiceStateBus.setLastWebEvent("Camera opened with no frames — retrying compatible mode...")
                        DirectPairHostBridge.wakeNow()
                        bindCamera(allowRetry = false, compatFallback = true)
                    }
                }
                noFrameWatchdog = watchdog
                mainHandler.postDelayed(watchdog, 4_500L)
            }
        } catch (e: Exception) {
            boundAnalysis = null
            if (allowRetry) {
                runCatching { provider.unbind(analysis) }
                mainHandler.postDelayed({
                    if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        bindCamera(allowRetry = false, compatFallback = true)
                    }
                }, 400L)
                return
            }
            ServiceStateBus.updateCameraState(false)
            ServiceStateBus.setLastWebEvent("Camera bind failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
            DirectPairHostBridge.wakeNow()
            stopCameraAndService()
        }
    }

    private fun stopCameraAndService() {
        unbindOwnUseCase()
        camera = null
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("camera")
        ServiceStateBus.updateCameraState(false)
        ServiceStateBus.clearCameraFrame()
        DirectPairHostBridge.wakeNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unbindOwnUseCase()
        camera = null
        if (::lifecycleRegistry.isInitialized) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        cameraExecutor.shutdown()
        jpegExecutor.shutdown()
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("camera")
        ServiceStateBus.updateCameraState(false)
        ServiceStateBus.clearCameraFrame()
        DirectPairHostBridge.wakeNow()
        super.onDestroy()
    }
}
