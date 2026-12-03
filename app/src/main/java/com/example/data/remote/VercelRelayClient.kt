package com.example.data.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import com.example.service.CallRecorderService
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.ScreenConsentActivity
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.webrtc.WebRtcHostManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class VercelRelayClient(
    private val context: Context,
    private val repository: DroidLinkRepository,
    private val webRtcHost: WebRtcHostManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private var loopJob: Job? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    fun wakeNow() {
        wakeSignal.trySend(Unit)
    }

    fun start() {
        if (loopJob?.isActive == true) {
            wakeNow()
            return
        }
        loopJob = scope.launch {
            while (isActive) {
                repository.ensureDeviceIdentity()
                val settings = repository.getSettings()
                val baseUrl = normalizeOrigin(settings.vercelRelayUrl)
                val email = settings.pairedAccountEmail.trim().lowercase()
                val pin = settings.pairingPin.trim()
                val deviceId = settings.deviceId.trim()
                val deviceName = settings.deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" }

                if (!baseUrl.startsWith("http") || email.isBlank() || deviceId.isBlank()) {
                    val reason = when {
                        !baseUrl.startsWith("http") -> "Set Vercel Website URL in Connect Account / Settings"
                        email.isBlank() -> "Set paired Gmail in Connect Account"
                        else -> "Initializing device ID..."
                    }
                    ServiceStateBus.updateVercelRelayState(false, baseUrl.ifBlank { null }, reason)
                    withTimeoutOrNull(4000L) { wakeSignal.receive() }
                    continue
                }

                var hadActivity = false
                try {
                    val state = ServiceStateBus.state.value
                    val (batteryPct, charging) = readBatteryInfo()
                    val payload = JSONObject().apply {
                        put("email", email)
                        put("pairCode", pin)
                        put("deviceId", deviceId)
                        put("deviceName", deviceName)
                        put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                        put("androidVersion", "Android ${Build.VERSION.RELEASE}")
                        put("batteryPercent", batteryPct)
                        put("isCharging", charging)
                        put("cameraStreaming", state.isCameraStreaming)
                        put("cameraLens", if (state.cameraLensFacing == 0) "FRONT" else "BACK")
                        put("screenMonitoring", state.isScreenMonitoring)
                        put("accessibilityReady", state.isAccessibilityEnabled)
                        put("callRecording", state.isCallRecording)
                        put("micActive", state.isMicExchangeActive)
                        put("micMuted", state.isMicMuted)
                        put("speakerphoneOn", state.isSpeakerphoneOn)
                        put("webrtcMicConnected", state.webrtcMicConnected)
                        put("lastWebEvent", state.lastWebEvent ?: "")
                    }

                    val req = Request.Builder()
                        .url("$baseUrl/api/device?action=heartbeat")
                        .header("Authorization", "Bearer $pin")
                        .header("X-DroidLink-Email", email)
                        .header("X-DroidLink-Device-Id", deviceId)
                        .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()

                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        val json = runCatching { JSONObject(raw) }.getOrNull()
                        if (resp.isSuccessful) {
                            ServiceStateBus.updateVercelRelayState(true, baseUrl, "Connected (Live)")
                            val cmds = json?.optJSONArray("commands") ?: JSONArray()
                            if (cmds.length() > 0) hadActivity = true
                            for (i in 0 until cmds.length()) {
                                val cmd = cmds.optJSONObject(i) ?: continue
                                dispatchCommand(baseUrl, email, pin, deviceId, cmd)
                            }
                        } else {
                            val errMsg = json?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                            ServiceStateBus.updateVercelRelayState(false, baseUrl, errMsg)
                        }
                    }
                } catch (e: Exception) {
                    val err = e.localizedMessage?.take(60) ?: "Network error"
                    ServiceStateBus.updateVercelRelayState(false, baseUrl, "Offline: $err")
                }

                val live = ServiceStateBus.state.value
                val nextDelay = when {
                    hadActivity -> 900L
                    live.isCameraStreaming || live.isScreenMonitoring || live.isMicExchangeActive || live.webrtcControlConnected -> 1500L
                    else -> 3200L
                }
                withTimeoutOrNull(nextDelay) { wakeSignal.receive() }
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        ServiceStateBus.updateVercelRelayState(false, null, "Stopped")
    }

    private fun normalizeOrigin(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return trimmed
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return trimmed
        val scheme = uri.scheme ?: return trimmed
        val authority = uri.authority ?: return trimmed
        return "$scheme://$authority"
    }

    private fun dispatchCommand(baseUrl: String, email: String, pin: String, deviceId: String, cmd: JSONObject) {
        when (cmd.optString("type")) {
            "webrtc_offer" -> {
                val channel = cmd.optString("channel", "control")
                val sdp = cmd.optString("sdp", "")
                val includeAudio = cmd.optBoolean("audio", false)
                if (sdp.isNotBlank()) {
                    scope.launch {
                        runCatching {
                            val answer = webRtcHost.handleOffer(channel, sdp, includeAudio)
                            postSignal(
                                baseUrl,
                                email,
                                pin,
                                deviceId,
                                JSONObject()
                                    .put("type", "webrtc_answer")
                                    .put("channel", channel)
                                    .put("sessionId", answer.sessionId)
                                    .put("sdp", answer.sdp)
                            )
                            repeat(6) {
                                delay(450L)
                                val candidates = webRtcHost.drainLocalIceCandidates(answer.sessionId)
                                for (idx in 0 until candidates.length()) {
                                    val c = candidates.getJSONObject(idx)
                                    postSignal(
                                        baseUrl,
                                        email,
                                        pin,
                                        deviceId,
                                        JSONObject()
                                            .put("type", "webrtc_ice")
                                            .put("channel", channel)
                                            .put("sessionId", answer.sessionId)
                                            .put("candidate", c.optString("candidate"))
                                            .put("sdpMid", c.optString("sdpMid"))
                                            .put("sdpMLineIndex", c.optInt("sdpMLineIndex", 0))
                                    )
                                }
                            }
                        }.onFailure { err ->
                            ServiceStateBus.setLastWebEvent("WebRTC $channel error: ${err.localizedMessage ?: "failed"}")
                        }
                    }
                }
            }

            "webrtc_ice" -> {
                val sid = cmd.optString("sessionId", "")
                val cand = cmd.optString("candidate", "")
                val mid = cmd.optString("sdpMid", "")
                val idx = cmd.optInt("sdpMLineIndex", 0)
                if (sid.isNotBlank() && cand.isNotBlank()) {
                    webRtcHost.addRemoteIceCandidate(sid, cand, mid, idx)
                }
            }

            "webrtc_close" -> {
                val ch = cmd.optString("channel", "")
                if (ch.isNotBlank()) webRtcHost.closeChannel(ch) else webRtcHost.closeAll()
            }

            "camera_start" -> {
                if (hasPerm(Manifest.permission.CAMERA)) {
                    runCatching {
                        RemoteCameraService.start(context)
                        ServiceStateBus.setLastWebEvent("Camera started via Vercel")
                    }.onFailure {
                        ServiceStateBus.setLastWebEvent("Camera start failed: ${it.localizedMessage}")
                    }
                } else {
                    ServiceStateBus.setLastWebEvent("Camera permission needed on phone")
                }
            }

            "camera_stop" -> RemoteCameraService.stop(context)
            "camera_switch" -> RemoteCameraService.switchLens(context)
            "camera_torch" -> RemoteCameraService.toggleTorch(context)

            "screen_start" -> {
                if (!ServiceStateBus.state.value.isScreenMonitoring) {
                    runCatching {
                        ScreenConsentActivity.launch(context)
                        ServiceStateBus.setLastWebEvent("Screen share consent requested")
                    }.onFailure {
                        ServiceStateBus.setLastWebEvent("Open DroidLink app once to approve Screen Share")
                    }
                }
            }

            "screen_stop" -> ScreenMonitorService.stop(context)

            "rec_start" -> {
                if (hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    val modeStr = cmd.optString("mode", CallMode.ONLINE_VOIP.name)
                    val mode = runCatching { CallMode.valueOf(modeStr) }.getOrDefault(CallMode.ONLINE_VOIP)
                    runCatching { CallRecorderService.start(context, mode) }
                        .onFailure { ServiceStateBus.setLastWebEvent("Recording start failed: ${it.localizedMessage}") }
                } else {
                    ServiceStateBus.setLastWebEvent("Microphone permission needed on phone")
                }
            }

            "rec_stop" -> CallRecorderService.stop(context)

            "mic_start" -> {
                if (hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    runCatching {
                        RemoteMicService.start(context)
                        ServiceStateBus.setLastWebEvent("Remote Mic Exchange started via Vercel")
                    }.onFailure {
                        ServiceStateBus.setLastWebEvent("Mic Exchange failed: ${it.localizedMessage}")
                    }
                } else {
                    ServiceStateBus.setLastWebEvent("Microphone permission needed on phone")
                }
            }

            "mic_stop" -> RemoteMicService.stop(context)

            "mic_mute" -> {
                if (ServiceStateBus.state.value.isMicExchangeActive) {
                    RemoteMicService.toggleMute(context)
                }
            }

            "mic_speaker" -> {
                if (ServiceStateBus.state.value.isMicExchangeActive) {
                    RemoteMicService.toggleSpeaker(context)
                }
            }

            "tap" -> {
                RemoteControlAccessibilityService.instance?.performTap(
                    cmd.optDouble("x", 0.5).toFloat(),
                    cmd.optDouble("y", 0.5).toFloat()
                )
            }

            "swipe" -> {
                RemoteControlAccessibilityService.instance?.performSwipe(
                    normX1 = cmd.optDouble("x1", 0.5).toFloat(),
                    normY1 = cmd.optDouble("y1", 0.7).toFloat(),
                    normX2 = cmd.optDouble("x2", 0.5).toFloat(),
                    normY2 = cmd.optDouble("y2", 0.3).toFloat(),
                    durationMs = cmd.optLong("duration", 260L)
                )
            }

            "action" -> {
                RemoteControlAccessibilityService.instance?.performGlobalNav(
                    cmd.optString("action", "HOME")
                )
            }

            "rename_device" -> {
                val newName = cmd.optString("name", "").trim()
                if (newName.isNotBlank()) {
                    scope.launch {
                        repository.updateDeviceName(newName)
                        ServiceStateBus.setLastWebEvent("Renamed to $newName")
                    }
                }
            }
        }
    }

    private fun postSignal(baseUrl: String, email: String, pin: String, deviceId: String, body: JSONObject) {
        runCatching {
            body.put("deviceId", deviceId)
            val req = Request.Builder()
                .url("$baseUrl/api/device?action=signal")
                .header("Authorization", "Bearer $pin")
                .header("X-DroidLink-Email", email)
                .header("X-DroidLink-Device-Id", deviceId)
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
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
}
