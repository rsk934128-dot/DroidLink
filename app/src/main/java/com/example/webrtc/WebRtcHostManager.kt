package com.example.webrtc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.Image
import android.os.Build
import androidx.core.content.ContextCompat
import android.util.Log
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteSessionWatchdog
import com.example.service.ServiceStateBus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.NV21Buffer
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

internal object WebRtcCapabilityHelper {
    fun isEmulatorEnvironment(
        fingerprint: String = Build.FINGERPRINT.orEmpty(),
        model: String = Build.MODEL.orEmpty(),
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
        device: String = Build.DEVICE.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
        hardware: String = Build.HARDWARE.orEmpty()
    ): Boolean {
        return fingerprint.startsWith("generic", ignoreCase = true) ||
            fingerprint.startsWith("unknown", ignoreCase = true) ||
            model.contains("google_sdk", ignoreCase = true) ||
            model.contains("Emulator", ignoreCase = true) ||
            model.contains("Android SDK built for", ignoreCase = true) ||
            manufacturer.contains("Genymotion", ignoreCase = true) ||
            (brand.startsWith("generic", ignoreCase = true) && device.startsWith("generic", ignoreCase = true)) ||
            product.contains("sdk", ignoreCase = true) ||
            hardware.contains("goldfish", ignoreCase = true) ||
            hardware.contains("ranchu", ignoreCase = true)
    }

    fun queryHardwareAudioCapabilities(
        aecCheck: () -> Boolean = { JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported() },
        nsCheck: () -> Boolean = { JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported() }
    ): Pair<Boolean, Boolean> {
        val hwAec = runCatching { aecCheck() }.getOrDefault(false)
        val hwNs = runCatching { nsCheck() }.getOrDefault(false)
        return hwAec to hwNs
    }

    fun parseIceServersJson(arr: JSONArray?): List<PeerConnection.IceServer> {
        if (arr == null || arr.length() == 0) return emptyList()
        val parsed = mutableListOf<PeerConnection.IceServer>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val urls = buildList {
                val rawUrls = obj.opt("urls")
                when (rawUrls) {
                    is String -> rawUrls.trim().takeIf { it.isNotBlank() }?.let { add(it) }
                    is JSONArray -> {
                        for (j in 0 until rawUrls.length()) {
                            val u = (rawUrls.opt(j) as? String)?.trim().orEmpty()
                            if (u.isNotBlank()) add(u)
                        }
                    }
                }
                val rawUrl = obj.opt("url")
                if (rawUrl is String && rawUrl.trim().isNotBlank()) {
                    add(rawUrl.trim())
                }
            }.distinct()
            if (urls.isEmpty()) continue
            runCatching {
                val builder = PeerConnection.IceServer.builder(urls)
                val username = obj.optString("username", "").trim()
                val credential = obj.optString("credential", "").trim()
                if (username.isNotBlank()) builder.setUsername(username)
                if (credential.isNotBlank()) builder.setPassword(credential)
                parsed.add(builder.createIceServer())
            }
        }
        return parsed
    }

    fun defaultStunIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
    )
}

data class WebRtcOfferAnswer(
    val sessionId: String,
    val type: String,
    val sdp: String
)

class WebRtcHostManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("WebRtcHostManager", "Unhandled WebRTC coroutine error", err)
        }
    )

    private val lock = Any()
    @Volatile
    private var initialized = false
    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var screenVideoSource: VideoSource? = null
    private var screenVideoTrack: VideoTrack? = null
    private var cameraVideoSource: VideoSource? = null
    private var cameraVideoTrack: VideoTrack? = null
    private var micAudioSource: AudioSource? = null
    private var micAudioTrack: AudioTrack? = null

    @Volatile
    private var cachedExternalIceServers: List<PeerConnection.IceServer> = emptyList()

    fun updateExternalIceServers(iceServersJson: JSONArray?) {
        val parsed = WebRtcCapabilityHelper.parseIceServersJson(iceServersJson)
        if (parsed.isNotEmpty()) {
            cachedExternalIceServers = parsed
        }
    }

    private data class PeerSession(
        val sessionId: String,
        val channel: String,
        val peerConnection: PeerConnection,
        val localIceQueue: ConcurrentLinkedQueue<IceCandidate> = ConcurrentLinkedQueue(),
        val pendingRemoteIce: ConcurrentLinkedQueue<IceCandidate> = ConcurrentLinkedQueue(),
        val iceGatheringComplete: CompletableDeferred<Unit> = CompletableDeferred(),
        @Volatile var remoteDescSet: Boolean = false,
        @Volatile var dataChannel: DataChannel? = null,
        @Volatile var closedExplicitlyByServer: Boolean = false
    )

    private val sessionsByChannel = ConcurrentHashMap<String, PeerSession>()
    private val sessionsById = ConcurrentHashMap<String, PeerSession>()
    private val channelOfferLocks = ConcurrentHashMap<String, Mutex>()

    init {
        scope.launch {
            ServiceStateBus.state.collectLatest { state ->
                runCatching {
                    val dc = sessionsByChannel["control"]?.dataChannel
                    if (dc != null && dc.state() == DataChannel.State.OPEN) {
                        val payload = JSONObject().apply {
                            put("type", "telemetry")
                            put("cameraStreaming", state.isCameraStreaming)
                            put("screenMonitoring", state.isScreenMonitoring)
                            put("screenWidth", state.screenWidth)
                            put("screenHeight", state.screenHeight)
                            put("accessibilityReady", state.isAccessibilityEnabled)
                            put("callRecording", state.isCallRecording)
                            put("recordingElapsedMs", state.recordingElapsedMs)
                            put("cameraLens", if (state.cameraLensFacing == 0) "FRONT" else "BACK")
                            put("torchEnabled", state.isTorchEnabled)
                            put("micActive", state.isMicExchangeActive)
                            put("micMuted", state.isMicMuted)
                            put("speakerphoneOn", state.isSpeakerphoneOn)
                            put("networkTransport", state.networkTransport)
                            put("networkEpoch", state.networkEpoch)
                        }
                        sendDataChannelJson(dc, payload)
                    }
                }
            }
        }
    }

    private fun getOrCreateEglBase(): EglBase? {
        eglBase?.let { return it }
        return synchronized(lock) {
            eglBase ?: runCatching { EglBase.create(null, EglBase.CONFIG_PLAIN) }
                .onFailure { err ->
                    Log.w("WebRtcHostManager", "EglBase initialization unavailable, using software video fallback", err)
                }
                .getOrNull()
                ?.also { eglBase = it }
        }
    }

    fun ensureInitialized() {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            val useSoftwareVideoOnly = WebRtcCapabilityHelper.isEmulatorEnvironment()
            val sharedEglContext = if (useSoftwareVideoOnly) {
                null
            } else {
                getOrCreateEglBase()?.eglBaseContext
            }
            val encoderFactory = if (sharedEglContext != null) {
                DefaultVideoEncoderFactory(sharedEglContext, true, true)
            } else {
                SoftwareVideoEncoderFactory()
            }
            val decoderFactory = if (sharedEglContext != null) {
                DefaultVideoDecoderFactory(sharedEglContext)
            } else {
                SoftwareVideoDecoderFactory()
            }

            val (hwAecSupported, hwNsSupported) = WebRtcCapabilityHelper.queryHardwareAudioCapabilities()
            val audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
                .setUseHardwareAcousticEchoCanceler(hwAecSupported)
                .setUseHardwareNoiseSuppressor(hwNsSupported)
                .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                    override fun onWebRtcAudioRecordInitError(errorMessage: String?) {
                        Log.w("WebRtcHostManager", "AudioRecord init warning: $errorMessage")
                    }

                    override fun onWebRtcAudioRecordStartError(
                        errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                        errorMessage: String?
                    ) {
                        Log.w("WebRtcHostManager", "AudioRecord start warning ($errorCode): $errorMessage")
                    }

                    override fun onWebRtcAudioRecordError(errorMessage: String?) {
                        Log.w("WebRtcHostManager", "AudioRecord warning: $errorMessage")
                    }
                })
                .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                    override fun onWebRtcAudioTrackInitError(errorMessage: String?) {
                        Log.w("WebRtcHostManager", "AudioTrack init warning: $errorMessage")
                    }

                    override fun onWebRtcAudioTrackStartError(
                        errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode?,
                        errorMessage: String?
                    ) {
                        Log.w("WebRtcHostManager", "AudioTrack start warning ($errorCode): $errorMessage")
                    }

                    override fun onWebRtcAudioTrackError(errorMessage: String?) {
                        Log.w("WebRtcHostManager", "AudioTrack warning: $errorMessage")
                    }
                })
                .createAudioDeviceModule()

            val createdFactory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            audioDeviceModule.release()

            val screenSrc = createdFactory.createVideoSource(true)
            val screenTrk = createdFactory.createVideoTrack("droidlink_screen_v0", screenSrc).apply {
                setEnabled(true)
            }

            val camSrc = createdFactory.createVideoSource(false)
            val camTrk = createdFactory.createVideoTrack("droidlink_cam_v0", camSrc).apply {
                setEnabled(true)
            }

            factory = createdFactory
            screenVideoSource = screenSrc
            screenVideoTrack = screenTrk
            cameraVideoSource = camSrc
            cameraVideoTrack = camTrk
            initialized = true
        }
    }

    fun getEglContext(): EglBase.Context? {
        ensureInitialized()
        return getOrCreateEglBase()?.eglBaseContext
    }

    fun createSurfaceTextureHelper(threadName: String): SurfaceTextureHelper {
        ensureInitialized()
        val eglContext = getOrCreateEglBase()?.eglBaseContext
            ?: throw IllegalStateException("EGL context unavailable for screen capture")
        return SurfaceTextureHelper.create(threadName, eglContext)
    }

    fun pushScreenFrame(frame: VideoFrame) {
        if (!initialized) return
        runCatching {
            screenVideoSource?.capturerObserver?.onFrameCaptured(frame)
        }
    }

    fun pushCameraNv21Frame(nv21: ByteArray, width: Int, height: Int, rotationDegrees: Int) {
        if (!initialized) return
        runCatching {
            val buffer = NV21Buffer(nv21, width, height, null)
            val frame = VideoFrame(buffer, rotationDegrees, System.nanoTime())
            cameraVideoSource?.capturerObserver?.onFrameCaptured(frame)
            frame.release()
        }
    }

    private fun getOrCreateMicAudioTrack(): AudioTrack? {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        ensureInitialized()
        synchronized(lock) {
            val activeFactory = factory ?: return null
            if (micAudioTrack == null) {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                }
                micAudioSource = activeFactory.createAudioSource(constraints)
                micAudioTrack = activeFactory.createAudioTrack("droidlink_mic_a0", micAudioSource).apply {
                    setEnabled(true)
                }
            }
            return micAudioTrack
        }
    }

    suspend fun handleOffer(
        channel: String,
        sdpOffer: String,
        includeAudio: Boolean = false,
        iceServersJson: JSONArray? = null
    ): WebRtcOfferAnswer {
        val offerMutex = channelOfferLocks.computeIfAbsent(channel) { Mutex() }
        return offerMutex.withLock {
        ensureInitialized()
        val activeFactory = factory ?: throw IllegalStateException("PeerConnectionFactory unavailable")
        closeChannel(channel)

        val sessionId = UUID.randomUUID().toString()
        RemoteSessionWatchdog.onWebRtcOfferStarted(channel, sessionId)
        val offerIceServers = WebRtcCapabilityHelper.parseIceServersJson(iceServersJson)
        if (offerIceServers.isNotEmpty()) {
            cachedExternalIceServers = offerIceServers
        }
        val iceServers = buildList {
            addAll(offerIceServers.ifEmpty { cachedExternalIceServers })
            addAll(WebRtcCapabilityHelper.defaultStunIceServers())
        }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            iceTransportsType = PeerConnection.IceTransportsType.ALL
        }

        lateinit var session: PeerSession
        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (session.closedExplicitlyByServer) return
                val connected = newState == PeerConnection.IceConnectionState.CONNECTED ||
                    newState == PeerConnection.IceConnectionState.COMPLETED
                ServiceStateBus.updateWebRtcChannelState(channel, connected)
                if (connected) {
                    RemoteSessionWatchdog.onWebRtcChannelConnected(appContext, channel, sessionId)
                } else if (newState == PeerConnection.IceConnectionState.FAILED ||
                    newState == PeerConnection.IceConnectionState.CLOSED ||
                    newState == PeerConnection.IceConnectionState.DISCONNECTED
                ) {
                    ServiceStateBus.updateWebRtcChannelState(channel, false)
                    val permanent = newState == PeerConnection.IceConnectionState.FAILED ||
                        newState == PeerConnection.IceConnectionState.CLOSED
                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(appContext, channel, sessionId, permanent)
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (session.closedExplicitlyByServer) return
                val connected = newState == PeerConnection.PeerConnectionState.CONNECTED
                if (connected) {
                    ServiceStateBus.updateWebRtcChannelState(channel, true)
                    RemoteSessionWatchdog.onWebRtcChannelConnected(appContext, channel, sessionId)
                } else if (newState == PeerConnection.PeerConnectionState.FAILED ||
                    newState == PeerConnection.PeerConnectionState.CLOSED ||
                    newState == PeerConnection.PeerConnectionState.DISCONNECTED
                ) {
                    ServiceStateBus.updateWebRtcChannelState(channel, false)
                    val permanent = newState == PeerConnection.PeerConnectionState.FAILED ||
                        newState == PeerConnection.PeerConnectionState.CLOSED
                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(appContext, channel, sessionId, permanent)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
                if (newState == PeerConnection.IceGatheringState.COMPLETE) {
                    session.iceGatheringComplete.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) {
                    session.localIceQueue.add(candidate)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}

            override fun onDataChannel(dc: DataChannel?) {
                if (dc == null) return
                session.dataChannel = dc
                dc.registerObserver(object : DataChannel.Observer {
                    private var wasOpen = false
                    override fun onBufferedAmountChange(previousAmount: Long) {}
                    override fun onStateChange() {
                        val dcState = dc.state()
                        val open = dcState == DataChannel.State.OPEN
                        if (channel == "control") {
                            ServiceStateBus.updateWebRtcChannelState("control", open)
                            if (open) {
                                wasOpen = true
                                RemoteSessionWatchdog.onWebRtcChannelConnected(appContext, "control", sessionId)
                            } else if (wasOpen && !session.closedExplicitlyByServer &&
                                (dcState == DataChannel.State.CLOSING || dcState == DataChannel.State.CLOSED)
                            ) {
                                RemoteSessionWatchdog.onWebRtcChannelDisconnected(
                                    appContext,
                                    "control",
                                    sessionId,
                                    permanent = true
                                )
                            }
                        }
                        if (open) {
                            sendDataChannelJson(
                                dc,
                                JSONObject().put("type", "ready").put("channel", channel)
                            )
                        }
                    }

                    override fun onMessage(buffer: DataChannel.Buffer?) {
                        if (buffer == null || buffer.binary) return
                        val bytes = ByteArray(buffer.data.remaining())
                        buffer.data.get(bytes)
                        val text = String(bytes, StandardCharsets.UTF_8)
                        handleDataChannelMessage(dc, text)
                    }
                })
            }
        }

        val pc = activeFactory.createPeerConnection(rtcConfig, observer)
            ?: throw IllegalStateException("Unable to create PeerConnection")

        session = PeerSession(sessionId = sessionId, channel = channel, peerConnection = pc)
        sessionsByChannel[channel] = session
        sessionsById[sessionId] = session

        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdpOffer)
        val setRemoteResult = CompletableDeferred<Unit>()
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {}
            override fun onSetSuccess() {
                session.remoteDescSet = true
                while (true) {
                    val ice = session.pendingRemoteIce.poll() ?: break
                    pc.addIceCandidate(ice)
                }
                setRemoteResult.complete(Unit)
            }

            override fun onCreateFailure(err: String?) {}
            override fun onSetFailure(err: String?) {
                setRemoteResult.completeExceptionally(IllegalStateException(err ?: "setRemoteDescription failed"))
            }
        }, remoteDesc)
        setRemoteResult.await()

        // Bind outgoing media tracks to matching Unified Plan transceivers
        when (channel) {
            "screen" -> screenVideoTrack?.let { bindVideoTrackToTransceiver(pc, it) }
            "camera" -> {
                cameraVideoTrack?.let { bindVideoTrackToTransceiver(pc, it) }
                if (includeAudio) {
                    getOrCreateMicAudioTrack()?.let {
                        bindAudioTrackToTransceiver(pc, it, RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
                    }
                }
            }
            "mic" -> {
                getOrCreateMicAudioTrack()?.let {
                    it.setEnabled(!ServiceStateBus.state.value.isMicMuted)
                    bindAudioTrackToTransceiver(pc, it, RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
                }
            }
        }

        val answerDescDeferred = CompletableDeferred<SessionDescription>()
        val answerConstraints = MediaConstraints()
        pc.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc != null) answerDescDeferred.complete(desc)
                else answerDescDeferred.completeExceptionally(IllegalStateException("Null answer SDP"))
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(err: String?) {
                answerDescDeferred.completeExceptionally(IllegalStateException(err ?: "createAnswer failed"))
            }

            override fun onSetFailure(err: String?) {}
        }, answerConstraints)

        val answerDesc = answerDescDeferred.await()
        val setLocalDeferred = CompletableDeferred<Unit>()
        pc.setLocalDescription(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {}
            override fun onSetSuccess() {
                setLocalDeferred.complete(Unit)
            }

            override fun onCreateFailure(err: String?) {}
            override fun onSetFailure(err: String?) {
                setLocalDeferred.completeExceptionally(IllegalStateException(err ?: "setLocalDescription failed"))
            }
        }, answerDesc)
        setLocalDeferred.await()

        // Wait briefly for host/srflx/relay ICE candidates to pack straight into the answer SDP
        withTimeoutOrNull(1400L) {
            session.iceGatheringComplete.await()
        }

        val finalSdp = pc.localDescription?.description ?: answerDesc.description
        WebRtcOfferAnswer(
            sessionId = sessionId,
            type = "answer",
            sdp = finalSdp
        )
        }
    }

    private fun bindVideoTrackToTransceiver(pc: PeerConnection, track: VideoTrack) {
        val transceiver = pc.transceivers.firstOrNull {
            it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
        }
        if (transceiver != null) {
            transceiver.sender.setTrack(track, false)
            transceiver.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
        } else {
            pc.addTrack(track, listOf("droidlink_stream"))
        }
    }

    private fun bindAudioTrackToTransceiver(
        pc: PeerConnection,
        track: AudioTrack,
        direction: RtpTransceiver.RtpTransceiverDirection = RtpTransceiver.RtpTransceiverDirection.SEND_ONLY
    ) {
        val transceiver = pc.transceivers.firstOrNull {
            it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO
        }
        if (transceiver != null) {
            transceiver.sender.setTrack(track, false)
            transceiver.setDirection(direction)
        } else {
            pc.addTrack(track, listOf("droidlink_stream"))
        }
    }

    fun setMicMuted(muted: Boolean) {
        synchronized(lock) {
            micAudioTrack?.setEnabled(!muted)
        }
    }

    fun addRemoteIceCandidate(sessionId: String, candidate: String, sdpMid: String?, sdpMLineIndex: Int): Boolean {
        val session = sessionsById[sessionId] ?: return false
        val ice = IceCandidate(sdpMid ?: "", sdpMLineIndex, candidate)
        if (session.remoteDescSet) {
            session.peerConnection.addIceCandidate(ice)
        } else {
            session.pendingRemoteIce.add(ice)
        }
        return true
    }

    fun drainLocalIceCandidates(sessionId: String): JSONArray {
        val arr = JSONArray()
        val session = sessionsById[sessionId] ?: return arr
        while (true) {
            val c = session.localIceQueue.poll() ?: break
            arr.put(
                JSONObject()
                    .put("candidate", c.sdp)
                    .put("sdpMid", c.sdpMid)
                    .put("sdpMLineIndex", c.sdpMLineIndex)
            )
        }
        return arr
    }

    fun hasActiveSessionFor(channel: String): Boolean {
        val session = sessionsByChannel[channel] ?: return false
        if (session.closedExplicitlyByServer) return false
        val pcState = runCatching { session.peerConnection.connectionState() }.getOrNull()
        return pcState == PeerConnection.PeerConnectionState.CONNECTED ||
            pcState == PeerConnection.PeerConnectionState.CONNECTING ||
            pcState == PeerConnection.PeerConnectionState.NEW
    }

    fun hasAnyConnectedSession(): Boolean {
        return sessionsByChannel.values.any { session ->
            if (session.closedExplicitlyByServer) return@any false
            val pcState = runCatching { session.peerConnection.connectionState() }.getOrNull()
            pcState == PeerConnection.PeerConnectionState.CONNECTED
        }
    }

    fun closeSessionById(sessionId: String): String? {
        val session = sessionsById.remove(sessionId) ?: return null
        session.closedExplicitlyByServer = true
        sessionsByChannel.remove(session.channel, session)
        runCatching { session.dataChannel?.close() }
        runCatching { session.peerConnection.close() }
        runCatching { session.peerConnection.dispose() }
        ServiceStateBus.updateWebRtcChannelState(session.channel, false)
        return session.channel
    }

    fun closeChannel(channel: String) {
        val session = sessionsByChannel.remove(channel) ?: return
        session.closedExplicitlyByServer = true
        sessionsById.remove(session.sessionId)
        runCatching { session.dataChannel?.close() }
        runCatching { session.peerConnection.close() }
        runCatching { session.peerConnection.dispose() }
        if (channel == "camera" || channel == "mic") {
            val stillNeedsMic = sessionsByChannel.containsKey("camera") || sessionsByChannel.containsKey("mic")
            if (!stillNeedsMic) {
                synchronized(lock) {
                    runCatching { micAudioTrack?.setEnabled(false) }
                    runCatching { micAudioTrack?.dispose() }
                    runCatching { micAudioSource?.dispose() }
                    micAudioTrack = null
                    micAudioSource = null
                }
            }
        }
        ServiceStateBus.updateWebRtcChannelState(channel, false)
    }

    fun closeAll() {
        sessionsByChannel.keys.toList().forEach { closeChannel(it) }
        ServiceStateBus.updateWebRtcRtt(null)
    }

    fun onNetworkHandover() {
        RemoteSessionWatchdog.markNetworkHandover()
        if (sessionsByChannel.isNotEmpty() || sessionsById.isNotEmpty()) {
            Log.d("WebRtcHostManager", "Resetting WebRTC peers cleanly for network handover")
            closeAll()
        }
    }

    fun release() {
        closeAll()
        synchronized(lock) {
            runCatching { micAudioTrack?.dispose() }
            runCatching { micAudioSource?.dispose() }
            runCatching { cameraVideoTrack?.dispose() }
            runCatching { cameraVideoSource?.dispose() }
            runCatching { screenVideoTrack?.dispose() }
            runCatching { screenVideoSource?.dispose() }
            runCatching { factory?.dispose() }
            runCatching { eglBase?.release() }
            micAudioTrack = null
            micAudioSource = null
            cameraVideoTrack = null
            cameraVideoSource = null
            screenVideoTrack = null
            screenVideoSource = null
            factory = null
            eglBase = null
            initialized = false
        }
    }

    private fun handleDataChannelMessage(dc: DataChannel, raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (json.optString("type")) {
            "ping" -> {
                val clientTs = json.optLong("ts", 0L)
                val rtt = json.optLong("rtt", -1L)
                if (rtt >= 0L) {
                    ServiceStateBus.updateWebRtcRtt(rtt)
                }
                sendDataChannelJson(dc, JSONObject().put("type", "pong").put("ts", clientTs))
            }
            "tap" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else if (service == null) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "Enable Accessibility Service on device")
                    )
                } else {
                    val x = json.optDouble("x", 0.5).toFloat()
                    val y = json.optDouble("y", 0.5).toFloat()
                    val ok = service.performTap(x, y)
                    sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "tap").put("ok", ok))
                }
            }
            "swipe" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else if (service == null) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "Enable Accessibility Service on device")
                    )
                } else {
                    val ok = service.performSwipe(
                        normX1 = json.optDouble("x1", 0.5).toFloat(),
                        normY1 = json.optDouble("y1", 0.7).toFloat(),
                        normX2 = json.optDouble("x2", 0.5).toFloat(),
                        normY2 = json.optDouble("y2", 0.3).toFloat(),
                        durationMs = json.optLong("duration", 260L)
                    )
                    sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "swipe").put("ok", ok))
                }
            }
            "action" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else if (service == null) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "Enable Accessibility Service on device")
                    )
                } else {
                    val action = json.optString("action", "HOME")
                    val ok = service.performGlobalNav(action)
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "ack").put("op", action).put("ok", ok)
                    )
                }
            }
        }
    }

    private fun sendDataChannelJson(dc: DataChannel, json: JSONObject) {
        if (dc.state() != DataChannel.State.OPEN) return
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
    }

    companion object {
        fun yuv420ImageToNv21(image: Image): ByteArray {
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
    }
}
