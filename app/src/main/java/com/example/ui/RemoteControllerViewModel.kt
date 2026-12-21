package com.example.ui

import android.app.Application
import android.media.MediaPlayer
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DroidLinkApp
import com.example.data.remote.ControllerAuthException
import com.example.data.remote.ControllerLiveSubTab
import com.example.data.remote.ControllerLockSecurity
import com.example.data.remote.ControllerMapFilesSubTab
import com.example.data.remote.ControllerTab
import com.example.data.remote.RemoteControllerClient
import com.example.data.remote.RemoteControllerUiState
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteFileRoot
import com.example.data.remote.RemoteTerminalLine
import com.example.service.AdminMacro
import com.example.service.AdminMacroStore
import com.example.service.MacroSchedule
import com.example.service.MacroScheduleStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class RemoteControllerViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as? DroidLinkApp ?: application.applicationContext as DroidLinkApp
    private val repo = app.repository

    private val _state = MutableStateFlow(RemoteControllerUiState())
    val state: StateFlow<RemoteControllerUiState> = _state.asStateFlow()

    @Volatile
    private var sessionToken: String = ""

    private var statusPollJob: Job? = null
    private var framePollJob: Job? = null
    private var isPartitionVisible: Boolean = false
    private var mediaPlayer: MediaPlayer? = null
    private var tempAudioFile: File? = null
    private val lineIdGen = AtomicLong(1L)

    private var consecutiveStatusErrors: Int = 0
    private var consecutiveFrameErrors: Int = 0
    private var storedPinSalt: String = ""
    private var storedPinHash: String = ""

    private val errorHandler = CoroutineExceptionHandler { _, err ->
        Log.w("RemoteControllerVM", "Unhandled error", err)
    }

    init {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            val settings = repo.getSettings()
            storedPinSalt = settings.controllerPinSalt
            storedPinHash = settings.controllerPinHash
            val hasPin = storedPinSalt.isNotBlank() && storedPinHash.isNotBlank()
            val lockActive = settings.controllerLockEnabled && (hasPin || settings.controllerBiometricEnabled)
            val savedUrl = settings.controllerVercelUrl
                .ifBlank { settings.vercelRelayUrl }
                .ifBlank { RemoteControllerClient.DEFAULT_CLOUD_URL }
            val savedEmail = settings.controllerLastEmail.ifBlank {
                settings.pairedAccountEmail.ifBlank { settings.loggedInAccountEmail }
            }
            _state.update {
                if (it.isAuthenticated) {
                    it.copy(
                        dataSaverMode = settings.controllerDataSaverEnabled,
                        lockEnabled = lockActive,
                        lockHasPin = hasPin,
                        lockBiometricEnabled = settings.controllerBiometricEnabled,
                        lockAutoOnBackground = settings.controllerAutoLockOnBg
                    )
                } else {
                    it.copy(
                        vercelUrl = it.vercelUrl.ifBlank { savedUrl },
                        email = it.email.ifBlank { savedEmail },
                        dataSaverMode = settings.controllerDataSaverEnabled,
                        lockEnabled = lockActive,
                        lockHasPin = hasPin,
                        lockBiometricEnabled = settings.controllerBiometricEnabled,
                        lockAutoOnBackground = settings.controllerAutoLockOnBg
                    )
                }
            }
            if (savedUrl.isNotBlank()) {
                checkGoogleConfig(savedUrl)
            }
        }
    }

    fun setPartitionVisible(visible: Boolean) {
        isPartitionVisible = visible
        val s = _state.value
        if (!visible) {
            stopPollingLoops()
            stopAudioPlayback()
            if (s.isAuthenticated && s.lockEnabled && s.lockAutoOnBackground && !s.isControllerLocked) {
                _state.update { it.copy(isControllerLocked = true, lockError = null) }
            }
            return
        }
        if (s.isAuthenticated && !s.isControllerLocked) {
            startPollingLoops()
        }
    }

    fun selectTab(tab: ControllerTab) {
        _state.update { it.copy(activeTab = tab) }
        val s = _state.value
        if (s.isAuthenticated) {
            when (tab) {
                ControllerTab.CALLS -> if (s.recordings.isEmpty()) refreshRecordings()
                ControllerTab.ADMIN -> {
                    if (s.macros.isEmpty()) refreshMacrosAndSchedules()
                    refreshAuditLog()
                }
                ControllerTab.MAP_FILES -> if (s.mapFilesSubTab == ControllerMapFilesSubTab.FILES && s.fileRoots.isEmpty()) {
                    loadFileRoots()
                }
                else -> {}
            }
            restartFramePolling()
        }
    }

    fun selectLiveSubTab(subTab: ControllerLiveSubTab) {
        _state.update { it.copy(liveSubTab = subTab) }
        if (_state.value.isAuthenticated) restartFramePolling()
    }

    fun selectMapFilesSubTab(subTab: ControllerMapFilesSubTab) {
        _state.update { it.copy(mapFilesSubTab = subTab) }
        if (subTab == ControllerMapFilesSubTab.FILES && _state.value.isAuthenticated && _state.value.fileRoots.isEmpty()) {
            loadFileRoots()
        }
    }

    fun clearFeedback() {
        _state.update { it.copy(feedbackMessage = null) }
    }

    fun setRecordingSearch(query: String) {
        _state.update { it.copy(recordingSearch = query) }
    }

    fun toggleDataSaverMode(useBn: Boolean) {
        val next = !_state.value.dataSaverMode
        _state.update { it.copy(dataSaverMode = next) }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching { repo.setControllerDataSaverEnabled(next) }
        }
        showMsg(
            if (next) {
                if (useBn) "ডাটা ও ব্যাটারি সেভার চালু — পোলিং ও ফ্রেম হার কমবে" else "Data Saver ON — lower polling & frame rate"
            } else {
                if (useBn) "স্ট্যান্ডার্ড রিয়েল-টাইম মোড চালু" else "Standard real-time mode ON"
            }
        )
        if (_state.value.isAuthenticated && isPartitionVisible) {
            startPollingLoops()
        }
    }

    fun toggleLivePaused() {
        val next = !_state.value.livePaused
        _state.update { it.copy(livePaused = next) }
        if (_state.value.isAuthenticated && isPartitionVisible) {
            restartFramePolling()
        }
    }

    fun checkGoogleConfig(rawUrl: String) {
        val cleanUrl = RemoteControllerClient.normalizeOriginUrl(rawUrl)
        if (cleanUrl.isBlank()) {
            _state.update {
                it.copy(
                    googleConfigChecking = false,
                    googleConfigChecked = false,
                    googleSignInReady = false,
                    googleServerClientId = "",
                    googleConfigSource = ""
                )
            }
            return
        }
        _state.update { it.copy(googleConfigChecking = true) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fetchGoogleConfig(cleanUrl)
                .onSuccess { cfg ->
                    _state.update {
                        it.copy(
                            googleConfigChecking = false,
                            googleConfigChecked = true,
                            googleSignInReady = cfg.enabled && cfg.clientId.isNotBlank(),
                            googleServerClientId = cfg.clientId,
                            googleConfigSource = cfg.source
                        )
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(
                            googleConfigChecking = false,
                            googleConfigChecked = true,
                            googleSignInReady = false,
                            googleConfigSource = "unreachable"
                        )
                    }
                }
        }
    }

    private fun showMsg(msg: String) {
        _state.update { it.copy(feedbackMessage = msg) }
    }

    fun loginWithEmailPassword(
        rawUrl: String,
        email: String,
        password: String,
        isRegister: Boolean,
        displayName: String = "",
        useBn: Boolean = true
    ) {
        val cleanUrl = RemoteControllerClient.normalizeOriginUrl(
            rawUrl.ifBlank { _state.value.vercelUrl }.ifBlank { RemoteControllerClient.DEFAULT_CLOUD_URL }
        )
        val cleanEmail = email.trim().lowercase()
        if (cleanUrl.isBlank()) {
            _state.update {
                it.copy(authError = if (useBn) "সঠিক Vercel ওয়েবসাইট URL দিন (যেমন: https://your-app.vercel.app)।" else "Enter a valid Vercel website URL.")
            }
            return
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _state.update {
                it.copy(authError = if (useBn) "সঠিক Gmail ঠিকানা লিখুন।" else "Enter a valid Gmail address.")
            }
            return
        }
        if (password.length < 6) {
            _state.update {
                it.copy(authError = if (useBn) "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।" else "Password must be at least 6 characters.")
            }
            return
        }

        _state.update { it.copy(isAuthLoading = true, authError = null, vercelUrl = cleanUrl, email = cleanEmail) }
        viewModelScope.launch(errorHandler) {
            val result = RemoteControllerClient.loginOrRegister(cleanUrl, cleanEmail, password, isRegister, displayName)
            result.onSuccess { session ->
                onAuthenticated(session)
            }.onFailure { err ->
                val ex = err as? ControllerAuthException
                val rawMsg = err.localizedMessage.orEmpty()
                val msg = when {
                    ex?.errorCode == "DATABASE_PLAN_LIMIT" || rawMsg.contains("planLimitReached", ignoreCase = true) -> {
                        if (useBn) "ডাটাবেসের প্ল্যান লিমিট শেষ হয়েছে (Prisma planLimitReached)। Prisma Console-এ প্ল্যান আপগ্রেড করুন অথবা Vercel-এ Upstash Redis / Neon Postgres যুক্ত করুন।"
                        else "Database plan limit reached (Prisma planLimitReached). Upgrade in Prisma Console or switch Vercel Storage to Upstash Redis / Neon Postgres."
                    }
                    rawMsg.contains("unknown auth action", ignoreCase = true) -> {
                        if (useBn) "Vercel সার্ভারটি পুরোনো ভার্সনে আছে — অনুগ্রহ করে নতুন vercel-web রিডিপ্লয় করুন।"
                        else "Your Vercel deployment is outdated — please redeploy vercel-web."
                    }
                    ex?.errorCode == "ACCOUNT_NOT_FOUND" -> if (useBn) "এই Gmail-এ একাউন্ট পাওয়া যায়নি। নতুন একাউন্ট তৈরি করুন।" else "No account found for this Gmail."
                    ex?.errorCode == "WRONG_PASSWORD" -> if (useBn) "পাসওয়ার্ড মেলেনি — আবার চেষ্টা করুন।" else "Incorrect password."
                    ex?.errorCode == "ACCOUNT_EXISTS" -> if (useBn) "এই Gmail-এ একাউন্ট আছে — লগইন করুন।" else "Account already exists — please log in."
                    else -> rawMsg.takeIf { it.isNotBlank() }
                        ?: if (useBn) "লগইন সম্পন্ন হয়নি।" else "Sign in failed."
                }
                _state.update { it.copy(isAuthLoading = false, authError = msg) }
            }
        }
    }

    fun loginWithGoogleIdToken(rawUrl: String, idToken: String, useBn: Boolean = true) {
        val cleanUrl = RemoteControllerClient.normalizeOriginUrl(
            rawUrl.ifBlank { _state.value.vercelUrl }.ifBlank { RemoteControllerClient.DEFAULT_CLOUD_URL }
        )
        if (cleanUrl.isBlank()) {
            _state.update {
                it.copy(authError = if (useBn) "প্রথমে Vercel ওয়েবসাইট URL দিন।" else "Enter the Vercel website URL first.")
            }
            return
        }
        _state.update { it.copy(isAuthLoading = true, authError = null, authErrorCode = "", vercelUrl = cleanUrl) }
        viewModelScope.launch(errorHandler) {
            val result = RemoteControllerClient.loginWithGoogleIdToken(cleanUrl, idToken)
            result.onSuccess { session ->
                onAuthenticated(session)
            }.onFailure { err ->
                val ex = err as? ControllerAuthException
                val code = ex?.errorCode.orEmpty()
                val rawMsg = err.localizedMessage.orEmpty()
                val msg = when {
                    code == "DATABASE_PLAN_LIMIT" || rawMsg.contains("planLimitReached", ignoreCase = true) -> {
                        if (useBn) "ডাটাবেসের প্ল্যান লিমিট শেষ হয়েছে (Prisma planLimitReached)। Prisma Console-এ প্ল্যান আপগ্রেড করুন অথবা Vercel-এ Upstash Redis / Neon Postgres যুক্ত করুন।"
                        else "Database plan limit reached (Prisma planLimitReached). Upgrade in Prisma Console or switch Vercel Storage to Upstash Redis / Neon Postgres."
                    }
                    rawMsg.contains("unknown auth action", ignoreCase = true) -> {
                        if (useBn) "এই Vercel ওয়েবসাইটটি পুরোনো ভার্সনে আছে (Google লগইন নেই)। vercel-web রিডিপ্লয় করুন অথবা Gmail ও পাসওয়ার্ড দিয়ে লগইন করুন।"
                        else "This Vercel site is outdated (missing Google Sign-In endpoint). Redeploy vercel-web or sign in with Gmail & password."
                    }
                    code == "GOOGLE_AUDIENCE_MISMATCH" -> if (useBn) "সার্ভারে Google Client ID মেলেনি। Vercel GOOGLE_CLIENT_ID চেক করুন।" else "Google Client ID mismatch on server."
                    code == "GOOGLE_EMAIL_UNVERIFIED" -> if (useBn) "Google ইমেইল ভেরিফাই করা নেই।" else "Google email must be verified."
                    code == "GOOGLE_TOKEN_EXPIRED" -> if (useBn) "Google টোকেনের মেয়াদ শেষ হয়েছে। আবার চেষ্টা করুন।" else "Google token expired. Please try again."
                    code == "GOOGLE_VERIFY_UNAVAILABLE" -> if (useBn) "Google যাচাই সার্ভারে সংযোগ পাওয়া যায়নি।" else "Google verification service unavailable."
                    else -> rawMsg.takeIf { it.isNotBlank() }
                        ?: if (useBn) "Google লগইন ব্যর্থ হয়েছে।" else "Google Sign-In failed."
                }
                _state.update { it.copy(isAuthLoading = false, authError = msg, authErrorCode = code) }
            }
        }
    }

    fun loginWithPin(rawUrl: String, email: String, pin: String, useBn: Boolean = true) {
        val cleanUrl = RemoteControllerClient.normalizeOriginUrl(
            rawUrl.ifBlank { _state.value.vercelUrl }.ifBlank { RemoteControllerClient.DEFAULT_CLOUD_URL }
        )
        val cleanEmail = email.trim().lowercase()
        val cleanPin = pin.filter { it.isDigit() }.take(8)
        if (cleanUrl.isBlank()) {
            _state.update {
                it.copy(authError = if (useBn) "সঠিক সার্ভার URL দিন (Vercel অথবা লোকাল http://192.168.x.x:8080)।" else "Enter a valid server URL (Vercel or local http://192.168.x.x:8080).")
            }
            return
        }
        if (cleanPin.length < 4) {
            _state.update {
                it.copy(authError = if (useBn) "৪–৮ সংখ্যার OTP অথবা পেয়ারিং PIN লিখুন।" else "Enter a 4-8 digit OTP or Pairing PIN.")
            }
            return
        }
        val isLocal = RemoteControllerClient.isLocalHostUrl(cleanUrl)
        _state.update { it.copy(isAuthLoading = true, authError = null, authErrorCode = "", vercelUrl = cleanUrl, email = cleanEmail.ifBlank { it.email }) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.loginWithPin(cleanUrl, cleanPin, cleanEmail)
                .onSuccess { session ->
                    onAuthenticated(session)
                }
                .onFailure { err ->
                    val ex = err as? ControllerAuthException
                    val code = ex?.errorCode.orEmpty()
                    val rawMsg = err.localizedMessage.orEmpty()
                    val msg = when {
                        code == "DATABASE_PLAN_LIMIT" || rawMsg.contains("planLimitReached", ignoreCase = true) -> {
                            if (useBn) "ডাটাবেসের প্ল্যান লিমিট শেষ হয়েছে (Prisma planLimitReached)। Prisma Console-এ প্ল্যান আপগ্রেড করুন অথবা Vercel-এ Upstash Redis / Neon Postgres যুক্ত করুন।"
                            else "Database plan limit reached (Prisma planLimitReached). Upgrade in Prisma Console or switch Vercel Storage to Upstash Redis / Neon Postgres."
                        }
                        rawMsg.contains("unknown auth action", ignoreCase = true) -> {
                            if (useBn) "এই Vercel সার্ভারটি পুরোনো ভার্সনে আছে (OTP/PIN লগইন নেই)। vercel-web রিডিপ্লয় করুন।"
                            else "This Vercel deployment is outdated (missing OTP/PIN endpoint). Please redeploy vercel-web."
                        }
                        code == "PIN_RATE_LIMITED" -> {
                            if (useBn) "অনেকবার ভুল PIN দেওয়া হয়েছে। কিছুক্ষণ পরে আবার চেষ্টা করুন।"
                            else rawMsg.ifBlank { "Too many failed PIN attempts. Try again later." }
                        }
                        code == "INVALID_OTP" -> {
                            if (useBn) "OTP সঠিক নয় বা মেয়াদ শেষ হয়েছে। নতুন ৬-সংখ্যার OTP তৈরি করুন অথবা Gmail ও পেয়ারিং PIN দিন।"
                            else "Invalid or expired OTP. Generate a new 6-digit OTP or enter Gmail with your Pairing PIN."
                        }
                        code == "WRONG_PIN" || (!isLocal && ex?.httpCode == 401 && code.isBlank()) || (isLocal && ex?.httpCode == 401) -> {
                            if (useBn) "পিন মেলেনি — সঠিক OTP অথবা পেয়ারিং PIN দিয়ে আবার চেষ্টা করুন।"
                            else "Incorrect OTP or Pairing PIN."
                        }
                        code == "ACCOUNT_NOT_FOUND" -> {
                            if (useBn) "এই Gmail-এ কোনো একাউন্ট পাওয়া যায়নি।"
                            else "No account found for this Gmail."
                        }
                        code == "INVALID_PIN_FORMAT" -> {
                            if (useBn) "৪–৮ সংখ্যার OTP অথবা পেয়ারিং PIN লিখুন।"
                            else "Enter a 4-8 digit OTP or Pairing PIN."
                        }
                        else -> rawMsg.takeIf { it.isNotBlank() }
                            ?: if (useBn) "OTP/PIN লগইন ব্যর্থ হয়েছে।" else "OTP/PIN sign-in failed."
                    }
                    _state.update { it.copy(isAuthLoading = false, authError = msg, authErrorCode = code) }
                }
        }
    }

    fun generateLoginOtp(useBn: Boolean = true) {
        val s = _state.value
        val tok = sessionToken
        if (!s.isAuthenticated || tok.isBlank() || s.vercelUrl.isBlank()) return
        if (RemoteControllerClient.isLocalHostUrl(s.vercelUrl)) {
            showMsg(
                if (useBn) "লোকাল হোস্টে সরাসরি আপনার পেয়ারিং PIN (${s.pairCode}) দিয়েই লগইন করতে পারবেন।"
                else "On localhost, sign in directly using your Pairing PIN (${s.pairCode})."
            )
            return
        }
        _state.update { it.copy(isCreatingOtp = true) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.createLoginOtp(s.vercelUrl, tok)
                .onSuccess { res ->
                    _state.update {
                        it.copy(
                            isCreatingOtp = false,
                            loginOtpCode = res.otp,
                            loginOtpExpiresAtMs = res.expiresAtMs
                        )
                    }
                    showMsg(
                        if (useBn) "OTP তৈরি হয়েছে: ${res.otp} (৫ মিনিট মেয়াদ, একবার ব্যবহারযোগ্য)"
                        else "OTP ready: ${res.otp} (valid 5 min, single-use)"
                    )
                }
                .onFailure { err ->
                    _state.update { it.copy(isCreatingOtp = false) }
                    val ex = err as? ControllerAuthException
                    if (ex?.httpCode == 401) {
                        handleSessionExpired()
                        return@onFailure
                    }
                    val rawMsg = err.localizedMessage.orEmpty()
                    showMsg(
                        when {
                            rawMsg.contains("unknown auth action", ignoreCase = true) -> {
                                if (useBn) "OTP তৈরির জন্য vercel-web রিডিপ্লয় করুন।"
                                else "Redeploy vercel-web to enable one-time OTP generation."
                            }
                            else -> rawMsg.ifBlank {
                                if (useBn) "OTP তৈরি করা যায়নি।" else "Could not generate OTP."
                            }
                        }
                    )
                }
        }
    }

    private suspend fun onAuthenticated(session: com.example.data.remote.RemoteAuthSession) {
        sessionToken = session.token
        runCatching { repo.saveControllerDefaults(session.vercelUrl, session.email) }
        _state.update {
            it.copy(
                isAuthenticated = true,
                isAuthLoading = false,
                authError = null,
                vercelUrl = session.vercelUrl,
                email = session.email,
                displayName = session.displayName.ifBlank { session.email.substringBefore('@') },
                pairCode = session.pairCode,
                authProvider = session.authProvider,
                activeTab = ControllerTab.FLEET
            )
        }
        refreshStatus()
        refreshRecordings()
        refreshMacrosAndSchedules()
        if (isPartitionVisible) startPollingLoops()
    }

    fun logout(useBn: Boolean = true) {
        val url = _state.value.vercelUrl
        val tok = sessionToken
        sessionToken = ""
        stopPollingLoops()
        stopAudioPlayback()
        if (url.isNotBlank() && tok.isNotBlank()) {
            viewModelScope.launch(errorHandler) {
                RemoteControllerClient.logout(url, tok)
            }
        }
        _state.update {
            RemoteControllerUiState(
                vercelUrl = it.vercelUrl,
                email = it.email,
                dataSaverMode = it.dataSaverMode,
                googleSignInReady = it.googleSignInReady,
                googleConfigChecked = it.googleConfigChecked,
                googleServerClientId = it.googleServerClientId,
                googleConfigSource = it.googleConfigSource,
                lockEnabled = it.lockEnabled,
                lockHasPin = it.lockHasPin,
                lockBiometricEnabled = it.lockBiometricEnabled,
                lockAutoOnBackground = it.lockAutoOnBackground,
                feedbackMessage = if (useBn) "রিমোট কন্ট্রোলার থেকে লগআউট হয়েছে" else "Signed out of Remote Controller"
            )
        }
    }

    private fun handleSessionExpired() {
        sessionToken = ""
        stopPollingLoops()
        stopAudioPlayback()
        _state.update {
            RemoteControllerUiState(
                vercelUrl = it.vercelUrl,
                email = it.email,
                dataSaverMode = it.dataSaverMode,
                googleSignInReady = it.googleSignInReady,
                googleConfigChecked = it.googleConfigChecked,
                googleServerClientId = it.googleServerClientId,
                googleConfigSource = it.googleConfigSource,
                lockEnabled = it.lockEnabled,
                lockHasPin = it.lockHasPin,
                lockBiometricEnabled = it.lockBiometricEnabled,
                lockAutoOnBackground = it.lockAutoOnBackground,
                authError = "Session expired — please sign in again."
            )
        }
    }

    fun lockController(useBn: Boolean = true) {
        val s = _state.value
        if (!s.isAuthenticated) return
        if (!s.lockHasPin && !s.lockBiometricEnabled) {
            showMsg(if (useBn) "আগে একটি PIN সেট করুন বা বায়োমেট্রিক চালু করুন" else "Set a PIN or enable biometric first")
            return
        }
        stopPollingLoops()
        stopAudioPlayback()
        _state.update { it.copy(isControllerLocked = true, lockError = null) }
    }

    fun unlockWithPin(candidatePin: String, useBn: Boolean = true) {
        val s = _state.value
        val now = System.currentTimeMillis()
        if (ControllerLockSecurity.remainingCooldownSeconds(s.lockCooldownUntilMs, now) > 0) {
            return
        }
        if (ControllerLockSecurity.verifyPin(candidatePin, storedPinSalt, storedPinHash)) {
            _state.update {
                it.copy(
                    isControllerLocked = false,
                    lockError = null,
                    lockFailedAttempts = 0,
                    lockCooldownUntilMs = 0L
                )
            }
            if (isPartitionVisible && s.isAuthenticated) {
                startPollingLoops()
            }
        } else {
            val nextAttempts = s.lockFailedAttempts + 1
            if (nextAttempts >= ControllerLockSecurity.MAX_FAILED_ATTEMPTS) {
                val until = now + ControllerLockSecurity.LOCKOUT_DURATION_MS
                _state.update {
                    it.copy(
                        lockFailedAttempts = 0,
                        lockCooldownUntilMs = until,
                        lockError = if (useBn) "ভুল PIN — ৩০ সেকেন্ড পরে আবার চেষ্টা করুন" else "Wrong PIN — try again in 30s"
                    )
                }
            } else {
                val left = ControllerLockSecurity.MAX_FAILED_ATTEMPTS - nextAttempts
                _state.update {
                    it.copy(
                        lockFailedAttempts = nextAttempts,
                        lockError = if (useBn) "ভুল PIN (আর $left বার বাকি)" else "Wrong PIN ($left attempts left)"
                    )
                }
            }
        }
    }

    fun unlockWithBiometric() {
        _state.update {
            it.copy(
                isControllerLocked = false,
                lockError = null,
                lockFailedAttempts = 0,
                lockCooldownUntilMs = 0L
            )
        }
        if (isPartitionVisible && _state.value.isAuthenticated) {
            startPollingLoops()
        }
    }

    fun saveControllerPin(newPin: String, useBn: Boolean = true) {
        val pair = ControllerLockSecurity.createPinCredential(newPin) ?: run {
            showMsg(if (useBn) "৪ থেকে ৬ সংখ্যার PIN দিন" else "Enter a 4 to 6 digit PIN")
            return
        }
        val (salt, hash) = pair
        storedPinSalt = salt
        storedPinHash = hash
        _state.update { it.copy(lockHasPin = true, lockEnabled = true, lockError = null) }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching { repo.saveControllerLockConfig(enabled = true, pinSalt = salt, pinHash = hash) }
        }
        showMsg(if (useBn) "নিরাপত্তা PIN সেভ ও লক চালু হয়েছে" else "Security PIN saved & lock enabled")
    }

    fun removeControllerPin(useBn: Boolean = true) {
        storedPinSalt = ""
        storedPinHash = ""
        val keepEnabled = _state.value.lockBiometricEnabled && _state.value.lockEnabled
        _state.update {
            it.copy(
                lockHasPin = false,
                lockEnabled = keepEnabled,
                isControllerLocked = if (keepEnabled) it.isControllerLocked else false,
                lockError = null
            )
        }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching {
                repo.saveControllerLockConfig(enabled = keepEnabled, pinSalt = "", pinHash = "")
            }
        }
        showMsg(if (useBn) "Controller PIN মুছে ফেলা হয়েছে" else "Controller PIN removed")
    }

    fun setControllerLockEnabled(enabled: Boolean, useBn: Boolean = true) {
        val s = _state.value
        if (enabled && !s.lockHasPin && !s.lockBiometricEnabled) {
            showMsg(if (useBn) "লক চালু করতে আগে PIN সেট করুন বা বায়োমেট্রিক চালু করুন" else "Set a PIN or enable biometric first")
            return
        }
        _state.update {
            it.copy(
                lockEnabled = enabled,
                isControllerLocked = if (enabled) it.isControllerLocked else false,
                lockError = null
            )
        }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching { repo.saveControllerLockConfig(enabled = enabled) }
        }
        showMsg(
            if (enabled) {
                if (useBn) "রিমোট কন্ট্রোলার লক চালু" else "Controller lock enabled"
            } else {
                if (useBn) "রিমোট কন্ট্রোলার লক বন্ধ" else "Controller lock disabled"
            }
        )
    }

    fun setControllerBiometricEnabled(enabled: Boolean, useBn: Boolean = true) {
        val keepLock = enabled && _state.value.lockEnabled || (!enabled && _state.value.lockHasPin && _state.value.lockEnabled)
        val nextEnabled = if (enabled) true else keepLock
        _state.update {
            it.copy(
                lockBiometricEnabled = enabled,
                lockEnabled = nextEnabled,
                lockError = null
            )
        }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching { repo.saveControllerLockConfig(enabled = nextEnabled, biometricEnabled = enabled) }
        }
        showMsg(
            if (enabled) {
                if (useBn) "বায়োমেট্রিক/ডিভাইস লক চালু হয়েছে" else "Biometric / device lock enabled"
            } else {
                if (useBn) "বায়োমেট্রিক লক বন্ধ করা হয়েছে" else "Biometric lock disabled"
            }
        )
    }

    fun setControllerAutoLockOnBackground(enabled: Boolean) {
        _state.update { it.copy(lockAutoOnBackground = enabled) }
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            runCatching { repo.saveControllerLockConfig(autoLockOnBg = enabled) }
        }
    }

    private fun startPollingLoops() {
        statusPollJob?.cancel()
        if (_state.value.isControllerLocked) return
        statusPollJob = viewModelScope.launch(errorHandler) {
            while (isActive && isPartitionVisible && _state.value.isAuthenticated && !_state.value.isControllerLocked) {
                refreshStatus(silent = true)
                val baseInterval = if (_state.value.dataSaverMode) 9000L else 3500L
                val backoff = if (consecutiveStatusErrors > 0) {
                    (consecutiveStatusErrors * 3000L).coerceAtMost(15000L)
                } else 0L
                delay(baseInterval + backoff)
            }
        }
        restartFramePolling()
    }

    private fun restartFramePolling() {
        framePollJob?.cancel()
        val s = _state.value
        if (!isPartitionVisible || !s.isAuthenticated || s.isControllerLocked || s.activeTab != ControllerTab.LIVE || s.livePaused) return
        val sub = s.liveSubTab
        if (sub != ControllerLiveSubTab.SCREEN && sub != ControllerLiveSubTab.CAMERA) return
        framePollJob = viewModelScope.launch(errorHandler) {
            while (isActive && isPartitionVisible && _state.value.isAuthenticated && !_state.value.isControllerLocked && !_state.value.livePaused) {
                val cur = _state.value
                val devId = cur.selectedDeviceId.ifBlank { cur.activeDevice?.deviceId.orEmpty() }
                if (devId.isNotBlank() && sessionToken.isNotBlank()) {
                    val isScreen = cur.liveSubTab == ControllerLiveSubTab.SCREEN
                    val knownTs = if (isScreen) cur.screenFrame?.ts ?: 0L else cur.cameraFrame?.ts ?: 0L
                    val res = RemoteControllerClient.fetchFrame(cur.vercelUrl, sessionToken, devId, isScreen, knownTs)
                    res.onSuccess { frame ->
                        consecutiveFrameErrors = 0
                        if (frame.source == "unchanged") {
                            _state.update { st -> st.copy(savedFramesSkipped = st.savedFramesSkipped + 1) }
                        } else if (frame.available) {
                            _state.update { st ->
                                if (isScreen) st.copy(screenFrame = frame)
                                else st.copy(cameraFrame = frame, cameraLens = frame.lens.ifBlank { st.cameraLens })
                            }
                        }
                    }.onFailure {
                        consecutiveFrameErrors = (consecutiveFrameErrors + 1).coerceAtMost(6)
                    }
                }
                val baseDelay = if (_state.value.dataSaverMode) 1800L else 700L
                val errBackoff = (consecutiveFrameErrors * 1200L).coerceAtMost(8000L)
                delay(baseDelay + errBackoff)
            }
        }
    }

    private fun stopPollingLoops() {
        statusPollJob?.cancel()
        statusPollJob = null
        framePollJob?.cancel()
        framePollJob = null
    }

    fun refreshStatus(silent: Boolean = false) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        if (!silent) _state.update { it.copy(isRefreshingStatus = true) }
        viewModelScope.launch(errorHandler) {
            val startedAt = System.currentTimeMillis()
            val res = RemoteControllerClient.fetchStatus(
                baseUrl = s.vercelUrl,
                token = sessionToken,
                deviceId = s.selectedDeviceId,
                manual = s.manualDeviceSelection
            )
            val latency = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
            res.onSuccess { payload ->
                consecutiveStatusErrors = 0
                _state.update { cur ->
                    val newLines = if (payload.cmdResults.isNotEmpty()) {
                        val appended = payload.cmdResults.map { r ->
                            RemoteTerminalLine(
                                id = lineIdGen.getAndIncrement(),
                                command = r.command,
                                output = r.output.ifBlank { if (r.ok) "OK" else "Error" },
                                ok = r.ok,
                                ts = r.ts
                            )
                        }
                        (appended + cur.terminalLines).take(30)
                    } else cur.terminalLines
                    cur.copy(
                        isRefreshingStatus = false,
                        serverOnline = payload.online,
                        storageMode = payload.storageMode,
                        pairCode = payload.pairCode.ifBlank { cur.pairCode },
                        selectedDeviceId = payload.activeDeviceId.ifBlank { cur.selectedDeviceId },
                        activeDevice = payload.activeDevice,
                        devices = payload.devices,
                        terminalLines = newLines,
                        lastSyncAtMs = System.currentTimeMillis(),
                        serverLatencyMs = latency
                    )
                }
            }.onFailure { err ->
                consecutiveStatusErrors = (consecutiveStatusErrors + 1).coerceAtMost(5)
                if ((err as? ControllerAuthException)?.httpCode == 401) {
                    handleSessionExpired()
                } else {
                    _state.update { it.copy(isRefreshingStatus = false) }
                }
            }
        }
    }

    fun selectDevice(deviceId: String) {
        _state.update {
            it.copy(
                selectedDeviceId = deviceId,
                manualDeviceSelection = true,
                screenFrame = null,
                cameraFrame = null,
                fileRoots = emptyList(),
                fileEntries = emptyList(),
                currentTreeUri = "",
                currentDocId = "",
                folderStack = emptyList()
            )
        }
        refreshStatus(silent = false)
    }

    fun sendCommand(
        type: String,
        extras: Map<String, Any?> = emptyMap(),
        successLabel: String? = null,
        refreshAfter: Boolean = true
    ) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        val targetId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        _state.update { it.copy(isSendingCommand = true) }
        viewModelScope.launch(errorHandler) {
            val res = RemoteControllerClient.sendCommand(s.vercelUrl, sessionToken, targetId, type, extras)
            res.onSuccess { msg ->
                _state.update { it.copy(isSendingCommand = false) }
                if (type != "tap" && type != "swipe") {
                    showMsg(successLabel ?: msg)
                }
                if (refreshAfter) {
                    delay(450L)
                    refreshStatus(silent = true)
                }
            }.onFailure { err ->
                _state.update { it.copy(isSendingCommand = false) }
                if ((err as? ControllerAuthException)?.httpCode == 401) {
                    handleSessionExpired()
                } else {
                    showMsg(err.localizedMessage ?: "Command failed")
                }
            }
        }
    }

    fun sendTap(nx: Float, ny: Float) {
        sendCommand(
            type = "tap",
            extras = mapOf("x" to nx.coerceIn(0f, 1f).toDouble(), "y" to ny.coerceIn(0f, 1f).toDouble()),
            refreshAfter = false
        )
    }

    fun sendSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        sendCommand(
            type = "swipe",
            extras = mapOf(
                "x1" to x1.coerceIn(0f, 1f).toDouble(),
                "y1" to y1.coerceIn(0f, 1f).toDouble(),
                "x2" to x2.coerceIn(0f, 1f).toDouble(),
                "y2" to y2.coerceIn(0f, 1f).toDouble(),
                "durationMs" to 280
            ),
            refreshAfter = false
        )
    }

    fun toggleCameraLens() {
        val next = if (_state.value.cameraLens.equals("FRONT", true)) "BACK" else "FRONT"
        _state.update { it.copy(cameraLens = next) }
        sendCommand("camera_switch", mapOf("lens" to next))
    }

    fun toggleCameraTorch() {
        val next = !_state.value.cameraTorchOn
        _state.update { it.copy(cameraTorchOn = next) }
        sendCommand("camera_torch", mapOf("enabled" to next))
    }

    fun toggleMicMute() {
        val next = !_state.value.micMuted
        _state.update { it.copy(micMuted = next) }
        sendCommand("mic_mute", mapOf("muted" to next))
    }

    fun toggleSpeaker() {
        val next = !_state.value.speakerOn
        _state.update { it.copy(speakerOn = next) }
        sendCommand("mic_speaker", mapOf("enabled" to next))
    }

    fun removeDevice(deviceId: String, useBn: Boolean) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.removeDevice(s.vercelUrl, sessionToken, deviceId)
                .onSuccess {
                    if (_state.value.selectedDeviceId == deviceId) {
                        _state.update { it.copy(selectedDeviceId = "", manualDeviceSelection = false) }
                    }
                    showMsg(if (useBn) "ডিভাইসটি তালিকা থেকে সরানো হয়েছে" else "Device removed")
                    refreshStatus()
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to remove device") }
        }
    }

    fun removeOfflineDevices(useBn: Boolean) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.removeOfflineDevices(s.vercelUrl, sessionToken)
                .onSuccess { count ->
                    showMsg(if (useBn) "${count}টি অফলাইন ডিভাইস পরিষ্কার করা হয়েছে" else "Removed $count offline devices")
                    refreshStatus()
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to clean offline devices") }
        }
    }

    fun refreshRecordings() {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        _state.update { it.copy(isLoadingRecordings = true) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fetchRecordings(s.vercelUrl, sessionToken)
                .onSuccess { list ->
                    _state.update { it.copy(isLoadingRecordings = false, recordings = list) }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoadingRecordings = false) }
                    if ((err as? ControllerAuthException)?.httpCode == 401) handleSessionExpired()
                }
        }
    }

    fun togglePlayRecording(recId: String, useBn: Boolean) {
        if (_state.value.playingRecordingId == recId) {
            stopAudioPlayback()
            return
        }
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        stopAudioPlayback()
        _state.update { it.copy(playingRecordingId = recId) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.downloadRecordingAudio(s.vercelUrl, sessionToken, recId)
                .onSuccess { bytes ->
                    withContext(Dispatchers.IO) {
                        val f = File.createTempFile("ctrl_rec_", ".m4a", app.cacheDir)
                        f.writeBytes(bytes)
                        tempAudioFile = f
                        withContext(Dispatchers.Main) {
                            runCatching {
                                mediaPlayer = MediaPlayer().apply {
                                    setDataSource(f.absolutePath)
                                    setOnCompletionListener { stopAudioPlayback() }
                                    setOnErrorListener { _, _, _ ->
                                        stopAudioPlayback()
                                        true
                                    }
                                    prepare()
                                    start()
                                }
                            }.onFailure {
                                stopAudioPlayback()
                                showMsg(if (useBn) "অডিও প্লে করা যায়নি" else "Unable to play audio")
                            }
                        }
                    }
                }
                .onFailure {
                    stopAudioPlayback()
                    showMsg(if (useBn) "অডিও ডাউনলোড করা যায়নি" else "Audio not available")
                }
        }
    }

    fun stopAudioPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        runCatching { tempAudioFile?.delete() }
        tempAudioFile = null
        _state.update { it.copy(playingRecordingId = null) }
    }

    fun deleteRecording(recId: String, useBn: Boolean) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        if (s.playingRecordingId == recId) stopAudioPlayback()
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.deleteRecording(s.vercelUrl, sessionToken, recId)
                .onSuccess {
                    showMsg(if (useBn) "রেকর্ডিং মুছে ফেলা হয়েছে" else "Recording deleted")
                    refreshRecordings()
                }
                .onFailure { showMsg(it.localizedMessage ?: "Delete failed") }
        }
    }

    fun updateRecordingNotes(recId: String, notes: String, useBn: Boolean) {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.updateRecordingNotes(s.vercelUrl, sessionToken, recId, notes)
                .onSuccess {
                    showMsg(if (useBn) "নোট সেভ হয়েছে" else "Notes saved")
                    refreshRecordings()
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to save notes") }
        }
    }

    fun runAdminCommand(command: String, useBn: Boolean) {
        val clean = command.trim()
        if (clean.isBlank()) return
        _state.update {
            val line = RemoteTerminalLine(
                id = lineIdGen.getAndIncrement(),
                command = clean,
                output = if (useBn) "ফোনে পাঠানো হয়েছে — উত্তরের জন্য অপেক্ষা..." else "Queued on phone — awaiting output...",
                ok = true,
                ts = System.currentTimeMillis()
            )
            it.copy(terminalLines = (listOf(line) + it.terminalLines).take(30))
        }
        sendCommand("admin_run_cmd", mapOf("command" to clean))
    }

    fun clearTerminal() {
        _state.update { it.copy(terminalLines = emptyList()) }
    }

    fun refreshMacrosAndSchedules() {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fetchMacros(s.vercelUrl, sessionToken)
                .onSuccess { list -> _state.update { it.copy(macros = list) } }
            RemoteControllerClient.fetchSchedules(s.vercelUrl, sessionToken)
                .onSuccess { list -> _state.update { it.copy(schedules = list) } }
        }
    }

    fun runMacro(macro: AdminMacro) {
        sendCommand(
            type = "admin_run_macro",
            extras = mapOf(
                "macroId" to macro.id,
                "name" to macro.name,
                "commands" to macro.commands
            ),
            successLabel = "Macro queued: ${macro.name}"
        )
    }

    fun saveMacro(name: String, commands: List<String>, useBn: Boolean) {
        val s = _state.value
        val macro = AdminMacroStore.sanitizeMacro(null, name, commands) ?: run {
            showMsg(if (useBn) "নাম ও অন্তত ১টি কমান্ড লিখুন" else "Provide a name and at least 1 command")
            return
        }
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.saveMacro(s.vercelUrl, sessionToken, devId, macro)
                .onSuccess { list ->
                    _state.update { it.copy(macros = list) }
                    showMsg(if (useBn) "ম্যাক্রো সেভ ও সিঙ্ক হয়েছে" else "Macro saved & synced")
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to save macro") }
        }
    }

    fun deleteMacro(macroId: String, useBn: Boolean) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.deleteMacro(s.vercelUrl, sessionToken, devId, macroId)
                .onSuccess { list ->
                    _state.update { it.copy(macros = list) }
                    showMsg(if (useBn) "ম্যাক্রো মুছে ফেলা হয়েছে" else "Macro deleted")
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to delete macro") }
        }
    }

    fun saveSchedule(
        macro: AdminMacro,
        mode: String,
        dailyTime: String,
        intervalMinutes: Int,
        useBn: Boolean
    ) {
        val s = _state.value
        val sch = MacroScheduleStore.sanitizeSchedule(
            id = null,
            macroId = macro.id,
            macroName = macro.name,
            mode = mode,
            dailyTime = dailyTime,
            intervalMinutes = intervalMinutes,
            enabled = true
        ) ?: return
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.saveSchedule(s.vercelUrl, sessionToken, devId, sch)
                .onSuccess { list ->
                    _state.update { it.copy(schedules = list) }
                    showMsg(if (useBn) "শিডিউল সেভ ও সিঙ্ক হয়েছে" else "Schedule saved & synced")
                }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to save schedule") }
        }
    }

    fun toggleSchedule(scheduleId: String, enabled: Boolean) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.toggleSchedule(s.vercelUrl, sessionToken, devId, scheduleId, enabled)
                .onSuccess { list -> _state.update { it.copy(schedules = list) } }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to toggle schedule") }
        }
    }

    fun deleteSchedule(scheduleId: String) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.deleteSchedule(s.vercelUrl, sessionToken, devId, scheduleId)
                .onSuccess { list -> _state.update { it.copy(schedules = list) } }
                .onFailure { showMsg(it.localizedMessage ?: "Failed to delete schedule") }
        }
    }

    fun refreshAuditLog() {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fetchAuditLog(s.vercelUrl, sessionToken)
                .onSuccess { list -> _state.update { it.copy(auditEntries = list) } }
        }
    }

    fun clearAuditLog() {
        val s = _state.value
        if (!s.isAuthenticated || sessionToken.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.clearAuditLog(s.vercelUrl, sessionToken)
                .onSuccess { _state.update { it.copy(auditEntries = emptyList()) } }
        }
    }

    fun loadFileRoots() {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        if (!s.isAuthenticated || sessionToken.isBlank() || devId.isBlank()) return
        _state.update { it.copy(isLoadingFiles = true, fileError = null) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fileRpc(s.vercelUrl, sessionToken, devId, op = "roots")
                .onSuccess { json ->
                    val arr = json.optJSONArray("roots") ?: org.json.JSONArray()
                    val roots = buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(
                                RemoteFileRoot(
                                    treeUri = o.optString("treeUri"),
                                    label = o.optString("label").ifBlank { o.optString("name", "Folder") }
                                )
                            )
                        }
                    }
                    _state.update { it.copy(isLoadingFiles = false, fileRoots = roots, fileEntries = emptyList()) }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoadingFiles = false, fileError = err.localizedMessage) }
                }
        }
    }

    fun openFileFolder(treeUri: String, docId: String = "", folderName: String = "", pushStack: Boolean = true) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        if (!s.isAuthenticated || sessionToken.isBlank() || devId.isBlank()) return
        _state.update { it.copy(isLoadingFiles = true, fileError = null) }
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fileRpc(
                s.vercelUrl,
                sessionToken,
                devId,
                op = "list",
                treeUri = treeUri,
                docId = docId
            ).onSuccess { json ->
                val arr = json.optJSONArray("entries") ?: org.json.JSONArray()
                val entries = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            RemoteFileEntry(
                                docId = o.optString("docId"),
                                name = o.optString("name", "Item"),
                                isDir = o.optBoolean("isDir", false) || o.optBoolean("isDirectory", false),
                                sizeBytes = o.optLong("size", o.optLong("sizeBytes", 0L)),
                                mimeType = o.optString("mimeType"),
                                lastModified = o.optLong("lastModified", 0L)
                            )
                        )
                    }
                }
                _state.update { cur ->
                    val nextStack = if (pushStack && cur.currentTreeUri.isNotBlank() && cur.currentDocId != docId) {
                        cur.folderStack + (cur.currentDocId to cur.currentFolderName)
                    } else if (!pushStack) {
                        cur.folderStack
                    } else {
                        emptyList()
                    }
                    cur.copy(
                        isLoadingFiles = false,
                        currentTreeUri = treeUri,
                        currentDocId = docId,
                        currentFolderName = folderName.ifBlank { cur.currentFolderName },
                        folderStack = nextStack,
                        fileEntries = entries
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(isLoadingFiles = false, fileError = err.localizedMessage) }
            }
        }
    }

    fun navigateUpFolder() {
        val s = _state.value
        if (s.folderStack.isEmpty()) {
            _state.update { it.copy(currentTreeUri = "", currentDocId = "", fileEntries = emptyList()) }
            return
        }
        val (prevDocId, prevName) = s.folderStack.last()
        _state.update { it.copy(folderStack = it.folderStack.dropLast(1)) }
        openFileFolder(s.currentTreeUri, prevDocId, prevName, pushStack = false)
    }

    fun createRemoteFolder(folderName: String) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        if (s.currentTreeUri.isBlank() || folderName.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fileRpc(
                s.vercelUrl,
                sessionToken,
                devId,
                op = "mkdir",
                treeUri = s.currentTreeUri,
                docId = s.currentDocId,
                name = folderName.trim()
            ).onSuccess {
                openFileFolder(s.currentTreeUri, s.currentDocId, s.currentFolderName, pushStack = false)
            }.onFailure { showMsg(it.localizedMessage ?: "Failed to create folder") }
        }
    }

    fun deleteRemoteFile(docId: String) {
        val s = _state.value
        val devId = s.selectedDeviceId.ifBlank { s.activeDevice?.deviceId.orEmpty() }
        if (s.currentTreeUri.isBlank() || docId.isBlank()) return
        viewModelScope.launch(errorHandler) {
            RemoteControllerClient.fileRpc(
                s.vercelUrl,
                sessionToken,
                devId,
                op = "delete",
                treeUri = s.currentTreeUri,
                docId = docId
            ).onSuccess {
                openFileFolder(s.currentTreeUri, s.currentDocId, s.currentFolderName, pushStack = false)
            }.onFailure { showMsg(it.localizedMessage ?: "Failed to delete file") }
        }
    }

    override fun onCleared() {
        stopPollingLoops()
        stopAudioPlayback()
        super.onCleared()
    }
}
