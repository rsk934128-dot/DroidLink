package com.example.ui

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DroidLinkApp
import com.example.data.auth.AuthResult
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.prefs.AppSettings
import com.example.data.remote.UploadResult
import com.example.service.CallRecorderService
import com.example.service.LiveSessionState
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class RecordingFilter {
    ALL,
    OFFLINE_GSM,
    ONLINE_VOIP,
    PENDING,
    SYNCED
}

data class PermissionSnapshot(
    val camera: Boolean = false,
    val microphone: Boolean = false,
    val phoneState: Boolean = false,
    val notifications: Boolean = true,
    val accessibility: Boolean = false
)

data class UiFeedback(
    val message: String? = null,
    val playingRecordingId: Long? = null,
    val isTestingConnection: Boolean = false,
    val testConnectionResult: String? = null,
    val selectedFilter: RecordingFilter = RecordingFilter.ALL
)

class DroidLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DroidLinkApp
    private val repo = app.repository

    val recordings: StateFlow<List<CallRecordingEntity>> = repo.recordingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = repo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val liveState: StateFlow<LiveSessionState> = ServiceStateBus.state

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _feedback = MutableStateFlow(UiFeedback())
    val feedback: StateFlow<UiFeedback> = _feedback.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null

    init {
        refreshPermissions()
        viewModelScope.launch {
            settings.collect { s ->
                if (s.keepAlwaysOn && !liveState.value.isPortalRunning) {
                    runCatching { WebPortalService.start(app) }
                }
                if (s.autoRecordPhoneCalls &&
                    ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE)
                    == PackageManager.PERMISSION_GRANTED
                ) {
                    app.phoneCallMonitor.startMonitoring()
                } else {
                    app.phoneCallMonitor.stopMonitoring()
                }
            }
        }
    }

    fun refreshPermissions() {
        val cam = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val access = isAccessibilityEnabled(app)
        ServiceStateBus.setAccessibilityEnabled(access)
        ServiceStateBus.setOnlineState(repo.syncManager.isNetworkAvailable())
        _permissions.value = PermissionSnapshot(
            camera = cam,
            microphone = mic,
            phoneState = phone,
            notifications = notif,
            accessibility = access
        )
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        if (RemoteControlAccessibilityService.instance != null) return true
        val expectedComponent = ComponentName(context, RemoteControlAccessibilityService::class.java)
            .flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expectedComponent, ignoreCase = true) }
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            repo.updateUseBengaliUi(!settings.value.useBengaliUi)
        }
    }

    fun ensurePairedEmail(email: String) {
        val clean = email.trim().lowercase()
        if (clean.contains("@") && settings.value.pairedAccountEmail.isBlank()) {
            viewModelScope.launch {
                repo.updatePairedAccountEmail(clean)
            }
        }
    }

    private fun normalizeOriginUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return trimmed
        val uri = runCatching { android.net.Uri.parse(trimmed) }.getOrNull() ?: return trimmed
        val scheme = uri.scheme ?: return trimmed
        val authority = uri.authority ?: return trimmed
        return "$scheme://$authority"
    }

    fun authenticateWithGmailPassword(
        email: String,
        password: String,
        isRegister: Boolean,
        vercelUrl: String = "",
        displayName: String = "",
        onResult: (Result<String>) -> Unit
    ) {
        val cleanEmail = email.trim().lowercase()
        val cleanVercel = normalizeOriginUrl(vercelUrl)
        val useBn = settings.value.useBengaliUi

        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            onResult(
                Result.failure(
                    IllegalArgumentException(
                        if (useBn) "সঠিক Gmail ঠিকানা লিখুন।" else "Enter a valid Gmail address."
                    )
                )
            )
            return
        }
        if (password.length < 6) {
            onResult(
                Result.failure(
                    IllegalArgumentException(
                        if (useBn) "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।" else "Password must be at least 6 characters."
                    )
                )
            )
            return
        }

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    repo.ensureDeviceIdentity()
                    if (cleanVercel.startsWith("https://") || cleanVercel.startsWith("http://")) {
                        val client = OkHttpClient.Builder()
                            .connectTimeout(12, TimeUnit.SECONDS)
                            .readTimeout(15, TimeUnit.SECONDS)
                            .build()
                        val action = if (isRegister) "register" else "login"
                        val bodyJson = JSONObject().apply {
                            put("email", cleanEmail)
                            put("password", password)
                            if (displayName.isNotBlank()) {
                                put("name", displayName.trim())
                            }
                        }
                        val req = Request.Builder()
                            .url("$cleanVercel/api/auth?action=$action")
                            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                        client.newCall(req).execute().use { resp ->
                            val raw = resp.body?.string().orEmpty()
                            val json = runCatching { JSONObject(raw) }.getOrNull()
                            if (!resp.isSuccessful) {
                                val err = json?.optString("error").orEmpty().ifBlank {
                                    "HTTP ${resp.code}"
                                }
                                throw IllegalStateException(err)
                            }
                            val resolvedEmail = json?.optString("email", cleanEmail)?.ifBlank { cleanEmail } ?: cleanEmail
                            val resolvedName = json?.optString("displayName", "")?.ifBlank {
                                resolvedEmail.substringBefore('@')
                            } ?: resolvedEmail.substringBefore('@')
                            val pairCode = json?.optString("pairCode", "").orEmpty().trim()

                            repo.updateVercelRelayUrl(cleanVercel)
                            repo.updateWebsiteUrl("$cleanVercel/api/recordings")
                            if (pairCode.isNotBlank()) repo.updatePin(pairCode)
                            repo.updatePairedAccountEmail(resolvedEmail)
                            repo.updateLoggedInAccount(resolvedEmail, resolvedName)
                            runCatching {
                                repo.authManager.register(resolvedEmail, password, resolvedName)
                            }
                            resolvedEmail
                        }
                    } else {
                        val res = if (isRegister) {
                            repo.authManager.register(cleanEmail, password, displayName)
                        } else {
                            repo.authManager.login(cleanEmail, password)
                        }
                        when (res) {
                            is AuthResult.Success -> {
                                repo.updatePairedAccountEmail(res.session.email)
                                repo.updateLoggedInAccount(res.session.email, res.session.displayName)
                                res.session.email
                            }
                            is AuthResult.Error -> {
                                val msg = if (!isRegister && res.message.contains("Invalid", ignoreCase = true)) {
                                    if (useBn) {
                                        "ইমেইল বা পাসওয়ার্ড মেলেনি — প্রথমবার হলে 'নতুন অ্যাকাউন্ট' ট্যাব থেকে অ্যাকাউন্ট তৈরি করুন।"
                                    } else {
                                        "Invalid Gmail or password — if this is your first time, switch to 'Create Account'."
                                    }
                                } else {
                                    res.message
                                }
                                throw IllegalStateException(msg)
                            }
                        }
                    }
                }
            }

            if (outcome.isSuccess) {
                runCatching { WebPortalService.start(app) }
            }
            onResult(outcome)
        }
    }

    fun signOutLocalAccount() {
        viewModelScope.launch {
            repo.clearLoggedInAccount()
        }
    }

    fun startWebPortal() {
        WebPortalService.start(app)
    }

    fun stopWebPortal() {
        WebPortalService.stop(app)
    }

    fun startCallRecording(mode: CallMode) {
        CallRecorderService.start(app, mode)
    }

    fun stopCallRecording() {
        CallRecorderService.stop(app)
    }

    fun startRemoteCamera() {
        RemoteCameraService.start(app)
    }

    fun stopRemoteCamera() {
        RemoteCameraService.stop(app)
    }

    fun switchCameraLens() {
        RemoteCameraService.switchLens(app)
    }

    fun toggleCameraTorch() {
        RemoteCameraService.toggleTorch(app)
    }

    fun startScreenMonitor(resultCode: Int, data: Intent) {
        ScreenMonitorService.start(app, resultCode, data)
    }

    fun stopScreenMonitor() {
        ScreenMonitorService.stop(app)
    }

    fun startRemoteMic() {
        RemoteMicService.start(app)
    }

    fun stopRemoteMic() {
        RemoteMicService.stop(app)
    }

    fun toggleRemoteMicMute() {
        if (liveState.value.isMicExchangeActive) {
            RemoteMicService.toggleMute(app)
        }
    }

    fun toggleRemoteMicSpeaker() {
        if (liveState.value.isMicExchangeActive) {
            RemoteMicService.toggleSpeaker(app)
        }
    }

    fun stopAllSessions() {
        if (liveState.value.isCallRecording) CallRecorderService.stop(app)
        if (liveState.value.isCameraStreaming) RemoteCameraService.stop(app)
        if (liveState.value.isScreenMonitoring) ScreenMonitorService.stop(app)
        if (liveState.value.isMicExchangeActive) RemoteMicService.stop(app)
        if (liveState.value.isPortalRunning) WebPortalService.stop(app)
        showMessage("All active sessions stopped")
    }

    fun setAutoRecordCalls(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateAutoRecordPhoneCalls(enabled)
        }
    }

    fun setAutoUpload(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateAutoUploadAfterCall(enabled)
        }
    }

    fun setRequirePin(required: Boolean) {
        viewModelScope.launch {
            repo.updateRequirePinForWebControl(required)
        }
    }

    fun setKeepAlwaysOn(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateKeepAlwaysOn(enabled)
            if (enabled) {
                WebPortalService.start(app)
            }
        }
    }

    fun applyScannedQr(rawPayload: String): Boolean {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            if (trimmed.startsWith("droidlink://", ignoreCase = true)) {
                val uri = android.net.Uri.parse(trimmed)
                val email = uri.getQueryParameter("email").orEmpty().trim().lowercase()
                val code = uri.getQueryParameter("code").orEmpty().trim()
                val url = normalizeOriginUrl(uri.getQueryParameter("url").orEmpty())
                viewModelScope.launch {
                    if (email.isNotBlank()) repo.updatePairedAccountEmail(email)
                    if (code.isNotBlank()) repo.updatePin(code)
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        val isLocalLan = url.contains(":${settings.value.portalPort}") ||
                            url.contains("127.0.0.1") || url.contains("192.168.")
                        if (!isLocalLan) {
                            repo.updateVercelRelayUrl(url)
                            repo.updateWebsiteUrl("$url/api/recordings")
                        }
                    }
                    runCatching { WebPortalService.start(app) }
                    ServiceStateBus.setLastWebEvent("QR Paired: ${email.ifBlank { "Website" }}")
                    showMessage("Connected to ${email.ifBlank { "Website" }}")
                }
                true
            } else if (trimmed.startsWith("{")) {
                val json = org.json.JSONObject(trimmed)
                val email = json.optString("email", "").trim().lowercase()
                val code = json.optString("code", "").trim()
                val url = normalizeOriginUrl(json.optString("url", ""))
                viewModelScope.launch {
                    if (email.isNotBlank()) repo.updatePairedAccountEmail(email)
                    if (code.isNotBlank()) repo.updatePin(code)
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        repo.updateVercelRelayUrl(url)
                        repo.updateWebsiteUrl("$url/api/recordings")
                    }
                    runCatching { WebPortalService.start(app) }
                    showMessage("Connected to ${email.ifBlank { "Website" }}")
                }
                true
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                val clean = normalizeOriginUrl(trimmed)
                viewModelScope.launch {
                    repo.updateVercelRelayUrl(clean)
                    repo.updateWebsiteUrl("$clean/api/recordings")
                    runCatching { WebPortalService.start(app) }
                    showMessage("Vercel URL paired")
                }
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun connectManualPairing(email: String, pin: String, vercelUrl: String = "") {
        val cleanEmail = email.trim().lowercase()
        val cleanPin = pin.trim()
        val cleanVercel = normalizeOriginUrl(vercelUrl)
        if (!cleanEmail.contains("@")) {
            showMessage("Enter a valid Gmail address")
            return
        }
        viewModelScope.launch {
            repo.updatePairedAccountEmail(cleanEmail)
            if (cleanPin.isNotBlank()) {
                repo.updatePin(cleanPin)
            }
            if (cleanVercel.startsWith("http://") || cleanVercel.startsWith("https://")) {
                repo.updateVercelRelayUrl(cleanVercel)
                repo.updateWebsiteUrl("$cleanVercel/api/recordings")
            }
            runCatching { WebPortalService.start(app) }
            ServiceStateBus.setLastWebEvent("Paired: $cleanEmail")
            showMessage("Connected to $cleanEmail")
        }
    }

    fun saveWebsiteConfig(
        url: String,
        portText: String,
        pinText: String,
        vercelUrl: String = settings.value.vercelRelayUrl,
        deviceName: String = settings.value.deviceName
    ) {
        viewModelScope.launch {
            repo.ensureDeviceIdentity()
            if (deviceName.isNotBlank()) {
                repo.updateDeviceName(deviceName)
            }
            val cleanVercel = normalizeOriginUrl(vercelUrl)
            repo.updateVercelRelayUrl(cleanVercel)
            val resolvedUploadUrl = if (url.isBlank() && cleanVercel.isNotBlank()) {
                "$cleanVercel/api/recordings"
            } else {
                url.trim()
            }
            repo.updateWebsiteUrl(resolvedUploadUrl)
            portText.toIntOrNull()?.let { repo.updatePortalPort(it) }
            if (pinText.isNotBlank()) repo.updatePin(pinText)
            runCatching { WebPortalService.start(app) }
            showMessage("Settings saved")
        }
    }

    fun regeneratePin() {
        viewModelScope.launch {
            val newPin = repo.regeneratePin()
            runCatching { WebPortalService.start(app) }
            showMessage("New PIN: $newPin")
        }
    }

    fun testWebsiteUrl(url: String, pin: String) {
        viewModelScope.launch {
            _feedback.update { it.copy(isTestingConnection = true, testConnectionResult = null) }
            val result = repo.testWebsiteConnection(url, pin)
            val msg = result.fold(
                onSuccess = { "Connected ($it)" },
                onFailure = { "Failed: ${it.localizedMessage ?: "Error"}" }
            )
            _feedback.update { it.copy(isTestingConnection = false, testConnectionResult = msg) }
        }
    }

    fun uploadRecordingNow(id: Long) {
        viewModelScope.launch {
            when (val res = repo.uploadRecordingNow(id)) {
                is UploadResult.Success -> showMessage("Uploaded to website (HTTP ${res.responseCode})")
                is UploadResult.Failure -> showMessage(res.reason)
            }
        }
    }

    fun syncAllPending() {
        viewModelScope.launch {
            val count = repo.syncAllPending()
            showMessage(if (count > 0) "Synced $count recording(s)" else "No pending uploads or website URL not set")
        }
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        if (_feedback.value.playingRecordingId == recording.id) {
            stopAudioPlayback()
        }
        viewModelScope.launch {
            repo.deleteRecording(recording)
        }
    }

    fun toggleAudioPlayback(recording: CallRecordingEntity) {
        if (_feedback.value.playingRecordingId == recording.id) {
            stopAudioPlayback()
            return
        }
        stopAudioPlayback()
        try {
            val player = MediaPlayer().apply {
                setDataSource(recording.filePath)
                setOnCompletionListener {
                    stopAudioPlayback()
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _feedback.update { it.copy(playingRecordingId = recording.id) }
        } catch (e: Exception) {
            showMessage("Unable to play audio: ${e.localizedMessage}")
        }
    }

    private fun stopAudioPlayback() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        _feedback.update { it.copy(playingRecordingId = null) }
    }

    fun setFilter(filter: RecordingFilter) {
        _feedback.update { it.copy(selectedFilter = filter) }
    }

    fun showMessage(msg: String) {
        _feedback.update { it.copy(message = msg) }
    }

    fun clearMessage() {
        _feedback.update { it.copy(message = null) }
    }

    override fun onCleared() {
        stopAudioPlayback()
        super.onCleared()
    }
}
