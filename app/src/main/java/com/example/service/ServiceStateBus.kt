package com.example.service

import androidx.camera.core.CameraSelector
import com.example.data.model.CallMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

data class LiveSessionState(
    val isPortalRunning: Boolean = false,
    val portalUrl: String? = null,
    val localIpAddress: String = "0.0.0.0",
    val isCameraStreaming: Boolean = false,
    val cameraLensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val isTorchEnabled: Boolean = false,
    val isScreenMonitoring: Boolean = false,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val isCallRecording: Boolean = false,
    val recordingCallMode: CallMode? = null,
    val recordingElapsedMs: Long = 0L,
    val activeRecordingTitle: String? = null,
    val isAccessibilityEnabled: Boolean = false,
    val remoteControlCommandCount: Int = 0,
    val lastWebEvent: String? = null,
    val isOnline: Boolean = true,
    val webrtcControlConnected: Boolean = false,
    val webrtcScreenConnected: Boolean = false,
    val webrtcCameraConnected: Boolean = false,
    val webrtcRttMs: Long? = null,
    val vercelConnected: Boolean = false,
    val vercelRelayHost: String? = null,
    val vercelStatusMessage: String? = null,
    val isMicExchangeActive: Boolean = false,
    val isMicMuted: Boolean = false,
    val isSpeakerphoneOn: Boolean = true,
    val webrtcMicConnected: Boolean = false,
    val isAppInForeground: Boolean = false
)

object ServiceStateBus {
    private val _state = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    @Volatile
    var latestCameraFrame: ByteArray? = null
        private set

    val cameraFrameSeq = AtomicLong(0L)

    @Volatile
    var latestScreenFrame: ByteArray? = null
        private set

    val screenFrameSeq = AtomicLong(0L)

    fun updateCameraFrame(bytes: ByteArray) {
        latestCameraFrame = bytes
        cameraFrameSeq.incrementAndGet()
    }

    fun clearCameraFrame() {
        latestCameraFrame = null
    }

    fun updateScreenFrame(bytes: ByteArray) {
        latestScreenFrame = bytes
        screenFrameSeq.incrementAndGet()
    }

    fun clearScreenFrame() {
        latestScreenFrame = null
    }

    fun updatePortalState(running: Boolean, url: String?, ip: String) {
        _state.update {
            it.copy(
                isPortalRunning = running,
                portalUrl = url,
                localIpAddress = ip
            )
        }
    }

    fun updateCameraState(streaming: Boolean, lensFacing: Int? = null, torch: Boolean? = null) {
        _state.update {
            it.copy(
                isCameraStreaming = streaming,
                cameraLensFacing = lensFacing ?: it.cameraLensFacing,
                isTorchEnabled = torch ?: if (!streaming) false else it.isTorchEnabled
            )
        }
    }

    fun updateScreenMonitorState(active: Boolean, width: Int = 0, height: Int = 0) {
        _state.update {
            it.copy(
                isScreenMonitoring = active,
                screenWidth = if (active) width else 0,
                screenHeight = if (active) height else 0
            )
        }
    }

    fun updateCallRecordingState(
        recording: Boolean,
        mode: CallMode? = null,
        elapsedMs: Long = 0L,
        title: String? = null
    ) {
        _state.update {
            it.copy(
                isCallRecording = recording,
                recordingCallMode = mode,
                recordingElapsedMs = elapsedMs,
                activeRecordingTitle = title
            )
        }
    }

    fun setAccessibilityEnabled(enabled: Boolean) {
        _state.update { it.copy(isAccessibilityEnabled = enabled) }
    }

    fun recordRemoteCommand(description: String) {
        _state.update {
            it.copy(
                remoteControlCommandCount = it.remoteControlCommandCount + 1,
                lastWebEvent = description
            )
        }
    }

    fun setLastWebEvent(event: String?) {
        _state.update { it.copy(lastWebEvent = event) }
    }

    fun setOnlineState(online: Boolean) {
        _state.update { it.copy(isOnline = online) }
    }

    fun updateWebRtcChannelState(channel: String, connected: Boolean) {
        _state.update {
            when (channel) {
                "control" -> it.copy(webrtcControlConnected = connected)
                "screen" -> it.copy(webrtcScreenConnected = connected)
                "camera" -> it.copy(webrtcCameraConnected = connected)
                "mic" -> it.copy(webrtcMicConnected = connected)
                else -> it
            }
        }
    }

    fun updateWebRtcRtt(rttMs: Long?) {
        _state.update { it.copy(webrtcRttMs = rttMs) }
    }

    fun updateVercelRelayState(connected: Boolean, host: String?, statusMessage: String? = null) {
        _state.update {
            it.copy(
                vercelConnected = connected,
                vercelRelayHost = host,
                vercelStatusMessage = statusMessage
            )
        }
    }

    fun updateMicExchangeState(active: Boolean, muted: Boolean? = null, speakerOn: Boolean? = null) {
        _state.update {
            it.copy(
                isMicExchangeActive = active,
                isMicMuted = muted ?: if (!active) false else it.isMicMuted,
                isSpeakerphoneOn = speakerOn ?: it.isSpeakerphoneOn
            )
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        _state.update { it.copy(isAppInForeground = inForeground) }
    }
}
