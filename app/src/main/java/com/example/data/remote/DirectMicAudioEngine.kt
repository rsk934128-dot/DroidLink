package com.example.data.remote

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

data class DirectMicChunk(
    val base64Pcm: String,
    val rmsLevel: Int,
    val sampleRateHz: Int = DirectMicAudioEngine.SAMPLE_RATE_HZ
)

object DirectMicAudioEngine {
    const val SAMPLE_RATE_HZ = 8000
    private const val CHUNK_DURATION_MS = 1200
    private const val BYTES_PER_SAMPLE = 2
    private const val TARGET_CHUNK_BYTES = (SAMPLE_RATE_HZ * BYTES_PER_SAMPLE * CHUNK_DURATION_MS) / 1000

    fun computeRmsPercent(pcm16Le: ByteArray, length: Int = pcm16Le.size): Int {
        if (length < 2) return 0
        val sampleCount = length / 2
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = pcm16Le[i].toInt() and 0xFF
            val hi = pcm16Le[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble()
            sumSq += sample * sample
            i += 2
        }
        val rms = sqrt(sumSq / sampleCount.coerceAtLeast(1))
        return ((rms / 14000.0) * 100.0).toInt().coerceIn(0, 100)
    }
}

class DirectMicChunkCapturer {
    private var recorder: AudioRecord? = null

    @SuppressLint("MissingPermission")
    suspend fun captureNextChunk(): DirectMicChunk? = withContext(Dispatchers.IO) {
        val sampleRate = DirectMicAudioEngine.SAMPLE_RATE_HZ
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext null

        val rec = recorder ?: runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 8192)
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull() ?: return@withContext null

        recorder = rec
        return@withContext try {
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                rec.startRecording()
            }
            val readBuf = ByteArray(1024)
            val out = ByteArrayOutputStream(20_480)
            val targetBytes = (sampleRate * 2 * 1150) / 1000
            val deadline = System.currentTimeMillis() + 1650L
            while (out.size() < targetBytes && System.currentTimeMillis() < deadline) {
                val read = rec.read(readBuf, 0, readBuf.size)
                if (read > 0) {
                    out.write(readBuf, 0, read)
                } else if (read < 0) {
                    break
                }
            }
            val pcm = out.toByteArray()
            if (pcm.size < 1600) {
                null
            } else {
                val rms = DirectMicAudioEngine.computeRmsPercent(pcm)
                val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
                if (b64.length > 340_000) null
                else DirectMicChunk(b64, rms, sampleRate)
            }
        } catch (_: Throwable) {
            release()
            null
        }
    }

    fun release() {
        val r = recorder
        recorder = null
        if (r != null) {
            runCatching {
                if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) r.stop()
            }
            runCatching { r.release() }
        }
    }
}

class DirectMicAudioPlayer {
    private var track: AudioTrack? = null
    private var currentSampleRate: Int = 0

    @Synchronized
    fun playChunk(pcmBytes: ByteArray, sampleRateHz: Int = DirectMicAudioEngine.SAMPLE_RATE_HZ) {
        if (pcmBytes.isEmpty()) return
        val rate = sampleRateHz.coerceIn(8000, 48000)
        val t = ensureTrack(rate) ?: return
        runCatching {
            if (t.playState != AudioTrack.PLAYSTATE_PLAYING) {
                t.play()
            }
            t.write(pcmBytes, 0, pcmBytes.size)
        }.onFailure {
            release()
        }
    }

    @Synchronized
    private fun ensureTrack(sampleRateHz: Int): AudioTrack? {
        if (track != null && currentSampleRate == sampleRateHz) return track
        release()
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 3, 16_384)
        val built = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRateHz)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    android.media.AudioManager.STREAM_MUSIC,
                    sampleRateHz,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize,
                    AudioTrack.MODE_STREAM
                )
            }
        }.getOrNull() ?: return null
        if (built.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { built.release() }
            return null
        }
        track = built
        currentSampleRate = sampleRateHz
        return built
    }

    @Synchronized
    fun release() {
        val t = track
        track = null
        currentSampleRate = 0
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.release() }
        }
    }
}
