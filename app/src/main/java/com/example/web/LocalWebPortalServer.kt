package com.example.web

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthSession
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import com.example.service.CallRecorderService
import com.example.service.RemoteBridgeActivity
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.ScreenConsentActivity
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class LocalWebPortalServer(
    private val context: Context,
    private val repository: DroidLinkRepository,
    private val webRtcHost: com.example.webrtc.WebRtcHostManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clientPool = Executors.newCachedThreadPool()
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    private val cachedHtml: ByteArray by lazy {
        context.assets.open("web_console.html").use { it.readBytes() }
    }

    fun start(port: Int): String {
        if (running) {
            return buildPortalUrl(port)
        }
        val socket = ServerSocket(port)
        serverSocket = socket
        running = true
        val url = buildPortalUrl(port)
        ServiceStateBus.updatePortalState(true, url, getLocalIpAddress())

        scope.launch {
            while (running && isActive) {
                try {
                    val client = socket.accept()
                    clientPool.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
        return url
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        ServiceStateBus.updatePortalState(false, null, getLocalIpAddress())
    }

    fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        } catch (_: Exception) {
        }
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val ipInt = wm?.connectionInfo?.ipAddress ?: 0
        if (ipInt != 0) {
            return String.format(
                "%d.%d.%d.%d",
                ipInt and 0xff,
                ipInt shr 8 and 0xff,
                ipInt shr 16 and 0xff,
                ipInt shr 24 and 0xff
            )
        }
        return "127.0.0.1"
    }

    private fun buildPortalUrl(port: Int): String = "http://${getLocalIpAddress()}:$port"

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 15000
                val input = BufferedInputStream(sock.getInputStream())
                val output = BufferedOutputStream(sock.getOutputStream())

                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val pathAndQuery = rawTarget.split("?", limit = 2)
                val path = pathAndQuery[0]
                val query = pathAndQuery.getOrNull(1).orEmpty()

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }

                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val bodyBytes = if (contentLength in 1..65536) {
                    val buf = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(buf, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    buf
                } else {
                    ByteArray(0)
                }

                if (method == "GET" && (path == "/" || path == "/index.html")) {
                    sendResponse(output, 200, "text/html; charset=utf-8", cachedHtml)
                    return
                }

                if (method == "GET" && path.startsWith("/images/")) {
                    val fileName = path.removePrefix("/images/")
                    val allowed = setOf(
                        "droidlink-logo.jpg",
                        "droidlink-hero.jpg",
                        "remote-screen.jpg",
                        "remote-camera.jpg",
                        "remote-mic.jpg"
                    )
                    if (fileName in allowed) {
                        val imgBytes = runCatching {
                            context.assets.open("images/$fileName").use { it.readBytes() }
                        }.getOrNull()
                        if (imgBytes != null) {
                            sendResponse(
                                output = output,
                                code = 200,
                                contentType = "image/jpeg",
                                bytes = imgBytes,
                                extraHeaders = listOf("Cache-Control: public, max-age=3600")
                            )
                            return
                        }
                    }
                    sendJson(output, 404, JSONObject().put("error", "Image not found"))
                    return
                }

                val settings = runBlocking { repository.getSettings() }

                // Public Auth Endpoints
                when {
                    method == "POST" && path == "/api/auth/register" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val email = json.optString("email", "")
                        val password = json.optString("password", "")
                        val name = json.optString("name", "")
                        when (val res = runBlocking { repository.authManager.register(email, password, name) }) {
                            is AuthResult.Success -> {
                                runBlocking { repository.updatePairedAccountEmail(res.session.email) }
                                ServiceStateBus.setLastWebEvent("Account created: ${res.session.email}")
                                sendAuthSuccess(output, res.session)
                            }
                            is AuthResult.Error -> {
                                sendJson(output, 400, JSONObject().put("error", res.message))
                            }
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/login" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val email = json.optString("email", "")
                        val password = json.optString("password", "")
                        when (val res = runBlocking { repository.authManager.login(email, password) }) {
                            is AuthResult.Success -> {
                                runBlocking { repository.updatePairedAccountEmail(res.session.email) }
                                ServiceStateBus.setLastWebEvent("Website login: ${res.session.email}")
                                sendAuthSuccess(output, res.session)
                            }
                            is AuthResult.Error -> {
                                sendJson(output, 401, JSONObject().put("error", res.message))
                            }
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/pin" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val pin = json.optString("pin", "").trim()
                        if (pin == settings.pairingPin) {
                            val session = repository.authManager.createPinSession(settings.pairedAccountEmail)
                            ServiceStateBus.setLastWebEvent("PIN session connected")
                            sendAuthSuccess(output, session)
                        } else {
                            sendJson(output, 401, JSONObject().put("error", "Invalid Pairing PIN"))
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/logout" -> {
                        val token = extractSessionToken(headers, query)
                        repository.authManager.logout(token)
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "application/json; charset=utf-8",
                            bytes = JSONObject().put("ok", true).toString().toByteArray(StandardCharsets.UTF_8),
                            extraHeaders = listOf("Set-Cookie: droidlink_sid=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0")
                        )
                        return
                    }
                }

                // Enforce session authentication on all protected routes
                val session = authenticateRequest(method, headers, query)
                if (session == null) {
                    sendJson(output, 401, JSONObject().put("error", "Authentication required"))
                    return
                }

                when {
                    method == "GET" && path == "/api/auth/me" -> {
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("email", session.email)
                                .put("displayName", session.displayName)
                                .put("pairCode", settings.pairingPin)
                                .put("portalUrl", buildPortalUrl(settings.portalPort))
                        )
                    }

                    method == "GET" && path == "/api/pair/qr.svg" -> {
                        val portalUrl = buildPortalUrl(settings.portalPort)
                        val qrPayload = "droidlink://pair?url=${URLEncoder.encode(portalUrl, "UTF-8")}" +
                            "&email=${URLEncoder.encode(session.email, "UTF-8")}" +
                            "&code=${URLEncoder.encode(settings.pairingPin, "UTF-8")}"
                        val svg = QrCodeGenerator.toSvg(qrPayload, 220)
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "image/svg+xml; charset=utf-8",
                            bytes = svg.toByteArray(StandardCharsets.UTF_8)
                        )
                    }

                    method == "GET" && path == "/api/status" -> {
                        val s = ServiceStateBus.state.value
                        val count = runBlocking { repository.recordingsFlow.first().size }
                        val (batteryPct, charging) = readBatteryInfo()
                        val freeMb = readFreeStorageMb()
                        val json = JSONObject().apply {
                            put("deviceId", settings.deviceId)
                            put("deviceName", settings.deviceName)
                            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                            put("androidVersion", "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                            put("ip", getLocalIpAddress())
                            put("accountEmail", session.email)
                            put("pairedEmail", settings.pairedAccountEmail)
                            put("pairCode", settings.pairingPin)
                            put("portalUrl", buildPortalUrl(settings.portalPort))
                            put("batteryPercent", batteryPct)
                            put("isCharging", charging)
                            put("freeStorageMb", freeMb)
                            put("cameraStreaming", s.isCameraStreaming)
                            put("cameraLens", if (s.cameraLensFacing == 0) "FRONT" else "BACK")
                            put("torchEnabled", s.isTorchEnabled)
                            put("screenMonitoring", s.isScreenMonitoring)
                            put("screenWidth", s.screenWidth)
                            put("screenHeight", s.screenHeight)
                            put("accessibilityReady", s.isAccessibilityEnabled)
                            put("callRecording", s.isCallRecording)
                            put("recordingElapsedMs", s.recordingElapsedMs)
                            put("recordingsCount", count)
                            put("alwaysOnHost", settings.keepAlwaysOn)
                            put("cameraPermission", hasPerm(Manifest.permission.CAMERA))
                            put("micPermission", hasPerm(Manifest.permission.RECORD_AUDIO))
                            put("phonePermission", hasPerm(Manifest.permission.READ_PHONE_STATE))
                            put("lastWebEvent", s.lastWebEvent ?: "")
                            put("webrtcControlConnected", s.webrtcControlConnected)
                            put("webrtcScreenConnected", s.webrtcScreenConnected)
                            put("webrtcCameraConnected", s.webrtcCameraConnected)
                            put("webrtcMicConnected", s.webrtcMicConnected)
                            put("micActive", s.isMicExchangeActive)
                            put("micMuted", s.isMicMuted)
                            put("speakerphoneOn", s.isSpeakerphoneOn)
                            put("webrtcRttMs", s.webrtcRttMs ?: -1)
                        }
                        sendJson(output, 200, json)
                    }

                    method == "POST" && path == "/api/webrtc/offer" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val channel = json.optString("channel", "control")
                        val sdp = json.optString("sdp", "")
                        val includeAudio = json.optBoolean("audio", false)
                        if (sdp.isBlank()) {
                            sendJson(output, 400, JSONObject().put("error", "Missing SDP offer"))
                        } else {
                            try {
                                val answer = runBlocking {
                                    webRtcHost.handleOffer(channel, sdp, includeAudio)
                                }
                                ServiceStateBus.setLastWebEvent("WebRTC $channel connected")
                                sendJson(
                                    output,
                                    200,
                                    JSONObject()
                                        .put("sessionId", answer.sessionId)
                                        .put("type", answer.type)
                                        .put("sdp", answer.sdp)
                                )
                            } catch (e: Exception) {
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put("error", "WebRTC offer failed: ${e.message}")
                                )
                            }
                        }
                    }

                    method == "POST" && path == "/api/webrtc/ice" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val sessionId = json.optString("sessionId", "")
                        val candidate = json.optString("candidate", "")
                        val sdpMid = json.optString("sdpMid", "")
                        val sdpMLineIndex = json.optInt("sdpMLineIndex", 0)
                        val added = if (sessionId.isNotBlank() && candidate.isNotBlank()) {
                            webRtcHost.addRemoteIceCandidate(sessionId, candidate, sdpMid, sdpMLineIndex)
                        } else {
                            false
                        }
                        sendJson(output, 200, JSONObject().put("added", added))
                    }

                    method == "GET" && path == "/api/webrtc/ice" -> {
                        val query = pathAndQuery.getOrNull(1).orEmpty()
                        val sessionId = query.split("&")
                            .mapNotNull { kv ->
                                val idx = kv.indexOf('=')
                                if (idx > 0 && kv.substring(0, idx) == "sessionId") {
                                    java.net.URLDecoder.decode(kv.substring(idx + 1), "UTF-8")
                                } else null
                            }
                            .firstOrNull().orEmpty()
                        val arr = webRtcHost.drainLocalIceCandidates(sessionId)
                        sendResponse(
                            output,
                            200,
                            "application/json; charset=utf-8",
                            arr.toString().toByteArray(StandardCharsets.UTF_8)
                        )
                    }

                    method == "POST" && path == "/api/webrtc/close" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val sessionId = json.optString("sessionId", "")
                        val channel = json.optString("channel", "")
                        when {
                            sessionId.isNotBlank() -> webRtcHost.closeSessionById(sessionId)
                            channel.isNotBlank() -> webRtcHost.closeChannel(channel)
                            else -> webRtcHost.closeAll()
                        }
                        sendJson(output, 200, JSONObject().put("ok", true))
                    }

                    method == "POST" && path == "/api/camera/start" -> {
                        if (!hasPerm(Manifest.permission.CAMERA)) {
                            ServiceStateBus.setLastWebEvent("Camera permission not granted on mobile")
                            sendJson(output, 403, JSONObject().put("error", "Camera permission not granted on mobile"))
                        } else {
                            ServiceStateBus.setLastWebEvent("Starting Remote Camera...")
                            RemoteBridgeActivity.launchViaBridgeOrDirect(
                                context = context,
                                action = RemoteBridgeActivity.ACTION_CAMERA
                            )
                            val ready = awaitServiceCondition(1500L) {
                                ServiceStateBus.state.value.isCameraStreaming
                            }
                            if (ready) {
                                ServiceStateBus.setLastWebEvent("Camera started by ${session.email}")
                                sendJson(output, 200, JSONObject().put("message", "Remote Camera started"))
                            } else {
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Camera"
                                sendJson(output, 409, JSONObject().put("error", reason))
                            }
                        }
                    }

                    method == "POST" && path == "/api/camera/stop" -> {
                        RemoteCameraService.stop(context)
                        ServiceStateBus.setLastWebEvent("Camera stopped from Web")
                        sendJson(output, 200, JSONObject().put("message", "Remote Camera stopped"))
                    }

                    method == "POST" && path == "/api/screen/start" -> {
                        if (ServiceStateBus.state.value.isScreenMonitoring) {
                            sendJson(output, 200, JSONObject().put("message", "Screen Monitor already active"))
                        } else {
                            val openedImmediately = ScreenConsentActivity.launch(context)
                            if (openedImmediately) {
                                ServiceStateBus.setLastWebEvent("Screen share prompt opened on device")
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put("message", "Screen share prompt opened on mobile device")
                                )
                            } else {
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put(
                                        "error",
                                        "Tap the DroidLink notification at the top of your phone to approve Screen Share (or enable Accessibility Service)"
                                    )
                                )
                            }
                        }
                    }

                    method == "POST" && path == "/api/screen/stop" -> {
                        ScreenMonitorService.stop(context)
                        ServiceStateBus.setLastWebEvent("Screen Monitor stopped from Web")
                        sendJson(output, 200, JSONObject().put("message", "Screen Monitor stopped"))
                    }

                    method == "POST" && path == "/api/recording/start" -> {
                        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
                            ServiceStateBus.setLastWebEvent("Microphone permission not granted on mobile")
                            sendJson(output, 403, JSONObject().put("error", "Microphone permission not granted on mobile"))
                        } else {
                            val json = runCatching {
                                JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            }.getOrNull()
                            val modeStr = json?.optString("mode") ?: CallMode.ONLINE_VOIP.name
                            val mode = runCatching { CallMode.valueOf(modeStr) }.getOrDefault(CallMode.ONLINE_VOIP)
                            ServiceStateBus.setLastWebEvent("Starting Call Recording...")
                            RemoteBridgeActivity.launchViaBridgeOrDirect(
                                context = context,
                                action = RemoteBridgeActivity.ACTION_RECORDING,
                                callMode = mode.name
                            )
                            val ready = awaitServiceCondition(1300L) {
                                ServiceStateBus.state.value.isCallRecording
                            }
                            if (ready) {
                                ServiceStateBus.setLastWebEvent("Call recording started from Web")
                                sendJson(output, 200, JSONObject().put("message", "Recording started ($mode)"))
                            } else {
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Recording"
                                sendJson(output, 409, JSONObject().put("error", reason))
                            }
                        }
                    }

                    method == "POST" && path == "/api/recording/stop" -> {
                        CallRecorderService.stop(context)
                        ServiceStateBus.setLastWebEvent("Call recording stopped & queued from Web")
                        sendJson(output, 200, JSONObject().put("message", "Recording stopped & synced"))
                    }

                    method == "POST" && path == "/api/mic/start" -> {
                        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
                            ServiceStateBus.setLastWebEvent("Microphone permission not granted on mobile")
                            sendJson(output, 403, JSONObject().put("error", "Microphone permission not granted on mobile"))
                        } else {
                            ServiceStateBus.setLastWebEvent("Starting Remote Mic Exchange...")
                            RemoteBridgeActivity.launchViaBridgeOrDirect(
                                context = context,
                                action = RemoteBridgeActivity.ACTION_MIC
                            )
                            val ready = awaitServiceCondition(1300L) {
                                ServiceStateBus.state.value.isMicExchangeActive
                            }
                            if (ready) {
                                ServiceStateBus.setLastWebEvent("Remote Mic Exchange started by ${session.email}")
                                sendJson(output, 200, JSONObject().put("message", "Remote Mic Exchange started"))
                            } else {
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Mic"
                                sendJson(output, 409, JSONObject().put("error", reason))
                            }
                        }
                    }

                    method == "POST" && path == "/api/mic/stop" -> {
                        RemoteMicService.stop(context)
                        ServiceStateBus.setLastWebEvent("Remote Mic Exchange stopped from Web")
                        sendJson(output, 200, JSONObject().put("message", "Remote Mic Exchange stopped"))
                    }

                    method == "POST" && path == "/api/mic/mute" -> {
                        if (!ServiceStateBus.state.value.isMicExchangeActive) {
                            sendJson(output, 409, JSONObject().put("error", "Start Remote Mic Exchange first"))
                        } else {
                            RemoteMicService.toggleMute(context)
                            sendJson(output, 200, JSONObject().put("message", "Mic mute toggled"))
                        }
                    }

                    method == "POST" && path == "/api/mic/speaker" -> {
                        if (!ServiceStateBus.state.value.isMicExchangeActive) {
                            sendJson(output, 409, JSONObject().put("error", "Start Remote Mic Exchange first"))
                        } else {
                            RemoteMicService.toggleSpeaker(context)
                            sendJson(output, 200, JSONObject().put("message", "Speakerphone toggled"))
                        }
                    }

                    method == "GET" && path == "/api/screen/stream" -> {
                        sock.soTimeout = 0
                        streamMjpeg(
                            output = output,
                            isActiveCheck = { running && ServiceStateBus.state.value.isScreenMonitoring },
                            frameProvider = { ServiceStateBus.latestScreenFrame },
                            seqProvider = { ServiceStateBus.screenFrameSeq.get() }
                        )
                    }

                    method == "GET" && path == "/api/screen/frame" -> {
                        val frame = ServiceStateBus.latestScreenFrame
                        if (frame != null) {
                            sendResponse(output, 200, "image/jpeg", frame)
                        } else {
                            sendJson(output, 404, JSONObject().put("error", "No screen frame"))
                        }
                    }

                    method == "GET" && path == "/api/camera/stream" -> {
                        sock.soTimeout = 0
                        streamMjpeg(
                            output = output,
                            isActiveCheck = { running && ServiceStateBus.state.value.isCameraStreaming },
                            frameProvider = { ServiceStateBus.latestCameraFrame },
                            seqProvider = { ServiceStateBus.cameraFrameSeq.get() }
                        )
                    }

                    method == "GET" && path == "/api/camera/snapshot" -> {
                        val frame = ServiceStateBus.latestCameraFrame
                        if (frame != null) {
                            val header = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: image/jpeg\r\n" +
                                    "Content-Disposition: attachment; filename=\"droidlink_cam.jpg\"\r\n" +
                                    "Content-Length: ${frame.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(StandardCharsets.UTF_8)
                            output.write(header)
                            output.write(frame)
                            output.flush()
                        } else {
                            sendJson(output, 404, JSONObject().put("error", "Camera not active"))
                        }
                    }

                    method == "POST" && path == "/api/camera/switch" -> {
                        RemoteCameraService.switchLens(context)
                        sendJson(output, 200, JSONObject().put("message", "Camera lens switched"))
                    }

                    method == "POST" && path == "/api/camera/torch" -> {
                        RemoteCameraService.toggleTorch(context)
                        sendJson(output, 200, JSONObject().put("message", "Torch toggled"))
                    }

                    method == "POST" && path == "/api/control/tap" -> {
                        val service = RemoteControlAccessibilityService.instance
                        if (service == null) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "Enable DroidLink Accessibility Service on device")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val x = json.optDouble("x", 0.5).toFloat()
                            val y = json.optDouble("y", 0.5).toFloat()
                            val ok = service.performTap(x, y)
                            sendJson(output, 200, JSONObject().put("dispatched", ok))
                        }
                    }

                    method == "POST" && path == "/api/control/swipe" -> {
                        val service = RemoteControlAccessibilityService.instance
                        if (service == null) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "Enable DroidLink Accessibility Service on device")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val ok = service.performSwipe(
                                normX1 = json.optDouble("x1", 0.5).toFloat(),
                                normY1 = json.optDouble("y1", 0.7).toFloat(),
                                normX2 = json.optDouble("x2", 0.5).toFloat(),
                                normY2 = json.optDouble("y2", 0.3).toFloat(),
                                durationMs = json.optLong("duration", 280L)
                            )
                            sendJson(output, 200, JSONObject().put("dispatched", ok))
                        }
                    }

                    method == "POST" && path == "/api/control/action" -> {
                        val service = RemoteControlAccessibilityService.instance
                        if (service == null) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "Enable DroidLink Accessibility Service on device")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val action = json.optString("action", "HOME")
                            val ok = service.performGlobalNav(action)
                            sendJson(
                                output,
                                200,
                                JSONObject().put("dispatched", ok).put("message", "Action $action sent")
                            )
                        }
                    }

                    method == "GET" && path == "/api/recordings" -> {
                        val list = runBlocking { repository.recordingsFlow.first() }
                        val arr = JSONArray()
                        list.forEach { rec ->
                            arr.put(
                                JSONObject().apply {
                                    put("id", rec.id)
                                    put("title", rec.title)
                                    put("phoneNumber", rec.phoneNumber)
                                    put("callMode", rec.callMode)
                                    put("durationMs", rec.durationMs)
                                    put("fileSizeBytes", rec.fileSizeBytes)
                                    put("createdAt", rec.createdAt)
                                    put("syncStatus", rec.syncStatus)
                                    put("remoteUrl", rec.remoteUrl ?: "")
                                }
                            )
                        }
                        sendResponse(
                            output,
                            200,
                            "application/json; charset=utf-8",
                            arr.toString().toByteArray(StandardCharsets.UTF_8)
                        )
                    }

                    method == "GET" && path.startsWith("/api/recordings/") && path.endsWith("/audio") -> {
                        val id = path.removePrefix("/api/recordings/")
                            .removeSuffix("/audio")
                            .toLongOrNull()
                        val rec = id?.let { runBlocking { repository.getRecordingById(it) } }
                        val file = rec?.let { File(it.filePath) }
                        if (file != null && file.exists()) {
                            val header = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: audio/mp4\r\n" +
                                    "Content-Length: ${file.length()}\r\n" +
                                    "Accept-Ranges: none\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(StandardCharsets.UTF_8)
                            output.write(header)
                            FileInputStream(file).use { fis ->
                                val buf = ByteArray(8192)
                                while (true) {
                                    val n = fis.read(buf)
                                    if (n <= 0) break
                                    output.write(buf, 0, n)
                                }
                            }
                            output.flush()
                        } else {
                            sendJson(output, 404, JSONObject().put("error", "Recording audio missing"))
                        }
                    }

                    method == "POST" && path == "/api/recordings/sync" -> {
                        val count = runBlocking { repository.syncAllPending() }
                        sendJson(
                            output,
                            200,
                            JSONObject().put("synced", count).put("message", "Synced $count recording(s)")
                        )
                    }

                    else -> sendJson(output, 404, JSONObject().put("error", "Not found"))
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun awaitServiceCondition(maxWaitMs: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            runBlocking { delay(90L) }
        }
        return predicate()
    }

    private fun extractSessionToken(headers: Map<String, String>, query: String): String? {
        val auth = headers["authorization"]
        if (auth != null && auth.startsWith("Bearer ", ignoreCase = true)) {
            return auth.substring(7).trim()
        }
        val cookieHeader = headers["cookie"].orEmpty()
        for (part in cookieHeader.split(';')) {
            val trimmed = part.trim()
            if (trimmed.startsWith("droidlink_sid=")) {
                return trimmed.removePrefix("droidlink_sid=").trim()
            }
        }
        if (query.isNotBlank()) {
            for (kv in query.split('&')) {
                val idx = kv.indexOf('=')
                if (idx > 0 && kv.substring(0, idx) == "token") {
                    val decoded = runCatching {
                        java.net.URLDecoder.decode(kv.substring(idx + 1), "UTF-8")
                    }.getOrNull()
                    if (!decoded.isNullOrBlank()) return decoded.trim()
                }
            }
        }
        return null
    }

    private fun authenticateRequest(method: String, headers: Map<String, String>, query: String): AuthSession? {
        val authHeader = headers["authorization"]
        val hasBearer = authHeader != null && authHeader.startsWith("Bearer ", ignoreCase = true)
        if (method != "GET" && !hasBearer && headers["x-requested-with"] != "DroidLink") {
            return null
        }
        val token = extractSessionToken(headers, query)
        return repository.authManager.validateToken(token)
    }

    private fun sendAuthSuccess(output: OutputStream, session: AuthSession) {
        val json = JSONObject()
            .put("token", session.token)
            .put("email", session.email)
            .put("displayName", session.displayName)
        sendResponse(
            output = output,
            code = 200,
            contentType = "application/json; charset=utf-8",
            bytes = json.toString().toByteArray(StandardCharsets.UTF_8),
            extraHeaders = listOf("Set-Cookie: droidlink_sid=${session.token}; HttpOnly; SameSite=Strict; Path=/")
        )
    }

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun readBatteryInfo(): Pair<Int, Boolean> {
        val statusIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun readFreeStorageMb(): Long {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    private fun streamMjpeg(
        output: OutputStream,
        isActiveCheck: () -> Boolean,
        frameProvider: () -> ByteArray?,
        seqProvider: () -> Long
    ) {
        val boundary = "frame"
        val headers = (
            "HTTP/1.1 200 OK\r\n" +
                "Cache-Control: no-cache, private\r\n" +
                "Pragma: no-cache\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=$boundary\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.UTF_8)
        output.write(headers)
        output.flush()

        var lastSeq = -1L
        while (isActiveCheck()) {
            val seq = seqProvider()
            val frame = frameProvider()
            if (frame != null && seq != lastSeq) {
                lastSeq = seq
                val partHeader = (
                    "--$boundary\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${frame.size}\r\n\r\n"
                    ).toByteArray(StandardCharsets.UTF_8)
                output.write(partHeader)
                output.write(frame)
                output.write("\r\n".toByteArray(StandardCharsets.UTF_8))
                output.flush()
            } else {
                runBlocking { delay(40L) }
            }
        }
    }

    private fun sendJson(output: OutputStream, code: Int, json: JSONObject) {
        sendResponse(
            output = output,
            code = code,
            contentType = "application/json; charset=utf-8",
            bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun sendResponse(
        output: OutputStream,
        code: Int,
        contentType: String,
        bytes: ByteArray,
        extraHeaders: List<String> = emptyList()
    ) {
        val statusText = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            else -> "Error"
        }
        val extra = if (extraHeaders.isEmpty()) "" else extraHeaders.joinToString("\r\n", postfix = "\r\n")
        val header = (
            "HTTP/1.1 $code $statusText\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                extra +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.UTF_8)
        output.write(header)
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }
}
