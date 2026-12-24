package com.example.service

import android.content.Context
import android.util.Log
import com.example.DroidLinkApp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates automatic teardown of remote streaming/capture services
 * (Camera, Microphone, Screen Monitor, WebRTC sessions, and web-triggered recordings)
 * whenever the controlling website tab is closed, logged out, or loses connectivity.
 */
object RemoteSessionWatchdog {

    private const val TAG = "RemoteSessionWatchdog"
    private const val WEBRTC_CLOSE_GRACE_MS = 4_000L
    private const val WEBRTC_DISCONNECT_GRACE_MS = 8_000L
    private const val MJPEG_CLOSE_GRACE_MS = 3_000L
    private const val LOCAL_POLL_TIMEOUT_MS = 15_000L
    private const val CLOUD_ACTIVITY_GRACE_MS = 25_000L
    private const val NETWORK_HANDOVER_GRACE_MS = 35_000L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w(TAG, "Watchdog coroutine error", err)
        }
    )

    @Volatile
    private var localWebSessionActive: Boolean = false

    @Volatile
    private var lastLocalWebActivityMs: Long = 0L

    @Volatile
    private var lastCloudActivityMs: Long = 0L

    @Volatile
    private var lastDisconnectAtMs: Long = 0L

    @Volatile
    private var lastNetworkHandoverMs: Long = 0L

    @Volatile
    private var isWebTriggeredRecording: Boolean = false

    private val activeCameraMjpegCount = AtomicInteger(0)
    private val activeScreenMjpegCount = AtomicInteger(0)

    private val activeWebRtcSessionIds = ConcurrentHashMap<String, String>()
    private val lastChannelDisconnectAtMs = ConcurrentHashMap<String, Long>()
    private val pendingChannelDisconnectJobs = ConcurrentHashMap<String, Job>()
    private val pendingMjpegDisconnectJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var localPollWatchdogJob: Job? = null

    fun markNetworkHandover() {
        lastNetworkHandoverMs = System.currentTimeMillis()
    }

    fun isWithinHandoverGrace(nowMs: Long = System.currentTimeMillis()): Boolean {
        val handoverAt = lastNetworkHandoverMs
        return handoverAt > 0L && (nowMs - handoverAt) <= NETWORK_HANDOVER_GRACE_MS
    }

    fun markWebRecordingStarted() {
        isWebTriggeredRecording = true
    }

    fun clearWebRecordingFlag() {
        isWebTriggeredRecording = false
    }

    fun onLocalWebHeartbeat(context: Context) {
        val now = System.currentTimeMillis()
        lastLocalWebActivityMs = now
        localWebSessionActive = true
        ensureLocalPollWatchdog(context.applicationContext)
    }

    fun onCloudViewerActivity() {
        lastCloudActivityMs = System.currentTimeMillis()
    }

    fun hasRecentLocalWebActivity(windowMs: Long = LOCAL_POLL_TIMEOUT_MS): Boolean {
        val now = System.currentTimeMillis()
        return activeCameraMjpegCount.get() > 0 ||
            activeScreenMjpegCount.get() > 0 ||
            (localWebSessionActive && (now - lastLocalWebActivityMs) <= windowMs)
    }

    fun onMjpegOpened(channel: String) {
        lastLocalWebActivityMs = System.currentTimeMillis()
        localWebSessionActive = true
        pendingMjpegDisconnectJobs.remove(channel)?.cancel()
        pendingChannelDisconnectJobs.remove(channel)?.cancel()
        when (channel) {
            "camera" -> activeCameraMjpegCount.incrementAndGet()
            "screen" -> activeScreenMjpegCount.incrementAndGet()
        }
    }

    fun onMjpegClosed(context: Context, channel: String) {
        val remaining = when (channel) {
            "camera" -> activeCameraMjpegCount.updateAndGet { c -> (c - 1).coerceAtLeast(0) }
            "screen" -> activeScreenMjpegCount.updateAndGet { c -> (c - 1).coerceAtLeast(0) }
            else -> 0
        }
        if (remaining > 0) return

        val appCtx = context.applicationContext
        val closedAt = System.currentTimeMillis()
        pendingMjpegDisconnectJobs.remove(channel)?.cancel()
        pendingMjpegDisconnectJobs[channel] = scope.launch {
            delay(MJPEG_CLOSE_GRACE_MS)
            val hasMjpegNow = when (channel) {
                "camera" -> activeCameraMjpegCount.get() > 0
                "screen" -> activeScreenMjpegCount.get() > 0
                else -> false
            }
            if (hasMjpegNow) return@launch

            val rtcHost = (appCtx as? DroidLinkApp)?.webRtcHost
            if (rtcHost?.hasActiveSessionFor(channel) == true) return@launch

            // If user didn't poll status since MJPEG dropped and not in handover grace, treat as tab closed
            val now = System.currentTimeMillis()
            val pollStillAlive = ((now - lastLocalWebActivityMs) <= 6_000L && lastLocalWebActivityMs > closedAt) ||
                isWithinHandoverGrace(now)
            if (!pollStillAlive) {
                stopChannelMedia(appCtx, channel, "Website stream closed — stopped automatically")
            }
        }
    }

    fun onWebRtcOfferStarted(channel: String, sessionId: String) {
        activeWebRtcSessionIds[channel] = sessionId
        pendingChannelDisconnectJobs.remove(channel)?.cancel()
        if (channel != "control") {
            pendingChannelDisconnectJobs.remove("control")?.cancel()
        }
    }

    fun onWebRtcChannelConnected(context: Context, channel: String, sessionId: String) {
        activeWebRtcSessionIds[channel] = sessionId
        pendingChannelDisconnectJobs.remove(channel)?.cancel()
        if (channel != "control") {
            pendingChannelDisconnectJobs.remove("control")?.cancel()
        }
    }

    fun onWebRtcChannelDisconnected(
        context: Context,
        channel: String,
        sessionId: String,
        permanent: Boolean
    ) {
        val currentSid = activeWebRtcSessionIds[channel]
        if (currentSid != null && currentSid != sessionId) {
            // Superseded by a newer WebRTC offer/session
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastDisconnectAtMs < 1_000L) {
            return
        }
        val lastChanDisconnect = lastChannelDisconnectAtMs[channel] ?: 0L
        if (!permanent && now - lastChanDisconnect < 800L) {
            return
        }
        lastChannelDisconnectAtMs[channel] = now

        val appCtx = context.applicationContext
        val existingJob = pendingChannelDisconnectJobs[channel]
        if (existingJob?.isActive == true && !permanent) {
            return
        }
        val graceMs = if (permanent) WEBRTC_CLOSE_GRACE_MS else WEBRTC_DISCONNECT_GRACE_MS
        existingJob?.cancel()
        pendingChannelDisconnectJobs[channel] = scope.launch {
            delay(graceMs)

            // Re-check if replaced or reconnected during grace window
            val latestSid = activeWebRtcSessionIds[channel]
            if (latestSid != null && latestSid != sessionId) return@launch
            val rtcHost = (appCtx as? DroidLinkApp)?.webRtcHost
            if (rtcHost?.hasActiveSessionFor(channel) == true) return@launch

            activeWebRtcSessionIds.remove(channel, sessionId)

            val checkNow = System.currentTimeMillis()
            if (isWithinHandoverGrace(checkNow)) {
                return@launch
            }
            val localPollRecent = localWebSessionActive &&
                (checkNow - lastLocalWebActivityMs) <= 10_000L
            val cloudPollRecent = (checkNow - lastCloudActivityMs) <= CLOUD_ACTIVITY_GRACE_MS

            if (channel == "control") {
                val mjpegRunning = activeCameraMjpegCount.get() > 0 || activeScreenMjpegCount.get() > 0
                val mediaRtcAlive = rtcHost != null && (
                    rtcHost.hasActiveSessionFor("screen") ||
                        rtcHost.hasActiveSessionFor("camera") ||
                        rtcHost.hasActiveSessionFor("mic")
                    )
                if (!localPollRecent && !cloudPollRecent && !mjpegRunning && !mediaRtcAlive && hasActiveRemoteMedia()) {
                    stopAllRemoteMedia(appCtx, "Website closed — camera & mic stopped automatically")
                }
            } else {
                val hasMjpegFallback = when (channel) {
                    "camera" -> activeCameraMjpegCount.get() > 0
                    "screen" -> activeScreenMjpegCount.get() > 0
                    else -> false
                }
                if (!hasMjpegFallback && !localPollRecent && !cloudPollRecent) {
                    stopChannelMedia(appCtx, channel, "Website closed — ${channelLabel(channel)} stopped automatically")
                }
            }
        }
    }

    fun onExplicitDisconnect(context: Context, reason: String = "Website closed — camera & mic stopped automatically") {
        localWebSessionActive = false
        lastDisconnectAtMs = System.currentTimeMillis()
        pendingChannelDisconnectJobs.values.forEach { it.cancel() }
        pendingChannelDisconnectJobs.clear()
        pendingMjpegDisconnectJobs.values.forEach { it.cancel() }
        pendingMjpegDisconnectJobs.clear()
        localPollWatchdogJob?.cancel()
        localPollWatchdogJob = null
        activeWebRtcSessionIds.clear()
        lastChannelDisconnectAtMs.clear()
        stopAllRemoteMedia(context.applicationContext, reason)
    }

    fun hasActiveRemoteMedia(): Boolean {
        val st = ServiceStateBus.state.value
        return st.isCameraStreaming ||
            WebPortalService.isInlineCameraActive ||
            st.isMicExchangeActive ||
            WebPortalService.isInlineMicActive ||
            st.isScreenMonitoring ||
            (st.isCallRecording && isWebTriggeredRecording)
    }

    fun stopAllRemoteMedia(context: Context, reason: String) {
        val appCtx = context.applicationContext
        val st = ServiceStateBus.state.value
        var stoppedAny = false

        if (st.isCameraStreaming || WebPortalService.isInlineCameraActive) {
            RemoteCameraService.stop(appCtx)
            stoppedAny = true
        }
        if (st.isMicExchangeActive || WebPortalService.isInlineMicActive) {
            RemoteMicService.stop(appCtx)
            stoppedAny = true
        }
        if (st.isScreenMonitoring) {
            ScreenMonitorService.stop(appCtx)
            stoppedAny = true
        }
        if ((st.isCallRecording || WebPortalService.isInlineRecordingActive) && isWebTriggeredRecording) {
            CallRecorderService.stop(appCtx)
            isWebTriggeredRecording = false
            stoppedAny = true
        }

        (appCtx as? DroidLinkApp)?.webRtcHost?.closeAll()

        if (stoppedAny) {
            ServiceStateBus.setLastWebEvent(reason)
        }
    }

    private fun stopChannelMedia(context: Context, channel: String, reason: String) {
        val appCtx = context.applicationContext
        val st = ServiceStateBus.state.value
        val rtcHost = (appCtx as? DroidLinkApp)?.webRtcHost
        var stopped = false
        when (channel) {
            "camera" -> {
                if (st.isCameraStreaming || WebPortalService.isInlineCameraActive) {
                    RemoteCameraService.stop(appCtx)
                    stopped = true
                }
                rtcHost?.closeChannel("camera")
            }
            "mic" -> {
                if (st.isMicExchangeActive || WebPortalService.isInlineMicActive) {
                    RemoteMicService.stop(appCtx)
                    stopped = true
                }
                rtcHost?.closeChannel("mic")
            }
            "screen" -> {
                if (st.isScreenMonitoring) {
                    ScreenMonitorService.stop(appCtx)
                    stopped = true
                }
                rtcHost?.closeChannel("screen")
            }
        }
        if (stopped) {
            ServiceStateBus.setLastWebEvent(reason)
        }
    }

    private fun ensureLocalPollWatchdog(appCtx: Context) {
        if (localPollWatchdogJob?.isActive == true) return
        localPollWatchdogJob = scope.launch {
            while (localWebSessionActive) {
                delay(3_000L)
                if (!localWebSessionActive) break
                val now = System.currentTimeMillis()
                if (isWithinHandoverGrace(now)) continue
                val idleMs = now - lastLocalWebActivityMs
                if (idleMs > LOCAL_POLL_TIMEOUT_MS) {
                    val mjpegActive = activeCameraMjpegCount.get() > 0 || activeScreenMjpegCount.get() > 0
                    val rtcHost = (appCtx as? DroidLinkApp)?.webRtcHost
                    val anyRtcConnected = rtcHost?.hasAnyConnectedSession() == true
                    if (!mjpegActive && !anyRtcConnected) {
                        localWebSessionActive = false
                        if (hasActiveRemoteMedia()) {
                            stopAllRemoteMedia(appCtx, "Website closed — camera & mic stopped automatically")
                        }
                        break
                    }
                }
            }
        }
    }

    private fun channelLabel(channel: String): String = when (channel) {
        "camera" -> "Camera"
        "mic" -> "Microphone"
        "screen" -> "Screen Monitor"
        else -> "Session"
    }
}
