package com.example.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

object AntiTheftSirenManager {
    private const val SAMPLE_RATE = 44_100
    private const val DEFAULT_DURATION_SEC = 120

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, err ->
            Log.w("AntiTheftSirenManager", "Unhandled siren error", err)
        }
    )
    private val stateLock = Any()

    @Volatile
    private var sirenJob: Job? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var previousAlarmVolume: Int? = null

    @Volatile
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    var onUrgentSync: (() -> Unit)? = null

    fun startSiren(
        context: Context,
        reason: String = "Admin",
        durationSec: Int = DEFAULT_DURATION_SEC
    ) {
        val appCtx = context.applicationContext
        val safeDurationSec = durationSec.coerceIn(10, 300)

        synchronized(stateLock) {
            sirenJob?.cancel()
            sirenJob = null
            stopTrackAndVibratorLocked(appCtx)

            val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                if (previousAlarmVolume == null) {
                    previousAlarmVolume = runCatching {
                        audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                    }.getOrNull()
                }
                val maxVol = runCatching {
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                }.getOrDefault(7)
                runCatching {
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
                }
            }

            acquireWakeLockLocked(appCtx, safeDurationSec)
            startVibrationLocked(appCtx)

            val now = System.currentTimeMillis()
            ServiceStateBus.updateSirenState(active = true, startedAt = now)
            ServiceStateBus.addAdminAudit("Anti-Theft Siren started ($reason)")
            ServiceStateBus.setLastWebEvent("Anti-Theft Siren Active ($reason)")
            NotificationHelper.showAntiTheftSirenNotification(
                context = appCtx,
                title = "Anti-Theft Siren Active!",
                text = "Loud alarm triggered by $reason (bypasses silent mode)"
            )

            sirenJob = scope.launch {
                try {
                    streamAlarmTone(safeDurationSec)
                } finally {
                    if (isActive) {
                        stopInternal(appCtx, reason = "Auto-stopped after ${safeDurationSec}s", notifySync = true)
                    }
                }
            }
        }
        onUrgentSync?.invoke()
    }

    fun stopSiren(context: Context, reason: String = "Admin") {
        val appCtx = context.applicationContext
        stopInternal(appCtx, reason = reason, notifySync = true)
    }

    private fun stopInternal(appCtx: Context, reason: String, notifySync: Boolean) {
        val wasActive: Boolean
        synchronized(stateLock) {
            wasActive = sirenJob != null || ServiceStateBus.state.value.sirenActive
            sirenJob?.cancel()
            sirenJob = null
            stopTrackAndVibratorLocked(appCtx)
            restoreAlarmVolumeLocked(appCtx)
            releaseWakeLockLocked()
            ServiceStateBus.updateSirenState(active = false, startedAt = 0L)
            NotificationHelper.cancelAntiTheftSirenNotification(appCtx)
            if (wasActive) {
                ServiceStateBus.addAdminAudit("Anti-Theft Siren stopped ($reason)")
                ServiceStateBus.setLastWebEvent("Anti-Theft Siren Stopped")
            }
        }
        if (wasActive && notifySync) {
            onUrgentSync?.invoke()
        }
    }

    private fun streamAlarmTone(durationSec: Int) {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf * 2)
                .build()
        }.getOrNull() ?: return

        synchronized(stateLock) {
            activeTrack = track
        }

        val chunkSamples = SAMPLE_RATE / 20 // 50ms chunks for responsive cancellation
        val pcm = ShortArray(chunkSamples)
        val totalSamples = durationSec.toLong() * SAMPLE_RATE
        var sampleIndex = 0L
        var phase = 0.0
        var phaseHarmonic = 0.0

        runCatching {
            track.play()
            while (sampleIndex < totalSamples && sirenJob?.isActive == true) {
                val count = minOf(chunkSamples.toLong(), totalSamples - sampleIndex).toInt()
                for (i in 0 until count) {
                    val tSec = (sampleIndex + i).toDouble() / SAMPLE_RATE
                    // Sweeping dual-tone emergency siren (780 Hz -> 1520 Hz at 1.4 Hz cycle)
                    val lfo = 0.5 - 0.5 * kotlin.math.cos(2.0 * PI * 1.4 * tSec)
                    val freq = 780.0 + (740.0 * lfo)
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    phaseHarmonic += 2.0 * PI * (freq * 1.5) / SAMPLE_RATE
                    if (phase > 2.0 * PI) phase -= 2.0 * PI
                    if (phaseHarmonic > 2.0 * PI) phaseHarmonic -= 2.0 * PI

                    val wave = 0.78 * sin(phase) + 0.22 * sin(phaseHarmonic)
                    pcm[i] = (wave * Short.MAX_VALUE * 0.96).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
                val written = track.write(pcm, 0, count)
                if (written < 0) break
                sampleIndex += count
            }
        }

        runCatching {
            track.pause()
            track.flush()
            track.stop()
        }
        runCatching { track.release() }
        synchronized(stateLock) {
            if (activeTrack === track) {
                activeTrack = null
            }
        }
    }

    private fun stopTrackAndVibratorLocked(appCtx: Context) {
        activeTrack?.let { tr ->
            runCatching { tr.pause() }
            runCatching { tr.flush() }
            runCatching { tr.stop() }
            runCatching { tr.release() }
        }
        activeTrack = null

        val vibrator = resolveVibrator(appCtx)
        runCatching { vibrator?.cancel() }
    }

    private fun startVibrationLocked(appCtx: Context) {
        val vibrator = resolveVibrator(appCtx) ?: return
        runCatching {
            if (!vibrator.hasVibrator()) return@runCatching
            val pattern = longArrayOf(0L, 600L, 250L, 600L, 250L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        }
    }

    private fun resolveVibrator(appCtx: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun restoreAlarmVolumeLocked(appCtx: Context) {
        val prev = previousAlarmVolume ?: return
        previousAlarmVolume = null
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
        }
    }

    private fun acquireWakeLockLocked(appCtx: Context, durationSec: Int) {
        releaseWakeLockLocked()
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DroidLink:AntiTheftSiren")
            wl.setReferenceCounted(false)
            wl.acquire((durationSec + 5) * 1000L)
            wakeLock = wl
        }
    }

    private fun releaseWakeLockLocked() {
        wakeLock?.let { wl ->
            runCatching {
                if (wl.isHeld) wl.release()
            }
        }
        wakeLock = null
    }
}
