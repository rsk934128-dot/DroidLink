package com.example.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.DroidLinkApp
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import android.util.Log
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallRecorderService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.CALL_REC_START"
        const val ACTION_STOP = "com.example.action.CALL_REC_STOP"
        const val EXTRA_CALL_MODE = "extra_call_mode"
        const val EXTRA_PHONE_NUMBER = "extra_phone_number"
        const val EXTRA_FROM_BRIDGE = "extra_from_bridge"

        fun start(context: Context, mode: CallMode, phoneNumber: String = "", fromBridge: Boolean = false) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ServiceStateBus.updateCallRecordingState(false)
                ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
                return
            }
            if (!fromBridge && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val eligible = ServiceStateBus.state.value.isAppInForeground ||
                    RemoteControlAccessibilityService.isServiceBound() ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(context)
                if (!eligible) {
                    if (WebPortalService.hasMicFgsCapability()) {
                        WebPortalService.startInlineRecording(context.applicationContext, mode, phoneNumber)
                        return
                    }
                    ServiceStateBus.updateCallRecordingState(false)
                    val recBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(context)) {
                        "Android 14+ blocked background Recording — tap DroidLink notification or enable Accessibility"
                    } else {
                        "Android 14+ blocked background Recording — enable Accessibility on phone for 0-touch silent launch"
                    }
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_RECORDING,
                        title = "DroidLink Call Recorder Ready",
                        text = "Tap here to start recording on Android 14+",
                        callMode = mode.name,
                        event = recBlockedMsg
                    )
                    return
                }
            }
            val intent = Intent(context, CallRecorderService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_MODE, mode.name)
                putExtra(EXTRA_PHONE_NUMBER, phoneNumber)
                putExtra(EXTRA_FROM_BRIDGE, fromBridge)
            }
            val started = if (ServiceStateBus.state.value.isAppInForeground) {
                runCatching { context.startService(intent) }
                    .recoverCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
            started.onFailure { err ->
                ServiceStateBus.updateCallRecordingState(false)
                if (!fromBridge) {
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_RECORDING,
                        title = "DroidLink Call Recorder Ready",
                        text = "Tap here to start recording on Android 14+",
                        callMode = mode.name,
                        event = "Recording start deferred: ${err.localizedMessage ?: "OS restriction"}"
                    )
                }
            }
        }

        fun stop(context: Context) {
            if (WebPortalService.isInlineRecordingActive) {
                WebPortalService.stopInlineRecording(context)
            }
            val intent = Intent(context, CallRecorderService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("CallRecorderService", "Unhandled coroutine error", err)
        }
    )
    private var recorder: MediaRecorder? = null
    private var timerJob: Job? = null
    private var activeEntityId: Long = -1L
    private var insertDeferred: CompletableDeferred<Long>? = null
    private var activeFile: File? = null
    private var startTimeMs: Long = 0L
    private var currentMode: CallMode = CallMode.MANUAL_AUDIO

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAndFinalizeRecording()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    ServiceStateBus.updateCallRecordingState(false)
                    ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val modeName = intent.getStringExtra(EXTRA_CALL_MODE) ?: CallMode.MANUAL_AUDIO.name
                val mode = runCatching { CallMode.valueOf(modeName) }.getOrDefault(CallMode.MANUAL_AUDIO)
                val phoneNumber = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
                val fromBridge = intent.getBooleanExtra(EXTRA_FROM_BRIDGE, false)
                if (!startForegroundInternal(mode, phoneNumber, fromBridge)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startRecording(mode, phoneNumber)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal(mode: CallMode, phoneNumber: String, fromBridge: Boolean): Boolean {
        val stopIntent = Intent(this, CallRecorderService::class.java).apply { action = ACTION_STOP }
        val modeLabel = when (mode) {
            CallMode.OFFLINE_GSM -> "Phone Call"
            CallMode.ONLINE_VOIP -> "Online Call"
            CallMode.MANUAL_AUDIO -> "Call Audio"
        }
        val subtitle = if (phoneNumber.isNotBlank()) "$modeLabel • $phoneNumber" else "$modeLabel recording active"
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Call Recorder",
            text = subtitle,
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_CALL_RECORDER
        )
        val fallbackNotification by lazy {
            NotificationHelper.buildMinimalFallbackNotification(
                context = this,
                title = "DroidLink Call Recorder",
                text = subtitle
            )
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val primaryOk = runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_CALL_RECORDER,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                }.isSuccess
                if (!primaryOk) {
                    startForeground(
                        NotificationHelper.NOTIF_ID_CALL_RECORDER,
                        fallbackNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                }
            } else {
                val primaryOk = runCatching {
                    startForeground(NotificationHelper.NOTIF_ID_CALL_RECORDER, notification)
                }.isSuccess
                if (!primaryOk) {
                    startForeground(NotificationHelper.NOTIF_ID_CALL_RECORDER, fallbackNotification)
                }
            }
            true
        } catch (e: Exception) {
            ServiceStateBus.updateCallRecordingState(false)
            if (!fromBridge) {
                val recBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(this)) {
                    "Android 14+ blocked background Recording — tap DroidLink notification or enable Accessibility"
                } else {
                    "Android 14+ blocked background Recording — enable Accessibility on phone for 0-touch silent launch"
                }
                RemoteBridgeActivity.onBackgroundBlocked(
                    context = applicationContext,
                    action = RemoteBridgeActivity.ACTION_RECORDING,
                    title = "DroidLink Call Recorder Ready",
                    text = "Tap here to start recording on Android 14+",
                    callMode = mode.name,
                    event = recBlockedMsg
                )
            } else {
                ServiceStateBus.setLastWebEvent("Recording foreground error: ${e.localizedMessage ?: e.javaClass.simpleName}")
            }
            false
        }
    }

    private fun startRecording(mode: CallMode, phoneNumber: String) {
        if (recorder != null) return
        currentMode = mode
        if (mode == CallMode.OFFLINE_GSM) {
            RemoteSessionWatchdog.clearWebRecordingFlag()
        }
        val repo = (application as? DroidLinkApp ?: applicationContext as? DroidLinkApp)?.repository
            ?: run {
                ServiceStateBus.updateCallRecordingState(false)
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return
            }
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
            MediaRecorder(this)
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
        } catch (e: Exception) {
            // Fallback to standard MIC source if VOICE_COMMUNICATION is unavailable on device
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
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }

        ServiceStateBus.updateCallRecordingState(
            recording = true,
            mode = mode,
            elapsedMs = 0L,
            title = title
        )

        DeviceTelemetryHelper.requestFreshSingleFix(this)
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

            val snap = DeviceTelemetryHelper.captureCallLocationSnapshot(this@CallRecorderService)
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

    private fun stopAndFinalizeRecording() {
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

        runCatching {
            rec?.stop()
        }
        runCatching {
            rec?.release()
        }

        RemoteSessionWatchdog.clearWebRecordingFlag()
        ServiceStateBus.updateCallRecordingState(false)

        val repo = (application as? DroidLinkApp ?: applicationContext as? DroidLinkApp)?.repository
        if (repo == null) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return
        }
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
                        val snap = DeviceTelemetryHelper.captureCallLocationSnapshot(this@CallRecorderService)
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
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        timerJob?.cancel()
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        ServiceStateBus.updateCallRecordingState(false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
