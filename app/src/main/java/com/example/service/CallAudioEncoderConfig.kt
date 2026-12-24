package com.example.service

import android.media.MediaRecorder
import java.io.File

/**
 * Shared ultra-compact voice recording configuration.
 *
 * Uses HE-AAC mono at 16 kbps / 16 kHz (~0.12 MB/min, ~7.2 MB/hour) — roughly 3x smaller
 * than the previous 48 kbps / 32 kHz AAC-LC setup while preserving crisp speech clarity.
 * Falls back cleanly to standard AAC-LC mono if a device lacks HE-AAC hardware support.
 */
object CallAudioEncoderConfig {
    const val COMPACT_BITRATE_BPS = 16_000
    const val COMPACT_SAMPLE_RATE_HZ = 16_000
    const val COMPACT_CHANNELS = 1
    const val APPROX_MB_PER_MINUTE = 0.12

    fun prepareAndStart(
        mediaRecorder: MediaRecorder,
        primaryAudioSource: Int,
        outputFile: File
    ) {
        data class Profile(
            val source: Int,
            val encoder: Int,
            val bitRate: Int,
            val sampleRate: Int
        )

        val profiles = buildList {
            // 1) Best compression & clarity: HE-AAC mono 16 kbps / 16 kHz
            add(Profile(primaryAudioSource, MediaRecorder.AudioEncoder.HE_AAC, COMPACT_BITRATE_BPS, COMPACT_SAMPLE_RATE_HZ))
            // 2) Fallback: AAC-LC mono 16 kbps / 16 kHz on devices without HE-AAC encoder
            add(Profile(primaryAudioSource, MediaRecorder.AudioEncoder.AAC, COMPACT_BITRATE_BPS, COMPACT_SAMPLE_RATE_HZ))
            // 3) Fallback to MIC source if VOICE_COMMUNICATION is blocked by OEM ROM
            if (primaryAudioSource != MediaRecorder.AudioSource.MIC) {
                add(Profile(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioEncoder.HE_AAC, COMPACT_BITRATE_BPS, COMPACT_SAMPLE_RATE_HZ))
                add(Profile(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioEncoder.AAC, COMPACT_BITRATE_BPS, COMPACT_SAMPLE_RATE_HZ))
                add(Profile(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioEncoder.AAC, 24_000, COMPACT_SAMPLE_RATE_HZ))
            }
        }

        var lastError: Throwable? = null
        for ((index, profile) in profiles.withIndex()) {
            try {
                if (index > 0) mediaRecorder.reset()
                mediaRecorder.apply {
                    setAudioSource(profile.source)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(profile.encoder)
                    setAudioChannels(COMPACT_CHANNELS)
                    setAudioEncodingBitRate(profile.bitRate)
                    setAudioSamplingRate(profile.sampleRate)
                    setOutputFile(outputFile.absolutePath)
                    prepare()
                    start()
                }
                return
            } catch (err: Throwable) {
                lastError = err
            }
        }
        throw lastError ?: IllegalStateException("Unable to start compact audio recorder")
    }
}
