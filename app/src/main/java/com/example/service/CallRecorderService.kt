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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

        fun start(context: Context, mode: CallMode, phoneNumber: String = "") {
            val intent = Intent(context, CallRecorderService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_MODE, mode.name)
                putExtra(EXTRA_PHONE_NUMBER, phoneNumber)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CallRecorderService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recorder: MediaRecorder? = null
    private var timerJob: Job? = null
    private var activeEntityId: Long = -1L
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
                    stopSelf()
                    return START_NOT_STICKY
                }
                val modeName = intent.getStringExtra(EXTRA_CALL_MODE) ?: CallMode.MANUAL_AUDIO.name
                val mode = runCatching { CallMode.valueOf(modeName) }.getOrDefault(CallMode.MANUAL_AUDIO)
                val phoneNumber = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
                startForegroundInternal(mode, phoneNumber)
                startRecording(mode, phoneNumber)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal(mode: CallMode, phoneNumber: String) {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NotificationHelper.NOTIF_ID_CALL_RECORDER,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NotificationHelper.NOTIF_ID_CALL_RECORDER, notification)
        }
    }

    private fun startRecording(mode: CallMode, phoneNumber: String) {
        if (recorder != null) return
        currentMode = mode
        val repo = (application as DroidLinkApp).repository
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
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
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
                    setAudioEncodingBitRate(96_000)
                    setAudioSamplingRate(44_100)
                    setOutputFile(file.absolutePath)
                    prepare()
                    start()
                }
                recorder = mediaRecorder
            } catch (_: Exception) {
                runCatching { mediaRecorder.release() }
                ServiceStateBus.updateCallRecordingState(false)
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

        serviceScope.launch {
            val id = repo.insertRecording(
                CallRecordingEntity(
                    title = title,
                    phoneNumber = phoneNumber,
                    callMode = mode.name,
                    filePath = file.absolutePath,
                    durationMs = 0L,
                    fileSizeBytes = 0L,
                    createdAt = timestamp,
                    syncStatus = SyncStatus.RECORDING.name
                )
            )
            activeEntityId = id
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
        val entityId = activeEntityId
        activeEntityId = -1L

        runCatching {
            rec?.stop()
        }
        runCatching {
            rec?.release()
        }

        ServiceStateBus.updateCallRecordingState(false)

        val repo = (application as DroidLinkApp).repository
        serviceScope.launch {
            if (entityId > 0L) {
                val existing = repo.getRecordingById(entityId)
                if (existing != null) {
                    val size = file?.takeIf { it.exists() }?.length() ?: 0L
                    val updated = existing.copy(
                        durationMs = durationMs,
                        fileSizeBytes = size,
                        syncStatus = SyncStatus.PENDING.name
                    )
                    repo.updateRecording(updated)

                    val settings = repo.getSettings()
                    if (settings.autoUploadAfterCall && settings.websiteUploadUrl.isNotBlank()) {
                        repo.uploadRecordingNow(entityId)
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
