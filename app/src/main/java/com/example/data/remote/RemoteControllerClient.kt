package com.example.data.remote

import android.util.Base64
import com.example.service.AdminMacro
import com.example.service.AdminMacroStore
import com.example.service.MacroSchedule
import com.example.service.MacroScheduleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ControllerAuthException(message: String, val errorCode: String = "", val httpCode: Int = 0) :
    IllegalStateException(message)

object RemoteControllerClient {
    const val DEFAULT_CLOUD_URL = "https://droidlink-sage.vercel.app"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val fileRpcClient by lazy {
        CloudHttpClient.fallbackDohClient.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val explicitSchemeRe = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d+(/|$|\\?|#)).*")

    fun normalizeOriginUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        val withScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            explicitSchemeRe.matches(trimmed) -> return ""
            else -> "https://$trimmed"
        }
        return runCatching {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase() ?: return@runCatching ""
            if (scheme != "http" && scheme != "https") return@runCatching ""
            val host = uri.host ?: return@runCatching ""
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            "$scheme://$host$portPart"
        }.getOrDefault("")
    }

    fun isLocalHostUrl(raw: String): Boolean {
        val normalized = normalizeOriginUrl(raw)
        if (normalized.isBlank()) return false
        val host = runCatching { URI(normalized).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local")) return true
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(host)
        if (ipv4 != null) {
            val a = ipv4.groupValues[1].toIntOrNull() ?: return false
            val b = ipv4.groupValues[2].toIntOrNull() ?: return false
            if (a == 10 || a == 127) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return false
    }

    private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun Request.Builder.withControllerHeaders(token: String = ""): Request.Builder {
        header("X-Requested-With", "DroidLink")
        if (token.isNotBlank()) {
            header("Authorization", "Bearer $token")
        }
        return this
    }

    suspend fun loginOrRegister(
        rawUrl: String,
        email: String,
        password: String,
        isRegister: Boolean,
        displayName: String = ""
    ): Result<RemoteAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeOriginUrl(rawUrl)
            if (base.isBlank()) throw IllegalArgumentException("Enter a valid Vercel website URL.")
            val action = if (isRegister) "register" else "login"
            val body = JSONObject().apply {
                put("action", action)
                put("email", email.trim().lowercase())
                put("password", password)
                if (isRegister && displayName.isNotBlank()) put("name", displayName.trim())
            }
            val req = Request.Builder()
                .url("$base/api/auth?action=$action")
                .withControllerHeaders()
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            parseAuthResponse(base, req)
        }
    }

