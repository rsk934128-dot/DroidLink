package com.example.webrtc

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.util.Log
import com.example.data.remote.VercelRelayClient
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteSessionWatchdog
import com.example.service.ServiceStateBus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

internal data class IceServerSpec(
    val urls: List<String>,
    val username: String = "",
    val credential: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (urls.size == 1) put("urls", urls.first())
        else put("urls", JSONArray(urls))
        if (username.isNotBlank()) put("username", username)
        if (credential.isNotBlank()) put("credential", credential)
    }

    fun toPeerIceServer(): PeerConnection.IceServer? = runCatching {
        val builder = PeerConnection.IceServer.builder(urls)
        if (username.isNotBlank()) builder.setUsername(username)
        if (credential.isNotBlank()) builder.setPassword(credential)
        builder.createIceServer()
    }.getOrNull()

    fun hasTurnUrl(): Boolean = urls.any {
        val lower = it.trim().lowercase()
        lower.startsWith("turn:") || lower.startsWith("turns:")
    }

    fun dedupeKey(): String =
        "${urls.map { it.trim().lowercase() }.sorted().joinToString("|")}|$username|$credential"
}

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

    fun parseIceServerSpecsJson(arr: JSONArray?): List<IceServerSpec> {
        if (arr == null || arr.length() == 0) return emptyList()
        val parsed = mutableListOf<IceServerSpec>()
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
            val username = obj.optString("username", "").trim()
            val credential = obj.optString("credential", "").trim()
            parsed.add(IceServerSpec(urls = urls, username = username, credential = credential))
        }
        return parsed
    }

    fun parseIceServersJson(arr: JSONArray?): List<PeerConnection.IceServer> {
        return parseIceServerSpecsJson(arr).mapNotNull { it.toPeerIceServer() }
    }

    fun buildCustomTurnSpecs(
        urlsRaw: String,
        username: String,
        credential: String
    ): List<IceServerSpec> {
        val tokens = urlsRaw
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { token ->
                val lower = token.lowercase()
                when {
                    lower.startsWith("turn:") ||
                        lower.startsWith("turns:") ||
                        lower.startsWith("stun:") ||
                        lower.startsWith("stuns:") -> token
                    !lower.contains("://") && token.contains('.') -> "turn:$token"
                    else -> null
                }
            }
            .distinct()
        if (tokens.isEmpty()) return emptyList()
        return tokens.map { url ->
            val lower = url.lowercase()
            val isTurn = lower.startsWith("turn:") || lower.startsWith("turns:")
            IceServerSpec(
                urls = listOf(url),
                username = if (isTurn) username.trim() else "",
                credential = if (isTurn) credential.trim() else ""
            )
        }
    }

    fun defaultStunSpecs(): List<IceServerSpec> = listOf(
        IceServerSpec(listOf("stun:stun.l.google.com:19302")),
        IceServerSpec(listOf("stun:stun1.l.google.com:19302")),
        IceServerSpec(listOf("stun:stun2.l.google.com:19302")),
        IceServerSpec(listOf("stun:stun.cloudflare.com:3478")),
        IceServerSpec(listOf("stun:stun.nextcloud.com:443"))
    )

    fun defaultStunIceServers(): List<PeerConnection.IceServer> =
        defaultStunSpecs().mapNotNull { it.toPeerIceServer() }

    fun mergeIceServerSpecs(
        custom: List<IceServerSpec>,
        external: List<IceServerSpec>,
        defaults: List<IceServerSpec> = defaultStunSpecs()
    ): List<IceServerSpec> {
        val seen = LinkedHashSet<String>()
        val merged = mutableListOf<IceServerSpec>()
        (custom + external + defaults).forEach { spec ->
            if (spec.urls.isNotEmpty() && seen.add(spec.dedupeKey())) {
                merged.add(spec)
            }
        }
        return merged
    }

    fun hasTurnInSpecs(specs: List<IceServerSpec>): Boolean = specs.any { it.hasTurnUrl() }

    fun specsToJsonArray(specs: List<IceServerSpec>): JSONArray {
        val arr = JSONArray()
        specs.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun classifyIceCandidatePath(candidateSdp: String?): String? {
        val sdp = candidateSdp.orEmpty().lowercase()
        return when {
            sdp.contains(" typ relay") -> "TURN Relay"
            sdp.contains(" typ srflx") || sdp.contains(" typ prflx") -> "STUN NAT"
            sdp.contains(" typ host") -> "Direct P2P"
            else -> null
        }
    }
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
    private var usingSoftwareVideo: Boolean = false

    @Volatile
    private var screenFramesPushed: Long = 0L

    @Volatile
    private var lastScreenPushErrAtMs: Long = 0L

    @Volatile
    private var cachedExternalIceSpecs: List<IceServerSpec> = emptyList()

    @Volatile
    private var customTurnSpecs: List<IceServerSpec> = emptyList()

    @Volatile
    private var customForceTurnRelay: Boolean = false

    @Volatile
    private var cloudForceTurnRelay: Boolean = false

    @Volatile
    private var lastRelayWakeMs: Long = 0L

    fun updateExternalIceServers(iceServersJson: JSONArray?) {
        val parsed = WebRtcCapabilityHelper.parseIceServerSpecsJson(iceServersJson)
        if (parsed.isNotEmpty()) {
            cachedExternalIceSpecs = parsed
            refreshHasTurnDiagnostic()
        }
    }

    fun setCustomTurnConfig(
        urls: String,
        username: String,
        credential: String,
        forceRelay: Boolean
    ) {
        customTurnSpecs = WebRtcCapabilityHelper.buildCustomTurnSpecs(urls, username, credential)
        customForceTurnRelay = forceRelay
        refreshHasTurnDiagnostic()
    }

    fun setCloudForceTurnRelay(forceRelay: Boolean) {
        cloudForceTurnRelay = forceRelay
    }

    private fun refreshHasTurnDiagnostic() {
        val merged = WebRtcCapabilityHelper.mergeIceServerSpecs(
            custom = customTurnSpecs,
            external = cachedExternalIceSpecs
        )
        ServiceStateBus.updateWebRtcDiagnostics(hasTurn = WebRtcCapabilityHelper.hasTurnInSpecs(merged))
    }

    fun getEffectiveIceServersJson(): JSONArray {
        val merged = WebRtcCapabilityHelper.mergeIceServerSpecs(
            custom = customTurnSpecs,
            external = cachedExternalIceSpecs
        )
        return WebRtcCapabilityHelper.specsToJsonArray(merged)
    }

    data class ActivePeerSessionSnapshot(
        val sessionId: String,
        val channel: String,
        val state: String,
        val icePath: String,
        val createdAtMs: Long
    )

    private data class PeerSession(
        val sessionId: String,
        val channel: String,
        val peerConnection: PeerConnection,
        val createdAtMs: Long = System.currentTimeMillis(),
        val localIceQueue: ConcurrentLinkedQueue<IceCandidate> = ConcurrentLinkedQueue(),
        val pendingRemoteIce: ConcurrentLinkedQueue<IceCandidate> = ConcurrentLinkedQueue(),
        val iceGatheringComplete: CompletableDeferred<Unit> = CompletableDeferred(),
        val nonHostIceSeen: CompletableDeferred<Unit> = CompletableDeferred(),
        @Volatile var remoteDescSet: Boolean = false,
        @Volatile var dataChannel: DataChannel? = null,
        @Volatile var closedExplicitlyByServer: Boolean = false,
        @Volatile var bestGatheredPath: String? = null,
        @Volatile var selectedPath: String? = null,
        @Volatile var disconnectJob: Job? = null
    )

    private val sessionsByChannel = ConcurrentHashMap<String, PeerSession>()
    private val sessionsById = ConcurrentHashMap<String, PeerSession>()
    private val channelOfferLocks = ConcurrentHashMap<String, Mutex>()
    private val _activePeers = MutableStateFlow<List<ActivePeerSessionSnapshot>>(emptyList())
    val activePeersFlow: StateFlow<List<ActivePeerSessionSnapshot>> = _activePeers.asStateFlow()

    private fun publishActivePeers() {
        val snapshot = sessionsById.values
            .filterNot { it.closedExplicitlyByServer }
            .map { s ->
                val pcState = runCatching { s.peerConnection.connectionState()?.name }.getOrNull() ?: "NEW"
                val icePath = s.selectedPath ?: s.bestGatheredPath ?: "Negotiating"
                ActivePeerSessionSnapshot(
                    sessionId = s.sessionId,
                    channel = s.channel,
                    state = pcState,
                    icePath = icePath,
                    createdAtMs = s.createdAtMs
                )
            }
            .sortedByDescending { it.createdAtMs }
        _activePeers.value = snapshot
    }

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
                DefaultVideoEncoderFactory(sharedEglContext, true, false)
            } else {
                SoftwareVideoEncoderFactory()
            }
            usingSoftwareVideo = (sharedEglContext == null)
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

    fun isUsingSoftwareVideo(): Boolean = usingSoftwareVideo

    fun pushScreenFrame(frame: VideoFrame) {
        if (!initialized) return
        val obs = screenVideoSource?.capturerObserver ?: return
        try {
            if (usingSoftwareVideo && frame.buffer is VideoFrame.TextureBuffer) {
                val i420 = frame.buffer.toI420() ?: return
                val cpuFrame = VideoFrame(i420, frame.rotation, frame.timestampNs)
                try {
                    obs.onFrameCaptured(cpuFrame)
                    screenFramesPushed++
                } finally {
                    cpuFrame.release()
                }
            } else {
                obs.onFrameCaptured(frame)
                screenFramesPushed++
            }
        } catch (err: Throwable) {
            val now = System.currentTimeMillis()
            if (now - lastScreenPushErrAtMs > 5000L) {
                lastScreenPushErrAtMs = now
                Log.w("WebRtcHostManager", "pushScreenFrame failed", err)
                ServiceStateBus.setLastWebEvent("WebRTC screen encode warning: ${err.javaClass.simpleName}")
            }
        }
    }

    fun pushScreenNv21Frame(nv21: ByteArray, width: Int, height: Int, rotationDegrees: Int = 0) {
        if (!initialized) return
        val obs = screenVideoSource?.capturerObserver ?: return
        if (width <= 0 || height <= 0 || nv21.size < (width * height * 3) / 2) return
        runCatching {
            val buffer = NV21Buffer(nv21, width, height, null)
            val frame = VideoFrame(buffer, rotationDegrees, System.nanoTime())
            try {
                obs.onFrameCaptured(frame)
                screenFramesPushed++
            } finally {
                frame.release()
            }
        }.onFailure { err ->
            Log.w("WebRtcHostManager", "pushScreenNv21Frame failed", err)
        }
    }

    fun pushScreenJpegFrame(jpeg: ByteArray, maxWidth: Int = 720) {
        if (!initialized || jpeg.isEmpty()) return
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
            var sample = 1
            while ((bounds.outWidth / sample) > maxWidth * 2) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(
                jpeg,
                0,
                jpeg.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return
            val targetW = (if (decoded.width > maxWidth) maxWidth else decoded.width) and 1.inv()
            val rawH = if (decoded.width > maxWidth) {
                ((decoded.height.toFloat() / decoded.width.toFloat()) * targetW).toInt()
            } else {
                decoded.height
            }
            val targetH = (rawH.coerceAtLeast(160)) and 1.inv()
            if (targetW < 16 || targetH < 16) {
                decoded.recycle()
                return
            }
            val scaled = if (decoded.width != targetW || decoded.height != targetH) {
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
            try {
                val argb = IntArray(targetW * targetH)
                scaled.getPixels(argb, 0, targetW, 0, 0, targetW, targetH)
                val ySize = targetW * targetH
                val nv21 = ByteArray(ySize + ySize / 2)
                var yIndex = 0
                var uvIndex = ySize
                for (j in 0 until targetH) {
                    for (i in 0 until targetW) {
                        val c = argb[j * targetW + i]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                        nv21[yIndex++] = y.coerceIn(0, 255).toByte()
                        if ((j and 1) == 0 && (i and 1) == 0 && uvIndex + 1 < nv21.size) {
                            val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                            val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                            nv21[uvIndex++] = v.coerceIn(0, 255).toByte()
                            nv21[uvIndex++] = u.coerceIn(0, 255).toByte()
                        }
                    }
                }
                pushScreenNv21Frame(nv21, targetW, targetH, 0)
            } finally {
                scaled.recycle()
            }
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
        val offerSpecs = WebRtcCapabilityHelper.parseIceServerSpecsJson(iceServersJson)
        if (offerSpecs.isNotEmpty()) {
            cachedExternalIceSpecs = offerSpecs
        }
        val mergedSpecs = WebRtcCapabilityHelper.mergeIceServerSpecs(
            custom = customTurnSpecs,
            external = offerSpecs.ifEmpty { cachedExternalIceSpecs }
        )
        val hasTurn = WebRtcCapabilityHelper.hasTurnInSpecs(mergedSpecs)
        ServiceStateBus.updateWebRtcDiagnostics(hasTurn = hasTurn)
        val useRelayOnly = (customForceTurnRelay || cloudForceTurnRelay) && hasTurn
        val iceServers = mergedSpecs.mapNotNull { it.toPeerIceServer() }
            .ifEmpty { WebRtcCapabilityHelper.defaultStunIceServers() }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            keyType = PeerConnection.KeyType.ECDSA
            iceCandidatePoolSize = 4
            iceTransportsType = if (useRelayOnly) {
                PeerConnection.IceTransportsType.RELAY
            } else {
                PeerConnection.IceTransportsType.ALL
            }
        }

        lateinit var session: PeerSession
        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (session.closedExplicitlyByServer) return
                val connected = newState == PeerConnection.IceConnectionState.CONNECTED ||
                    newState == PeerConnection.IceConnectionState.COMPLETED
                if (connected) {
                    session.disconnectJob?.cancel()
                    session.disconnectJob = null
                    ServiceStateBus.updateWebRtcChannelState(channel, true)
                    RemoteSessionWatchdog.onWebRtcChannelConnected(appContext, channel, sessionId)
                    refreshSessionStats(session)
                    if (channel == "screen") {
                        ServiceStateBus.latestScreenFrame?.let { cached ->
                            scope.launch { pushScreenJpegFrame(cached) }
                        }
                    }
                    publishActivePeers()
                } else if (newState == PeerConnection.IceConnectionState.FAILED ||
                    newState == PeerConnection.IceConnectionState.CLOSED
                ) {
                    session.disconnectJob?.cancel()
                    session.disconnectJob = null
                    ServiceStateBus.updateWebRtcChannelState(channel, false)
                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(appContext, channel, sessionId, permanent = true)
                    publishActivePeers()
                } else if (newState == PeerConnection.IceConnectionState.DISCONNECTED) {
                    scheduleTransientDisconnectCheck(session)
                    publishActivePeers()
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (session.closedExplicitlyByServer) return
                val connected = newState == PeerConnection.PeerConnectionState.CONNECTED
                if (connected) {
                    session.disconnectJob?.cancel()
                    session.disconnectJob = null
                    ServiceStateBus.updateWebRtcChannelState(channel, true)
                    RemoteSessionWatchdog.onWebRtcChannelConnected(appContext, channel, sessionId)
                    refreshSessionStats(session)
                    publishActivePeers()
                } else if (newState == PeerConnection.PeerConnectionState.FAILED ||
                    newState == PeerConnection.PeerConnectionState.CLOSED
                ) {
                    session.disconnectJob?.cancel()
                    session.disconnectJob = null
                    ServiceStateBus.updateWebRtcChannelState(channel, false)
                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(appContext, channel, sessionId, permanent = true)
                    publishActivePeers()
                } else if (newState == PeerConnection.PeerConnectionState.DISCONNECTED) {
                    scheduleTransientDisconnectCheck(session)
                    publishActivePeers()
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
                    val path = WebRtcCapabilityHelper.classifyIceCandidatePath(candidate.sdp)
                    if (path != null) {
                        val rank = pathRank(path)
                        if (rank > pathRank(session.bestGatheredPath)) {
                            session.bestGatheredPath = path
                        }
                        if (path == "TURN Relay" || path == "STUN NAT") {
                            session.nonHostIceSeen.complete(Unit)
                        }
                    }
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
                                JSONObject()
                                    .put("type", "ready")
                                    .put("channel", channel)
                                    .put("telemetry", buildP2pTelemetryJson())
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
        publishActivePeers()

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
            "screen" -> screenVideoTrack?.let { bindVideoTrackToTransceiver(pc, it, maxBitrateBps = 1_500_000, maxFramerate = 15) }
            "camera" -> {
                cameraVideoTrack?.let { bindVideoTrackToTransceiver(pc, it, maxBitrateBps = 1_800_000, maxFramerate = 24) }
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

        val rawAnswerDesc = answerDescDeferred.await()
        val optimizedSdp = if (channel == "screen" || channel == "camera") {
            preferVp8AndH264BaselineSdp(rawAnswerDesc.description)
        } else {
            rawAnswerDesc.description
        }
        val answerDesc = SessionDescription(rawAnswerDesc.type, optimizedSdp)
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

        // Wait briefly for host + srflx/relay ICE candidates so cross-network answers already carry NAT/TURN paths
        withTimeoutOrNull(2400L) {
            if (!session.iceGatheringComplete.isCompleted) {
                withTimeoutOrNull(1850L) {
                    session.nonHostIceSeen.await()
                }
                if (!session.iceGatheringComplete.isCompleted) {
                    withTimeoutOrNull(450L) {
                        session.iceGatheringComplete.await()
                    }
                }
            }
        }

        val finalSdp = pc.localDescription?.description ?: answerDesc.description
        WebRtcOfferAnswer(
            sessionId = sessionId,
            type = "answer",
            sdp = finalSdp
        )
        }
    }

    private fun pathRank(path: String?): Int = when (path) {
        "TURN Relay" -> 3
        "STUN NAT" -> 2
        "Direct P2P" -> 1
        else -> 0
    }

    private fun scheduleTransientDisconnectCheck(session: PeerSession) {
        if (session.disconnectJob?.isActive == true) return
        if (RemoteSessionWatchdog.hasActiveRemoteMedia()) {
            RemoteSessionWatchdog.markNetworkHandover()
        }
        VercelRelayClient.wakeActiveRelay()
        session.disconnectJob = scope.launch {
            delay(3500L)
            if (session.closedExplicitlyByServer) return@launch
            val pcState = runCatching { session.peerConnection.connectionState() }.getOrNull()
            val iceState = runCatching { session.peerConnection.iceConnectionState() }.getOrNull()
            val stillDisconnected = pcState != PeerConnection.PeerConnectionState.CONNECTED &&
                iceState != PeerConnection.IceConnectionState.CONNECTED &&
                iceState != PeerConnection.IceConnectionState.COMPLETED
            if (stillDisconnected) {
                ServiceStateBus.updateWebRtcChannelState(session.channel, false)
                VercelRelayClient.wakeActiveRelay()
                val permanent = pcState == PeerConnection.PeerConnectionState.FAILED ||
                    pcState == PeerConnection.PeerConnectionState.CLOSED ||
                    iceState == PeerConnection.IceConnectionState.FAILED ||
                    iceState == PeerConnection.IceConnectionState.CLOSED
                RemoteSessionWatchdog.onWebRtcChannelDisconnected(
                    appContext,
                    session.channel,
                    session.sessionId,
                    permanent = permanent
                )
            }
        }
    }

    private fun refreshSessionStats(session: PeerSession) {
        runCatching {
            session.peerConnection.getStats { report ->
                val statsMap = report.statsMap
                val selectedPair = statsMap.values.firstOrNull { st ->
                    st.type == "candidate-pair" && (
                        st.members["nominated"] == true ||
                            st.members["selected"] == true ||
                            st.members["state"]?.toString() == "succeeded"
                        )
                }
                val localCandId = selectedPair?.members?.get("localCandidateId")?.toString()
                val remoteCandId = selectedPair?.members?.get("remoteCandidateId")?.toString()
                val localType = localCandId?.let { statsMap[it]?.members?.get("candidateType")?.toString() }
                val remoteType = remoteCandId?.let { statsMap[it]?.members?.get("candidateType")?.toString() }
                val resolvedPath = when {
                    localType == "relay" || remoteType == "relay" -> "TURN Relay"
                    localType == "srflx" || remoteType == "srflx" ||
                        localType == "prflx" || remoteType == "prflx" -> "STUN NAT"
                    localType == "host" || remoteType == "host" -> "Direct P2P"
                    else -> session.bestGatheredPath
                }
                if (resolvedPath != null) {
                    session.selectedPath = resolvedPath
                    ServiceStateBus.updateWebRtcDiagnostics(icePath = resolvedPath)
                }
            }
        }
    }

    private fun bindVideoTrackToTransceiver(
        pc: PeerConnection,
        track: VideoTrack,
        maxBitrateBps: Int = 1_500_000,
        maxFramerate: Int = 15
    ) {
        track.setEnabled(true)
        val transceiver = pc.transceivers.firstOrNull {
            it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
        }
        val sender = if (transceiver != null) {
            transceiver.sender.setTrack(track, false)
            transceiver.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
            transceiver.sender
        } else {
            pc.addTrack(track, listOf("droidlink_stream"))
        }
        runCatching {
            val params = sender.parameters
            if (params.encodings.isNotEmpty()) {
                params.encodings[0].maxBitrateBps = maxBitrateBps
                params.encodings[0].maxFramerate = maxFramerate
            }
            params.degradationPreference = org.webrtc.RtpParameters.DegradationPreference.BALANCED
            sender.parameters = params
        }
    }

    /**
     * Reorders video codec payload types in answer SDP (preserving every codec) so VP8 and
     * H.264 Constrained Baseline (42e01f / 42001f) are preferred for maximum browser/device decoding.
     */
    private fun preferVp8AndH264BaselineSdp(sdp: String): String {
        return runCatching {
            val lineSep = if (sdp.contains("\r\n")) "\r\n" else "\n"
            val lines = sdp.split(lineSep).toMutableList()
            val mVideoIdx = lines.indexOfFirst { it.startsWith("m=video ") }
            if (mVideoIdx < 0) return sdp
            val mParts = lines[mVideoIdx].split(" ").toMutableList()
            if (mParts.size <= 4) return sdp
            val payloadTypes = mParts.subList(3, mParts.size).toList()

            val rtpmapRegex = Regex("^a=rtpmap:(\\d+)\\s+([A-Za-z0-9_\\-]+)/", RegexOption.IGNORE_CASE)
            val fmtpRegex = Regex("^a=fmtp:(\\d+)\\s+(.+)$", RegexOption.IGNORE_CASE)
            val codecByPt = mutableMapOf<String, String>()
            val fmtpByPt = mutableMapOf<String, String>()
            val rtxAptByPt = mutableMapOf<String, String>()

            var inVideo = false
            for (line in lines) {
                if (line.startsWith("m=")) {
                    inVideo = line.startsWith("m=video ")
                    continue
                }
                if (!inVideo) continue
                rtpmapRegex.find(line)?.let { m ->
                    codecByPt[m.groupValues[1]] = m.groupValues[2].uppercase()
                }
                fmtpRegex.find(line)?.let { m ->
                    val pt = m.groupValues[1]
                    val params = m.groupValues[2]
                    fmtpByPt[pt] = params
                    Regex("apt=(\\d+)", RegexOption.IGNORE_CASE).find(params)?.let { apt ->
                        rtxAptByPt[pt] = apt.groupValues[1]
                    }
                }
            }

            fun codecRank(pt: String): Int {
                val basePt = rtxAptByPt[pt] ?: pt
                val name = codecByPt[basePt] ?: return 5
                val fmtp = fmtpByPt[basePt].orEmpty().lowercase()
                return when {
                    name == "VP8" -> 0
                    name == "H264" && (fmtp.contains("profile-level-id=42e0") || fmtp.contains("profile-level-id=4200")) -> 1
                    name == "H264" -> 2
                    name == "VP9" -> 3
                    name == "RTX" || name == "RED" || name == "ULPFEC" -> 4
                    else -> 5
                }
            }

            val reordered = payloadTypes.withIndex()
                .sortedWith(compareBy<IndexedValue<String>>({ codecRank(it.value) }, { it.index }))
                .map { it.value }
            lines[mVideoIdx] = (mParts.subList(0, 3) + reordered).joinToString(" ")
            lines.joinToString(lineSep)
        }.getOrDefault(sdp)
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

    fun addRemoteIceCandidatesBatch(sessionId: String, candidatesJson: JSONArray?): Int {
        if (candidatesJson == null || candidatesJson.length() == 0) return 0
        var addedCount = 0
        for (i in 0 until candidatesJson.length()) {
            val c = candidatesJson.optJSONObject(i) ?: continue
            val cand = c.optString("candidate", "")
            val mid = c.optString("sdpMid", "")
            val idx = c.optInt("sdpMLineIndex", 0)
            if (cand.isNotBlank() && addRemoteIceCandidate(sessionId, cand, mid, idx)) {
                addedCount++
            }
        }
        return addedCount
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

    fun isChannelConnected(channel: String): Boolean {
        val session = sessionsByChannel[channel] ?: return false
        if (session.closedExplicitlyByServer) return false
        val pcState = runCatching { session.peerConnection.connectionState() }.getOrNull()
        return pcState == PeerConnection.PeerConnectionState.CONNECTED
    }

    fun hasConnectingSession(): Boolean {
        return sessionsByChannel.values.any { session ->
            if (session.closedExplicitlyByServer) return@any false
            val pcState = runCatching { session.peerConnection.connectionState() }.getOrNull()
            val iceState = runCatching { session.peerConnection.iceConnectionState() }.getOrNull()
            pcState == PeerConnection.PeerConnectionState.CONNECTING ||
                pcState == PeerConnection.PeerConnectionState.NEW ||
                iceState == PeerConnection.IceConnectionState.CHECKING ||
                iceState == PeerConnection.IceConnectionState.NEW
        }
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
        session.disconnectJob?.cancel()
        session.disconnectJob = null
        sessionsByChannel.remove(session.channel, session)
        runCatching { session.dataChannel?.close() }
        runCatching { session.peerConnection.close() }
        runCatching { session.peerConnection.dispose() }
        ServiceStateBus.updateWebRtcChannelState(session.channel, false)
        if (!hasAnyConnectedSession() && !hasConnectingSession()) {
            ServiceStateBus.updateWebRtcDiagnostics(icePath = "Standby")
        }
        publishActivePeers()
        return session.channel
    }

    fun kickPeerSession(sessionId: String): Boolean {
        val closedChannel = closeSessionById(sessionId)
        return closedChannel != null
    }

    fun closeChannel(channel: String) {
        val session = sessionsByChannel.remove(channel)
        if (session != null) {
            session.closedExplicitlyByServer = true
            session.disconnectJob?.cancel()
            session.disconnectJob = null
            sessionsById.remove(session.sessionId)
            runCatching { session.dataChannel?.close() }
            runCatching { session.peerConnection.close() }
            runCatching { session.peerConnection.dispose() }
        }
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
        if (session == null) return
        ServiceStateBus.updateWebRtcChannelState(channel, false)
        if (!hasAnyConnectedSession() && !hasConnectingSession()) {
            ServiceStateBus.updateWebRtcDiagnostics(icePath = "Standby")
        }
        publishActivePeers()
    }

    fun closeAll() {
        sessionsByChannel.keys.toList().forEach { closeChannel(it) }
        ServiceStateBus.updateWebRtcRtt(null)
        ServiceStateBus.updateWebRtcDiagnostics(icePath = "Standby")
        publishActivePeers()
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
                val st = ServiceStateBus.state.value
                val nowMs = System.currentTimeMillis()
                if (!st.vercelConnected && st.vercelRelayHost?.startsWith("http") == true && nowMs - lastRelayWakeMs >= 10_000L) {
                    lastRelayWakeMs = nowMs
                    VercelRelayClient.wakeActiveRelay()
                }
                sendDataChannelJson(
                    dc,
                    JSONObject()
                        .put("type", "pong")
                        .put("ts", clientTs)
                        .put("telemetry", buildP2pTelemetryJson())
                )
            }
            "tap" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val x = json.optDouble("x", 0.5).toFloat()
                    val y = json.optDouble("y", 0.5).toFloat()
                    val ok = if (service != null) {
                        service.performTap(x, y) || com.example.shizuku.ShizukuManager.injectNormalizedTap(appContext, x, y)
                    } else {
                        com.example.shizuku.ShizukuManager.injectNormalizedTap(appContext, x, y)
                    }
                    if (!ok && service == null) {
                        sendDataChannelJson(
                            dc,
                            JSONObject().put("type", "error").put("error", "Enable Accessibility Service or Shizuku on device")
                        )
                    } else {
                        sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "tap").put("ok", ok))
                    }
                }
            }
            "swipe" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val x1 = json.optDouble("x1", 0.5).toFloat()
                    val y1 = json.optDouble("y1", 0.7).toFloat()
                    val x2 = json.optDouble("x2", 0.5).toFloat()
                    val y2 = json.optDouble("y2", 0.3).toFloat()
                    val dur = json.optLong("duration", 260L)
                    val ok = if (service != null) {
                        service.performSwipe(x1, y1, x2, y2, dur) ||
                            com.example.shizuku.ShizukuManager.injectNormalizedSwipe(appContext, x1, y1, x2, y2, dur)
                    } else {
                        com.example.shizuku.ShizukuManager.injectNormalizedSwipe(appContext, x1, y1, x2, y2, dur)
                    }
                    if (!ok && service == null) {
                        sendDataChannelJson(
                            dc,
                            JSONObject().put("type", "error").put("error", "Enable Accessibility Service or Shizuku on device")
                        )
                    } else {
                        sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "swipe").put("ok", ok))
                    }
                }
            }
            "action" -> {
                val service = RemoteControlAccessibilityService.instance
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val action = json.optString("action", "HOME")
                    val ok = if (service != null) {
                        service.performGlobalNav(action) || com.example.shizuku.ShizukuManager.injectNav(action)
                    } else {
                        com.example.shizuku.ShizukuManager.injectNav(action)
                    }
                    if (!ok && service == null) {
                        sendDataChannelJson(
                            dc,
                            JSONObject().put("type", "error").put("error", "Enable Accessibility Service or Shizuku on device")
                        )
                    } else {
                        sendDataChannelJson(
                            dc,
                            JSONObject().put("type", "ack").put("op", action).put("ok", ok)
                        )
                    }
                }
            }
            "text" -> {
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val text = json.optString("text", "")
                    val ok = com.example.shizuku.ShizukuManager.injectText(appContext, text)
                    sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "text").put("ok", ok))
                }
            }
            "brightness" -> {
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val pct = json.optInt("percent", 50).coerceIn(0, 100)
                    val ok = com.example.shizuku.ShizukuManager.setScreenBrightnessPercent(appContext, pct)
                    sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "brightness").put("ok", ok))
                }
            }
            "launch_app" -> {
                if (!ServiceStateBus.state.value.isRemoteControlEnabled) {
                    sendDataChannelJson(
                        dc,
                        JSONObject().put("type", "error").put("error", "DroidLink Remote Control is turned OFF")
                    )
                } else {
                    val pkg = json.optString("packageName", "")
                    val ok = com.example.shizuku.ShizukuManager.launchApp(appContext, pkg)
                    sendDataChannelJson(dc, JSONObject().put("type", "ack").put("op", "launch_app").put("ok", ok))
                }
            }
        }
    }

    private fun readBatteryPctAndCharging(): Pair<Int, Boolean> {
        val intent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return 0 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun buildP2pTelemetryJson(): JSONObject {
        val st = ServiceStateBus.state.value
        val (batPct, isCharging) = readBatteryPctAndCharging()
        val a11yReady = st.isAccessibilityEnabled || RemoteControlAccessibilityService.isServiceBound()
        return JSONObject().apply {
            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidVersion", "Android ${Build.VERSION.RELEASE}")
            put("batteryPercent", batPct)
            put("isCharging", isCharging)
            put("networkTransport", st.networkTransport)
            put("screenMonitoring", st.isScreenMonitoring)
            put("screenWidth", st.screenWidth)
            put("screenHeight", st.screenHeight)
            put("cameraStreaming", st.isCameraStreaming)
            put("cameraLens", if (st.cameraLensFacing == 0) "FRONT" else "BACK")
            put("micActive", st.isMicExchangeActive)
            put("micMuted", st.isMicMuted)
            put("speakerphoneOn", st.isSpeakerphoneOn)
            put("accessibilityReady", a11yReady)
            put("remoteControlEnabled", st.isRemoteControlEnabled)
            put("callRecording", st.isCallRecording)
            put("masterVolumePercent", st.masterVolumePercent)
            put("mediaVolumePercent", st.mediaVolumePercent)
            put("notificationVolumePercent", st.notificationVolumePercent)
            put("webrtcControlConnected", st.webrtcControlConnected)
            put("webrtcScreenConnected", st.webrtcScreenConnected)
            put("webrtcCameraConnected", st.webrtcCameraConnected)
            put("webrtcMicConnected", st.webrtcMicConnected)
            put("webrtcIcePath", st.webrtcIcePath)
            put("hideMobileNotifications", st.hideMobileNotifications)
            put("lastWebEvent", st.lastWebEvent ?: "")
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
