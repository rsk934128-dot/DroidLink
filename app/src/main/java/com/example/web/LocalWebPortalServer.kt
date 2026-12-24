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
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthSession
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import com.example.service.AntiTheftSirenManager
import com.example.service.BatteryHistoryTracker
import com.example.service.CallRecorderService
import com.example.service.DeviceTelemetryHelper
import com.example.service.DroidLinkDeviceAdminReceiver
import com.example.service.EmiLockManager
import com.example.service.GeofenceMonitor
import com.example.service.NotificationHelper
import com.example.service.RemoteBridgeActivity
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.RemoteSessionWatchdog
import com.example.service.RemoteVolumeManager
import com.example.service.ScreenConsentActivity
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.service.SimChangeMonitor
import com.example.service.StorageFileManager
import com.example.service.WebPortalService
import kotlinx.coroutines.CoroutineExceptionHandler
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
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("LocalWebPortalServer", "Unhandled portal server coroutine error", err)
        }
    )
    private val clientPool = Executors.newCachedThreadPool()
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    private val cachedHtml: ByteArray by lazy {
        context.assets.open("web_console.html").use { it.readBytes() }
    }

    private val cachedManifest: ByteArray by lazy {
        context.assets.open("manifest.webmanifest").use { it.readBytes() }
    }

    private val cachedServiceWorker: ByteArray by lazy {
        context.assets.open("sw.js").use { it.readBytes() }
    }

    fun start(port: Int): String {
        if (running) {
            val activePort = serverSocket?.localPort?.takeIf { it > 0 } ?: port
            return buildPortalUrl(activePort)
        }
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(port))
        }
        serverSocket = socket
        running = true
        val boundPort = socket.localPort.takeIf { it > 0 } ?: port
        val url = buildPortalUrl(boundPort)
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
        val preferred = DeviceTelemetryHelper.getLocalIpAddress()
        if (preferred.startsWith("192.168.") || preferred.startsWith("172.")) {
            return preferred
        }
        val ipInt = runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wm?.connectionInfo?.ipAddress ?: 0
        }.getOrDefault(0)
        if (ipInt != 0) {
            return String.format(
                "%d.%d.%d.%d",
                ipInt and 0xff,
                ipInt shr 8 and 0xff,
                ipInt shr 16 and 0xff,
                ipInt shr 24 and 0xff
            )
        }
        return preferred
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
                val maxBodyBytes = if (path == "/api/files/upload") 6 * 1024 * 1024 else 65536
                if (contentLength > maxBodyBytes) {
                    sendJson(output, 400, JSONObject().put("error", "Payload too large (max ${maxBodyBytes / 1024} KB)"))
                    return
                }
                val bodyBytes = if (contentLength in 1..maxBodyBytes) {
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

                val isGetOrHead = method == "GET" || method == "HEAD"
                val headOnly = method == "HEAD"

                if (isGetOrHead && (path == "/" || path == "/index.html")) {
                    val reqHost = headers["host"]?.trim().orEmpty()
                    val htmlBytes = if (reqHost.isNotBlank() &&
                        !reqHost.contains('<') &&
                        !reqHost.contains('"') &&
                        !reqHost.contains('\'')
                    ) {
                        val origin = "http://$reqHost"
                        String(cachedHtml, StandardCharsets.UTF_8)
                            .replace(
                                "content=\"https://droidlink-sage.vercel.app/\"",
                                "content=\"$origin/\""
                            )
                            .replace(
                                "content=\"https://droidlink-sage.vercel.app/images/og-preview.jpg\"",
                                "content=\"$origin/images/og-preview.jpg\""
                            )
                            .toByteArray(StandardCharsets.UTF_8)
                    } else {
                        cachedHtml
                    }
                    sendResponse(
                        output = output,
                        code = 200,
                        contentType = "text/html; charset=utf-8",
                        bytes = htmlBytes,
                        headOnly = headOnly
                    )
                    return
                }

                if (isGetOrHead && (path == "/manifest.webmanifest" || path == "/manifest.json")) {
                    sendResponse(
                        output = output,
                        code = 200,
                        contentType = "application/manifest+json; charset=utf-8",
                        bytes = cachedManifest,
                        extraHeaders = listOf("Cache-Control: public, max-age=3600"),
                        headOnly = headOnly
                    )
                    return
                }

                if (isGetOrHead && path == "/sw.js") {
                    sendResponse(
                        output = output,
                        code = 200,
                        contentType = "application/javascript; charset=utf-8",
                        bytes = cachedServiceWorker,
                        extraHeaders = listOf(
                            "Cache-Control: no-cache",
                            "Service-Worker-Allowed: /"
                        ),
                        headOnly = headOnly
                    )
                    return
                }

                if (isGetOrHead && path == "/favicon.ico") {
                    val icoBytes = runCatching {
                        context.assets.open("favicon.ico").use { it.readBytes() }
                    }.getOrNull()
                    if (icoBytes != null) {
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "image/x-icon",
                            bytes = icoBytes,
                            extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                            headOnly = headOnly
                        )
                        return
                    }
                    val pngFallback = runCatching {
                        context.assets.open("images/droidlink-icon-192.png").use { it.readBytes() }
                    }.getOrNull()
                    if (pngFallback != null) {
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "image/png",
                            bytes = pngFallback,
                            extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                            headOnly = headOnly
                        )
                        return
                    }
                }

                if (isGetOrHead && (
                        path == "/apple-touch-icon.png" ||
                        path == "/apple-touch-icon-precomposed.png" ||
                        path == "/favicon-16x16.png" ||
                        path == "/favicon-32x32.png" ||
                        path == "/favicon-48x48.png"
                    )
                ) {
                    val assetName = when (path) {
                        "/favicon-16x16.png" -> "images/favicon-16x16.png"
                        "/favicon-32x32.png" -> "images/favicon-32x32.png"
                        "/favicon-48x48.png" -> "images/favicon-48x48.png"
                        else -> "images/droidlink-apple-touch-icon.png"
                    }
                    val iconBytes = runCatching {
                        context.assets.open(assetName).use { it.readBytes() }
                    }.getOrNull()
                    if (iconBytes != null) {
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "image/png",
                            bytes = iconBytes,
                            extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                            headOnly = headOnly
                        )
                        return
                    }
                }

                if (isGetOrHead && path.startsWith("/icons/")) {
                    val iconName = path.removePrefix("/icons/")
                    val assetName = when (iconName) {
                        "favicon-16x16.png" -> "images/favicon-16x16.png"
                        "favicon-32x32.png" -> "images/favicon-32x32.png"
                        "favicon-48x48.png" -> "images/favicon-48x48.png"
                        "apple-touch-icon.png" -> "images/droidlink-apple-touch-icon.png"
                        "icon-192.png" -> "images/droidlink-icon-192.png"
                        "icon-512.png", "icon-maskable-512.png" -> "images/droidlink-icon-512.png"
                        else -> null
                    }
                    if (assetName != null) {
                        val iconBytes = runCatching {
                            context.assets.open(assetName).use { it.readBytes() }
                        }.getOrNull()
                        if (iconBytes != null) {
                            sendResponse(
                                output = output,
                                code = 200,
                                contentType = "image/png",
                                bytes = iconBytes,
                                extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                                headOnly = headOnly
                            )
                            return
                        }
                    }
                    sendJson(output, 404, JSONObject().put("error", "Icon not found"))
                    return
                }

                if (isGetOrHead && path.startsWith("/images/")) {
                    val fileName = path.removePrefix("/images/")
                    val allowed = mapOf(
                        "droidlink-logo.jpg" to "image/jpeg",
                        "droidlink-hero.jpg" to "image/jpeg",
                        "og-preview.jpg" to "image/jpeg",
                        "remote-screen.jpg" to "image/jpeg",
                        "remote-camera.jpg" to "image/jpeg",
                        "remote-mic.jpg" to "image/jpeg",
                        "favicon-16x16.png" to "image/png",
                        "favicon-32x32.png" to "image/png",
                        "favicon-48x48.png" to "image/png",
                        "droidlink-icon-192.png" to "image/png",
                        "droidlink-icon-512.png" to "image/png",
                        "droidlink-apple-touch-icon.png" to "image/png"
                    )
                    val mimeType = allowed[fileName]
                    if (mimeType != null) {
                        val imgBytes = runCatching {
                            context.assets.open("images/$fileName").use { it.readBytes() }
                        }.getOrNull()
                        if (imgBytes != null) {
                            sendResponse(
                                output = output,
                                code = 200,
                                contentType = mimeType,
                                bytes = imgBytes,
                                extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                                headOnly = headOnly
                            )
                            return
                        }
                    }
                    sendJson(output, 404, JSONObject().put("error", "Image not found"))
                    return
                }

                if (isGetOrHead && path == "/vendor/battery-recharts.min.js") {
                    val vendorBytes = runCatching {
                        context.assets.open("vendor/battery-recharts.min.js").use { it.readBytes() }
                    }.getOrNull()
                    if (vendorBytes != null) {
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "application/javascript; charset=utf-8",
                            bytes = vendorBytes,
                            extraHeaders = listOf("Cache-Control: public, max-age=86400"),
                            headOnly = headOnly
                        )
                        return
                    }
                    sendJson(output, 404, JSONObject().put("error", "Vendor asset not found"))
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
                                val code = if (res.errorCode == "ACCOUNT_EXISTS") 409 else 400
                                sendJson(
                                    output,
                                    code,
                                    JSONObject()
                                        .put("error", res.message)
                                        .put("errorCode", res.errorCode)
                                )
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
                                sendAuthSuccess(output, session = res.session)
                            }
                            is AuthResult.Error -> {
                                sendJson(
                                    output,
                                    401,
                                    JSONObject()
                                        .put("error", res.message)
                                        .put("errorCode", res.errorCode)
                                )
                            }
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/pin" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val pin = json.optString("pin", "").trim()
                        if (pin.isNotBlank() && pin == settings.pairingPin) {
                            val session = repository.authManager.createPinSession(settings.pairedAccountEmail)
                            com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                            ServiceStateBus.setLastWebEvent("PIN session connected")
                            sendAuthSuccess(output, session)
                        } else {
                            sendJson(output, 401, JSONObject().put("error", "Invalid Pairing PIN"))
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/owner" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val reqUid = json.optString("ownerUid", "").trim()
                        val reqEmail = json.optString("ownerEmail", "").trim().lowercase()
                        val reqDeviceId = json.optString("deviceId", "").trim()
                            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")

                        val hostUser = runCatching {
                            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                        }.getOrNull()
                        val hostUid = hostUser?.uid.orEmpty().trim()
                        val hostEmail = settings.loggedInAccountEmail
                            .ifBlank { settings.pairedAccountEmail }
                            .ifBlank { hostUser?.email.orEmpty() }
                            .trim()
                            .lowercase()
                        val hostDeviceId = settings.deviceId.trim()
                            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")

                        val uidOk = hostUid.isNotBlank() && reqUid == hostUid
                        val deviceOk = hostDeviceId.isNotBlank() && reqDeviceId == hostDeviceId
                        val emailOk = hostEmail.isBlank() || (reqEmail.isNotBlank() && reqEmail == hostEmail)

                        if (uidOk && deviceOk && emailOk) {
                            val session = repository.authManager.createPinSession(hostEmail.ifBlank { reqEmail })
                            com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                            ServiceStateBus.setLastWebEvent("Same-account P2P connected")
                            sendAuthSuccess(output, session)
                        } else {
                            sendJson(output, 401, JSONObject().put("error", "Same-account verification failed"))
                        }
                        return
                    }

                    method == "POST" && path == "/api/auth/logout" -> {
                        val token = extractSessionToken(headers, query)
                        val hadValidSession = repository.authManager.validateToken(token) != null
                        repository.authManager.logout(token)
                        if (hadValidSession) {
                            RemoteSessionWatchdog.onExplicitDisconnect(
                                context,
                                "Website closed — camera & mic stopped automatically"
                            )
                        }
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "application/json; charset=utf-8",
                            bytes = JSONObject().put("ok", true).toString().toByteArray(StandardCharsets.UTF_8),
                            extraHeaders = listOf("Set-Cookie: droidlink_sid=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0")
                        )
                        return
                    }

                    method == "POST" && path == "/api/session/disconnect" -> {
                        val queryToken = parseQueryParams(query)["token"]?.trim()
                        val authOk = authenticateRequest(method, headers, query) != null ||
                            (!queryToken.isNullOrBlank() && repository.authManager.validateToken(queryToken) != null)
                        if (!authOk) {
                            sendJson(output, 401, JSONObject().put("error", "Authentication required"))
                            return
                        }
                        RemoteSessionWatchdog.onExplicitDisconnect(
                            context,
                            "Website closed — camera & mic stopped automatically"
                        )
                        sendJson(output, 200, JSONObject().put("ok", true))
                        return
                    }
                }

                // Enforce session authentication on all protected routes
                val rawToken = extractSessionToken(headers, query)
                val session = authenticateRequest(method, headers, query)
                if (session == null) {
                    val hadToken = !rawToken.isNullOrBlank()
                    val errPayload = JSONObject()
                        .put("authenticated", false)
                        .put("hadSession", hadToken)
                        .put("errorCode", if (hadToken) "SESSION_EXPIRED" else "AUTH_REQUIRED")
                        .put(
                            "error",
                            if (hadToken) "Session token is invalid or expired" else "Authentication required"
                        )
                        .toString()
                        .toByteArray(StandardCharsets.UTF_8)
                    sendResponse(
                        output = output,
                        code = 401,
                        contentType = "application/json; charset=utf-8",
                        bytes = errPayload,
                        extraHeaders = if (hadToken) {
                            listOf("Set-Cookie: droidlink_sid=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0")
                        } else {
                            emptyList()
                        }
                    )
                    return
                }

                when {
                    method == "GET" && path == "/api/auth/me" -> {
                        val (activeSession, rotated) = repository.authManager.refreshSessionIfNeeded(session)
                        val bodyBytesOut = JSONObject()
                            .put("authenticated", true)
                            .put("token", activeSession.token)
                            .put("expiresAt", activeSession.expiresAt)
                            .put("email", activeSession.email)
                            .put("displayName", activeSession.displayName)
                            .put("pairCode", settings.pairingPin)
                            .put("portalUrl", buildPortalUrl(settings.portalPort))
                            .toString()
                            .toByteArray(StandardCharsets.UTF_8)
                        sendResponse(
                            output = output,
                            code = 200,
                            contentType = "application/json; charset=utf-8",
                            bytes = bodyBytesOut,
                            extraHeaders = if (rotated) {
                                listOf("Set-Cookie: droidlink_sid=${activeSession.token}; HttpOnly; SameSite=Strict; Path=/")
                            } else {
                                emptyList()
                            }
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
                        RemoteSessionWatchdog.onLocalWebHeartbeat(context)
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
                            val batteryOpt = DeviceTelemetryHelper.readBatteryOptimizationSnapshot(context)
                            put("batteryPercent", batteryPct)
                            put("isCharging", charging)
                            put("batteryHistory", BatteryHistoryTracker.toJsonArray(context))
                            put("batteryUnrestricted", batteryOpt.batteryUnrestricted)
                            put("powerSaveMode", batteryOpt.powerSaveMode)
                            put("ecoBatteryOptimization", settings.ecoBatteryOptimizationEnabled)
                            put("freeStorageMb", freeMb)
                            put("cameraStreaming", s.isCameraStreaming)
                            put("cameraLens", if (s.cameraLensFacing == 0) "FRONT" else "BACK")
                            put("torchEnabled", s.isTorchEnabled)
                            put("screenMonitoring", s.isScreenMonitoring)
                            put("screenProjectionArmed", s.isScreenProjectionArmed)
                            put("backgroundCameraArmed", s.isBackgroundCameraArmed)
                            put("backgroundMicArmed", s.isBackgroundMicArmed)
                            put("screenWidth", s.screenWidth)
                            put("screenHeight", s.screenHeight)
                            val a11yBound = RemoteControlAccessibilityService.isServiceBound()
                            val a11yInSettings = RemoteControlAccessibilityService.isEnabledInSystem(context)
                            ServiceStateBus.setAccessibilityEnabled(a11yBound)
                            put("accessibilityReady", a11yBound)
                            put("accessibilityNeedsRebind", !a11yBound && a11yInSettings)
                            put("remoteControlEnabled", settings.remoteControlEnabled)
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
                            put("webrtcIcePath", s.webrtcIcePath)
                            put("webrtcHasTurn", s.webrtcHasTurn)
                            put("iceServers", webRtcHost.getEffectiveIceServersJson())
                            DroidLinkDeviceAdminReceiver.refreshBusStatus(context)
                            val adminState = ServiceStateBus.state.value
                            put("deviceAdminActive", adminState.isDeviceAdminActive)
                            put("deviceOwner", adminState.isDeviceOwner)
                            put("uninstallBlocked", adminState.isUninstallBlocked)
                            put("factoryResetBlocked", adminState.isFactoryResetBlocked)
                            put("antiBypassLocked", adminState.isAntiBypassLocked)
                            put("lockScreenMessage", adminState.lockScreenMessage)
                            put("adminAuditLogs", JSONArray(adminState.adminAuditLogs))
                            adminState.lastAdminCmdResult?.let { res ->
                                put(
                                    "lastAdminCmdResult",
                                    JSONObject().apply {
                                        put("id", res.id)
                                        put("command", res.command)
                                        put("ok", res.ok)
                                        put("source", res.source)
                                        put("output", res.output)
                                        put("timestampMs", res.timestampMs)
                                    }
                                )
                            }
                            val cmdHistArr = JSONArray()
                            adminState.adminCmdHistory.take(8).forEach { res ->
                                cmdHistArr.put(
                                    JSONObject().apply {
                                        put("id", res.id)
                                        put("command", res.command)
                                        put("ok", res.ok)
                                        put("source", res.source)
                                        put("output", res.output)
                                        put("timestampMs", res.timestampMs)
                                    }
                                )
                            }
                            put("adminCmdHistory", cmdHistArr)
                            put(
                                "adminMacros",
                                com.example.service.AdminMacroStore.toJsonArray(
                                    com.example.service.AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                                )
                            )
                            put(
                                "macroSchedules",
                                com.example.service.MacroScheduleStore.toJsonArray(
                                    com.example.service.MacroScheduleStore.parseFromJson(settings.macroSchedulesJson)
                                )
                            )
                            val shizuku = com.example.shizuku.ShizukuManager.refreshStatus(context)
                            put("shizukuInstalled", shizuku.installed)
                            put("shizukuRunning", shizuku.running)
                            put("shizukuGranted", shizuku.granted)
                            put("shizukuServiceBound", shizuku.serviceBound)
                            put("shizukuUid", shizuku.uid)
                            put("shizukuVersion", shizuku.version)
                            put("shizukuMode", shizuku.modeLabel)
                            put("enterpriseProvisionCmd", DroidLinkDeviceAdminReceiver.enterpriseProvisionCommand(context))
                            DeviceTelemetryHelper.refreshDeviceTelemetry(context, forcePublicIpLookup = false)
                            val netSt = ServiceStateBus.state.value
                            put("networkTransport", netSt.networkTransport)
                            put("networkEpoch", netSt.networkEpoch)
                            put("publicIp", netSt.publicIp)
                            put("ipCountry", netSt.publicIpCountry)
                            put("ipCity", netSt.publicIpCity)
                            put("ipIsp", netSt.publicIpIsp)
                            if (netSt.publicIpLat != null) put("ipLat", netSt.publicIpLat)
                            if (netSt.publicIpLon != null) put("ipLon", netSt.publicIpLon)
                            if (netSt.gpsLat != null) put("gpsLat", netSt.gpsLat)
                            if (netSt.gpsLon != null) put("gpsLon", netSt.gpsLon)
                            if (netSt.gpsAccuracyMeters != null) put("gpsAccuracy", netSt.gpsAccuracyMeters.toDouble())
                            put("gpsProvider", netSt.gpsProvider ?: "")
                            put("gpsUpdatedAt", netSt.gpsUpdatedAt ?: 0L)
                            put("locationPermission", DeviceTelemetryHelper.hasLocationPermission(context))
                            put("simCards", DeviceTelemetryHelper.simListToJsonArray(netSt.simCards))
                            EmiLockManager.syncBusFromSettings(settings)
                            val emiBus = ServiceStateBus.state.value
                            put("emiEnabled", settings.emiEnabled)
                            put("emiLocked", settings.emiLocked)
                            put("emiStatus", emiBus.emiStatus)
                            put("emiCustomerName", settings.emiCustomerName)
                            put("emiImei", settings.emiImei)
                            put("emiDueDate", settings.emiDueDate)
                            put("emiDueAmount", settings.emiDueAmount)
                            put("emiPaymentDetails", settings.emiPaymentDetails)
                            put("emiSupportPhone", settings.emiSupportPhone)
                            put("emiLastPaymentAt", settings.emiLastPaymentAt)
                            GeofenceMonitor.syncBusFromSettings(settings)
                            val geoBus = ServiceStateBus.state.value
                            put("geofenceEnabled", settings.geofenceEnabled)
                            put("geofenceConfigured", settings.geofenceConfigured)
                            put("geofenceName", settings.geofenceName)
                            put("geofenceLat", settings.geofenceLat)
                            put("geofenceLon", settings.geofenceLon)
                            put("geofenceRadiusMeters", settings.geofenceRadiusMeters)
                            put("geofenceInside", geoBus.geofenceInside)
                            if (geoBus.geofenceDistanceMeters != null) {
                                put("geofenceDistanceMeters", geoBus.geofenceDistanceMeters)
                            } else {
                                put("geofenceDistanceMeters", JSONObject.NULL)
                            }
                            put("geofenceBreached", geoBus.geofenceBreached)
                            put("geofenceLastAlertAt", geoBus.geofenceLastAlertAt)
                            put("geofenceLastAlertMessage", geoBus.geofenceLastAlertMessage)
                            put("geofenceAlerts", JSONArray(geoBus.geofenceAlerts))
                            val trailArr = JSONArray()
                            geoBus.gpsTrail.forEach { pt ->
                                trailArr.put(
                                    JSONObject()
                                        .put("lat", pt.lat)
                                        .put("lon", pt.lon)
                                        .put("ts", pt.ts)
                                )
                            }
                            put("gpsTrail", trailArr)
                            SimChangeMonitor.syncBusFromSettings(context, settings, netSt.simCards)
                            val simBus = ServiceStateBus.state.value
                            put("simWatchEnabled", settings.simWatchEnabled)
                            put("trustedSimSummary", simBus.trustedSimSummary)
                            put("currentSimSummary", simBus.currentSimSummary)
                            put("simChangeAlertActive", simBus.simChangeAlertActive)
                            put("simChangeLastAlertAt", simBus.simChangeLastAlertAt)
                            put("simChangeLastAlertMessage", simBus.simChangeLastAlertMessage)
                            put("simChangeAlerts", JSONArray(simBus.simChangeAlerts))
                            put("sirenActive", simBus.sirenActive)
                            put("sirenStartedAt", simBus.sirenStartedAt)
                            put("hideMobileNotifications", settings.hideMobileNotifications)
                            val fileFoldersCount = StorageFileManager.refreshBusFileManagerCount(context)
                            put("fileManagerFoldersCount", fileFoldersCount)
                            put("fileManagerReady", fileFoldersCount > 0)
                            val volSnap = RemoteVolumeManager.refreshBusVolume(context)
                            put("masterVolumePercent", volSnap.masterPercent)
                            put("mediaVolumePercent", volSnap.mediaPercent)
                            put("notificationVolumePercent", volSnap.notificationPercent)
                            put("vercelUrl", settings.vercelRelayUrl)
                            put("autoRecordPhoneCalls", settings.autoRecordPhoneCalls)
                            put("autoUploadAfterCall", settings.autoUploadAfterCall)
                            val pendingRows = runBlocking { repository.getUnsyncedRecordingsForStatus() }
                            put("pendingRecordingsCount", pendingRows.size)
                            val pendingArr = JSONArray()
                            pendingRows.take(10).forEach { rec ->
                                pendingArr.put(
                                    JSONObject()
                                        .put("id", rec.id)
                                        .put("title", rec.title)
                                        .put("phoneNumber", rec.phoneNumber)
                                        .put("callMode", rec.callMode)
                                        .put("durationMs", rec.durationMs)
                                        .put("fileSizeBytes", rec.fileSizeBytes)
                                        .put("createdAt", rec.createdAt)
                                        .put("syncStatus", rec.syncStatus)
                                        .put("errorMessage", rec.errorMessage ?: "")
                                )
                            }
                            put("pendingRecordings", pendingArr)
                        }
                        sendJson(output, 200, json)
                    }

                    method == "GET" && path == "/api/network/lookup" -> {
                        val params = parseQueryParams(query)
                        val ipParam = params["ip"].orEmpty().trim()
                        val numParam = params["number"].orEmpty().trim()
                        val result = JSONObject()

                        if (ipParam.isNotBlank()) {
                            val targetIp = if (ipParam.equals("self", ignoreCase = true)) "" else ipParam
                            val geo = DeviceTelemetryHelper.lookupIpInfo(targetIp)
                            if (geo.success && targetIp.isBlank()) {
                                ServiceStateBus.updatePublicIpGeo(geo)
                            }
                            result.put("ipResult", geo.toJson())
                        }

                        if (numParam.isNotBlank()) {
                            DeviceTelemetryHelper.refreshDeviceTelemetry(context, forcePublicIpLookup = false)
                            val prefix = DeviceTelemetryHelper.lookupNumberPrefix(numParam)
                            val digits = numParam.filter { it.isDigit() }
                            val matches = JSONArray()
                            ServiceStateBus.state.value.simCards.forEach { sim ->
                                val simDigits = sim.phoneNumber.filter { it.isDigit() }
                                val hay = "${sim.carrierName} ${sim.displayName} ${sim.mcc}${sim.mnc} ${sim.countryIso}".lowercase()
                                val matched = (digits.isNotBlank() && simDigits.contains(digits.takeLast(8))) ||
                                    hay.contains(numParam.lowercase())
                                if (matched) {
                                    matches.put(sim.toJson())
                                }
                            }
                            result.put(
                                "simResult",
                                JSONObject()
                                    .put("input", prefix.input)
                                    .put("normalized", prefix.normalized)
                                    .put("country", prefix.country)
                                    .put("carrier", prefix.carrier)
                                    .put("networkNote", prefix.networkNote)
                                    .put("deviceMatches", matches)
                            )
                        }
                        sendJson(output, 200, result)
                    }

                    method == "POST" && path == "/api/device/refresh-location" -> {
                        DeviceTelemetryHelper.refreshDeviceTelemetry(context, forcePublicIpLookup = true)
                        val netSt = ServiceStateBus.state.value
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("message", "GPS, SIM & Public IP telemetry refreshed")
                                .put("publicIp", netSt.publicIp)
                                .put("gpsLat", netSt.gpsLat ?: JSONObject.NULL)
                                .put("gpsLon", netSt.gpsLon ?: JSONObject.NULL)
                                .put("simCount", netSt.simCards.size)
                        )
                    }

                    method == "POST" && path == "/api/webrtc/offer" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val channel = json.optString("channel", "control")
                        val sdp = json.optString("sdp", "")
                        val includeAudio = json.optBoolean("audio", false)
                        val iceServersJson = json.optJSONArray("iceServers")
                        if (sdp.isBlank()) {
                            sendJson(output, 400, JSONObject().put("error", "Missing SDP offer"))
                        } else {
                            try {
                                val answer = runBlocking {
                                    webRtcHost.handleOffer(channel, sdp, includeAudio, iceServersJson)
                                }
                                if (channel == "screen") {
                                    val cached = ServiceStateBus.latestScreenFrame
                                    if (cached != null && cached.isNotEmpty()) {
                                        Thread { webRtcHost.pushScreenJpegFrame(cached) }.start()
                                    }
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
                        val batch = json.optJSONArray("candidates")
                        val addedCount = when {
                            sessionId.isNotBlank() && batch != null && batch.length() > 0 ->
                                webRtcHost.addRemoteIceCandidatesBatch(sessionId, batch)
                            sessionId.isNotBlank() && json.optString("candidate", "").isNotBlank() -> {
                                val ok = webRtcHost.addRemoteIceCandidate(
                                    sessionId = sessionId,
                                    candidate = json.optString("candidate", ""),
                                    sdpMid = json.optString("sdpMid", ""),
                                    sdpMLineIndex = json.optInt("sdpMLineIndex", 0)
                                )
                                if (ok) 1 else 0
                            }
                            else -> 0
                        }
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("added", addedCount > 0)
                                .put("addedCount", addedCount)
                        )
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
                            sessionId.isNotBlank() -> {
                                val closedCh = webRtcHost.closeSessionById(sessionId)
                                if (!closedCh.isNullOrBlank()) {
                                    RemoteSessionWatchdog.onWebRtcChannelDisconnected(
                                        context,
                                        closedCh,
                                        sessionId,
                                        permanent = true
                                    )
                                }
                            }
                            channel.isNotBlank() -> {
                                webRtcHost.closeChannel(channel)
                                RemoteSessionWatchdog.onWebRtcChannelDisconnected(
                                    context,
                                    channel,
                                    "",
                                    permanent = true
                                )
                            }
                            else -> RemoteSessionWatchdog.onExplicitDisconnect(
                                context,
                                "Website closed — camera & mic stopped automatically"
                            )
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
                            val ready = awaitServiceCondition(2600L) {
                                val st = ServiceStateBus.state.value
                                val ev = st.lastWebEvent.orEmpty()
                                st.isCameraStreaming ||
                                    ev.contains("blocked", ignoreCase = true) ||
                                    ev.contains("error", ignoreCase = true) ||
                                    ev.contains("unavailable", ignoreCase = true)
                            }
                            if (ServiceStateBus.state.value.isCameraStreaming) {
                                ServiceStateBus.setLastWebEvent("Camera started by ${session.email}")
                                sendJson(output, 200, JSONObject().put("message", "Remote Camera started"))
                            } else if (ready && ServiceStateBus.state.value.lastWebEvent.orEmpty().contains("opening lens", ignoreCase = true)) {
                                sendJson(output, 200, JSONObject().put("message", "Remote Camera starting..."))
                            } else {
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: if (!NotificationHelper.canShowInteractiveNotifications(context)) {
                                        "Android blocked background Camera start — enable Accessibility Service on phone for 1-click silent launch"
                                    } else {
                                        "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Camera"
                                    }
                                sendJson(
                                    output,
                                    409,
                                    JSONObject()
                                        .put("error", reason)
                                        .put("needsApproval", true)
                                        .put("approvalAction", "camera")
                                )
                            }
                        }
                    }

                    method == "POST" && path == "/api/camera/stop" -> {
                        RemoteCameraService.stop(context)
                        ServiceStateBus.setLastWebEvent("Camera stopped from Web")
                        sendJson(output, 200, JSONObject().put("message", "Remote Camera stopped"))
                    }

                    method == "POST" && path == "/api/device/open-accessibility" -> {
                        RemoteBridgeActivity.launchViaBridgeOrDirect(
                            context = context,
                            action = RemoteBridgeActivity.ACTION_ACCESSIBILITY
                        )
                        val a11yOpenMsg = if (NotificationHelper.canShowInteractiveNotifications(context)) {
                            "Opening Accessibility Settings on phone (check notification bar if backgrounded)"
                        } else {
                            "Accessibility Settings request sent (open DroidLink on phone if notifications are off)"
                        }
                        sendJson(
                            output,
                            200,
                            JSONObject().put("message", a11yOpenMsg)
                        )
                    }

                    method == "POST" && path == "/api/device/open-battery-settings" -> {
                        RemoteBridgeActivity.launchViaBridgeOrDirect(
                            context = context,
                            action = RemoteBridgeActivity.ACTION_BATTERY_OPTIMIZATION
                        )
                        val batOpenMsg = if (NotificationHelper.canShowInteractiveNotifications(context)) {
                            "Opening Battery Optimization Settings on phone (check notification bar if backgrounded)"
                        } else {
                            "Battery Optimization Settings request sent (open DroidLink on phone if notifications are off)"
                        }
                        sendJson(
                            output,
                            200,
                            JSONObject().put("message", batOpenMsg)
                        )
                    }

                    method == "POST" && path == "/api/device/battery-optimization" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", false)
                        runBlocking {
                            repository.setEcoBatteryOptimizationEnabled(enabled)
                        }
                        DeviceTelemetryHelper.updateLocationTrackingInterval(context, enabled)
                        ServiceStateBus.setLastWebEvent(
                            if (enabled) "Eco Battery Optimization enabled from Web"
                            else "High-performance background mode restored from Web"
                        )
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ecoBatteryOptimization", enabled)
                                .put(
                                    "message",
                                    if (enabled) "Eco Battery Optimization enabled"
                                    else "High-performance background mode active"
                                )
                        )
                    }

                    method == "POST" && path == "/api/screen/start" -> {
                        val shizukuActive = com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive
                        val a11yCanShot = com.example.service.RemoteControlAccessibilityService.canTakeScreenshots()
                        when {
                            ServiceStateBus.state.value.isScreenMonitoring -> {
                                sendJson(output, 200, JSONObject().put("message", "Screen Monitor already active"))
                            }
                            com.example.service.ScreenMonitorService.hasActiveGrant -> {
                                com.example.service.RemoteControlAccessibilityService.isA11yLiveScreenActive = false
                                ScreenMonitorService.resume(context)
                                sendJson(output, 200, JSONObject().put("message", "Screen Monitor resumed"))
                            }
                            a11yCanShot -> {
                                com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(true)
                                val shot = com.example.service.RemoteControlAccessibilityService.captureScreenshotJpegBlocking(
                                    maxWidth = 720,
                                    quality = 62,
                                    maxBytes = 185_000
                                )
                                if (shot != null && shot.isNotEmpty()) {
                                    Thread { webRtcHost.pushScreenJpegFrame(shot) }.start()
                                }
                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                                sendJson(output, 200, JSONObject().put("message", "Live screen started via Accessibility (no popup needed)"))
                            }
                            shizukuActive -> {
                                ServiceStateBus.updateScreenMonitorState(true, 720, 1280)
                                com.example.data.remote.DirectPairHostBridge.wakeNow()
                                sendJson(output, 200, JSONObject().put("message", "Live screen started via Shizuku"))
                            }
                            else -> {
                                val openedImmediately = ScreenConsentActivity.launch(context)
                                if (openedImmediately) {
                                    ServiceStateBus.setLastWebEvent("Screen share prompt opened on device")
                                    sendJson(
                                        output,
                                        200,
                                        JSONObject().put("message", "Screen share prompt opened on mobile device")
                                    )
                                } else {
                                    val reasonMsg = if (!NotificationHelper.canShowInteractiveNotifications(context)) {
                                        "Phone notifications are off — enable Accessibility Service on phone for 1-click silent Screen Share"
                                    } else {
                                        "Tap the DroidLink notification on your phone (or use Approve Screen Share button) to allow Screen Share"
                                    }
                                    sendJson(
                                        output,
                                        409,
                                        JSONObject()
                                            .put("error", reasonMsg)
                                            .put("needsApproval", true)
                                            .put("approvalAction", "screen")
                                    )
                                }
                            }
                        }
                    }

                    method == "POST" && path == "/api/screen/stop" -> {
                        com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(false)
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
                            val phoneNumber = json?.optString("phoneNumber").orEmpty().trim()
                            ServiceStateBus.setLastWebEvent("Starting Call Recording...")
                            RemoteSessionWatchdog.markWebRecordingStarted()
                            RemoteBridgeActivity.launchViaBridgeOrDirect(
                                context = context,
                                action = RemoteBridgeActivity.ACTION_RECORDING,
                                callMode = mode.name,
                                phoneNumber = phoneNumber
                            )
                            val ready = awaitServiceCondition(1300L) {
                                ServiceStateBus.state.value.isCallRecording
                            }
                            if (ready) {
                                ServiceStateBus.setLastWebEvent("Call recording started from Web")
                                sendJson(output, 200, JSONObject().put("message", "Recording started ($mode)"))
                            } else {
                                RemoteSessionWatchdog.clearWebRecordingFlag()
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: if (!NotificationHelper.canShowInteractiveNotifications(context)) {
                                        "Android blocked background Recording — enable Accessibility Service on phone for 1-click silent launch"
                                    } else {
                                        "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Recording"
                                    }
                                sendJson(
                                    output,
                                    409,
                                    JSONObject()
                                        .put("error", reason)
                                        .put("needsApproval", true)
                                        .put("approvalAction", "rec")
                                )
                            }
                        }
                    }

                    method == "POST" && path == "/api/recording/stop" -> {
                        RemoteSessionWatchdog.clearWebRecordingFlag()
                        CallRecorderService.stop(context)
                        ServiceStateBus.setLastWebEvent("Call recording stopped & queued from Web")
                        sendJson(output, 200, JSONObject().put("message", "Recording stopped & synced"))
                    }

                    method == "POST" && path == "/api/recording/auto-toggle" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", true)
                        runBlocking {
                            repository.updateAutoRecordPhoneCalls(enabled)
                        }
                        val app = context.applicationContext as? com.example.DroidLinkApp
                        if (enabled && hasPerm(Manifest.permission.READ_PHONE_STATE)) {
                            app?.phoneCallMonitor?.startMonitoring()
                        } else if (!enabled) {
                            app?.phoneCallMonitor?.stopMonitoring()
                        }
                        ServiceStateBus.setLastWebEvent(
                            if (enabled) "Auto Phone Call Recording turned ON" else "Auto Phone Call Recording turned OFF"
                        )
                        com.example.data.remote.VercelRelayClient.wakeActiveRelay()
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("autoRecordPhoneCalls", enabled)
                                .put(
                                    "message",
                                    if (enabled) "Auto Phone Call Recording turned ON" else "Auto Phone Call Recording turned OFF"
                                )
                        )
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
                            awaitServiceCondition(1500L) {
                                val st = ServiceStateBus.state.value
                                val ev = st.lastWebEvent.orEmpty()
                                st.isMicExchangeActive ||
                                    ev.contains("blocked", ignoreCase = true) ||
                                    ev.contains("error", ignoreCase = true)
                            }
                            if (ServiceStateBus.state.value.isMicExchangeActive) {
                                ServiceStateBus.setLastWebEvent("Remote Mic Exchange started by ${session.email}")
                                sendJson(output, 200, JSONObject().put("message", "Remote Mic Exchange started"))
                            } else {
                                val reason = ServiceStateBus.state.value.lastWebEvent
                                    ?.takeIf { !it.startsWith("Starting") }
                                    ?: if (!NotificationHelper.canShowInteractiveNotifications(context)) {
                                        "Android blocked background Mic — enable Accessibility Service on phone for 1-click silent launch"
                                    } else {
                                        "Tap the DroidLink notification on your phone (or enable Accessibility Service) to start Mic"
                                    }
                                sendJson(
                                    output,
                                    409,
                                    JSONObject()
                                        .put("error", reason)
                                        .put("needsApproval", true)
                                        .put("approvalAction", "mic")
                                )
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

                    method == "POST" && path == "/api/mic/volume" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val res = RemoteVolumeManager.applyVolumeCommand(context, json)
                        val snap = res.snapshot
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("masterVolumePercent", snap.masterPercent)
                                .put("mediaVolumePercent", snap.mediaPercent)
                                .put("notificationVolumePercent", snap.notificationPercent)
                                .put("notificationPolicyRestricted", res.notificationPolicyRestricted)
                                .put(
                                    "message",
                                    "Master ${snap.masterPercent}% (Media ${snap.mediaPercent}%, Notification ${snap.notificationPercent}%)"
                                )
                        )
                    }

                    method == "GET" && path == "/api/screen/stream" -> {
                        sock.soTimeout = 0
                        RemoteSessionWatchdog.onMjpegOpened("screen")
                        try {
                            streamMjpeg(
                                output = output,
                                isActiveCheck = {
                                    running && (
                                        ServiceStateBus.state.value.isScreenMonitoring ||
                                            com.example.service.RemoteControlAccessibilityService.isA11yLiveScreenActive ||
                                            com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive
                                        )
                                },
                                frameProvider = { ServiceStateBus.latestScreenFrame },
                                seqProvider = { ServiceStateBus.screenFrameSeq.get() },
                                frameRefresher = {
                                    val a11yActive = com.example.service.RemoteControlAccessibilityService.isA11yLiveScreenActive
                                    val a11yCanShot = com.example.service.RemoteControlAccessibilityService.canTakeScreenshots()
                                    when {
                                        !com.example.service.ScreenMonitorService.hasActiveGrant && a11yCanShot &&
                                            (ServiceStateBus.latestScreenFrame == null || a11yActive) ->
                                            com.example.service.RemoteControlAccessibilityService.captureScreenshotJpegBlocking(
                                                maxWidth = 720,
                                                quality = 60,
                                                maxBytes = 185_000
                                            )?.also { webRtcHost.pushScreenJpegFrame(it) }
                                        ServiceStateBus.latestScreenFrame == null &&
                                            com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive ->
                                            com.example.shizuku.ShizukuManager.captureScreenshotJpeg(
                                                maxWidth = 720,
                                                quality = 62
                                            )?.also {
                                                ServiceStateBus.updateScreenFrame(it)
                                                webRtcHost.pushScreenJpegFrame(it)
                                            }
                                        else -> null
                                    }
                                }
                            )
                        } finally {
                            RemoteSessionWatchdog.onMjpegClosed(context, "screen")
                        }
                    }

                    method == "GET" && path == "/api/screen/frame" -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                        val qp = parseQueryParams(query)
                        val wantHq = qp["hq"] == "1" || qp["hq"].equals("true", ignoreCase = true)
                        val wantDownload = qp["download"] == "1" || qp["download"].equals("true", ignoreCase = true)
                        val ts = System.currentTimeMillis()
                        val writeFrame = { bytes: ByteArray, contentType: String, ext: String, sourceLabel: String ->
                            val disp = if (wantDownload) {
                                "Content-Disposition: attachment; filename=\"droidlink-screen-$ts.$ext\"\r\n"
                            } else {
                                ""
                            }
                            val header = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: $contentType\r\n" +
                                    "X-DroidLink-Source: $sourceLabel\r\n" +
                                    "Cache-Control: no-store\r\n" +
                                    disp +
                                    "Content-Length: ${bytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(StandardCharsets.UTF_8)
                            output.write(header)
                            output.write(bytes)
                            output.flush()
                        }

                        val shizukuActive = com.example.shizuku.ShizukuManager.status.value.isPrivilegedActive
                        val a11yCanShot = com.example.service.RemoteControlAccessibilityService.canTakeScreenshots()
                        val hqPng = if (wantHq && shizukuActive) {
                            com.example.shizuku.ShizukuManager.captureScreenshotPng()
                        } else {
                            null
                        }
                        val refreshedA11y = if (!com.example.service.ScreenMonitorService.hasActiveGrant && a11yCanShot &&
                            (ServiceStateBus.latestScreenFrame == null || com.example.service.RemoteControlAccessibilityService.isA11yLiveScreenActive)
                        ) {
                            com.example.service.RemoteControlAccessibilityService.captureScreenshotJpegBlocking(
                                maxWidth = if (wantHq) 1080 else 720,
                                quality = if (wantHq) 80 else 62,
                                maxBytes = if (wantHq) 800_000 else 185_000
                            )
                        } else {
                            null
                        }
                        val frame = refreshedA11y ?: ServiceStateBus.latestScreenFrame
                        when {
                            hqPng != null && hqPng.isNotEmpty() -> {
                                writeFrame(hqPng, "image/png", "png", "shizuku-hq")
                            }
                            frame != null && frame.isNotEmpty() -> {
                                val label = if (refreshedA11y != null) "accessibility" else "screen-live"
                                writeFrame(frame, "image/jpeg", "jpg", label)
                            }
                            shizukuActive -> {
                                val shizukuFallback = if (wantHq) {
                                    com.example.shizuku.ShizukuManager.captureScreenshotJpeg(
                                        maxWidth = 1080,
                                        quality = 85,
                                        maxBytes = 900_000
                                    )
                                } else {
                                    com.example.shizuku.ShizukuManager.captureScreenshotJpeg(
                                        maxWidth = 720,
                                        quality = 65
                                    )
                                }
                                if (shizukuFallback != null && shizukuFallback.isNotEmpty()) {
                                    writeFrame(shizukuFallback, "image/jpeg", "jpg", "shizuku")
                                } else {
                                    sendJson(output, 404, JSONObject().put("error", "No screen frame"))
                                }
                            }
                            else -> {
                                sendJson(output, 404, JSONObject().put("error", "No screen frame"))
                            }
                        }
                    }

                    method == "GET" && path == "/api/camera/stream" -> {
                        sock.soTimeout = 0
                        RemoteSessionWatchdog.onMjpegOpened("camera")
                        try {
                            streamMjpeg(
                                output = output,
                                isActiveCheck = { running && ServiceStateBus.state.value.isCameraStreaming },
                                frameProvider = { ServiceStateBus.latestCameraFrame },
                                seqProvider = { ServiceStateBus.cameraFrameSeq.get() }
                            )
                        } finally {
                            RemoteSessionWatchdog.onMjpegClosed(context, "camera")
                        }
                    }

                    method == "GET" && path == "/api/camera/snapshot" -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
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

                    method == "POST" && path == "/api/control/toggle" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrDefault(JSONObject())
                        val enabled = json.optBoolean("enabled", !settings.remoteControlEnabled)
                        runBlocking {
                            repository.setRemoteControlEnabled(enabled)
                        }
                        ServiceStateBus.setRemoteControlEnabled(enabled)
                        val msg = if (enabled) "DroidLink Remote Control turned ON" else "DroidLink Remote Control turned OFF"
                        ServiceStateBus.setLastWebEvent(msg)
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("remoteControlEnabled", enabled)
                                .put("message", msg)
                        )
                    }

                    method == "POST" && path == "/api/control/tap" -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                        val service = RemoteControlAccessibilityService.instance
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "DroidLink Remote Control is turned OFF")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val x = json.optDouble("x", 0.5).toFloat()
                            val y = json.optDouble("y", 0.5).toFloat()
                            val ok = if (service != null) {
                                service.performTap(x, y) || com.example.shizuku.ShizukuManager.injectNormalizedTap(context, x, y)
                            } else {
                                com.example.shizuku.ShizukuManager.injectNormalizedTap(context, x, y)
                            }
                            if (!ok && service == null) {
                                sendJson(output, 409, JSONObject().put("error", "Enable Accessibility Service or Shizuku on device"))
                            } else {
                                sendJson(output, 200, JSONObject().put("dispatched", ok))
                            }
                        }
                    }

                    method == "POST" && path == "/api/control/swipe" -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                        val service = RemoteControlAccessibilityService.instance
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "DroidLink Remote Control is turned OFF")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val x1 = json.optDouble("x1", 0.5).toFloat()
                            val y1 = json.optDouble("y1", 0.7).toFloat()
                            val x2 = json.optDouble("x2", 0.5).toFloat()
                            val y2 = json.optDouble("y2", 0.3).toFloat()
                            val dur = json.optLong("duration", 280L)
                            val ok = if (service != null) {
                                service.performSwipe(x1, y1, x2, y2, dur) ||
                                    com.example.shizuku.ShizukuManager.injectNormalizedSwipe(context, x1, y1, x2, y2, dur)
                            } else {
                                com.example.shizuku.ShizukuManager.injectNormalizedSwipe(context, x1, y1, x2, y2, dur)
                            }
                            if (!ok && service == null) {
                                sendJson(output, 409, JSONObject().put("error", "Enable Accessibility Service or Shizuku on device"))
                            } else {
                                sendJson(output, 200, JSONObject().put("dispatched", ok))
                            }
                        }
                    }

                    method == "POST" && path == "/api/control/action" -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                        val service = RemoteControlAccessibilityService.instance
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(
                                output,
                                409,
                                JSONObject().put("error", "DroidLink Remote Control is turned OFF")
                            )
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val action = json.optString("action", "HOME")
                            val ok = if (service != null) {
                                service.performGlobalNav(action) || com.example.shizuku.ShizukuManager.injectNav(action)
                            } else {
                                com.example.shizuku.ShizukuManager.injectNav(action)
                            }
                            if (!ok && service == null) {
                                sendJson(output, 409, JSONObject().put("error", "Enable Accessibility Service or Shizuku on device"))
                            } else {
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put("dispatched", ok).put("message", "Action $action sent")
                                )
                            }
                        }
                    }

                    method == "POST" && path == "/api/direct/command" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val cmdType = json.optString("type", "").trim()
                        val cmdText = json.optString("commandText", "")
                        if (cmdType.isBlank()) {
                            sendJson(output, 400, JSONObject().put("ok", false).put("error", "Command type required"))
                        } else {
                            val currentUid = runCatching {
                                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                            }.getOrNull().orEmpty()
                            val (ok, outputMsg) = runBlocking {
                                com.example.data.remote.DirectPairHostBridge.executeP2pCommand(
                                    type = cmdType,
                                    commandText = cmdText,
                                    senderUid = currentUid.ifBlank { "p2p-session" },
                                    senderEmail = session.email,
                                    isOwner = true
                                )
                            }
                            sendJson(
                                output,
                                if (ok) 200 else 409,
                                JSONObject()
                                    .put("ok", ok)
                                    .put("result", outputMsg)
                            )
                        }
                    }

                    method == "POST" && path == "/api/shizuku/boost" -> {
                        val res = com.example.shizuku.ShizukuManager.applyKeepAliveBoost(context)
                        res.onSuccess { summary ->
                            sendJson(output, 200, JSONObject().put("ok", true).put("summary", summary).put("message", "Shizuku boost: $summary"))
                        }.onFailure { err ->
                            sendJson(output, 409, JSONObject().put("ok", false).put("error", err.message ?: "Shizuku service not active"))
                        }
                    }

                    method == "POST" && path == "/api/shizuku/grant-all" -> {
                        val res = com.example.shizuku.ShizukuManager.applyMaxPerformanceAndPermissions(context)
                        res.onSuccess { summary ->
                            sendJson(output, 200, JSONObject().put("ok", true).put("summary", summary).put("message", "Shizuku auto-setup: $summary"))
                        }.onFailure { err ->
                            sendJson(output, 409, JSONObject().put("ok", false).put("error", err.message ?: "Shizuku service not active"))
                        }
                    }

                    method == "POST" && path == "/api/shizuku/text" -> {
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(output, 409, JSONObject().put("ok", false).put("error", "DroidLink Remote Control is turned OFF"))
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val text = json.optString("text", "")
                            val ok = com.example.shizuku.ShizukuManager.injectText(context, text)
                            if (ok) {
                                sendJson(output, 200, JSONObject().put("ok", true).put("message", "Text typed via Shizuku"))
                            } else {
                                sendJson(output, 409, JSONObject().put("ok", false).put("error", "Shizuku inactive or non-ASCII/invalid text"))
                            }
                        }
                    }

                    method == "POST" && path == "/api/shizuku/brightness" -> {
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(output, 409, JSONObject().put("ok", false).put("error", "DroidLink Remote Control is turned OFF"))
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val pct = json.optInt("percent", 50).coerceIn(0, 100)
                            val ok = com.example.shizuku.ShizukuManager.setScreenBrightnessPercent(context, pct)
                            if (ok) {
                                sendJson(output, 200, JSONObject().put("ok", true).put("percent", pct).put("message", "Brightness set to $pct%"))
                            } else {
                                sendJson(output, 409, JSONObject().put("ok", false).put("error", "Shizuku service not active"))
                            }
                        }
                    }

                    method == "POST" && path == "/api/shizuku/launch-app" -> {
                        if (!settings.remoteControlEnabled || !ServiceStateBus.state.value.isRemoteControlEnabled) {
                            sendJson(output, 409, JSONObject().put("ok", false).put("error", "DroidLink Remote Control is turned OFF"))
                        } else {
                            val json = JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            val pkg = json.optString("packageName", "").trim()
                            val ok = com.example.shizuku.ShizukuManager.launchApp(context, pkg)
                            if (ok) {
                                sendJson(output, 200, JSONObject().put("ok", true).put("packageName", pkg).put("message", "Launched $pkg"))
                            } else {
                                sendJson(output, 409, JSONObject().put("ok", false).put("error", "Shizuku inactive or invalid package name"))
                            }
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
                                    put("localPhoneNumber", rec.localPhoneNumber)
                                    put("gpsLat", rec.gpsLat ?: JSONObject.NULL)
                                    put("gpsLon", rec.gpsLon ?: JSONObject.NULL)
                                    put("gpsAccuracyMeters", rec.gpsAccuracyMeters?.toDouble() ?: JSONObject.NULL)
                                    put("gpsProvider", rec.gpsProvider)
                                    put("locationLabel", rec.locationLabel)
                                    put("capturedAtLocationMs", rec.capturedAtLocationMs)
                                    put("callMode", rec.callMode)
                                    put("durationMs", rec.durationMs)
                                    put("fileSizeBytes", rec.fileSizeBytes)
                                    put("createdAt", rec.createdAt)
                                    put("syncStatus", rec.syncStatus)
                                    put("remoteUrl", rec.remoteUrl ?: "")
                                    put("tags", JSONArray(rec.tagList()))
                                    put("notes", rec.notes)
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

                    (method == "PATCH" || method == "POST") && path.startsWith("/api/recordings/") && path.endsWith("/tags") -> {
                        val id = path.removePrefix("/api/recordings/")
                            .removeSuffix("/tags")
                            .toLongOrNull()
                        val rec = id?.let { runBlocking { repository.getRecordingById(it) } }
                        if (rec == null) {
                            sendJson(output, 404, JSONObject().put("error", "Recording not found"))
                        } else {
                            val json = runCatching {
                                JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            }.getOrNull() ?: JSONObject()
                            val arr = json.optJSONArray("tags")
                            if (arr == null) {
                                sendJson(output, 400, JSONObject().put("error", "Invalid tags array"))
                            } else {
                                val rawList = buildList {
                                    for (i in 0 until arr.length()) {
                                        val s = arr.optString(i, "")
                                        if (s.isNotBlank()) add(s)
                                    }
                                }
                                val saved = runBlocking { repository.updateRecordingTags(rec.id, rawList) }
                                sendJson(
                                    output,
                                    200,
                                    JSONObject()
                                        .put("ok", true)
                                        .put("id", rec.id)
                                        .put("tags", JSONArray(saved))
                                )
                            }
                        }
                    }

                    (method == "PATCH" || method == "POST") && path.startsWith("/api/recordings/") && path.endsWith("/notes") -> {
                        val id = path.removePrefix("/api/recordings/")
                            .removeSuffix("/notes")
                            .toLongOrNull()
                        val rec = id?.let { runBlocking { repository.getRecordingById(it) } }
                        if (rec == null) {
                            sendJson(output, 404, JSONObject().put("error", "Recording not found"))
                        } else {
                            val json = runCatching {
                                JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                            }.getOrNull()
                            if (json == null || !json.has("notes")) {
                                sendJson(output, 400, JSONObject().put("error", "Missing notes field"))
                            } else {
                                val rawNotes = json.optString("notes", "")
                                val saved = runBlocking { repository.updateRecordingNotes(rec.id, rawNotes) }
                                sendJson(
                                    output,
                                    200,
                                    JSONObject()
                                        .put("ok", true)
                                        .put("id", rec.id)
                                        .put("notes", saved)
                                )
                            }
                        }
                    }

                    method == "GET" && path.startsWith("/api/recordings/") && path.endsWith("/audio") -> {
                        com.example.data.remote.DirectPairHostBridge.markP2pViewerActive()
                        val id = path.removePrefix("/api/recordings/")
                            .removeSuffix("/audio")
                            .toLongOrNull()
                        val rec = id?.let { runBlocking { repository.getRecordingById(it) } }
                        val file = rec?.let { File(it.filePath) }
                        if (file != null && file.exists()) {
                            val totalLen = file.length()
                            val rangeHeader = headers["range"]?.trim().orEmpty()
                            val rangeMatch = Regex("^bytes=(\\d*)-(\\d*)$").matchEntire(rangeHeader)
                            val start = if (rangeMatch != null && rangeMatch.groupValues[1].isNotBlank()) {
                                rangeMatch.groupValues[1].toLongOrNull()?.coerceIn(0L, (totalLen - 1).coerceAtLeast(0L)) ?: 0L
                            } else {
                                0L
                            }
                            val end = if (rangeMatch != null && rangeMatch.groupValues[2].isNotBlank()) {
                                rangeMatch.groupValues[2].toLongOrNull()?.coerceIn(start, (totalLen - 1).coerceAtLeast(0L)) ?: (totalLen - 1).coerceAtLeast(0L)
                            } else {
                                (totalLen - 1).coerceAtLeast(0L)
                            }
                            val isPartial = rangeMatch != null && totalLen > 0L
                            val contentLen = if (totalLen == 0L) 0L else (end - start + 1L).coerceAtLeast(0L)
                            val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"
                            val rangeRespHeader = if (isPartial) "Content-Range: bytes $start-$end/$totalLen\r\n" else ""
                            val header = (
                                statusLine +
                                    "Content-Type: audio/mp4\r\n" +
                                    "Accept-Ranges: bytes\r\n" +
                                    rangeRespHeader +
                                    "Content-Length: $contentLen\r\n" +
                                    "Cache-Control: private, no-store\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(StandardCharsets.UTF_8)
                            output.write(header)
                            if (contentLen > 0L) {
                                FileInputStream(file).use { fis ->
                                    if (start > 0L) {
                                        var skipped = 0L
                                        while (skipped < start) {
                                            val s = fis.skip(start - skipped)
                                            if (s <= 0L) break
                                            skipped += s
                                        }
                                    }
                                    val buf = ByteArray(8192)
                                    var remaining = contentLen
                                    while (remaining > 0L) {
                                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                        val n = fis.read(buf, 0, toRead)
                                        if (n <= 0) break
                                        output.write(buf, 0, n)
                                        remaining -= n
                                    }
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

                    method == "POST" && path == "/api/admin/lock" -> {
                        if (DroidLinkDeviceAdminReceiver.lockDeviceNow(context)) {
                            ServiceStateBus.setLastWebEvent("Screen locked from Web Admin")
                            sendJson(output, 200, JSONObject().put("message", "Phone screen locked"))
                        } else {
                            sendJson(
                                output,
                                409,
                                JSONObject()
                                    .put("error", "Activate Device Admin on phone first")
                                    .put("needsApproval", true)
                                    .put("approvalAction", "admin")
                            )
                        }
                    }

                    method == "POST" && path == "/api/admin/activate-prompt" -> {
                        RemoteBridgeActivity.launchViaBridgeOrDirect(
                            context = context,
                            action = RemoteBridgeActivity.ACTION_ADMIN
                        )
                        sendJson(
                            output,
                            200,
                            JSONObject().put("message", "Device Admin prompt opened on phone")
                        )
                    }

                    method == "POST" && path == "/api/admin/uninstall-block" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val blocked = json.optBoolean("blocked", true)
                        val res = DroidLinkDeviceAdminReceiver.setUninstallBlocked(context, blocked)
                        res.fold(
                            onSuccess = {
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put(
                                        "message",
                                        if (blocked) "Enterprise Uninstall Lock enabled" else "Enterprise Uninstall Lock disabled"
                                    )
                                )
                            },
                            onFailure = { err ->
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put("error", err.message ?: "Enterprise Device Owner required")
                                )
                            }
                        )
                    }

                    method == "POST" && path == "/api/admin/reset-block" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val blocked = json.optBoolean("blocked", true)
                        val res = DroidLinkDeviceAdminReceiver.setFactoryResetBlocked(context, blocked)
                        res.fold(
                            onSuccess = {
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put(
                                        "message",
                                        if (blocked) "Factory Reset Lock enabled" else "Factory Reset Lock cleared"
                                    )
                                )
                            },
                            onFailure = { err ->
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put("error", err.message ?: "Enterprise Device Owner required")
                                )
                            }
                        )
                    }

                    method == "POST" && path == "/api/admin/anti-bypass" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", true)
                        val res = DroidLinkDeviceAdminReceiver.setAntiBypassLock(context, enabled)
                        res.fold(
                            onSuccess = {
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put(
                                        "message",
                                        if (enabled) "Anti-Bypass EMI Lock enabled" else "Anti-Bypass EMI Lock cleared"
                                    )
                                )
                            },
                            onFailure = { err ->
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put("error", err.message ?: "Enterprise Device Owner required")
                                )
                            }
                        )
                    }

                    method == "POST" && path == "/api/admin/lock-notice" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val notice = json.optString("notice", "")
                        val res = DroidLinkDeviceAdminReceiver.setLockScreenNotice(context, notice)
                        res.fold(
                            onSuccess = {
                                sendJson(
                                    output,
                                    200,
                                    JSONObject().put(
                                        "message",
                                        if (notice.isBlank()) "Lock screen notice cleared" else "Lock screen notice updated"
                                    )
                                )
                            },
                            onFailure = { err ->
                                sendJson(
                                    output,
                                    409,
                                    JSONObject().put("error", err.message ?: "Enterprise Device Owner required")
                                )
                            }
                        )
                    }

                    method == "POST" && path == "/api/admin/stop-all" -> {
                        val st = ServiceStateBus.state.value
                        com.example.service.RemoteControlAccessibilityService.setLiveScreenMode(false)
                        if (st.isCallRecording) CallRecorderService.stop(context)
                        if (st.isCameraStreaming) RemoteCameraService.stop(context)
                        if (st.isScreenMonitoring) ScreenMonitorService.stop(context)
                        if (st.isMicExchangeActive) RemoteMicService.stop(context)
                        ServiceStateBus.addAdminAudit("Stopped all remote sessions from Web Admin")
                        ServiceStateBus.setLastWebEvent("All sessions stopped by Web Admin")
                        sendJson(output, 200, JSONObject().put("message", "All remote sessions stopped"))
                    }

                    method == "POST" && path == "/api/admin/sync-now" -> {
                        val count = runBlocking { repository.syncAllPending() }
                        ServiceStateBus.addAdminAudit("Admin synced $count recording(s)")
                        sendJson(
                            output,
                            200,
                            JSONObject().put("synced", count).put("message", "Synced $count recording(s)")
                        )
                    }

                    method == "POST" && path == "/api/admin/restart-host" -> {
                        WebPortalService.start(context)
                        ServiceStateBus.addAdminAudit("Host service refreshed by Web Admin")
                        sendJson(output, 200, JSONObject().put("message", "Host service refreshed"))
                    }

                    method == "POST" && path == "/api/admin/emi/save" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", true)
                        val customerName = json.optString("customerName", "").trim()
                        val imei = json.optString("imei", "").trim()
                        val dueDate = json.optString("dueDate", "").trim()
                        val dueAmount = json.optString("dueAmount", "").trim()
                        val paymentDetails = json.optString("paymentDetails", "").trim()
                        val supportPhone = json.optString("supportPhone", "").trim()

                        if (enabled && dueDate.isNotBlank() && !EmiLockManager.isValidDueDate(dueDate)) {
                            sendJson(
                                output,
                                400,
                                JSONObject().put("error", "Invalid Due Date format. Use YYYY-MM-DD")
                            )
                        } else {
                            runBlocking {
                                repository.saveEmiConfig(
                                    enabled = enabled,
                                    customerName = customerName,
                                    imei = imei,
                                    dueDate = dueDate,
                                    dueAmount = dueAmount,
                                    paymentDetails = paymentDetails,
                                    supportPhone = supportPhone,
                                    status = if (enabled) "ACTIVE" else "INACTIVE",
                                    locked = enabled && EmiLockManager.isDueDatePassed(dueDate)
                                )
                                EmiLockManager.evaluateAndEnforce(context)
                            }
                            ServiceStateBus.addAdminAudit("EMI contract saved from Web Admin ($customerName, Due: $dueDate)")
                            sendJson(output, 200, JSONObject().put("message", "EMI contract saved"))
                        }
                    }

                    method == "POST" && path == "/api/admin/emi/lock" -> {
                        runBlocking {
                            EmiLockManager.triggerManualKioskLock(context)
                        }
                        sendJson(output, 200, JSONObject().put("message", "EMI Kiosk Payment Screen locked"))
                    }

                    method == "POST" && path == "/api/admin/emi/paid" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val nextDueDate = json.optString("nextDueDate", "").trim().ifBlank { null }
                        runBlocking {
                            EmiLockManager.markPaidAndUnlock(context, nextDueDate)
                        }
                        sendJson(output, 200, JSONObject().put("message", "EMI marked PAID & phone unlocked"))
                    }

                    method == "POST" && path == "/api/geofence/save" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", true)
                        val name = json.optString("name", "Safe Zone").trim().ifBlank { "Safe Zone" }
                        val lat = json.optDouble("lat", Double.NaN)
                        val lon = json.optDouble("lon", Double.NaN)
                        val radiusMeters = json.optInt("radiusMeters", 500).coerceIn(50, 100_000)

                        if (lat.isNaN() || lon.isNaN() || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
                            sendJson(output, 400, JSONObject().put("error", "Valid Latitude and Longitude required"))
                        } else {
                            runBlocking {
                                repository.saveGeofenceConfig(
                                    enabled = enabled,
                                    name = name,
                                    lat = lat,
                                    lon = lon,
                                    radiusMeters = radiusMeters
                                )
                                GeofenceMonitor.resetTrackingState()
                                val updated = repository.getSettings()
                                GeofenceMonitor.syncBusFromSettings(updated)
                                val gpsLat = ServiceStateBus.state.value.gpsLat
                                val gpsLon = ServiceStateBus.state.value.gpsLon
                                if (gpsLat != null && gpsLon != null) {
                                    GeofenceMonitor.evaluate(context, gpsLat, gpsLon)
                                }
                            }
                            ServiceStateBus.addAdminAudit("Geofence '$name' (${radiusMeters}m) saved from Web")
                            sendJson(output, 200, JSONObject().put("message", "Geofence '$name' (${radiusMeters}m) saved"))
                        }
                    }

                    method == "POST" && path == "/api/geofence/clear-alerts" -> {
                        ServiceStateBus.clearGeofenceAlerts()
                        NotificationHelper.cancelGeofenceAlertNotification(context)
                        GeofenceMonitor.resetTrackingState()
                        sendJson(output, 200, JSONObject().put("message", "Geofence alerts cleared"))
                    }

                    method == "POST" && path == "/api/admin/siren/start" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val durationSec = json.optInt("durationSec", 120).coerceIn(10, 300)
                        AntiTheftSirenManager.startSiren(
                            context = context,
                            reason = "Web Admin (${session.email})",
                            durationSec = durationSec
                        )
                        sendJson(output, 200, JSONObject().put("message", "Loud Anti-Theft Siren started (bypasses silent mode)"))
                    }

                    method == "POST" && path == "/api/admin/siren/stop" -> {
                        AntiTheftSirenManager.stopSiren(context, reason = "Web Admin")
                        sendJson(output, 200, JSONObject().put("message", "Anti-Theft Siren stopped"))
                    }

                    method == "POST" && path == "/api/admin/sim/watch" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val enabled = json.optBoolean("enabled", true)
                        runBlocking {
                            repository.setSimWatchEnabled(enabled)
                            val updated = repository.getSettings()
                            SimChangeMonitor.syncBusFromSettings(context, updated)
                            if (enabled) {
                                SimChangeMonitor.evaluate(context)
                            }
                        }
                        ServiceStateBus.addAdminAudit(
                            if (enabled) "SIM Change Alert Watch enabled from Web" else "SIM Change Alert Watch disabled from Web"
                        )
                        sendJson(
                            output,
                            200,
                            JSONObject().put(
                                "message",
                                if (enabled) "SIM Change Alert Watch enabled" else "SIM Change Alert Watch disabled"
                            )
                        )
                    }

                    method == "POST" && path == "/api/admin/sim/trust" -> {
                        val summary = runBlocking { SimChangeMonitor.trustCurrentSims(context) }
                        sendJson(output, 200, JSONObject().put("message", "Current SIM trusted: $summary"))
                    }

                    method == "POST" && path == "/api/admin/sim/clear-alerts" -> {
                        SimChangeMonitor.clearAlerts(context)
                        sendJson(output, 200, JSONObject().put("message", "SIM alerts cleared"))
                    }

                    method == "POST" && path == "/api/admin/run-cmd" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val rawCmd = json.optString("command", "").trim()
                        if (rawCmd.isEmpty() || rawCmd.length > 240) {
                            sendJson(output, 400, JSONObject().put("ok", false).put("error", "Command must be 1-240 characters"))
                        } else {
                            val res = com.example.service.AdminCommandRunner.execute(
                                context = context,
                                rawCommand = rawCmd,
                                origin = "LocalWebAdmin",
                                onSyncNow = { runCatching { runBlocking { repository.syncAllPending() } } },
                                onRestartHost = { WebPortalService.start(context) },
                                onSirenControl = { start ->
                                    if (start) AntiTheftSirenManager.startSiren(context, reason = "LocalWebAdminCmd", durationSec = 120)
                                    else AntiTheftSirenManager.stopSiren(context, reason = "LocalWebAdminCmd")
                                }
                            )
                            sendJson(
                                output,
                                200,
                                JSONObject().apply {
                                    put("ok", res.ok)
                                    put("id", res.id)
                                    put("command", res.command)
                                    put("source", res.source)
                                    put("output", res.output)
                                    put("timestampMs", res.timestampMs)
                                    put("message", if (res.ok) "Command executed (${res.source})" else "Command failed (${res.source})")
                                }
                            )
                        }
                    }

                    method == "GET" && path == "/api/admin/macros" -> {
                        val settingsNow = runBlocking { repository.getSettings() }
                        val list = com.example.service.AdminMacroStore.parseFromJson(settingsNow.adminMacrosJson)
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("macros", com.example.service.AdminMacroStore.toJsonArray(list))
                        )
                    }

                    method == "POST" && path == "/api/admin/macros" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val mode = json.optString("mode", "save").lowercase(java.util.Locale.US)
                        val settingsNow = runBlocking { repository.getSettings() }
                        val existing = com.example.service.AdminMacroStore.parseFromJson(settingsNow.adminMacrosJson)
                        val next = when (mode) {
                            "delete" -> {
                                val targetId = json.optString("id", "").trim()
                                if (targetId.isEmpty()) {
                                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "Macro id required"))
                                    return
                                }
                                com.example.service.AdminMacroStore.remove(existing, targetId)
                            }
                            "replace" -> {
                                val arr = json.optJSONArray("macros") ?: JSONArray()
                                com.example.service.AdminMacroStore.parseFromJson(arr.toString())
                            }
                            else -> {
                                val obj = json.optJSONObject("macro") ?: json
                                val cmdsArr = obj.optJSONArray("commands") ?: JSONArray()
                                val cmds = mutableListOf<String>()
                                for (i in 0 until cmdsArr.length()) {
                                    cmdsArr.optString(i)?.let { cmds.add(it) }
                                }
                                val cleaned = com.example.service.AdminMacroStore.sanitizeMacro(
                                    id = obj.optString("id").takeIf { it.isNotBlank() },
                                    name = obj.optString("name", ""),
                                    commands = cmds
                                )
                                if (cleaned == null) {
                                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "Macro name and 1-6 valid commands required"))
                                    return
                                }
                                com.example.service.AdminMacroStore.upsert(existing, cleaned)
                            }
                        }
                        runBlocking {
                            repository.saveAdminMacrosJson(com.example.service.AdminMacroStore.toJsonString(next))
                        }
                        com.example.data.remote.VercelRelayClient.requestMacrosPush()
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("macros", com.example.service.AdminMacroStore.toJsonArray(next))
                        )
                    }

                    method == "POST" && path == "/api/admin/run-macro" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val macroName = json.optString("name", "Macro").trim().ifBlank { "Macro" }
                        val cmdsArr = json.optJSONArray("commands") ?: JSONArray()
                        val steps = mutableListOf<String>()
                        for (i in 0 until cmdsArr.length()) {
                            cmdsArr.optString(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { steps.add(it) }
                        }
                        if (steps.isEmpty()) {
                            sendJson(output, 400, JSONObject().put("ok", false).put("error", "Macro must include 1-6 commands"))
                        } else {
                            val res = com.example.service.AdminCommandRunner.runSequence(
                                context = context,
                                name = macroName,
                                commands = steps,
                                origin = "LocalWebAdmin",
                                onSyncNow = { runCatching { runBlocking { repository.syncAllPending() } } },
                                onRestartHost = { WebPortalService.start(context) },
                                onSirenControl = { start ->
                                    if (start) AntiTheftSirenManager.startSiren(context, reason = "LocalWebAdminMacro", durationSec = 120)
                                    else AntiTheftSirenManager.stopSiren(context, reason = "LocalWebAdminMacro")
                                }
                            )
                            sendJson(
                                output,
                                200,
                                JSONObject().apply {
                                    put("ok", res.ok)
                                    put("id", res.id)
                                    put("command", res.command)
                                    put("source", res.source)
                                    put("output", res.output)
                                    put("timestampMs", res.timestampMs)
                                    put("message", if (res.ok) "Macro executed" else "Macro finished with errors")
                                }
                            )
                        }
                    }

                    method == "GET" && path == "/api/admin/schedules" -> {
                        val settingsNow = runBlocking { repository.getSettings() }
                        val list = com.example.service.MacroScheduleStore.parseFromJson(settingsNow.macroSchedulesJson)
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("schedules", com.example.service.MacroScheduleStore.toJsonArray(list))
                        )
                    }

                    method == "POST" && path == "/api/admin/schedules" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val mode = json.optString("mode", "save").lowercase(java.util.Locale.US)
                        val settingsNow = runBlocking { repository.getSettings() }
                        val existing = com.example.service.MacroScheduleStore.parseFromJson(settingsNow.macroSchedulesJson)
                        val next = when (mode) {
                            "delete" -> {
                                val targetId = json.optString("id", "").trim()
                                if (targetId.isEmpty()) {
                                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "Schedule id required"))
                                    return
                                }
                                com.example.service.MacroScheduleStore.remove(existing, targetId)
                            }
                            "toggle" -> {
                                val targetId = json.optString("id", "").trim()
                                if (targetId.isEmpty()) {
                                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "Schedule id required"))
                                    return
                                }
                                com.example.service.MacroScheduleStore.toggleEnabled(existing, targetId, json.optBoolean("enabled", true))
                            }
                            else -> {
                                val obj = json.optJSONObject("schedule") ?: json
                                val schMode = obj.optString("mode", "daily")
                                val rawLast = obj.optLong("lastRunAt", 0L)
                                val cleaned = com.example.service.MacroScheduleStore.sanitizeSchedule(
                                    id = obj.optString("id").takeIf { it.isNotBlank() },
                                    macroId = obj.optString("macroId", ""),
                                    macroName = obj.optString("macroName", "Macro"),
                                    mode = schMode,
                                    dailyTime = obj.optString("dailyTime", "09:00"),
                                    intervalMinutes = obj.optInt("intervalMinutes", 60),
                                    enabled = obj.optBoolean("enabled", true),
                                    lastRunAt = if (schMode.lowercase(java.util.Locale.US) == "interval" && rawLast <= 0L) {
                                        System.currentTimeMillis()
                                    } else rawLast
                                )
                                if (cleaned == null) {
                                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "Valid macroId and schedule required"))
                                    return
                                }
                                com.example.service.MacroScheduleStore.upsert(existing, cleaned)
                            }
                        }
                        runBlocking {
                            repository.saveMacroSchedulesJson(com.example.service.MacroScheduleStore.toJsonString(next))
                        }
                        com.example.data.remote.VercelRelayClient.requestSchedulesPush()
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("schedules", com.example.service.MacroScheduleStore.toJsonArray(next))
                        )
                    }

                    method == "POST" && path == "/api/admin/hide-notifications" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val hidden = json.optBoolean("hidden", true)
                        NotificationHelper.setNotificationsHiddenSync(context, hidden)
                        runBlocking { repository.setHideMobileNotifications(hidden) }
                        ServiceStateBus.addAdminAudit(
                            if (hidden) "Mobile notifications hidden from Web Admin"
                            else "Mobile notifications enabled from Web Admin"
                        )
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("hidden", hidden)
                                .put(
                                    "message",
                                    if (hidden) "Mobile notifications hidden (silent stealth mode)"
                                    else "Mobile notifications enabled"
                                )
                        )
                    }

                    method == "GET" && path == "/api/files/roots" -> {
                        val result = runCatching { StorageFileManager.getRootsJson(context) }
                        result.fold(
                            onSuccess = { sendJson(output, 200, it) },
                            onFailure = { sendJson(output, 400, JSONObject().put("error", it.localizedMessage ?: "Failed to list storage roots")) }
                        )
                    }

                    method == "GET" && path == "/api/files/list" -> {
                        val params = parseQueryParams(query)
                        val treeUri = params["treeUri"].orEmpty()
                        val docId = params["docId"]
                        val result = runCatching { StorageFileManager.listChildren(context, treeUri, docId) }
                        result.fold(
                            onSuccess = { sendJson(output, 200, it) },
                            onFailure = { err ->
                                val code = if (err is SecurityException) 403 else 400
                                sendJson(output, code, JSONObject().put("error", err.localizedMessage ?: "Failed to open folder"))
                            }
                        )
                    }

                    method == "GET" && path == "/api/files/download" -> {
                        val params = parseQueryParams(query)
                        val treeUri = params["treeUri"].orEmpty()
                        val docId = params["docId"].orEmpty()
                        val result = runCatching { StorageFileManager.readFileBytes(context, treeUri, docId) }
                        result.fold(
                            onSuccess = { file ->
                                val safeName = StorageFileManager.sanitizeDownloadFilename(file.name)
                                sendResponse(
                                    output = output,
                                    code = 200,
                                    contentType = "application/octet-stream",
                                    bytes = file.bytes,
                                    extraHeaders = listOf(
                                        "Content-Disposition: attachment; filename=\"$safeName\"",
                                        "X-Content-Type-Options: nosniff"
                                    )
                                )
                            },
                            onFailure = { err ->
                                val code = if (err is SecurityException) 403 else 404
                                sendJson(output, code, JSONObject().put("error", err.localizedMessage ?: "Download failed"))
                            }
                        )
                    }

                    method == "POST" && path == "/api/files/mkdir" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val treeUri = json.optString("treeUri", "")
                        val docId = json.optString("docId", "")
                        val name = json.optString("name", "")
                        val result = runCatching { StorageFileManager.createFolder(context, treeUri, docId, name) }
                        result.fold(
                            onSuccess = { sendJson(output, 200, it) },
                            onFailure = { err ->
                                val code = if (err is SecurityException) 403 else 400
                                sendJson(output, code, JSONObject().put("error", err.localizedMessage ?: "Failed to create folder"))
                            }
                        )
                    }

                    method == "POST" && path == "/api/files/upload" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val treeUri = json.optString("treeUri", "")
                        val docId = json.optString("docId", "")
                        val name = json.optString("name", "")
                        val mimeType = json.optString("mimeType", "")
                        val b64 = json.optString("dataBase64", "")
                        val result = runCatching {
                            if (b64.isBlank()) throw IllegalArgumentException("Missing upload data")
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            StorageFileManager.writeFileBytes(context, treeUri, docId, name, mimeType, bytes)
                        }
                        result.fold(
                            onSuccess = { sendJson(output, 200, it) },
                            onFailure = { err ->
                                val code = if (err is SecurityException) 403 else 400
                                sendJson(output, code, JSONObject().put("error", err.localizedMessage ?: "Upload failed"))
                            }
                        )
                    }

                    (method == "POST" && path == "/api/files/delete") || (method == "DELETE" && path == "/api/files") -> {
                        val params = parseQueryParams(query)
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val treeUri = json.optString("treeUri", params["treeUri"].orEmpty())
                        val docId = json.optString("docId", params["docId"].orEmpty())
                        val result = runCatching { StorageFileManager.deleteDocument(context, treeUri, docId) }
                        result.fold(
                            onSuccess = { sendJson(output, 200, it) },
                            onFailure = { err ->
                                val code = if (err is SecurityException) 403 else 400
                                sendJson(output, code, JSONObject().put("error", err.localizedMessage ?: "Delete failed"))
                            }
                        )
                    }

                    method == "POST" && path == "/api/files/request-grant" -> {
                        RemoteBridgeActivity.launchViaBridgeOrDirect(
                            context = context,
                            action = RemoteBridgeActivity.ACTION_FILES
                        )
                        val eventMsg = ServiceStateBus.state.value.lastWebEvent
                            ?: "Folder grant prompt triggered on phone"
                        sendJson(
                            output,
                            200,
                            JSONObject()
                                .put("ok", true)
                                .put("message", eventMsg)
                        )
                    }

                    method == "POST" && path == "/api/files/revoke" -> {
                        val json = runCatching {
                            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
                        }.getOrNull() ?: JSONObject()
                        val treeUri = json.optString("treeUri", "")
                        val ok = StorageFileManager.revokeFolderGrant(context, treeUri)
                        if (ok) {
                            sendJson(
                                output,
                                200,
                                JSONObject()
                                    .put("ok", true)
                                    .put("message", "Folder access disconnected")
                            )
                        } else {
                            sendJson(
                                output,
                                404,
                                JSONObject().put("error", "Granted folder not found")
                            )
                        }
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

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (kv in query.split('&')) {
            val idx = kv.indexOf('=')
            if (idx > 0) {
                val k = runCatching { java.net.URLDecoder.decode(kv.substring(0, idx), "UTF-8") }.getOrNull() ?: continue
                val v = runCatching { java.net.URLDecoder.decode(kv.substring(idx + 1), "UTF-8") }.getOrNull().orEmpty()
                map[k] = v
            }
        }
        return map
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
        return BatteryHistoryTracker.readAndRecordCurrentBattery(context)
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
        seqProvider: () -> Long,
        frameRefresher: (() -> ByteArray?)? = null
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
        var lastRefreshAtMs = 0L
        while (isActiveCheck()) {
            val now = System.currentTimeMillis()
            val seq = seqProvider()
            var frame = frameProvider()
            if (frameRefresher != null && now - lastRefreshAtMs >= 1050L && (frame == null || seq == lastSeq)) {
                lastRefreshAtMs = now
                val refreshed = runCatching { frameRefresher() }.getOrNull()
                if (refreshed != null && refreshed.isNotEmpty()) {
                    frame = refreshed
                }
            }
            val currentSeq = seqProvider()
            if (frame != null && frame.isNotEmpty() && currentSeq != lastSeq) {
                lastSeq = currentSeq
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
                runBlocking { delay(80L) }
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
        extraHeaders: List<String> = emptyList(),
        headOnly: Boolean = false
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
        val hasCustomCache = extraHeaders.any { it.startsWith("Cache-Control:", ignoreCase = true) }
        val cacheHeader = if (hasCustomCache) "" else "Cache-Control: no-store\r\n"
        val extra = if (extraHeaders.isEmpty()) "" else extraHeaders.joinToString("\r\n", postfix = "\r\n")
        val header = (
            "HTTP/1.1 $code $statusText\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                cacheHeader +
                extra +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.UTF_8)
        output.write(header)
        if (!headOnly) {
            output.write(bytes)
        }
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
