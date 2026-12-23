package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.DroidLinkApp
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class InlineCameraController(
    private val app: DroidLinkApp,
    private val lifecycleOwner: LifecycleOwner
) {
    private var cameraExecutor: ExecutorService? = null
    private var jpegExecutor: ExecutorService? = null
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
    @Volatile
    private var active: Boolean = false
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var noFrameWatchdog: Runnable? = null

    fun isRunning(): Boolean = active

    fun start(onFailure: (() -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ServiceStateBus.updateCameraState(false)
            ServiceStateBus.setLastWebEvent("Camera permission missing on phone")
            onFailure?.invoke()
            return
        }
        if (cameraExecutor == null || cameraExecutor?.isShutdown == true) {
            cameraExecutor = Executors.newSingleThreadExecutor()
        }
        if (jpegExecutor == null || jpegExecutor?.isShutdown == true) {
            jpegExecutor = Executors.newSingleThreadExecutor()
        }
        app.webRtcHost.ensureInitialized()
        ServiceStateBus.setLastWebEvent("Camera foreground active — opening lens...")
        val future = ProcessCameraProvider.getInstance(app)
        future.addListener({
            try {
                cameraProvider = future.get()
                active = true
                if (!bindCamera(allowRetry = true, onFailure = onFailure)) {
                    active = false
                }
            } catch (e: Exception) {
                active = false
                ServiceStateBus.setLastWebEvent("Camera unavailable: ${e.localizedMessage ?: e.javaClass.simpleName}")
                stop()
                onFailure?.invoke()
            }
        }, ContextCompat.getMainExecutor(app))
    }

    fun switchLens() {
        if (!active) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        torchEnabled = false
        bindCamera(allowRetry = true)
        ServiceStateBus.setLastWebEvent("Camera switched")
    }

    fun toggleTorch() {
        if (!active) return
        torchEnabled = !torchEnabled
        camera?.cameraControl?.enableTorch(torchEnabled)
        ServiceStateBus.updateCameraState(true, lensFacing, torchEnabled)
        ServiceStateBus.setLastWebEvent("Torch ${if (torchEnabled) "ON" else "OFF"}")
    }

    private fun cancelNoFrameWatchdog() {
        noFrameWatchdog?.let { mainHandler.removeCallbacks(it) }
        noFrameWatchdog = null
    }

    private fun unbindOwnUseCase() {
        cancelNoFrameWatchdog()
        val old = boundAnalysis
        boundAnalysis = null
        if (old != null) {
            runCatching { cameraProvider?.unbind(old) }
        }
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

    fun stop(shutdownExecutor: Boolean = false) {
        active = false
        val oldAnalysis = boundAnalysis
        boundAnalysis = null
        val mainRun = {
            if (oldAnalysis != null) {
                runCatching { cameraProvider?.unbind(oldAnalysis) }
            }
            camera = null
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            mainRun()
        } else {
            ContextCompat.getMainExecutor(app).execute { mainRun() }
        }
        app.webRtcHost.closeChannel("camera")
        ServiceStateBus.updateCameraState(false)
        ServiceStateBus.clearCameraFrame()
        com.example.data.remote.DirectPairHostBridge.wakeNow()
        if (shutdownExecutor) {
            runCatching { cameraExecutor?.shutdown() }
            cameraExecutor = null
            runCatching { jpegExecutor?.shutdown() }
            jpegExecutor = null
        }
    }

    private fun bindCamera(
        allowRetry: Boolean = false,
        compatFallback: Boolean = false,
        onFailure: (() -> Unit)? = null
    ): Boolean {
        val provider = cameraProvider ?: return false
        val currentExec = cameraExecutor
        val executor = if (currentExec == null || currentExec.isShutdown) {
            Executors.newSingleThreadExecutor().also { cameraExecutor = it }
        } else {
            currentExec
        }
        val curJpegExec = jpegExecutor
        val jExec = if (curJpegExec == null || curJpegExec.isShutdown) {
            Executors.newSingleThreadExecutor().also { jpegExecutor = it }
        } else {
            curJpegExec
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

        lastJpegEmitMs = 0L
        loggedFrameError = false
        firstFrameEmitted = false

        analysis.setAnalyzer(executor) { imageProxy ->
            try {
                val rotation = imageProxy.imageInfo.rotationDegrees
                val nv21 = runCatching { CameraFrameConverter.yuv420ToNv21(imageProxy) }.getOrNull()

                if (nv21 != null) {
                    app.webRtcHost.pushCameraNv21Frame(
                        nv21 = nv21,
                        width = imageProxy.width,
                        height = imageProxy.height,
                        rotationDegrees = rotation
                    )
                }

                val now = System.currentTimeMillis()
                val minJpegIntervalMs = if (app.webRtcHost.isChannelConnected("camera")) 250L else 75L
                if (now - lastJpegEmitMs >= minJpegIntervalMs) {
                    if (nv21 != null) {
                        val frameW = imageProxy.width
                        val frameH = imageProxy.height
                        if (jpegEncodeInFlight.compareAndSet(false, true)) {
                            lastJpegEmitMs = now
                            runCatching {
                                jExec.execute {
                                    try {
                                        val jpeg = CameraFrameConverter.nv21ToJpeg(nv21, frameW, frameH, rotation)
                                        if (jpeg != null && jpeg.isNotEmpty()) {
                                            ServiceStateBus.updateCameraFrame(jpeg)
                                            if (!firstFrameEmitted) {
                                                firstFrameEmitted = true
                                                ServiceStateBus.setLastWebEvent("Camera live frame active (${frameW}x${frameH})")
                                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                                            }
                                        } else if (!loggedFrameError) {
                                            loggedFrameError = true
                                            Log.w("InlineCameraController", "Camera frame encode returned empty (${frameW}x${frameH})")
                                            ServiceStateBus.setLastWebEvent("Camera frame encoding failed on device")
                                        }
                                    } catch (e: Throwable) {
                                        if (!loggedFrameError) {
                                            loggedFrameError = true
                                            Log.w("InlineCameraController", "Camera JPEG encode error", e)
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
                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                            }
                        } else if (!loggedFrameError) {
                            loggedFrameError = true
                            Log.w("InlineCameraController", "Camera frame encode returned empty (fmt=${imageProxy.format}, ${imageProxy.width}x${imageProxy.height})")
                            ServiceStateBus.setLastWebEvent("Camera frame encoding failed on device format ${imageProxy.format}")
                        }
                    }
                }
            } catch (e: Throwable) {
                if (!loggedFrameError) {
                    loggedFrameError = true
                    Log.w("InlineCameraController", "Camera analyzer frame error", e)
                    ServiceStateBus.setLastWebEvent("Camera frame error: ${e.localizedMessage ?: e.javaClass.simpleName}")
                }
            } finally {
                imageProxy.close()
            }
        }

        return try {
            unbindOwnUseCase()
            boundAnalysis = analysis
            camera = provider.bindToLifecycle(lifecycleOwner, selector, analysis)
            active = true
            ServiceStateBus.updateCameraState(
                streaming = true,
                lensFacing = lensFacing,
                torch = torchEnabled
            )
            ServiceStateBus.setLastWebEvent(if (compatFallback) "Camera streaming (compatible mode)" else "Camera streaming active")
            com.example.data.remote.DirectPairHostBridge.wakeNow()
            if (!compatFallbackTried) {
                val watchdog = Runnable {
                    if (!firstFrameEmitted && active && boundAnalysis === analysis) {
                        compatFallbackTried = true
                        Log.w("InlineCameraController", "No camera frames after 4.5s — retrying compatible CameraX config")
                        ServiceStateBus.setLastWebEvent("Camera opened with no frames — retrying compatible mode...")
                        com.example.data.remote.DirectPairHostBridge.wakeNow()
                        bindCamera(allowRetry = false, compatFallback = true, onFailure = onFailure)
                    }
                }
                noFrameWatchdog = watchdog
                mainHandler.postDelayed(watchdog, 4_500L)
            }
            true
        } catch (e: Exception) {
            boundAnalysis = null
            if (allowRetry) {
                runCatching { provider.unbind(analysis) }
                mainHandler.postDelayed({
                    if (active) {
                        bindCamera(allowRetry = false, compatFallback = true, onFailure = onFailure)
                    }
                }, 400L)
                return true
            }
            active = false
            ServiceStateBus.updateCameraState(false)
            ServiceStateBus.setLastWebEvent("Camera bind failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
            com.example.data.remote.DirectPairHostBridge.wakeNow()
            stop()
            onFailure?.invoke()
            false
        }
    }

}

class InlineMicController(private val app: DroidLinkApp) {
    private var audioManager: AudioManager? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var micMuted: Boolean = false
    private var speakerOn: Boolean = true
    @Volatile
    private var active: Boolean = false

    fun isRunning(): Boolean = active

    fun start(onFailure: (() -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ServiceStateBus.updateMicExchangeState(active = false)
            ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
            onFailure?.invoke()
            return
        }
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: throw IllegalStateException("AudioManager unavailable")
            audioManager = am
            previousAudioMode = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            applyAudioRouting(speakerOn)

            app.webRtcHost.ensureInitialized()
            app.webRtcHost.setMicMuted(micMuted)

            active = true
            ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
            ServiceStateBus.setLastWebEvent("Remote Mic Exchange active")
        } catch (e: Exception) {
            active = false
            ServiceStateBus.updateMicExchangeState(active = false)
            ServiceStateBus.setLastWebEvent("Mic setup error: ${e.localizedMessage ?: e.javaClass.simpleName}")
            onFailure?.invoke()
        }
    }

    fun toggleMute() {
        if (!active) return
        micMuted = !micMuted
        app.webRtcHost.setMicMuted(micMuted)
        ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
        ServiceStateBus.setLastWebEvent(if (micMuted) "Remote Mic muted" else "Remote Mic live")
    }

    fun toggleSpeaker() {
        if (!active) return
        speakerOn = !speakerOn
        applyAudioRouting(speakerOn)
        ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
        ServiceStateBus.setLastWebEvent(if (speakerOn) "Speakerphone ON" else "Speakerphone OFF")
    }

    fun stop() {
        if (!active && audioManager == null) return
        active = false
        app.webRtcHost.closeChannel("mic")
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            runCatching { am.mode = previousAudioMode }
        }
        audioManager = null
        ServiceStateBus.updateMicExchangeState(active = false)
    }

    private fun applyAudioRouting(useSpeaker: Boolean) {
        val am = audioManager ?: (app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (useSpeaker) {
                val speakerDevice = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speakerDevice != null) {
                    am.setCommunicationDevice(speakerDevice)
                }
            } else {
                am.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = useSpeaker
        }
    }
}

class InlineCallRecorderController(private val app: DroidLinkApp) {
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("InlineCallRecorder", "Unhandled inline recorder error", err)
        }
    )
    private var recorder: MediaRecorder? = null
    private var timerJob: Job? = null
    private var activeEntityId: Long = -1L
    private var insertDeferred: CompletableDeferred<Long>? = null
    private var activeFile: File? = null
    private var startTimeMs: Long = 0L
    private var currentMode: CallMode = CallMode.MANUAL_AUDIO

    fun isRunning(): Boolean = recorder != null

    fun start(mode: CallMode, phoneNumber: String = "", onFailure: (() -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ServiceStateBus.updateCallRecordingState(false)
            ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
            onFailure?.invoke()
            return
        }
        if (recorder != null) return
        currentMode = mode
        val repo = app.repository
        val timestamp = System.currentTimeMillis()
        val timeSlug = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestamp))
        val file = File(repo.recordingsDir(), "call_${mode.name.lowercase()}_$timeSlug.m4a")
        activeFile = file
        startTimeMs = timestamp

        val titlePrefix = when (mode) {
            CallMode.OFFLINE_GSM -> if (phoneNumber.isNotBlank()) "Call: $phoneNumber" else "Phone Call"
            CallMode.ONLINE_VOIP -> if (phoneNumber.isNotBlank()) "Online: $phoneNumber" else "Online / VoIP Call"
            CallMode.MANUAL_AUDIO -> "Voice Call Session"
        }
        val title = "$titlePrefix (${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(timestamp))})"

        val audioSource = when (mode) {
            CallMode.ONLINE_VOIP -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            CallMode.OFFLINE_GSM -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            CallMode.MANUAL_AUDIO -> MediaRecorder.AudioSource.MIC
        }

        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(app)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            mediaRecorder.apply {
                setAudioSource(audioSource)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(48_000)
                setAudioSamplingRate(32_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
        } catch (_: Exception) {
            try {
                mediaRecorder.reset()
                mediaRecorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(48_000)
                    setAudioSamplingRate(32_000)
                    setOutputFile(file.absolutePath)
                    prepare()
                    start()
                }
                recorder = mediaRecorder
            } catch (recErr: Exception) {
                runCatching { mediaRecorder.release() }
                ServiceStateBus.updateCallRecordingState(false)
                ServiceStateBus.setLastWebEvent("Recording failed: ${recErr.localizedMessage ?: recErr.javaClass.simpleName}")
                onFailure?.invoke()
                return
            }
        }

        ServiceStateBus.updateCallRecordingState(
            recording = true,
            mode = mode,
            elapsedMs = 0L,
            title = title
        )

        DeviceTelemetryHelper.requestFreshSingleFix(app)
        val initialBus = ServiceStateBus.state.value
        val initialSimSummary = DeviceTelemetryHelper.formatSimNumbersSummary(initialBus.simCards)
        val initialLat = initialBus.gpsLat ?: initialBus.publicIpLat
        val initialLon = initialBus.gpsLon ?: initialBus.publicIpLon
        val initialProvider = when {
            initialBus.gpsLat != null && initialBus.gpsLon != null -> initialBus.gpsProvider ?: "gps"
            initialBus.publicIpLat != null && initialBus.publicIpLon != null -> "ip"
            else -> ""
        }
        val initialLocLabel = listOf(initialBus.publicIpCity, initialBus.publicIpCountry)
            .filter { it.isNotBlank() }
            .joinToString(", ")

        val deferred = CompletableDeferred<Long>()
        insertDeferred = deferred

        serviceScope.launch {
            val id = runCatching {
                repo.insertRecording(
                    CallRecordingEntity(
                        title = title,
                        phoneNumber = phoneNumber,
                        callMode = mode.name,
                        filePath = file.absolutePath,
                        durationMs = 0L,
                        fileSizeBytes = 0L,
                        createdAt = timestamp,
                        syncStatus = SyncStatus.RECORDING.name,
                        localPhoneNumber = initialSimSummary,
                        gpsLat = initialLat,
                        gpsLon = initialLon,
                        gpsAccuracyMeters = initialBus.gpsAccuracyMeters,
                        gpsProvider = initialProvider,
                        locationLabel = initialLocLabel,
                        capturedAtLocationMs = if (initialLat != null) timestamp else 0L
                    )
                )
            }.getOrElse { -1L }
            activeEntityId = id
            deferred.complete(id)
            if (id <= 0L) return@launch

            val snap = DeviceTelemetryHelper.captureCallLocationSnapshot(app)
            repo.getRecordingById(id)?.let { current ->
                repo.updateRecording(
                    current.copy(
                        localPhoneNumber = snap.localPhoneNumber.ifBlank { current.localPhoneNumber },
                        gpsLat = snap.gpsLat ?: current.gpsLat,
                        gpsLon = snap.gpsLon ?: current.gpsLon,
                        gpsAccuracyMeters = snap.gpsAccuracyMeters ?: current.gpsAccuracyMeters,
                        gpsProvider = snap.gpsProvider.ifBlank { current.gpsProvider },
                        locationLabel = snap.locationLabel.ifBlank { current.locationLabel },
                        capturedAtLocationMs = if (snap.gpsLat != null) snap.capturedAtMs else current.capturedAtLocationMs
                    )
                )
            }
        }

        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(500L)
                val elapsed = System.currentTimeMillis() - startTimeMs
                ServiceStateBus.updateCallRecordingState(
                    recording = true,
                    mode = currentMode,
                    elapsedMs = elapsed,
                    title = title
                )
            }
        }
    }

    fun stop(onFinalized: (() -> Unit)? = null) {
        if (recorder == null && timerJob == null) {
            onFinalized?.invoke()
            return
        }
        timerJob?.cancel()
        timerJob = null
        val rec = recorder
        recorder = null
        val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1000L)
        val file = activeFile
        val deferred = insertDeferred
        val fallbackId = activeEntityId
        activeEntityId = -1L
        insertDeferred = null

        runCatching { rec?.stop() }
        runCatching { rec?.release() }

        ServiceStateBus.updateCallRecordingState(false)

        val repo = app.repository
        serviceScope.launch {
            withContext(NonCancellable) {
                val entityId = if (fallbackId > 0L) {
                    fallbackId
                } else {
                    withTimeoutOrNull(3000L) { deferred?.await() } ?: -1L
                }
                if (entityId > 0L) {
                    val existing = repo.getRecordingById(entityId)
                    if (existing != null) {
                        val snap = DeviceTelemetryHelper.captureCallLocationSnapshot(app)
                        val shouldReplaceCoords = existing.gpsLat == null ||
                            (snap.gpsLat != null && (existing.gpsProvider == "ip" || snap.gpsProvider != "ip"))
                        val size = file?.takeIf { it.exists() }?.length() ?: 0L
                        val hasAudio = size > 0L
                        val online = repo.syncManager.isNetworkAvailable()
                        val updated = existing.copy(
                            durationMs = durationMs,
                            fileSizeBytes = size,
                            syncStatus = if (hasAudio) SyncStatus.PENDING.name else SyncStatus.FAILED.name,
                            errorMessage = when {
                                !hasAudio -> "Audio file missing or empty"
                                !online -> "Offline — queued for automatic upload"
                                else -> null
                            },
                            localPhoneNumber = existing.localPhoneNumber.ifBlank { snap.localPhoneNumber },
                            gpsLat = if (shouldReplaceCoords) (snap.gpsLat ?: existing.gpsLat) else existing.gpsLat,
                            gpsLon = if (shouldReplaceCoords) (snap.gpsLon ?: existing.gpsLon) else existing.gpsLon,
                            gpsAccuracyMeters = if (shouldReplaceCoords) (snap.gpsAccuracyMeters ?: existing.gpsAccuracyMeters) else existing.gpsAccuracyMeters,
                            gpsProvider = if (shouldReplaceCoords) snap.gpsProvider.ifBlank { existing.gpsProvider } else existing.gpsProvider,
                            locationLabel = if (shouldReplaceCoords) snap.locationLabel.ifBlank { existing.locationLabel } else existing.locationLabel.ifBlank { snap.locationLabel },
                            capturedAtLocationMs = if (shouldReplaceCoords && snap.gpsLat != null) snap.capturedAtMs else existing.capturedAtLocationMs
                        )
                        repo.updateRecording(updated)

                        if (hasAudio) {
                            val settings = repo.getSettings()
                            if (settings.autoUploadAfterCall &&
                                (settings.websiteUploadUrl.isNotBlank() || settings.vercelRelayUrl.isNotBlank())
                            ) {
                                repo.uploadRecordingNow(entityId)
                            }
                            com.example.data.remote.VercelRelayClient.wakeActiveRelay()
                        }
                    }
                }
            }
            onFinalized?.invoke()
        }
    }

    fun destroy() {
        timerJob?.cancel()
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        ServiceStateBus.updateCallRecordingState(false)
        serviceScope.cancel()
    }
}
