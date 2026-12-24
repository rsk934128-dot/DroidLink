package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DroidLinkApp
import com.example.data.auth.AuthResult
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.prefs.AppSettings
import com.example.data.remote.CloudHttpClient
import com.example.data.remote.ControllerLockSecurity
import com.example.data.remote.UploadResult
import com.example.data.remote.VercelRelayClient
import com.example.service.AntiTheftSirenManager
import com.example.service.CallRecorderService
import com.example.service.DeviceTelemetryHelper
import com.example.service.DroidLinkDeviceAdminReceiver
import com.example.service.EmiLockManager
import com.example.service.GeofenceMonitor
import com.example.service.IpLookupResult
import com.example.service.LiveSessionState
import com.example.service.NotificationHelper
import com.example.service.NumberPrefixInfo
import com.example.service.PermissionProfileStore
import com.example.service.PermissionRestorePlan
import com.example.service.RemoteCameraService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteMicService
import com.example.service.ScreenMonitorService
import com.example.service.ServiceStateBus
import com.example.service.SimCardInfo
import com.example.service.SimChangeMonitor
import com.example.service.StorageFileManager
import com.example.service.WebPortalService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineExceptionHandler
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
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.UnknownHostException

enum class RecordingFilter {
    ALL,
    OFFLINE_GSM,
    ONLINE_VOIP,
    PENDING,
    SYNCED
}

enum class MinDurationFilter(val minDurationMs: Long) {
    ALL(0L),
    OVER_30S(30_000L),
    OVER_1M(60_000L),
    OVER_3M(180_000L),
    OVER_5M(300_000L),
    OVER_10M(600_000L)
}

data class PermissionSnapshot(
    val camera: Boolean = false,
    val microphone: Boolean = false,
    val phoneState: Boolean = false,
    val location: Boolean = false,
    val notifications: Boolean = true,
    val accessibility: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val powerSaveMode: Boolean = false,
    val autoRevokeExempt: Boolean = true,
    val fileManagerFoldersCount: Int = 0
) {
    val fileManagerGranted: Boolean get() = fileManagerFoldersCount > 0
}

data class NetworkSearchState(
    val isRefreshingTelemetry: Boolean = false,
    val isSearchingIp: Boolean = false,
    val ipQuery: String = "",
    val ipResult: IpLookupResult? = null,
    val numberQuery: String = "",
    val numberPrefixInfo: NumberPrefixInfo? = null,
    val matchingSims: List<SimCardInfo> = emptyList()
)

data class UiFeedback(
    val message: String? = null,
    val playingRecordingId: Long? = null,
    val playingPositionMs: Long = 0L,
    val playingDurationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isTestingConnection: Boolean = false,
    val testConnectionResult: String? = null,
    val selectedFilter: RecordingFilter = RecordingFilter.ALL,
    val selectedMinDuration: MinDurationFilter = MinDurationFilter.ALL,
    val selectedDateFilter: RecordingDateFilter = RecordingDateFilter.ALL,
    val selectedSortOrder: RecordingSortOrder = RecordingSortOrder.DATE_DESC,
    val phoneSearchOnly: Boolean = false,
    val recordingsSearchQuery: String = "",
    val specificDateFilter: String = "",
    val phoneNumberFilter: String = ""
)

class AuthFlowException(message: String, val errorCode: String = "") : IllegalStateException(message)

class DroidLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as? DroidLinkApp ?: application.applicationContext as DroidLinkApp
    private val repo = app.repository

    val recordings: StateFlow<List<CallRecordingEntity>> = repo.recordingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = repo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val liveState: StateFlow<LiveSessionState> = ServiceStateBus.state

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _restorePlan = MutableStateFlow(PermissionRestorePlan())
    val restorePlan: StateFlow<PermissionRestorePlan> = _restorePlan.asStateFlow()

    private val _feedback = MutableStateFlow(UiFeedback())
    val feedback: StateFlow<UiFeedback> = _feedback.asStateFlow()

    private val _networkSearch = MutableStateFlow(NetworkSearchState())
    val networkSearch: StateFlow<NetworkSearchState> = _networkSearch.asStateFlow()

    private val vmExceptionHandler = CoroutineExceptionHandler { _, err ->
        Log.w("DroidLinkViewModel", "Unhandled ViewModel coroutine error", err)
    }

    private var mediaPlayer: MediaPlayer? = null

    init {
        refreshPermissions()
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            runCatching {
                DeviceTelemetryHelper.refreshDeviceTelemetry(app, forcePublicIpLookup = false)
            }
        }
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            settings.collect { s ->
                runCatching {
                    ServiceStateBus.setKeepAlwaysOnCached(s.keepAlwaysOn)
                    EmiLockManager.syncBusFromSettings(s)
                    GeofenceMonitor.syncBusFromSettings(s)
                    SimChangeMonitor.syncBusFromSettings(app, s)
                    NotificationHelper.setNotificationsHiddenSync(app, s.hideMobileNotifications)
                    ServiceStateBus.setRemoteControlEnabled(s.remoteControlEnabled)
                    DeviceTelemetryHelper.updateLocationTrackingInterval(app, s.ecoBatteryOptimizationEnabled)
                    if (DeviceTelemetryHelper.hasLocationPermission(app)) {
                        DeviceTelemetryHelper.startLiveLocationTracking(app)
                    }
                    val hasLoggedInSession = s.loggedInAccountEmail.isNotBlank() ||
                        runCatching { Firebase.auth.currentUser != null }.getOrDefault(false)
                    if (hasLoggedInSession &&
                        s.keepAlwaysOn &&
                        (ServiceStateBus.state.value.isAppInForeground ||
                            WebPortalService.canStartForegroundFromBackground(app)) &&
                        !liveState.value.isPortalRunning &&
                        !WebPortalService.isServiceActive
                    ) {
                        WebPortalService.start(
                            context = app,
                            fromBackground = !ServiceStateBus.state.value.isAppInForeground
                        )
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
    }

    fun refreshPermissions() {
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            runCatching {
                val cam = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                val mic = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                val phone = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) ==
                    PackageManager.PERMISSION_GRANTED
                val loc = DeviceTelemetryHelper.hasLocationPermission(app)
                val notif = NotificationHelper.isSystemNotificationsEnabled(app)
                val accessBound = RemoteControlAccessibilityService.isServiceBound()
                val accessSystem = RemoteControlAccessibilityService.isEnabledInSystem(app)
                val access = accessBound
                val batterySnap = DeviceTelemetryHelper.readBatteryOptimizationSnapshot(app)
                val batteryOk = batterySnap.batteryUnrestricted
                val autoRevokeOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { app.packageManager.isAutoRevokeWhitelisted }.getOrDefault(true)
                } else {
                    true
                }
                ServiceStateBus.setAccessibilityEnabled(accessBound)
                if (!accessBound && accessSystem) {
                    ServiceStateBus.setLastWebEvent("Accessibility toggled in Settings but not bound — toggle DroidLink Accessibility OFF then ON")
                }
                DroidLinkDeviceAdminReceiver.refreshBusStatus(app)
                ServiceStateBus.setOnlineState(repo.syncManager.isNetworkAvailable())
                val grantedFolders = StorageFileManager.refreshBusFileManagerCount(app)
                val snapshot = PermissionSnapshot(
                    camera = cam,
                    microphone = mic,
                    phoneState = phone,
                    location = loc,
                    notifications = notif,
                    accessibility = access,
                    batteryUnrestricted = batteryOk,
                    powerSaveMode = batterySnap.powerSaveMode,
                    autoRevokeExempt = autoRevokeOk,
                    fileManagerFoldersCount = grantedFolders
                )
                _permissions.value = snapshot
                val profile = PermissionProfileStore.recordGranted(app, snapshot)
                _restorePlan.value = PermissionProfileStore.computeRestorePlan(
                    profile = profile,
                    current = snapshot,
                    hideMobileNotifications = settings.value.hideMobileNotifications
                )
                if (ServiceStateBus.state.value.isAppInForeground &&
                    WebPortalService.isServiceActive &&
                    ServiceStateBus.state.value.isPortalRunning
                ) {
                    WebPortalService.refreshPrivilegedCapabilities(app)
                }
                if (cam && mic && phone && loc && !settings.value.permissionsGrantedOnce) {
                    repo.setPermissionsGrantedOnce(true)
                }
                if (loc) {
                    DeviceTelemetryHelper.startLiveLocationTracking(app)
                }
                DeviceTelemetryHelper.refreshDeviceTelemetry(app, forcePublicIpLookup = false)
                VercelRelayClient.wakeActiveRelay()
            }
        }
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            repo.updateUseBengaliUi(!settings.value.useBengaliUi)
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            repo.updateUseDarkTheme(!settings.value.useDarkTheme)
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
        if (trimmed.isBlank()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else if (trimmed.contains('.')) {
            "https://$trimmed"
        } else {
            return trimmed
        }
        val uri = runCatching { android.net.Uri.parse(withScheme) }.getOrNull() ?: return withScheme
        val scheme = uri.scheme?.lowercase() ?: return withScheme
        val authority = uri.authority ?: return withScheme
        return "$scheme://$authority"
    }

    private fun mapNetworkAuthError(
        error: Throwable,
        vercelOrigin: String,
        useBn: Boolean
    ): AuthFlowException {
        val host = runCatching { android.net.Uri.parse(vercelOrigin).host }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: vercelOrigin
        val isDnsFailure = error is UnknownHostException
        val message = if (useBn) {
            if (isDnsFailure) {
                "$host ঠিকানাটি খুঁজে পাওয়া যায়নি — URL বানান অথবা ইন্টারনেট সংযোগ পরীক্ষা করুন। চাইলে নিচে থেকে অফলাইনেই প্রবেশ করতে পারেন।"
            } else {
                "$host সার্ভারে সংযোগ করা যায়নি (নেটওয়ার্ক বা সার্ভার রেসপন্স ধীর)। আবার চেষ্টা করুন অথবা এই URL সংরক্ষণ করেই অ্যাপে প্রবেশ করুন — নেটওয়ার্ক পেলে স্বয়ংক্রিয়ভাবে সিঙ্ক হবে।"
            }
        } else {
            if (isDnsFailure) {
                "Could not resolve $host — verify the URL or internet connection, or continue offline below."
            } else {
                "Could not connect to $host right now (timeout or network block). Retry or continue into the app with this URL saved — cloud sync will connect automatically."
            }
        }
        return AuthFlowException(message, "NETWORK_UNREACHABLE")
    }

    private fun mapAuthErrorMessage(
        errorCode: String,
        rawMessage: String,
        isRegister: Boolean,
        useBn: Boolean,
        isWebsite: Boolean
    ): String {
        val code = errorCode.trim().uppercase()
        return when {
            code == "ACCOUNT_NOT_FOUND" ||
                (!isRegister && (rawMessage.contains("not found", ignoreCase = true) ||
                    rawMessage.contains("Invalid", ignoreCase = true))) -> {
                if (useBn) {
                    if (isWebsite) {
                        "এই Gmail-এ ওয়েবসাইটে কোনো অ্যাকাউন্ট পাওয়া যায়নি — নিচের 'নতুন অ্যাকাউন্ট তৈরি করে প্রবেশ করুন' বাটনে চাপ দিন অথবা Vercel URL খালি রেখে প্রবেশ করুন।"
                    } else {
                        "এই Gmail-এ কোনো অ্যাকাউন্ট পাওয়া যায়নি — প্রথমবার হলে নিচের 'নতুন অ্যাকাউন্ট তৈরি করে প্রবেশ করুন' বাটনে চাপ দিন।"
                    }
                } else {
                    if (isWebsite) {
                        "No account found on the website for this Gmail — tap 'Create Account & Enter' below or leave Vercel URL blank."
                    } else {
                        "No account found for this Gmail — tap 'Create Account & Enter' below if this is your first time."
                    }
                }
            }
            code == "WRONG_PASSWORD" -> {
                if (useBn) {
                    "পাসওয়ার্ড মেলেনি — অনুগ্রহ করে সঠিক পাসওয়ার্ড দিয়ে আবার চেষ্টা করুন।"
                } else {
                    "Incorrect password for this Gmail. Please double-check your password."
                }
            }
            code == "ACCOUNT_EXISTS" -> {
                if (useBn) {
                    "এই Gmail-এ আগে থেকেই অ্যাকাউন্ট রয়েছে — 'লগইন' ট্যাব থেকে পাসওয়ার্ড দিয়ে প্রবেশ করুন।"
                } else {
                    "An account already exists for this Gmail — switch to Login."
                }
            }
            else -> rawMessage
        }
    }

    fun authenticateWithGmailPassword(
        email: String,
        password: String,
        isRegister: Boolean,
        vercelUrl: String = "",
        displayName: String = "",
        skipWebsiteCheck: Boolean = false,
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

        viewModelScope.launch(vmExceptionHandler) {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    repo.ensureDeviceIdentity()
                    val hasWebsiteUrl = cleanVercel.startsWith("https://") || cleanVercel.startsWith("http://")
                    if (hasWebsiteUrl && !skipWebsiteCheck) {
                        val action = if (isRegister) "register" else "login"
                        val currentSettings = repo.getSettings()
                        val existingProof = currentSettings.cloudAccountProof.takeIf {
                            it.isNotBlank() &&
                                (currentSettings.pairedAccountEmail.equals(cleanEmail, ignoreCase = true) ||
                                    currentSettings.loggedInAccountEmail.equals(cleanEmail, ignoreCase = true))
                        }.orEmpty()
                        val bodyJson = JSONObject().apply {
                            put("email", cleanEmail)
                            put("password", password)
                            if (displayName.isNotBlank()) {
                                put("name", displayName.trim())
                            }
                            if (existingProof.isNotBlank()) {
                                put("accountProof", existingProof)
                            }
                        }
                        val req = Request.Builder()
                            .url("$cleanVercel/api/auth?action=$action")
                            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                        try {
                            CloudHttpClient.executeWithFallback { client ->
                                client.newCall(req).execute().use { resp ->
                                    val raw = resp.body?.string().orEmpty()
                                    val json = runCatching { JSONObject(raw) }.getOrNull()
                                    if (!resp.isSuccessful) {
                                        val errorCode = json?.optString("errorCode", "").orEmpty()
                                        val serverErr = json?.optString("error").orEmpty().ifBlank {
                                            "HTTP ${resp.code}"
                                        }
                                        val msg = mapAuthErrorMessage(
                                            errorCode = errorCode,
                                            rawMessage = serverErr,
                                            isRegister = isRegister,
                                            useBn = useBn,
                                            isWebsite = true
                                        )
                                        throw AuthFlowException(msg, errorCode.ifBlank {
                                            if (!isRegister && serverErr.contains("Invalid", ignoreCase = true)) "ACCOUNT_NOT_FOUND" else ""
                                        })
                                    }
                                    val resolvedEmail = json?.optString("email", cleanEmail)?.ifBlank { cleanEmail } ?: cleanEmail
                                    val resolvedName = json?.optString("displayName", "")?.ifBlank {
                                        resolvedEmail.substringBefore('@')
                                    } ?: resolvedEmail.substringBefore('@')
                                    val pairCode = json?.optString("pairCode", "").orEmpty().trim()
                                    val accountProof = json?.optString("accountProof", "").orEmpty().trim()

                                    repo.updateVercelRelayUrl(cleanVercel)
                                    repo.updateWebsiteUrl("$cleanVercel/api/recordings")
                                    if (pairCode.isNotBlank()) repo.updatePin(pairCode)
                                    if (accountProof.isNotBlank()) repo.updateCloudAccountProof(accountProof)
                                    repo.updatePairedAccountEmail(resolvedEmail)
                                    repo.updateLoggedInAccount(resolvedEmail, resolvedName)
                                    runCatching {
                                        repo.authManager.register(resolvedEmail, password, resolvedName)
                                    }
                                    resolvedEmail
                                }
                            }
                        } catch (authEx: AuthFlowException) {
                            throw authEx
                        } catch (netEx: Throwable) {
                            throw mapNetworkAuthError(netEx, cleanVercel, useBn)
                        }
                    } else {
                        val res = if (isRegister) {
                            val reg = repo.authManager.register(cleanEmail, password, displayName)
                            if (skipWebsiteCheck && reg is AuthResult.Error && reg.errorCode == "ACCOUNT_EXISTS") {
                                repo.authManager.login(cleanEmail, password)
                            } else {
                                reg
                            }
                        } else {
                            val loginRes = repo.authManager.login(cleanEmail, password)
                            if (skipWebsiteCheck && loginRes is AuthResult.Error && loginRes.errorCode == "ACCOUNT_NOT_FOUND") {
                                repo.authManager.register(cleanEmail, password, displayName)
                            } else {
                                loginRes
                            }
                        }
                        when (res) {
                            is AuthResult.Success -> {
                                if (hasWebsiteUrl) {
                                    repo.updateVercelRelayUrl(cleanVercel)
                                    repo.updateWebsiteUrl("$cleanVercel/api/recordings")
                                }
                                repo.updatePairedAccountEmail(res.session.email)
                                repo.updateLoggedInAccount(res.session.email, res.session.displayName)
                                res.session.email
                            }
                            is AuthResult.Error -> {
                                val msg = mapAuthErrorMessage(
                                    errorCode = res.errorCode,
                                    rawMessage = res.message,
                                    isRegister = isRegister,
                                    useBn = useBn,
                                    isWebsite = false
                                )
                                throw AuthFlowException(msg, res.errorCode)
                            }
                        }
                    }
                }
            }

            if (outcome.isSuccess) {
                runCatching {
                    WebPortalService.start(
                        context = app,
                        fromBackground = !ServiceStateBus.state.value.isAppInForeground
                    )
                }
            }
            runCatching { onResult(outcome) }
        }
    }

    fun signOutLocalAccount() {
        viewModelScope.launch {
            repo.clearLoggedInAccount()
        }
    }

    fun startWebPortal() {
        runCatching { WebPortalService.start(app) }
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
        if (liveState.value.isScreenMonitoring || ScreenMonitorService.hasActiveGrant) {
            ScreenMonitorService.hardStop(app)
        }
        if (liveState.value.isMicExchangeActive) RemoteMicService.stop(app)
        if (liveState.value.isPortalRunning) WebPortalService.stop(app)
        ServiceStateBus.addAdminAudit("Stopped all active remote sessions")
        showMessage("All active sessions stopped")
    }

    fun restartWebPortalHost() {
        runCatching { WebPortalService.start(app) }
        ServiceStateBus.addAdminAudit("Web Console Host restarted")
        showMessage(if (settings.value.useBengaliUi) "হোস্ট সার্ভিস রিস্টার্ট হয়েছে" else "Host service restarted")
    }

    fun lockDeviceViaAdmin() {
        val ok = DroidLinkDeviceAdminReceiver.lockDeviceNow(app)
        if (!ok) {
            showMessage(
                if (settings.value.useBengaliUi) "প্রথমে Device Admin চালু করুন"
                else "Activate Device Admin first"
            )
        }
    }

    fun toggleEnterpriseUninstallBlock(blocked: Boolean) {
        val res = DroidLinkDeviceAdminReceiver.setUninstallBlocked(app, blocked)
        res.onSuccess {
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (blocked) "এন্টারপ্রাইজ আন-ইনস্টল লক চালু হয়েছে" else "আন-ইনস্টল লক বন্ধ হয়েছে"
                } else {
                    if (blocked) "Enterprise Uninstall Lock enabled" else "Enterprise Uninstall Lock disabled"
                }
            )
        }.onFailure { err ->
            showMessage(
                if (settings.value.useBengaliUi) "এটির জন্য ফোনে Enterprise Device Owner সেটআপ প্রয়োজন"
                else (err.message ?: "Enterprise Device Owner required")
            )
        }
    }

    fun toggleEnterpriseFactoryResetBlock(blocked: Boolean) {
        val res = DroidLinkDeviceAdminReceiver.setFactoryResetBlocked(app, blocked)
        res.onSuccess {
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (blocked) "ফ্যাক্টরি রিসেট লক চালু হয়েছে" else "ফ্যাক্টরি রিসেট লক বন্ধ হয়েছে"
                } else {
                    if (blocked) "Factory Reset restriction enabled" else "Factory Reset restriction cleared"
                }
            )
        }.onFailure { err ->
            showMessage(
                if (settings.value.useBengaliUi) "ফ্যাক্টরি রিসেট লক করতে Enterprise Device Owner প্রয়োজন"
                else (err.message ?: "Enterprise Device Owner required")
            )
        }
    }

    fun toggleAntiBypassLock(enabled: Boolean) {
        val res = DroidLinkDeviceAdminReceiver.setAntiBypassLock(app, enabled)
        res.onSuccess {
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enabled) "সম্পূর্ণ Anti-Bypass EMI লক চালু হয়েছে" else "Anti-Bypass লক বন্ধ হয়েছে"
                } else {
                    if (enabled) "Full Anti-Bypass EMI Lock enabled" else "Anti-Bypass Lock disabled"
                }
            )
        }.onFailure { err ->
            showMessage(
                if (settings.value.useBengaliUi) "Anti-Bypass EMI লকের জন্য ফোনে Enterprise Device Owner প্রোভিশনিং প্রয়োজন"
                else (err.message ?: "Enterprise Device Owner required")
            )
        }
    }

    fun updateLockScreenNotice(notice: String) {
        val res = DroidLinkDeviceAdminReceiver.setLockScreenNotice(app, notice)
        res.onSuccess {
            showMessage(
                if (settings.value.useBengaliUi) "লক স্ক্রিন বার্তা আপডেট হয়েছে" else "Lock screen notice updated"
            )
        }.onFailure { err ->
            showMessage(
                if (settings.value.useBengaliUi) "লক স্ক্রিন বার্তার জন্য Enterprise Device Owner প্রয়োজন"
                else (err.message ?: "Enterprise Device Owner required")
            )
        }
    }

    fun saveAdminLockPin(pin: String) {
        val cleaned = pin.filter { it.isDigit() }.take(6)
        viewModelScope.launch {
            repo.updateAdminLockPin(cleaned)
            ServiceStateBus.addAdminAudit(
                if (cleaned.isEmpty()) "Admin PIN lock removed" else "Admin PIN lock updated"
            )
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (cleaned.isEmpty()) "এডমিন পিন লক বন্ধ হয়েছে" else "এডমিন পিন সেভ হয়েছে"
                } else {
                    if (cleaned.isEmpty()) "Admin PIN removed" else "Admin PIN saved"
                }
            )
        }
    }

    fun clearAdminAuditLogs() {
        ServiceStateBus.clearAdminAudits()
    }

    fun runAdminCommand(rawCommand: String, onComplete: () -> Unit = {}) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.example.service.AdminCommandRunner.execute(
                    context = app,
                    rawCommand = rawCommand,
                    origin = "MobileAdmin",
                    onSyncNow = { syncAllPending() },
                    onRestartHost = { restartWebPortalHost() },
                    onSirenControl = { start ->
                        if (start) startAntiTheftSiren() else stopAntiTheftSiren()
                    }
                )
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    onComplete()
                }
            }
        }
    }

    fun clearAdminCommandHistory() {
        ServiceStateBus.clearAdminCmdHistory()
    }

    fun runAdminMacro(macro: com.example.service.AdminMacro, onComplete: () -> Unit = {}) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.example.service.AdminCommandRunner.runSequence(
                    context = app,
                    name = macro.name,
                    commands = macro.commands,
                    origin = "MobileAdmin",
                    onSyncNow = { syncAllPending() },
                    onRestartHost = { restartWebPortalHost() },
                    onSirenControl = { start ->
                        if (start) startAntiTheftSiren() else stopAntiTheftSiren()
                    }
                )
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    onComplete()
                }
            }
        }
    }

    fun saveAdminMacro(name: String, commands: List<String>) {
        val cleaned = com.example.service.AdminMacroStore.sanitizeMacro(
            id = null,
            name = name,
            commands = commands
        ) ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = com.example.service.AdminMacroStore.parseFromJson(repo.getSettings().adminMacrosJson)
            val next = com.example.service.AdminMacroStore.upsert(current, cleaned)
            repo.saveAdminMacrosJson(com.example.service.AdminMacroStore.toJsonString(next))
            com.example.data.remote.VercelRelayClient.requestMacrosPush()
            showMessage(
                if (settings.value.useBengaliUi) {
                    "ম্যাক্রো '${cleaned.name}' সেভ ও ক্লাউড সিঙ্ক শুরু হয়েছে"
                } else {
                    "Macro '${cleaned.name}' saved & queued for cloud sync"
                }
            )
        }
    }

    fun deleteAdminMacro(id: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = com.example.service.AdminMacroStore.parseFromJson(repo.getSettings().adminMacrosJson)
            val next = com.example.service.AdminMacroStore.remove(current, id)
            repo.saveAdminMacrosJson(com.example.service.AdminMacroStore.toJsonString(next))
            com.example.data.remote.VercelRelayClient.requestMacrosPush()
            showMessage(
                if (settings.value.useBengaliUi) {
                    "ম্যাক্রো মুছে ফেলা হয়েছে ও ক্লাউডে সিঙ্ক হচ্ছে"
                } else {
                    "Macro deleted & syncing with cloud"
                }
            )
        }
    }

    fun syncAdminMacrosNow() {
        com.example.data.remote.VercelRelayClient.requestMacrosPush()
        showMessage(
            if (settings.value.useBengaliUi) {
                "অ্যাডমিন ম্যাক্রো ক্লাউডের সাথে সিঙ্ক হচ্ছে..."
            } else {
                "Syncing admin macros with cloud..."
            }
        )
    }

    fun saveMacroSchedule(
        macro: com.example.service.AdminMacro,
        mode: String,
        dailyTime: String,
        intervalMinutes: Int
    ) {
        val nowMs = System.currentTimeMillis()
        val cleaned = com.example.service.MacroScheduleStore.sanitizeSchedule(
            id = null,
            macroId = macro.id,
            macroName = macro.name,
            mode = mode,
            dailyTime = dailyTime,
            intervalMinutes = intervalMinutes,
            enabled = true,
            lastRunAt = if (mode == "interval") nowMs else 0L,
            updatedAt = nowMs
        ) ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = com.example.service.MacroScheduleStore.parseFromJson(repo.getSettings().macroSchedulesJson)
            val next = com.example.service.MacroScheduleStore.upsert(current, cleaned)
            repo.saveMacroSchedulesJson(com.example.service.MacroScheduleStore.toJsonString(next))
            com.example.data.remote.VercelRelayClient.requestSchedulesPush()
            showMessage(
                if (settings.value.useBengaliUi) {
                    "'${macro.name}' এর শিডিউল সেভ ও ক্লাউড সিঙ্ক শুরু হয়েছে"
                } else {
                    "Schedule for '${macro.name}' saved & syncing"
                }
            )
        }
    }

    fun toggleMacroSchedule(id: String, enabled: Boolean) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = com.example.service.MacroScheduleStore.parseFromJson(repo.getSettings().macroSchedulesJson)
            val next = com.example.service.MacroScheduleStore.toggleEnabled(current, id, enabled)
            repo.saveMacroSchedulesJson(com.example.service.MacroScheduleStore.toJsonString(next))
            com.example.data.remote.VercelRelayClient.requestSchedulesPush()
        }
    }

    fun deleteMacroSchedule(id: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = com.example.service.MacroScheduleStore.parseFromJson(repo.getSettings().macroSchedulesJson)
            val next = com.example.service.MacroScheduleStore.remove(current, id)
            repo.saveMacroSchedulesJson(com.example.service.MacroScheduleStore.toJsonString(next))
            com.example.data.remote.VercelRelayClient.requestSchedulesPush()
            showMessage(
                if (settings.value.useBengaliUi) {
                    "শিডিউল মুছে ফেলা হয়েছে ও ক্লাউডে সিঙ্ক হচ্ছে"
                } else {
                    "Schedule deleted & syncing with cloud"
                }
            )
        }
    }

    fun syncMacroSchedulesNow() {
        com.example.data.remote.VercelRelayClient.requestSchedulesPush()
        showMessage(
            if (settings.value.useBengaliUi) {
                "ম্যাক্রো শিডিউল ক্লাউডের সাথে সিঙ্ক হচ্ছে..."
            } else {
                "Syncing macro schedules with cloud..."
            }
        )
    }

    fun detectDeviceImei(): String {
        val imei = DroidLinkDeviceAdminReceiver.readDeviceImeiIfPermitted(app)
        if (imei.isBlank()) {
            showMessage(
                if (settings.value.useBengaliUi) {
                    "Android 10+ নিরাপত্তায় অটো-IMEI কেবল Device Owner মোডে পড়া যায় — অনুগ্রহ করে ম্যানুয়ালি IMEI লিখুন"
                } else {
                    "Android 10+ restricts auto-IMEI unless Device Owner — please enter IMEI manually"
                }
            )
        }
        return imei
    }

    fun saveEmiConfiguration(
        enabled: Boolean,
        customerName: String,
        imei: String,
        dueDate: String,
        dueAmount: String,
        paymentDetails: String,
        supportPhone: String
    ) {
        val cleanedDate = dueDate.trim()
        if (enabled && cleanedDate.isNotBlank() && !EmiLockManager.isValidDueDate(cleanedDate)) {
            showMessage(
                if (settings.value.useBengaliUi) "সঠিক তারিখ দিন (YYYY-MM-DD, যেমন: 2026-12-15)"
                else "Enter valid date format YYYY-MM-DD (e.g. 2026-12-15)"
            )
            return
        }
        viewModelScope.launch {
            repo.saveEmiConfig(
                enabled = enabled,
                customerName = customerName,
                imei = imei,
                dueDate = cleanedDate,
                dueAmount = dueAmount,
                paymentDetails = paymentDetails,
                supportPhone = supportPhone,
                status = if (enabled) "ACTIVE" else "INACTIVE",
                locked = if (enabled && EmiLockManager.isDueDatePassed(cleanedDate)) true else false
            )
            EmiLockManager.evaluateAndEnforce(app)
            ServiceStateBus.addAdminAudit("EMI contract saved (${customerName.ifBlank { "Customer" }}, Due: ${cleanedDate.ifBlank { "—" }})")
            showMessage(
                if (settings.value.useBengaliUi) "কিস্তি (EMI) ও পেমেন্ট তথ্য সেভ হয়েছে"
                else "EMI contract & payment details saved"
            )
        }
    }

    fun lockEmiKioskNow() {
        viewModelScope.launch {
            EmiLockManager.triggerManualKioskLock(app)
        }
    }

    fun markEmiPaidAndUnlock() {
        viewModelScope.launch {
            EmiLockManager.markPaidAndUnlock(app)
            showMessage(
                if (settings.value.useBengaliUi) "কিস্তি পরিশোধিত (PAID) — ফোন আনলক হয়েছে"
                else "EMI marked Paid — device unlocked"
            )
        }
    }

    fun saveGeofence(
        enabled: Boolean,
        name: String,
        lat: Double,
        lon: Double,
        radiusMeters: Int
    ) {
        val safeRadius = radiusMeters.coerceIn(50, 100_000)
        val cleanName = name.trim().ifBlank { "Safe Zone" }
        viewModelScope.launch {
            repo.saveGeofenceConfig(
                enabled = enabled,
                name = cleanName,
                lat = lat,
                lon = lon,
                radiusMeters = safeRadius
            )
            GeofenceMonitor.resetTrackingState()
            val updated = repo.getSettings()
            GeofenceMonitor.syncBusFromSettings(updated)
            val gpsLat = liveState.value.gpsLat
            val gpsLon = liveState.value.gpsLon
            if (gpsLat != null && gpsLon != null) {
                GeofenceMonitor.evaluate(app, gpsLat, gpsLon)
            }
            GeofenceMonitor.onBreachUrgentSync?.invoke()
            ServiceStateBus.addAdminAudit(
                if (enabled) "Geofence '$cleanName' saved (${safeRadius}m)" else "Geofence '$cleanName' disabled"
            )
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enabled) "জিওফেন্স '$cleanName' (${safeRadius}m) সেভ হয়েছে" else "জিওফেন্স বন্ধ করা হয়েছে"
                } else {
                    if (enabled) "Geofence '$cleanName' (${safeRadius}m) saved" else "Geofence disabled"
                }
            )
        }
    }

    fun clearGeofenceAlerts() {
        ServiceStateBus.clearGeofenceAlerts()
        NotificationHelper.cancelGeofenceAlertNotification(app)
        GeofenceMonitor.resetTrackingState()
        GeofenceMonitor.onBreachUrgentSync?.invoke()
        showMessage(
            if (settings.value.useBengaliUi) "জিওফেন্স অ্যালার্ট পরিষ্কার হয়েছে" else "Geofence alerts cleared"
        )
    }

    fun toggleSimWatch(enabled: Boolean) {
        viewModelScope.launch {
            repo.setSimWatchEnabled(enabled)
            val updated = repo.getSettings()
            SimChangeMonitor.syncBusFromSettings(app, updated)
            if (enabled) {
                withContext(Dispatchers.IO) {
                    SimChangeMonitor.evaluate(app)
                }
            }
            SimChangeMonitor.onUrgentSync?.invoke()
            ServiceStateBus.addAdminAudit(
                if (enabled) "SIM Change Alert Watch enabled" else "SIM Change Alert Watch disabled"
            )
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enabled) "সিম পরিবর্তন অ্যালার্ট চালু হয়েছে" else "সিম পরিবর্তন অ্যালার্ট বন্ধ হয়েছে"
                } else {
                    if (enabled) "SIM Change Alert enabled" else "SIM Change Alert disabled"
                }
            )
        }
    }

    fun trustCurrentSimBaseline() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                SimChangeMonitor.trustCurrentSims(app)
            }
            showMessage(
                if (settings.value.useBengaliUi) "বর্তমান সিম ট্রাস্ট করা হয়েছে: $summary"
                else "Current SIM trusted: $summary"
            )
        }
    }

    fun clearSimAlerts() {
        SimChangeMonitor.clearAlerts(app)
        showMessage(
            if (settings.value.useBengaliUi) "সিম অ্যালার্ট পরিষ্কার হয়েছে" else "SIM alerts cleared"
        )
    }

    fun startAntiTheftSiren() {
        AntiTheftSirenManager.startSiren(app, reason = "Mobile Admin")
        showMessage(
            if (settings.value.useBengaliUi) "অ্যান্টি-থেফট সাইরেন বাজছে (সাইলেন্ট থাকলেও বাজবে)"
            else "Anti-Theft Siren ringing (bypasses silent mode)"
        )
    }

    fun stopAntiTheftSiren() {
        AntiTheftSirenManager.stopSiren(app, reason = "Mobile Admin")
        showMessage(
            if (settings.value.useBengaliUi) "সাইরেন বন্ধ করা হয়েছে" else "Anti-Theft Siren stopped"
        )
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
            ServiceStateBus.setKeepAlwaysOnCached(enabled)
            if (enabled) {
                runCatching { WebPortalService.start(app) }
            }
            VercelRelayClient.wakeActiveRelay()
        }
    }

    fun setHideMobileNotifications(hidden: Boolean) {
        NotificationHelper.setNotificationsHiddenSync(app, hidden)
        viewModelScope.launch {
            repo.setHideMobileNotifications(hidden)
            VercelRelayClient.wakeActiveRelay()
        }
        showMessage(
            if (settings.value.useBengaliUi) {
                if (hidden) "মোবাইল নোটিফিকেশন বন্ধ করা হয়েছে — সব ব্যাকগ্রাউন্ড সার্ভিস ও কল রেকর্ড সবসময় চালু থাকবে"
                else "মোবাইল নোটিফিকেশন চালু করা হয়েছে"
            } else {
                if (hidden) "Mobile notifications turned off — all background services & call recording keep running 24/7"
                else "Mobile notifications visible"
            }
        )
    }

    fun markPermissionsGrantedOnce() {
        viewModelScope.launch {
            repo.setPermissionsGrantedOnce(true)
        }
    }

    fun setLowBatteryAlertConfig(enabled: Boolean, thresholdPercent: Int) {
        viewModelScope.launch {
            repo.setLowBatteryAlertConfig(enabled, thresholdPercent)
        }
    }

    fun setAudioAlertsMuted(muted: Boolean) {
        viewModelScope.launch {
            repo.setAudioAlertsMuted(muted)
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (muted) "ব্যাটারি ও অ্যালার্ট শব্দ মিউট করা হয়েছে"
                    else "ব্যাটারি ও অ্যালার্ট শব্দ চালু করা হয়েছে"
                } else {
                    if (muted) "Notification audio alerts muted"
                    else "Notification audio alerts unmuted"
                }
            )
        }
    }

    fun setEcoBatteryOptimization(enabled: Boolean) {
        viewModelScope.launch {
            repo.setEcoBatteryOptimizationEnabled(enabled)
            DeviceTelemetryHelper.updateLocationTrackingInterval(app, enabled)
            VercelRelayClient.wakeActiveRelay()
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enabled) "স্মার্ট ব্যাটারি অপ্টিমাইজেশন (Eco) চালু হয়েছে"
                    else "হাই-পারফরম্যান্স ব্যাকগ্রাউন্ড সিঙ্ক চালু হয়েছে"
                } else {
                    if (enabled) "Eco Battery Optimization enabled"
                    else "High-performance background sync active"
                }
            )
        }
    }

    fun setRemoteControlEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setRemoteControlEnabled(enabled)
            ServiceStateBus.setRemoteControlEnabled(enabled)
            ServiceStateBus.setLastWebEvent(
                if (enabled) "DroidLink Remote Control turned ON" else "DroidLink Remote Control turned OFF"
            )
            VercelRelayClient.wakeActiveRelay()
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enabled) "ড্রয়েডলিংক রিমোট কন্ট্রোল চালু করা হয়েছে"
                    else "ড্রয়েডলিংক রিমোট কন্ট্রোল বন্ধ করা হয়েছে"
                } else {
                    if (enabled) "DroidLink Remote Control turned ON"
                    else "DroidLink Remote Control turned OFF"
                }
            )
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
                    VercelRelayClient.wakeActiveRelay()
                    if (settings.value.autoUploadAfterCall) {
                        runCatching { repo.syncAllPending() }
                    }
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
                    VercelRelayClient.wakeActiveRelay()
                    if (settings.value.autoUploadAfterCall) {
                        runCatching { repo.syncAllPending() }
                    }
                    showMessage("Connected to ${email.ifBlank { "Website" }}")
                }
                true
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                val clean = normalizeOriginUrl(trimmed)
                viewModelScope.launch {
                    repo.updateVercelRelayUrl(clean)
                    repo.updateWebsiteUrl("$clean/api/recordings")
                    runCatching { WebPortalService.start(app) }
                    VercelRelayClient.wakeActiveRelay()
                    if (settings.value.autoUploadAfterCall) {
                        runCatching { repo.syncAllPending() }
                    }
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
            VercelRelayClient.wakeActiveRelay()
            if (settings.value.autoUploadAfterCall) {
                runCatching { repo.syncAllPending() }
            }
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
            val rawUrl = url.trim()
            val cleanVercelInput = normalizeOriginUrl(vercelUrl)
            val inferredVercel = if (
                cleanVercelInput.isBlank() &&
                (rawUrl.startsWith("https://", ignoreCase = true) || rawUrl.startsWith("http://", ignoreCase = true))
            ) {
                val candidateOrigin = normalizeOriginUrl(rawUrl)
                val isLocalLan = candidateOrigin.contains("127.0.0.1") ||
                    candidateOrigin.contains("localhost", ignoreCase = true) ||
                    candidateOrigin.contains("192.168.") ||
                    candidateOrigin.contains("10.") ||
                    candidateOrigin.contains(":${settings.value.portalPort}")
                if (!isLocalLan) candidateOrigin else ""
            } else {
                ""
            }
            val cleanVercel = cleanVercelInput.ifBlank { inferredVercel }
            repo.updateVercelRelayUrl(cleanVercel)
            val resolvedUploadUrl = if (rawUrl.isBlank() && cleanVercel.isNotBlank()) {
                "$cleanVercel/api/recordings"
            } else {
                rawUrl
            }
            repo.updateWebsiteUrl(resolvedUploadUrl)
            portText.toIntOrNull()?.let { repo.updatePortalPort(it) }
            if (pinText.isNotBlank()) repo.updatePin(pinText)
            runCatching { WebPortalService.start(app) }
            VercelRelayClient.wakeActiveRelay()
            if (settings.value.autoUploadAfterCall) {
                runCatching { repo.syncAllPending() }
            }
            showMessage("Settings saved")
        }
    }

    fun saveTurnConfig(
        urls: String,
        username: String,
        credential: String,
        forceRelay: Boolean
    ) {
        val cleanUrls = urls.trim()
        val cleanUser = username.trim()
        val cleanCred = credential.trim()
        viewModelScope.launch {
            repo.saveTurnConfig(cleanUrls, cleanUser, cleanCred, forceRelay)
            runCatching {
                app.webRtcHost.setCustomTurnConfig(cleanUrls, cleanUser, cleanCred, forceRelay)
                app.webRtcHost.closeAll()
            }
            VercelRelayClient.wakeActiveRelay()
            ServiceStateBus.setLastWebEvent("WebRTC TURN/ICE config updated")
            showMessage(
                if (settings.value.useBengaliUi) "WebRTC TURN ও ICE সেটিংস সেভ হয়েছে — নতুন সংযোগ প্রস্তুত"
                else "WebRTC TURN & ICE settings saved — ready to reconnect"
            )
        }
    }

    fun reconnectWebRtcNow() {
        runCatching { app.webRtcHost.closeAll() }
        VercelRelayClient.wakeActiveRelay()
        ServiceStateBus.setLastWebEvent("WebRTC peers reset for reconnect")
        showMessage(
            if (settings.value.useBengaliUi) "WebRTC সংযোগ রিসেট করা হয়েছে"
            else "WebRTC peers reset for fresh connection"
        )
    }

    fun regeneratePin() {
        viewModelScope.launch {
            val newPin = repo.regeneratePin()
            runCatching { WebPortalService.start(app) }
            VercelRelayClient.wakeActiveRelay()
            com.example.data.remote.DirectPairHostBridge.wakeNow()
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

    private var playbackTickerJob: kotlinx.coroutines.Job? = null

    fun cloudCacheDir(): java.io.File = repo.cloudCacheDir()

    fun toggleAudioPlayback(recording: CallRecordingEntity) {
        val file = java.io.File(recording.filePath)
        toggleAudioFilePlayback(recording.id, file, recording.durationMs)
    }

    fun toggleAudioFilePlayback(playbackKey: Long, file: java.io.File, fallbackDurationMs: Long = 0L) {
        if (_feedback.value.playingRecordingId == playbackKey) {
            stopAudioPlayback()
            return
        }
        stopAudioPlayback()
        if (!file.exists() || file.length() <= 0L) {
            showMessage("Audio file not found in hidden vault.")
            return
        }
        try {
            val speed = _feedback.value.playbackSpeed.coerceIn(0.5f, 2.5f)
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopAudioPlayback()
                }
                prepare()
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    runCatching {
                        playbackParams = playbackParams.setSpeed(speed)
                    }
                }
                start()
            }
            mediaPlayer = player
            val durMs = runCatching { player.duration.toLong() }.getOrDefault(fallbackDurationMs).coerceAtLeast(fallbackDurationMs)
            _feedback.update {
                it.copy(
                    playingRecordingId = playbackKey,
                    playingPositionMs = 0L,
                    playingDurationMs = durMs
                )
            }
            playbackTickerJob = viewModelScope.launch {
                while (mediaPlayer != null) {
                    val pos = runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
                    val dur = runCatching { mediaPlayer?.duration?.toLong() ?: durMs }.getOrDefault(durMs)
                    _feedback.update { it.copy(playingPositionMs = pos, playingDurationMs = dur.coerceAtLeast(1L)) }
                    kotlinx.coroutines.delay(250L)
                }
            }
        } catch (e: Exception) {
            showMessage("Unable to play audio: ${e.localizedMessage}")
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        _feedback.update { it.copy(playbackSpeed = clamped) }
        val mp = mediaPlayer ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            runCatching {
                val wasPlaying = mp.isPlaying
                mp.playbackParams = mp.playbackParams.setSpeed(clamped)
                if (!wasPlaying) mp.pause()
            }
        }
    }

    fun seekPlaybackTo(fraction: Float) {
        val mp = mediaPlayer ?: return
        val dur = runCatching { mp.duration }.getOrDefault(0)
        if (dur > 0) {
            val target = (dur * fraction.coerceIn(0f, 1f)).toInt()
            runCatching { mp.seekTo(target) }
            _feedback.update { it.copy(playingPositionMs = target.toLong()) }
        }
    }

    private fun stopAudioPlayback() {
        playbackTickerJob?.cancel()
        playbackTickerJob = null
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        _feedback.update {
            it.copy(
                playingRecordingId = null,
                playingPositionMs = 0L,
                playingDurationMs = 0L
            )
        }
    }

    fun setPairedPermission(feature: String, allowed: Boolean) {
        viewModelScope.launch {
            repo.setPairedPermission(feature, allowed)
            showMessage("${feature.replaceFirstChar { it.uppercase() }} for paired devices: ${if (allowed) "Allowed" else "Blocked"}")
        }
    }

    fun toggleStarredRecording(recordingId: Long) {
        viewModelScope.launch {
            repo.toggleStarredRecording(recordingId)
        }
    }

    fun setRecordingAutoDeleteDays(days: Int) {
        viewModelScope.launch {
            repo.setRecordingAutoDeleteDays(days)
            if (days > 0) {
                val deleted = cleanupExpiredRecordings(days)
                showMessage(
                    if (deleted > 0) "Auto-delete: ${days}d • Removed $deleted old recording(s)."
                    else "Auto-delete enabled: ${days}d (starred kept safe)."
                )
            } else {
                showMessage("Auto-delete turned off.")
            }
        }
    }

    fun runRecordingAutoCleanupIfNeeded() {
        viewModelScope.launch {
            val days = repo.getSettings().recordingAutoDeleteDays
            if (days > 0) {
                cleanupExpiredRecordings(days)
            }
        }
    }

    private suspend fun cleanupExpiredRecordings(days: Int): Int {
        val currentSettings = repo.getSettings()
        val starred = currentSettings.starredRecordingIds
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()
        val cutoffMs = System.currentTimeMillis() - days * 86_400_000L
        val toDelete = recordings.value.filter { rec ->
            rec.createdAt < cutoffMs && rec.id !in starred
        }
        toDelete.forEach { rec ->
            if (_feedback.value.playingRecordingId == rec.id) {
                stopAudioPlayback()
            }
            runCatching { repo.deleteRecording(rec) }
        }
        return toDelete.size
    }

    fun setCustomQuickActions(actionCsv: String) {
        viewModelScope.launch {
            repo.setCustomQuickActions(actionCsv)
        }
    }

    fun setFilter(filter: RecordingFilter) {
        _feedback.update { it.copy(selectedFilter = filter) }
    }

    fun setMinDurationFilter(minDuration: MinDurationFilter) {
        _feedback.update { it.copy(selectedMinDuration = minDuration) }
    }

    fun setDateFilter(dateFilter: RecordingDateFilter) {
        _feedback.update { it.copy(selectedDateFilter = dateFilter) }
    }

    fun setSortOrder(sortOrder: RecordingSortOrder) {
        _feedback.update { it.copy(selectedSortOrder = sortOrder) }
    }

    fun setPhoneSearchOnly(phoneOnly: Boolean) {
        _feedback.update { it.copy(phoneSearchOnly = phoneOnly) }
    }

    fun setRecordingsSearchQuery(query: String) {
        _feedback.update { it.copy(recordingsSearchQuery = query) }
    }

    fun setSpecificDateFilter(dateIso: String) {
        _feedback.update { it.copy(specificDateFilter = dateIso.trim()) }
    }

    fun setPhoneNumberFilter(phone: String) {
        _feedback.update { it.copy(phoneNumberFilter = phone) }
    }

    fun resetRecordingFilters() {
        _feedback.update {
            it.copy(
                selectedFilter = RecordingFilter.ALL,
                selectedMinDuration = MinDurationFilter.ALL,
                selectedDateFilter = RecordingDateFilter.ALL,
                selectedSortOrder = RecordingSortOrder.DATE_DESC,
                phoneSearchOnly = false,
                recordingsSearchQuery = "",
                specificDateFilter = "",
                phoneNumberFilter = ""
            )
        }
    }

    fun addRecordingTag(recordingId: Long, rawTag: String) {
        val clean = CallRecordingEntity.normalizeTags(listOf(rawTag)).firstOrNull() ?: return
        viewModelScope.launch {
            val rec = repo.getRecordingById(recordingId) ?: return@launch
            val current = rec.tagList()
            if (current.any { it.equals(clean, ignoreCase = true) }) {
                showMessage("Tag \"$clean\" already added")
                return@launch
            }
            if (current.size >= 12) {
                showMessage("Maximum 12 tags per recording")
                return@launch
            }
            repo.updateRecordingTags(recordingId, current + clean)
        }
    }

    fun removeRecordingTag(recordingId: Long, tagToRemove: String) {
        viewModelScope.launch {
            val rec = repo.getRecordingById(recordingId) ?: return@launch
            val next = rec.tagList().filterNot { it.equals(tagToRemove, ignoreCase = true) }
            repo.updateRecordingTags(recordingId, next)
        }
    }

    fun updateRecordingNotes(recordingId: Long, rawNotes: String) {
        viewModelScope.launch {
            repo.getRecordingById(recordingId) ?: return@launch
            val saved = repo.updateRecordingNotes(recordingId, rawNotes)
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (saved.isNotEmpty()) "কল রেকর্ডিংয়ের নোট সেভ হয়েছে" else "কল রেকর্ডিংয়ের নোট মুছে ফেলা হয়েছে"
                } else {
                    if (saved.isNotEmpty()) "Recording notes saved" else "Recording notes cleared"
                }
            )
        }
    }

    fun showMessage(msg: String) {
        _feedback.update { it.copy(message = msg) }
    }

    fun clearMessage() {
        _feedback.update { it.copy(message = null) }
    }

    fun refreshNetworkTelemetry() {
        viewModelScope.launch {
            _networkSearch.update { it.copy(isRefreshingTelemetry = true) }
            withContext(Dispatchers.IO) {
                DeviceTelemetryHelper.refreshDeviceTelemetry(app, forcePublicIpLookup = true)
                val cur = ServiceStateBus.state.value
                if (cur.gpsLat != null && cur.gpsLon != null) {
                    GeofenceMonitor.evaluate(app, cur.gpsLat, cur.gpsLon)
                }
            }
            _networkSearch.update { it.copy(isRefreshingTelemetry = false) }
            showMessage(
                if (settings.value.useBengaliUi) "GPS, সিম ও Public IP রিফ্রেশ হয়েছে"
                else "GPS, SIM & Public IP telemetry refreshed"
            )
        }
    }

    fun searchIpAddress(rawIp: String) {
        val query = rawIp.trim()
        viewModelScope.launch {
            _networkSearch.update { it.copy(isSearchingIp = true, ipQuery = query) }
            val result = withContext(Dispatchers.IO) {
                DeviceTelemetryHelper.lookupIpInfo(query)
            }
            if (result.success && query.isBlank()) {
                ServiceStateBus.updatePublicIpGeo(result)
            }
            _networkSearch.update {
                it.copy(
                    isSearchingIp = false,
                    ipQuery = result.ip.ifBlank { query },
                    ipResult = result
                )
            }
        }
    }

    fun searchSimNumber(rawNumber: String) {
        val query = rawNumber.trim()
        if (query.isEmpty()) return
        viewModelScope.launch {
            val (prefix, matched) = withContext(Dispatchers.IO) {
                DeviceTelemetryHelper.refreshDeviceTelemetry(app, forcePublicIpLookup = false)
                val p = DeviceTelemetryHelper.lookupNumberPrefix(query)
                val digits = query.filter { it.isDigit() }
                val m = ServiceStateBus.state.value.simCards.filter { sim ->
                    val simDigits = sim.phoneNumber.filter { it.isDigit() }
                    val hay = "${sim.carrierName} ${sim.displayName} ${sim.mcc}${sim.mnc} ${sim.countryIso}".lowercase()
                    (digits.isNotBlank() && simDigits.contains(digits.takeLast(8))) || hay.contains(query.lowercase())
                }
                p to m
            }
            _networkSearch.update {
                it.copy(
                    numberQuery = query,
                    numberPrefixInfo = prefix,
                    matchingSims = matched
                )
            }
        }
    }

    fun setActiveAppPartition(partition: String) {
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            repo.setActiveAppPartition(partition)
        }
    }

    fun saveCalculatorPin(newPin: String, enableLock: Boolean = true): Boolean {
        val pair = ControllerLockSecurity.createPinCredential(newPin) ?: run {
            showMessage(
                if (settings.value.useBengaliUi) "৪ থেকে ৬ সংখ্যার পিন দিন"
                else "Enter a 4 to 6 digit passcode"
            )
            return false
        }
        val (salt, hash) = pair
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            repo.saveCalculatorLockConfig(
                enabled = enableLock,
                pinSalt = salt,
                pinHash = hash
            )
            showMessage(
                if (settings.value.useBengaliUi) {
                    if (enableLock) "ক্যালকুলেটর পিন সেভ ও লক চালু হয়েছে"
                    else "ক্যালকুলেটর পিন আপডেট হয়েছে"
                } else {
                    if (enableLock) "Calculator passcode saved & lock enabled"
                    else "Calculator passcode updated"
                }
            )
        }
        return true
    }

    fun setCalculatorLockEnabled(enabled: Boolean) {
        val current = settings.value
        if (enabled && current.calculatorPinHash.isBlank()) {
            showMessage(
                if (current.useBengaliUi) "চালু করার আগে একটি ৪–৬ সংখ্যার পিন সেট করুন"
                else "Set a 4–6 digit passcode before enabling"
            )
            return
        }
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            repo.saveCalculatorLockConfig(enabled = enabled)
            showMessage(
                if (enabled) {
                    if (current.useBengaliUi) "ক্যালকুলেটর লক চালু হয়েছে" else "Calculator lock enabled"
                } else {
                    if (current.useBengaliUi) "ক্যালকুলেটর লক বন্ধ হয়েছে" else "Calculator lock disabled"
                }
            )
        }
    }

    fun setCalculatorAutoLockOnBg(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO + vmExceptionHandler) {
            repo.saveCalculatorLockConfig(autoLockOnBg = enabled)
        }
    }

    override fun onCleared() {
        stopAudioPlayback()
        super.onCleared()
    }
}