    suspend fun loginWithGoogleIdToken(
        rawUrl: String,
        idToken: String
    ): Result<RemoteAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeOriginUrl(rawUrl)
            if (base.isBlank()) throw IllegalArgumentException("Enter a valid Vercel website URL.")
            val body = JSONObject().apply {
                put("action", "google")
                put("credential", idToken.trim())
            }
            val req = Request.Builder()
                .url("$base/api/auth?action=google")
                .withControllerHeaders()
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            parseAuthResponse(base, req)
        }
    }

    suspend fun loginWithPin(
        rawUrl: String,
        pin: String,
        email: String = ""
    ): Result<RemoteAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeOriginUrl(rawUrl.ifBlank { DEFAULT_CLOUD_URL })
            if (base.isBlank()) throw IllegalArgumentException("Enter a valid server URL.")
            val cleanPin = pin.filter { it.isDigit() }.take(8)
            if (cleanPin.length < 4) {
                throw ControllerAuthException("PIN must be 4-8 digits.", "INVALID_PIN_FORMAT", 400)
            }
            val cleanEmail = email.trim().lowercase()
            if (isLocalHostUrl(base)) {
                val body = JSONObject().apply {
                    put("pin", cleanPin)
                }
                val req = Request.Builder()
                    .url("$base/api/auth/pin")
                    .withControllerHeaders()
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                parseAuthResponse(base, req, fallbackPairCode = cleanPin, fallbackProvider = "pin")
            } else {
                val body = JSONObject().apply {
                    put("action", "pin")
                    put("pin", cleanPin)
                    if (cleanEmail.isNotBlank()) put("email", cleanEmail)
                }
                val req = Request.Builder()
                    .url("$base/api/auth?action=pin")
                    .withControllerHeaders()
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                parseAuthResponse(base, req, fallbackPairCode = cleanPin, fallbackProvider = "pin")
            }
        }
    }

    suspend fun createLoginOtp(
        rawUrl: String,
        token: String
    ): Result<RemoteLoginOtp> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeOriginUrl(rawUrl)
            if (base.isBlank()) throw IllegalArgumentException("Enter a valid server URL.")
            val req = Request.Builder()
                .url("$base/api/auth?action=otp-create")
                .withControllerHeaders(token)
                .post("{\"action\":\"otp-create\"}".toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (resp.code == 401) throw ControllerAuthException("Session expired", "SESSION_EXPIRED", 401)
                    if (!resp.isSuccessful) {
                        val code = json?.optString("errorCode").orEmpty()
                        val msg = json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                        throw ControllerAuthException(msg, code, resp.code)
                    }
                    val otp = json?.optString("otp").orEmpty().trim()
                    if (otp.isBlank()) throw IllegalStateException("Server did not return an OTP.")
                    val ttl = json?.optInt("ttlSeconds", 300) ?: 300
                    val exp = json?.optLong("expiresAt", System.currentTimeMillis() + ttl * 1000L)
                        ?: (System.currentTimeMillis() + ttl * 1000L)
                    RemoteLoginOtp(otp = otp, expiresAtMs = exp, ttlSeconds = ttl)
                }
            }
        }
    }

    suspend fun fetchGoogleConfig(rawUrl: String): Result<RemoteGoogleConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeOriginUrl(rawUrl)
            if (base.isBlank()) throw IllegalArgumentException("Enter a valid Vercel website URL.")
            val req = Request.Builder()
                .url("$base/api/auth?action=google-config")
                .withControllerHeaders()
                .get()
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    val json = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                    val clientId = json.optString("clientId").trim()
                    RemoteGoogleConfig(
                        enabled = json.optBoolean("enabled", clientId.isNotBlank()) && clientId.isNotBlank(),
                        clientId = clientId,
                        source = json.optString("source").trim(),
                        reachable = true
                    )
                }
            }
        }
    }

    private fun parseAuthResponse(
        baseUrl: String,
        req: Request,
        fallbackPairCode: String = "",
        fallbackProvider: String = "email"
    ): RemoteAuthSession {
        return CloudHttpClient.executeWithFallback { client ->
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful) {
                    val code = json?.optString("errorCode").orEmpty()
                    val msg = json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                    throw ControllerAuthException(msg, code, resp.code)
                }
                val token = json?.optString("token").orEmpty().trim()
                if (token.isBlank()) {
                    throw ControllerAuthException("Missing session token from server.", "MISSING_TOKEN", resp.code)
                }
                RemoteAuthSession(
                    token = token,
                    email = json?.optString("email").orEmpty().trim().lowercase(),
                    displayName = json?.optString("displayName").orEmpty().trim(),
                    pairCode = json?.optString("pairCode").orEmpty().trim().ifBlank { fallbackPairCode },
                    authProvider = json?.optString("authProvider").orEmpty().ifBlank { fallbackProvider },
                    vercelUrl = baseUrl
                )
            }
        }
    }

    suspend fun logout(baseUrl: String, token: String) = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/auth?action=logout")
                .withControllerHeaders(token)
                .post("{}".toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { }
            }
        }
    }

    suspend fun fetchStatus(
        baseUrl: String,
        token: String,
        deviceId: String = "",
        manual: Boolean = false
    ): Result<RemoteStatusPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val qs = buildString {
                append("action=status")
                if (deviceId.isNotBlank()) append("&deviceId=${enc(deviceId)}")
                if (manual) append("&manual=1")
            }
            val req = Request.Builder()
                .url("$baseUrl/api/device?$qs")
                .withControllerHeaders(token)
                .get()
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.code == 401) throw ControllerAuthException("Session expired", "SESSION_EXPIRED", 401)
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(raw)
                    val devicesArr = json.optJSONArray("devices") ?: JSONArray()
                    val devices = mutableListOf<RemoteDeviceSummary>()
                    for (i in 0 until devicesArr.length()) {
                        devicesArr.optJSONObject(i)?.let { devices.add(parseDeviceSummary(it)) }
                    }
                    val activeObj = json.optJSONObject("device")
                    val activeDevice = activeObj?.let { parseDeviceSummary(it, defaultOnline = json.optBoolean("online", false)) }
                    val sigArr = json.optJSONArray("signals") ?: JSONArray()
                    val cmdResults = mutableListOf<RemoteCmdResultSignal>()
                    for (i in 0 until sigArr.length()) {
                        val s = sigArr.optJSONObject(i) ?: continue
                        val type = s.optString("type")
                        if (type == "admin_cmd_result" || type == "admin_macro_result" || type == "cmd_result") {
                            cmdResults.add(
                                RemoteCmdResultSignal(
                                    command = s.optString("command").ifBlank { s.optString("name", type) },
                                    output = s.optString("output").ifBlank { s.optString("message", s.optString("summary")) },
                                    ok = s.optBoolean("ok", true),
                                    ts = s.optLong("ts", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                    RemoteStatusPayload(
                        online = json.optBoolean("online", false),
                        activeDeviceId = json.optString("activeDeviceId").orEmpty(),
                        pairCode = json.optString("pairCode").orEmpty(),
                        storageMode = json.optString("storageMode").orEmpty(),
                        activeDevice = activeDevice,
                        devices = devices,
                        cmdResults = cmdResults
                    )
                }
            }
        }
    }

    private fun parseDeviceSummary(obj: JSONObject, defaultOnline: Boolean = false): RemoteDeviceSummary {
        val simsArr = obj.optJSONArray("simCards") ?: JSONArray()
        val sims = mutableListOf<RemoteSimInfo>()
        for (i in 0 until simsArr.length()) {
            val s = simsArr.optJSONObject(i) ?: continue
            sims.add(
                RemoteSimInfo(
                    slotIndex = s.optInt("slotIndex", i),
                    carrierName = s.optString("carrierName").ifBlank { s.optString("carrier") },
                    number = s.optString("phoneNumber").ifBlank { s.optString("number") },
                    countryIso = s.optString("countryIso"),
                    networkType = s.optString("networkType")
                )
            )
        }
        return RemoteDeviceSummary(
            deviceId = obj.optString("deviceId").ifBlank { "default" },
            deviceName = obj.optString("deviceName").ifBlank { obj.optString("deviceModel", "Android") },
            deviceModel = obj.optString("deviceModel", "Android"),
            androidVersion = obj.optString("androidVersion"),
            online = obj.optBoolean("online", defaultOnline),
            batteryPercent = obj.optInt("batteryPercent", 0),
            isCharging = obj.optBoolean("isCharging", false),
            cameraStreaming = obj.optBoolean("cameraStreaming", false),
            screenMonitoring = obj.optBoolean("screenMonitoring", false),
            micActive = obj.optBoolean("micActive", false),
            callRecording = obj.optBoolean("callRecording", false),
            autoRecordPhoneCalls = obj.optBoolean("autoRecordPhoneCalls", false),
            autoUploadAfterCall = obj.optBoolean("autoUploadAfterCall", true),
            pendingRecordingsCount = obj.optInt("pendingRecordingsCount", 0),
            accessibilityReady = obj.optBoolean("accessibilityReady", false),
            shizukuInstalled = obj.optBoolean("shizukuInstalled", false),
            shizukuRunning = obj.optBoolean("shizukuRunning", false),
            shizukuGranted = obj.optBoolean("shizukuGranted", false),
            shizukuServiceBound = obj.optBoolean("shizukuServiceBound", false),
            shizukuMode = obj.optString("shizukuMode"),
            deviceAdminActive = obj.optBoolean("deviceAdminActive", false),
            deviceOwner = obj.optBoolean("deviceOwner", false),
            uninstallBlocked = obj.optBoolean("uninstallBlocked", false),
            factoryResetBlocked = obj.optBoolean("factoryResetBlocked", false),
            antiBypassLocked = obj.optBoolean("antiBypassLocked", false),
            emiEnabled = obj.optBoolean("emiEnabled", false),
            emiLocked = obj.optBoolean("emiLocked", false),
            emiStatus = obj.optString("emiStatus", "ACTIVE"),
            emiCustomerName = obj.optString("emiCustomerName"),
            emiImei = obj.optString("emiImei"),
            emiDueDate = obj.optString("emiDueDate"),
            emiDueAmount = obj.optString("emiDueAmount"),
            geofenceEnabled = obj.optBoolean("geofenceEnabled", false),
            geofenceConfigured = obj.optBoolean("geofenceConfigured", false),
            geofenceName = obj.optString("geofenceName", "Safe Zone"),
            geofenceInside = obj.optBoolean("geofenceInside", true),
            geofenceBreached = obj.optBoolean("geofenceBreached", false),
            geofenceDistanceMeters = if (obj.has("geofenceDistanceMeters") && !obj.isNull("geofenceDistanceMeters")) {
                obj.optDouble("geofenceDistanceMeters")
            } else null,
            simWatchEnabled = obj.optBoolean("simWatchEnabled", true),
            trustedSimSummary = obj.optString("trustedSimSummary"),
            currentSimSummary = obj.optString("currentSimSummary"),
            simChangeAlertActive = obj.optBoolean("simChangeAlertActive", false),
            sirenActive = obj.optBoolean("sirenActive", false),
            localIp = obj.optString("localIp"),
            publicIp = obj.optString("publicIp"),
            ipCountry = obj.optString("ipCountry"),
            ipCity = obj.optString("ipCity"),
            ipIsp = obj.optString("ipIsp"),
            gpsLat = if (obj.has("gpsLat") && !obj.isNull("gpsLat")) obj.optDouble("gpsLat") else null,
            gpsLon = if (obj.has("gpsLon") && !obj.isNull("gpsLon")) obj.optDouble("gpsLon") else null,
            masterVolumePercent = obj.optInt("masterVolumePercent", 50),
            mediaVolumePercent = obj.optInt("mediaVolumePercent", 50),
            notificationVolumePercent = obj.optInt("notificationVolumePercent", 50),
            webrtcIcePath = obj.optString("webrtcIcePath"),
            webrtcControlConnected = obj.optBoolean("webrtcControlConnected", false),
            webrtcScreenConnected = obj.optBoolean("webrtcScreenConnected", false),
            webrtcCameraConnected = obj.optBoolean("webrtcCameraConnected", false),
            webrtcMicConnected = obj.optBoolean("webrtcMicConnected", false),
            fileManagerReady = obj.optBoolean("fileManagerReady", false),
            fileManagerFoldersCount = obj.optInt("fileManagerFoldersCount", 0),
            simCards = sims,
            updatedAt = obj.optLong("updatedAt", 0L)
        )
    }

    suspend fun fetchFrame(
        baseUrl: String,
        token: String,
        deviceId: String,
        isScreen: Boolean,
        lastKnownTs: Long = 0L
    ): Result<RemoteFramePayload> = withContext(Dispatchers.IO) {
        runCatching {
            val action = if (isScreen) "screenframe" else "camframe"
            val req = Request.Builder()
                .url("$baseUrl/api/device?action=$action&deviceId=${enc(deviceId)}")
                .withControllerHeaders(token)
                .get()
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use RemoteFramePayload(available = false)
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val available = json.optBoolean("available", false)
                    val ts = json.optLong("ts", 0L)
                    if (!available) return@use RemoteFramePayload(available = false)
                    if (lastKnownTs > 0L && ts > 0L && ts == lastKnownTs) {
                        // Frame unchanged — skip Base64 decode and bitmap churn to save CPU/RAM on mobile.
                        return@use RemoteFramePayload(available = false, ts = ts, source = "unchanged")
                    }
                    val b64 = json.optString("frameBase64").trim()
                    if (b64.isBlank()) return@use RemoteFramePayload(available = false)
                    val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                        ?: return@use RemoteFramePayload(available = false)
                    RemoteFramePayload(
                        available = true,
                        ts = ts,
                        bytes = bytes,
                        width = json.optInt("width", 0),
                        height = json.optInt("height", 0),
                        lens = json.optString("lens", "BACK"),
                        source = json.optString("source", "")
                    )
                }
            }
        }
    }

    suspend fun sendCommand(
        baseUrl: String,
        token: String,
        deviceId: String,
        type: String,
        extras: Map<String, Any?> = emptyMap()
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("type", type)
                if (deviceId.isNotBlank()) put("deviceId", deviceId)
                extras.forEach { (k, v) ->
                    when (v) {
                        is List<*> -> put(k, JSONArray(v))
                        is JSONArray -> put(k, v)
                        is JSONObject -> put(k, v)
                        null -> {}
                        else -> put(k, v)
                    }
                }
            }
            val req = Request.Builder()
                .url("$baseUrl/api/control")
                .withControllerHeaders(token)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (resp.code == 401) throw ControllerAuthException("Session expired", "SESSION_EXPIRED", 401)
                    if (!resp.isSuccessful) {
                        val msg = json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                        throw IllegalStateException(msg)
                    }
                    json?.optString("message").orEmpty().ifBlank { "Queued: $type" }
                }
            }
        }
    }

    suspend fun removeDevice(baseUrl: String, token: String, deviceId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply { put("deviceId", deviceId) }
                val req = Request.Builder()
                    .url("$baseUrl/api/device?action=remove")
                    .withControllerHeaders(token)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    }
                }
            }
        }

    suspend fun removeOfflineDevices(baseUrl: String, token: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/device?action=remove-offline")
                    .withControllerHeaders(token)
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                        json?.optInt("removedCount", 0) ?: 0
                    }
                }
            }
        }

    suspend fun fetchRecordings(baseUrl: String, token: String): Result<List<RemoteRecordingItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/recordings")
                    .withControllerHeaders(token)
                    .get()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401) throw ControllerAuthException("Session expired", "SESSION_EXPIRED", 401)
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val arr = JSONArray(resp.body?.string().orEmpty().ifBlank { "[]" })
                        buildList {
                            for (i in 0 until arr.length()) {
                                val o = arr.optJSONObject(i) ?: continue
                                val tagsArr = o.optJSONArray("tags") ?: JSONArray()
                                val tags = buildList {
                                    for (j in 0 until tagsArr.length()) {
                                        tagsArr.optString(j)?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    }
                                }
                                add(
                                    RemoteRecordingItem(
                                        id = o.optString("id"),
                                        title = o.optString("title").ifBlank { "Call Recording" },
                                        phoneNumber = o.optString("phoneNumber"),
                                        callMode = o.optString("callMode", "OFFLINE_GSM"),
                                        durationMs = o.optLong("durationMs", 0L),
                                        fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                                        createdAt = o.optLong("createdAt", 0L),
                                        tags = tags,
                                        notes = o.optString("notes"),
                                        gpsLat = if (o.has("gpsLat") && !o.isNull("gpsLat")) o.optDouble("gpsLat") else null,
                                        gpsLon = if (o.has("gpsLon") && !o.isNull("gpsLon")) o.optDouble("gpsLon") else null,
                                        driveFileId = o.optString("driveFileId"),
                                        deviceName = o.optString("deviceName")
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    suspend fun downloadRecordingAudio(baseUrl: String, token: String, recId: String): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/recordings?action=audio&id=${enc(recId)}")
                    .withControllerHeaders(token)
                    .get()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        resp.body?.bytes() ?: throw IllegalStateException("Empty audio response")
                    }
                }
            }
        }

    suspend fun deleteRecording(baseUrl: String, token: String, recId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply { put("id", recId) }
                val req = Request.Builder()
                    .url("$baseUrl/api/recordings?action=delete")
                    .withControllerHeaders(token)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    }
                }
            }
        }

    suspend fun updateRecordingNotes(baseUrl: String, token: String, recId: String, notes: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply {
                    put("id", recId)
                    put("notes", notes)
                }
                val req = Request.Builder()
                    .url("$baseUrl/api/recordings?action=notes")
                    .withControllerHeaders(token)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    }
                }
            }
        }

    suspend fun fetchMacros(baseUrl: String, token: String): Result<List<AdminMacro>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=macros")
                    .withControllerHeaders(token)
                    .get()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = JSONObject(resp.body?.string().orEmpty())
                        AdminMacroStore.parseFromJson(json.optJSONArray("macros")?.toString())
                    }
                }
            }
        }

    suspend fun saveMacro(baseUrl: String, token: String, deviceId: String, macro: AdminMacro): Result<List<AdminMacro>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val mObj = JSONObject().apply {
                    put("id", macro.id)
                    put("name", macro.name)
                    put("commands", JSONArray(macro.commands))
                    put("updatedAt", macro.updatedAt)
                }
                val body = JSONObject().apply {
                    put("mode", "save")
                    put("deviceId", deviceId)
                    put("macro", mObj)
                }
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=macros")
                    .withControllerHeaders(token)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = JSONObject(resp.body?.string().orEmpty())
                        AdminMacroStore.parseFromJson(json.optJSONArray("macros")?.toString())
                    }
                }
            }
        }

    suspend fun deleteMacro(baseUrl: String, token: String, deviceId: String, macroId: String): Result<List<AdminMacro>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply {
                    put("mode", "delete")
                    put("deviceId", deviceId)
                    put("id", macroId)
                }
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=macros")
                    .withControllerHeaders(token)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = JSONObject(resp.body?.string().orEmpty())
                        AdminMacroStore.parseFromJson(json.optJSONArray("macros")?.toString())
                    }
                }
            }
        }

    suspend fun fetchSchedules(baseUrl: String, token: String): Result<List<MacroSchedule>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=schedules")
                    .withControllerHeaders(token)
                    .get()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = JSONObject(resp.body?.string().orEmpty())
                        MacroScheduleStore.parseFromJson(json.optJSONArray("schedules")?.toString())
                    }
                }
            }
        }

    suspend fun saveSchedule(
        baseUrl: String,
        token: String,
        deviceId: String,
        schedule: MacroSchedule
    ): Result<List<MacroSchedule>> = withContext(Dispatchers.IO) {
        runCatching {
            val sObj = JSONObject().apply {
                put("id", schedule.id)
                put("macroId", schedule.macroId)
                put("macroName", schedule.macroName)
                put("mode", schedule.mode)
                put("dailyTime", schedule.dailyTime)
                put("intervalMinutes", schedule.intervalMinutes)
                put("enabled", schedule.enabled)
                put("updatedAt", schedule.updatedAt)
            }
            val body = JSONObject().apply {
                put("mode", "save")
                put("deviceId", deviceId)
                put("schedule", sObj)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/control?action=schedules")
                .withControllerHeaders(token)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    MacroScheduleStore.parseFromJson(json.optJSONArray("schedules")?.toString())
                }
            }
        }
    }

    suspend fun toggleSchedule(
        baseUrl: String,
        token: String,
        deviceId: String,
        scheduleId: String,
        enabled: Boolean
    ): Result<List<MacroSchedule>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("mode", "toggle")
                put("deviceId", deviceId)
                put("id", scheduleId)
                put("enabled", enabled)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/control?action=schedules")
                .withControllerHeaders(token)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    MacroScheduleStore.parseFromJson(json.optJSONArray("schedules")?.toString())
                }
            }
        }
    }

    suspend fun deleteSchedule(
        baseUrl: String,
        token: String,
        deviceId: String,
        scheduleId: String
    ): Result<List<MacroSchedule>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("mode", "delete")
                put("deviceId", deviceId)
                put("id", scheduleId)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/control?action=schedules")
                .withControllerHeaders(token)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    MacroScheduleStore.parseFromJson(json.optJSONArray("schedules")?.toString())
                }
            }
        }
    }

    suspend fun fetchAuditLog(baseUrl: String, token: String): Result<List<RemoteAuditEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=audit&limit=40")
                    .withControllerHeaders(token)
                    .get()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val arr = json.optJSONArray("entries") ?: JSONArray()
                        buildList {
                            for (i in 0 until arr.length()) {
                                val o = arr.optJSONObject(i) ?: continue
                                add(
                                    RemoteAuditEntry(
                                        id = o.optString("id"),
                                        ts = o.optLong("ts", 0L),
                                        type = o.optString("type"),
                                        deviceId = o.optString("deviceId"),
                                        sensitive = o.optBoolean("sensitive", false),
                                        status = o.optString("status"),
                                        summary = o.optString("summary")
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    suspend fun clearAuditLog(baseUrl: String, token: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/control?action=audit")
                    .withControllerHeaders(token)
                    .delete()
                    .build()
                CloudHttpClient.executeWithFallback { client ->
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    }
                }
            }
        }

    suspend fun fileRpc(
        baseUrl: String,
        token: String,
        deviceId: String,
        op: String,
        treeUri: String = "",
        docId: String = "",
        name: String = ""
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("deviceId", deviceId)
                put("op", op)
                if (treeUri.isNotBlank()) put("treeUri", treeUri)
                if (docId.isNotBlank()) put("docId", docId)
                if (name.isNotBlank()) put("name", name)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/files?action=rpc")
                .withControllerHeaders(token)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            fileRpcClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                if (!resp.isSuccessful || json.optBoolean("ok", true).not()) {
                    throw IllegalStateException(json.optString("error").ifBlank { "HTTP ${resp.code}" })
                }
                json
            }
        }
    }
}
