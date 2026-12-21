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
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.DroidLinkApp
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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
            runCatching { context.startService(intent) }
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
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var torchEnabled: Boolean = false
    @Volatile
    private var lastJpegEmitMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry = LifecycleRegistry(this)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        cameraExecutor = Executors.newSingleThreadExecutor()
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

    private fun bindCamera(allowRetry: Boolean = false) {
        val provider = cameraProvider ?: return
        val selector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(640, 480),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        val webRtcHost = (application as? DroidLinkApp)?.webRtcHost

        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
            try {
                val nv21 = yuv420ToNv21(imageProxy)
                val rotation = imageProxy.imageInfo.rotationDegrees

                // Push full-framerate frame to WebRTC PeerConnection
                webRtcHost?.pushCameraNv21Frame(
                    nv21 = nv21,
                    width = imageProxy.width,
                    height = imageProxy.height,
                    rotationDegrees = rotation
                )

                // Throttled JPEG frame (~10 fps) for snapshot download, local preview & MJPEG fallback
                val now = System.currentTimeMillis()
                if (now - lastJpegEmitMs >= 100L) {
                    lastJpegEmitMs = now
                    nv21ToJpeg(nv21, imageProxy.width, imageProxy.height, rotation)?.let { jpeg ->
                        ServiceStateBus.updateCameraFrame(jpeg)
                    }
                }
            } catch (_: Exception) {
            } finally {
                imageProxy.close()
            }
        }

        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, selector, analysis)
            ServiceStateBus.updateCameraState(
                streaming = true,
                lensFacing = lensFacing,
                torch = torchEnabled
            )
            ServiceStateBus.setLastWebEvent("Camera streaming active")
        } catch (e: Exception) {
            if (allowRetry) {
                runCatching { provider.unbindAll() }
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        bindCamera(allowRetry = false)
                    }
                }, 350L)
                return
            }
            ServiceStateBus.updateCameraState(false)
            ServiceStateBus.setLastWebEvent("Camera bind failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
            stopCameraAndService()
        }
    }

    private fun nv21ToJpeg(nv21: ByteArray, width: Int, height: Int, rotation: Int): ByteArray? {
        return try {
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val rawOut = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 72, rawOut)
            val rawBytes = rawOut.toByteArray()
            if (rotation == 0) {
                rawBytes
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                bmp.recycle()
                val rotatedOut = ByteArrayOutputStream()
                rotated.compress(Bitmap.CompressFormat.JPEG, 72, rotatedOut)
                rotated.recycle()
                rotatedOut.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun yuv420ToNv21(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer.duplicate().apply { rewind() }
        val uBuffer = uPlane.buffer.duplicate().apply { rewind() }
        val vBuffer = vPlane.buffer.duplicate().apply { rewind() }

        val ySize = width * height
        val nv21 = ByteArray(ySize + ySize / 2)

        val yRowStride = yPlane.rowStride.coerceAtLeast(width)
        val yPixelStride = yPlane.pixelStride.coerceAtLeast(1)
        if (yRowStride == width && yPixelStride == 1 && yBuffer.remaining() >= ySize) {
            yBuffer.get(nv21, 0, ySize)
        } else {
            var pos = 0
            val rowBuf = ByteArray(yRowStride)
            for (row in 0 until height) {
                val toRead = minOf(yRowStride, yBuffer.remaining())
                if (toRead > 0) {
                    yBuffer.get(rowBuf, 0, toRead)
                }
                if (yPixelStride == 1) {
                    val copyLen = minOf(width, toRead)
                    if (copyLen > 0) {
                        System.arraycopy(rowBuf, 0, nv21, pos, copyLen)
                    }
                    pos += width
                } else {
                    for (col in 0 until width) {
                        val idx = col * yPixelStride
                        nv21[pos++] = if (idx < toRead) rowBuf[idx] else 0
                    }
                }
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        val vRowStride = vPlane.rowStride.coerceAtLeast(chromaWidth)
        val uRowStride = uPlane.rowStride.coerceAtLeast(chromaWidth)
        val vPixelStride = vPlane.pixelStride.coerceAtLeast(1)
        val uPixelStride = uPlane.pixelStride.coerceAtLeast(1)

        var uvPos = ySize
        val vRow = ByteArray(vRowStride)
        val uRow = ByteArray(uRowStride)
        for (row in 0 until chromaHeight) {
            val vRead = minOf(vRowStride, vBuffer.remaining())
            val uRead = minOf(uRowStride, uBuffer.remaining())
            if (vRead > 0) vBuffer.get(vRow, 0, vRead)
            if (uRead > 0) uBuffer.get(uRow, 0, uRead)
            for (col in 0 until chromaWidth) {
                val vIdx = col * vPixelStride
                val uIdx = col * uPixelStride
                nv21[uvPos++] = if (vIdx < vRead) vRow[vIdx] else 128.toByte()
                nv21[uvPos++] = if (uIdx < uRead) uRow[uIdx] else 128.toByte()
            }
        }
        return nv21
    }

    private fun stopCameraAndService() {
        runCatching { cameraProvider?.unbindAll() }
        camera = null
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("camera")
        ServiceStateBus.updateCameraState(false)
        ServiceStateBus.clearCameraFrame()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { cameraProvider?.unbindAll() }
        if (::lifecycleRegistry.isInitialized) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        cameraExecutor.shutdown()
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("camera")
        ServiceStateBus.updateCameraState(false)
        ServiceStateBus.clearCameraFrame()
        super.onDestroy()
    }
}
