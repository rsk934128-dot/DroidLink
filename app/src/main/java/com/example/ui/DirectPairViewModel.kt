package com.example.ui

import android.app.Application
import android.util.Base64
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DroidLinkApp
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.DirectAlertRecord
import com.example.data.remote.DirectAppItem
import com.example.data.remote.DirectCommandRecord
import com.example.data.remote.DirectCommandResultParser
import com.example.data.remote.DirectEmiSnapshot
import com.example.data.remote.DirectFileItem
import com.example.data.remote.DirectFileRoot
import com.example.data.remote.DirectLanFastClient
import com.example.data.remote.DirectLiveFrameRecord
import com.example.data.remote.DirectMacroItem
import com.example.data.remote.DirectMicAudioPlayer
import com.example.data.remote.DirectPairHostBridge
import com.example.data.remote.DirectPairRepository
import com.example.data.remote.DirectRecordingItem
import com.example.data.remote.DirectVolumeSnapshot
import com.example.data.remote.PairedHostRecord
import com.example.service.NotificationHelper
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DirectPairUiState(
    val userId: String? = null,
    val userEmail: String = "",
    val userName: String = "",
    val myPairingPin: String = "",
    val myPinPublished: Boolean = false,
    val myPinControllersCount: Int = 0,
    val isPublishingPin: Boolean = false,
    val isJoining: Boolean = false,
    val isSendingCommand: Boolean = false,
    val pairedHosts: List<PairedHostRecord> = emptyList(),
    val selectedHostUid: String = "",
    val hostDevices: List<CloudDeviceRecord> = emptyList(),
    val selectedDeviceId: String = "",
    val commandLogs: List<DirectCommandRecord> = emptyList(),
    val screenFrame: DirectLiveFrameRecord? = null,
    val cameraFrame: DirectLiveFrameRecord? = null,
    val screenFrameBytes: ByteArray? = null,
    val cameraFrameBytes: ByteArray? = null,
    val livePaused: Boolean = false,
    val ecoQuality: Boolean = false,
    val streamMode: String = "AUTO", // "AUTO" | "ECO" | "HD"
    val lanConnected: Boolean = false,
    val lanBaseUrl: String = "",
    val connectionTransport: String = "CLOUD", // "TAILSCALE" | "LAN" | "CLOUD"
    val lastCommandChannel: String = "", // "P2P" | "CLOUD"
    val connectionLatencyMs: Long? = null,
    val isReconnecting: Boolean = false,
    val micListening: Boolean = false,
    val micRmsLevel: Int = 0,
    val alerts: List<DirectAlertRecord> = emptyList(),
    val volumeSnapshot: DirectVolumeSnapshot = DirectVolumeSnapshot(),
    val installedApps: List<DirectAppItem> = emptyList(),
    val fileRoots: List<DirectFileRoot> = emptyList(),
    val fileItems: List<DirectFileItem> = emptyList(),
    val currentFileTreeUri: String = "",
    val currentFileDocId: String = "",
    val recordings: List<DirectRecordingItem> = emptyList(),
    val macros: List<DirectMacroItem> = emptyList(),
    val emiSnapshot: DirectEmiSnapshot = DirectEmiSnapshot(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val isSignedIn: Boolean get() = !userId.isNullOrBlank()
    val isViewingOwnAccount: Boolean get() = isSignedIn && (selectedHostUid.isBlank() || selectedHostUid == userId)
    val activeDevice: CloudDeviceRecord?
        get() = hostDevices.firstOrNull { it.id == selectedDeviceId } ?: hostDevices.firstOrNull()
    val activePinHash: String
        get() = if (isViewingOwnAccount) "" else pairedHosts.firstOrNull { it.hostUid == selectedHostUid }?.pinHash.orEmpty()
}

class DirectPairViewModel(application: Application) : AndroidViewModel(application) {

    private val appCtx = application.applicationContext
    private val pairRepo by lazy { DirectPairRepository(appCtx) }
    private val droidRepo by lazy { (application as? DroidLinkApp)?.repository }

    private val _state = MutableStateFlow(DirectPairUiState())
    val state: StateFlow<DirectPairUiState> = _state.asStateFlow()

    private val errHandler = CoroutineExceptionHandler { _, err ->
        Log.w(TAG, "DirectPairViewModel error", err)
    }

    private var pairedHostsJob: Job? = null
    private var devicesJob: Job? = null
    private var commandsJob: Job? = null
    private var screenFrameJob: Job? = null
    private var cameraFrameJob: Job? = null
    private var micFrameJob: Job? = null
    private var alertsJob: Job? = null
    private var lanFastJob: Job? = null
    private var localPreviewJob: Job? = null
    private var myLinkJob: Job? = null
    private val micPlayer = DirectMicAudioPlayer()
    private val cachedPinsByHost = mutableMapOf<String, String>()
    private val recentP2pLogs = mutableListOf<DirectCommandRecord>()
    private var activeLanSession: DirectLanFastClient.LanSession? = null
    private var alertsInitialLoaded: Boolean = false
    private var lastNotifiedAlertId: String = ""
    @Volatile
    private var localDeviceId: String = ""
    @Volatile
    private var lastLanScreenFrameAtMs: Long = 0L
    @Volatile
    private var lastLanCameraFrameAtMs: Long = 0L
    @Volatile
    private var lastLocalScreenFrameAtMs: Long = 0L
    @Volatile
    private var lastLocalCameraFrameAtMs: Long = 0L
    private var lastObservedLiveKey: String = ""
    private var lastDecodedScreenKey: String = ""
    private var lastDecodedCameraKey: String = ""
    private var lastPlayedMicSeq: Long = -1L
    private var authListener: FirebaseAuth.AuthStateListener? = null

    init {
        val auth = runCatching { Firebase.auth }.getOrNull()
        if (auth != null) {
            onAuthUserChanged(auth.currentUser?.uid, auth.currentUser?.email.orEmpty(), auth.currentUser?.displayName.orEmpty())
            val listener = FirebaseAuth.AuthStateListener { fa ->
                val u = fa.currentUser
                onAuthUserChanged(u?.uid, u?.email.orEmpty(), u?.displayName.orEmpty())
            }
            authListener = listener
            runCatching { auth.addAuthStateListener(listener) }
        }
        loadLocalPin()
    }

    private fun loadLocalPin() {
        viewModelScope.launch(errHandler) {
            runCatching { droidRepo?.ensureDeviceIdentity() }
            val s = runCatching { droidRepo?.getSettings() }.getOrNull()
            val pin = s?.pairingPin.orEmpty()
            localDeviceId = s?.deviceId.orEmpty().trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            _state.update { it.copy(myPairingPin = pin) }
            if (pin.isNotBlank() && _state.value.isSignedIn) {
                observeMyOwnPairLink(pin)
            }
        }
    }

    fun refreshAuthAndPin() {
        val u = runCatching { Firebase.auth.currentUser }.getOrNull()
        onAuthUserChanged(u?.uid, u?.email.orEmpty(), u?.displayName.orEmpty())
        loadLocalPin()
    }

    private fun onAuthUserChanged(uid: String?, email: String, name: String) {
        val prevUid = _state.value.userId
        if (uid == prevUid && !uid.isNullOrBlank()) return
        stopAllObservers()
        if (uid.isNullOrBlank()) {
            _state.update {
                DirectPairUiState(
                    myPairingPin = it.myPairingPin
                )
            }
            return
        }
        _state.update {
            it.copy(
                userId = uid,
                userEmail = email,
                userName = name.ifBlank { email.substringBefore("@").ifBlank { "DroidLink User" } },
                selectedHostUid = uid,
                errorMessage = null
            )
        }
        observePairedHosts(uid)
        observeTargetHost(uid, uid)
        if (_state.value.myPairingPin.isNotBlank()) {
            observeMyOwnPairLink(_state.value.myPairingPin)
        }
        droidRepo?.let { repo ->
            runCatching { DirectPairHostBridge.ensureStarted(appCtx, repo) }
        } ?: runCatching { DirectPairHostBridge.wakeNow() }
    }

    private fun observeMyOwnPairLink(pin: String) {
        if (!DirectPairRepository.isValidPin(pin)) return
        val pinHash = runCatching { DirectPairRepository.hashPairingPin(pin) }.getOrNull() ?: return
        myLinkJob?.cancel()
        myLinkJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeHostPairLink(pinHash).collectLatest { link ->
                    _state.update {
                        it.copy(
                            myPinPublished = link?.active == true,
                            myPinControllersCount = link?.controllerUids?.size ?: 0
                        )
                    }
                }
            }
        }
    }

    private fun observePairedHosts(myUid: String) {
        pairedHostsJob?.cancel()
        pairedHostsJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observePairedHosts(myUid).collectLatest { list ->
                    _state.update { cur ->
                        val stillValid = cur.selectedHostUid == myUid || list.any { it.hostUid == cur.selectedHostUid }
                        cur.copy(
                            pairedHosts = list,
                            selectedHostUid = if (stillValid && cur.selectedHostUid.isNotBlank()) cur.selectedHostUid else myUid
                        )
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observePairedHosts failed", err)
            }
        }
    }

    fun selectHost(hostUid: String) {
        val myUid = _state.value.userId ?: return
        val target = hostUid.ifBlank { myUid }
        if (target == _state.value.selectedHostUid && devicesJob?.isActive == true) return
        _state.update {
            it.copy(
                selectedHostUid = target,
                hostDevices = emptyList(),
                selectedDeviceId = "",
                commandLogs = emptyList(),
                screenFrame = null,
                cameraFrame = null,
                screenFrameBytes = null,
                cameraFrameBytes = null,
                errorMessage = null
            )
        }
        stopLiveObservers()
        lastLanScreenFrameAtMs = 0L
        lastLanCameraFrameAtMs = 0L
        observeTargetHost(target, myUid)
    }

    fun selectDevice(deviceId: String) {
        if (deviceId == _state.value.selectedDeviceId) return
        lastLanScreenFrameAtMs = 0L
        lastLanCameraFrameAtMs = 0L
        _state.update {
            it.copy(
                selectedDeviceId = deviceId,
                screenFrame = null,
                cameraFrame = null,
                screenFrameBytes = null,
                cameraFrameBytes = null
            )
        }
        val myUid = _state.value.userId ?: return
        val hostUid = _state.value.selectedHostUid.ifBlank { myUid }
        if (deviceId.isNotBlank()) {
            observeLiveFrames(hostUid, deviceId, myUid)
        } else {
            stopLiveObservers()
        }
    }

    private fun observeTargetHost(hostUid: String, myUid: String) {
        devicesJob?.cancel()
        commandsJob?.cancel()
        stopLiveObservers()
        devicesJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeHostDevices(hostUid, myUid).collectLatest { list ->
                    var resolvedDeviceId = ""
                    _state.update { cur ->
                        val nextSelected = if (list.any { it.id == cur.selectedDeviceId }) {
                            cur.selectedDeviceId
                        } else {
                            list.firstOrNull()?.id.orEmpty()
                        }
                        resolvedDeviceId = nextSelected
                        cur.copy(
                            hostDevices = list,
                            selectedDeviceId = nextSelected
                        )
                    }
                    if (resolvedDeviceId.isNotBlank()) {
                        observeLiveFrames(hostUid, resolvedDeviceId, myUid)
                    } else {
                        stopLiveObservers()
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeHostDevices failed", err)
            }
        }
        commandsJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeSentCommands(hostUid, myUid).collectLatest { list ->
                    val merged = mergeCommandLogs(hostUid, list)
                    _state.update { cur ->
                        val nextVol = list.firstOrNull { it.status == "DONE" && (it.type == "get_volume" || it.type == "set_volume") }
                            ?.let { DirectCommandResultParser.parseVolume(it.result) } ?: cur.volumeSnapshot
                        val nextApps = list.firstOrNull { it.status == "DONE" && it.type == "list_apps" }
                            ?.let { DirectCommandResultParser.parseApps(it.result) } ?: cur.installedApps
                        val nextRoots = list.firstOrNull { it.status == "DONE" && it.type == "files_roots" }
                            ?.let { DirectCommandResultParser.parseFileRoots(it.result) } ?: cur.fileRoots
                        val nextFiles = list.firstOrNull { it.status == "DONE" && it.type == "files_list" }
                            ?.let { DirectCommandResultParser.parseFileItems(it.result) } ?: cur.fileItems
                        val nextRecs = list.firstOrNull { it.status == "DONE" && it.type == "recordings_list" }
                            ?.let { DirectCommandResultParser.parseRecordings(it.result) } ?: cur.recordings
                        val nextMacros = list.firstOrNull { it.status == "DONE" && it.type == "macros_list" }
                            ?.let { DirectCommandResultParser.parseMacros(it.result) } ?: cur.macros
                        val nextEmi = list.firstOrNull { it.status == "DONE" && it.type == "emi_status" }
                            ?.let { DirectCommandResultParser.parseEmi(it.result) } ?: cur.emiSnapshot
                        cur.copy(
                            commandLogs = merged,
                            volumeSnapshot = nextVol,
                            installedApps = nextApps,
                            fileRoots = nextRoots,
                            fileItems = nextFiles,
                            recordings = nextRecs,
                            macros = nextMacros,
                            emiSnapshot = nextEmi
                        )
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeSentCommands failed", err)
            }
        }
    }

    fun publishMyPairingPin(useBengali: Boolean) {
        val myUid = _state.value.userId
        if (myUid.isNullOrBlank()) {
            _state.update {
                it.copy(
                    isPublishingPin = false,
                    errorMessage = if (useBengali) {
                        "পেয়ারিং পিন লাইভ করতে আগে Google Sign-In করুন।"
                    } else {
                        "Sign in with Google first to publish your Pairing PIN."
                    }
                )
            }
            return
        }
        viewModelScope.launch(errHandler) {
            _state.update { it.copy(isPublishingPin = true, errorMessage = null) }
            try {
                val repo = droidRepo
                runCatching { repo?.ensureDeviceIdentity() }
                val settings = repo?.getSettings()
                var pin = DirectPairRepository.normalizePin(
                    settings?.pairingPin.orEmpty().ifBlank { _state.value.myPairingPin }
                )
                if (!DirectPairRepository.isValidPin(pin) && repo != null) {
                    pin = DirectPairRepository.normalizePin(repo.regeneratePin())
                }
                if (!DirectPairRepository.isValidPin(pin)) {
                    _state.update {
                        it.copy(
                            isPublishingPin = false,
                            errorMessage = if (useBengali) "প্রথমে ৪–৮ সংখ্যার একটি পেয়ারিং পিন সেট করুন।"
                            else "Set a valid 4–8 digit Pairing PIN first."
                        )
                    }
                    return@launch
                }
                val ownerEmail = pairRepo.currentUserEmail()
                val ownerName = settings?.deviceName?.ifBlank { pairRepo.currentUserName() } ?: pairRepo.currentUserName()
                var res = pairRepo.publishHostPairLink(
                    pin = pin,
                    ownerEmail = ownerEmail,
                    ownerName = ownerName,
                    active = true
                )
                var rotatedForCollision = false
                if (res.exceptionOrNull()?.message == "PIN_ALREADY_IN_USE" && repo != null) {
                    val freshPin = DirectPairRepository.normalizePin(repo.regeneratePin())
                    if (DirectPairRepository.isValidPin(freshPin) && freshPin != pin) {
                        pin = freshPin
                        rotatedForCollision = true
                        res = pairRepo.publishHostPairLink(
                            pin = freshPin,
                            ownerEmail = ownerEmail,
                            ownerName = ownerName,
                            active = true
                        )
                    }
                }
                res.onSuccess { record ->
                    runCatching { WebPortalService.start(appCtx) }
                    DirectPairHostBridge.wakeNow()
                    observeMyOwnPairLink(pin)
                    _state.update {
                        it.copy(
                            myPairingPin = pin,
                            myPinPublished = true,
                            myPinControllersCount = record.controllerUids.size,
                            isPublishingPin = false,
                            statusMessage = when {
                                rotatedForCollision && useBengali ->
                                    "আগের পিনটি অন্য একাউন্টে থাকায় নতুন ইউনিক পিন ($pin) তৈরি করে লাইভ করা হয়েছে!"
                                rotatedForCollision ->
                                    "Previous PIN was in use — generated a unique PIN ($pin) and published it!"
                                useBengali ->
                                    "পেয়ারিং পিন লাইভ! অন্য ফোন এই পিন দিয়ে সরাসরি কানেক্ট করতে পারবে।"
                                else ->
                                    "Pairing PIN is live! Other phones can pair directly without Vercel."
                            }
                        )
                    }
                    if (_state.value.selectedHostUid.isBlank()) {
                        selectHost(myUid)
                    }
                }.onFailure { err ->
                    val msg = if (err.message == "PIN_ALREADY_IN_USE") {
                        if (useBengali) "এই পিনটি অন্য একটি একাউন্টে ব্যবহৃত হচ্ছে — নতুন পিন তৈরি করুন।"
                        else "This PIN is already in use by another account. Generate a new PIN."
                    } else {
                        err.localizedMessage ?: "Failed to publish PIN"
                    }
                    _state.update { it.copy(isPublishingPin = false, errorMessage = msg) }
                }
            } finally {
                _state.update { it.copy(isPublishingPin = false) }
            }
        }
    }

    fun rotateMyPairingPin(useBengali: Boolean) {
        viewModelScope.launch(errHandler) {
            val repo = droidRepo ?: return@launch
            val oldPin = _state.value.myPairingPin
            if (DirectPairRepository.isValidPin(oldPin)) {
                runCatching {
                    pairRepo.revokePairLinkControllers(oldPin, keepActive = false)
                }
            }
            val newPin = repo.regeneratePin()
            _state.update { it.copy(myPairingPin = newPin, myPinControllersCount = 0) }
            publishMyPairingPin(useBengali)
        }
    }

    fun revokeAllControllers(useBengali: Boolean) {
        val pin = _state.value.myPairingPin
        if (!DirectPairRepository.isValidPin(pin)) return
        viewModelScope.launch(errHandler) {
            val res = pairRepo.revokePairLinkControllers(pin, keepActive = true)
            res.onSuccess {
                DirectPairHostBridge.wakeNow()
                _state.update {
                    it.copy(
                        myPinControllersCount = 0,
                        statusMessage = if (useBengali) "সব পেয়ার্ড কন্ট্রোলার বাতিল করা হয়েছে।"
                        else "All paired controllers revoked."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    fun joinByPairingPin(rawPin: String, useBengali: Boolean) {
        val clean = DirectPairRepository.normalizePin(rawPin)
        if (!DirectPairRepository.isValidPin(clean)) {
            _state.update {
                it.copy(
                    errorMessage = if (useBengali) "৪–৮ সংখ্যার সঠিক পেয়ারিং পিন দিন।"
                    else "Enter a valid 4–8 digit Pairing PIN."
                )
            }
            return
        }
        viewModelScope.launch(errHandler) {
            _state.update { it.copy(isJoining = true, errorMessage = null) }
            val res = pairRepo.joinHostByPin(clean)
            res.onSuccess { host ->
                cachedPinsByHost[host.hostUid] = clean
                _state.update {
                    it.copy(
                        isJoining = false,
                        statusMessage = if (useBengali) {
                            "${host.hostName} একাউন্টের সাথে সফলভাবে পেয়ার হয়েছে!"
                        } else {
                            "Paired with ${host.hostName}!"
                        }
                    )
                }
                selectHost(host.hostUid)
            }.onFailure { err ->
                val friendly = when (err.message) {
                    "PIN_NOT_FOUND" -> if (useBengali) {
                        "এই পিনটি পাওয়া যায়নি। হোস্ট ফোনে Google লগইন ও পেয়ারিং পিন লাইভ আছে কিনা চেক করুন।"
                    } else {
                        "Pairing PIN not found. Make sure the Host phone is signed in and published its PIN."
                    }
                    "PIN_INACTIVE" -> if (useBengali) {
                        "এই পেয়ারিং পিনটি এখন বন্ধ আছে।"
                    } else {
                        "This Pairing PIN is currently inactive."
                    }
                    "PAIR_LIMIT_REACHED" -> if (useBengali) {
                        "সর্বোচ্চ পেয়ার্ড কন্ট্রোলার সীমা পূর্ণ হয়েছে।"
                    } else {
                        "Maximum paired controllers limit reached."
                    }
                    else -> err.localizedMessage ?: "Pairing failed"
                }
                _state.update { it.copy(isJoining = false, errorMessage = friendly) }
            }
        }
    }

    fun removePairedHost(hostUid: String, useBengali: Boolean) {
        val myUid = _state.value.userId ?: return
        viewModelScope.launch(errHandler) {
            val res = pairRepo.removePairedHost(hostUid)
            res.onSuccess {
                if (_state.value.selectedHostUid == hostUid) {
                    selectHost(myUid)
                }
                _state.update {
                    it.copy(
                        statusMessage = if (useBengali) "পেয়ার্ড হোস্ট সরানো হয়েছে।"
                        else "Paired host removed."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    private fun mergeCommandLogs(
        hostUid: String,
        cloudLogs: List<DirectCommandRecord>
    ): List<DirectCommandRecord> {
        val localCopy = synchronized(recentP2pLogs) {
            recentP2pLogs.filter { it.hostUid == hostUid }
        }
        if (localCopy.isEmpty()) return cloudLogs
        return (localCopy + cloudLogs)
            .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
            .take(50)
    }

    private fun recordLocalP2pLog(record: DirectCommandRecord) {
        synchronized(recentP2pLogs) {
            recentP2pLogs.add(0, record)
            while (recentP2pLogs.size > 24) {
                recentP2pLogs.removeAt(recentP2pLogs.lastIndex)
            }
        }
    }

    private fun applyParsedCommandResult(cur: DirectPairUiState, type: String, result: String): DirectPairUiState {
        return when (type.lowercase()) {
            "get_volume", "set_volume" -> cur.copy(
                volumeSnapshot = DirectCommandResultParser.parseVolume(result) ?: cur.volumeSnapshot
            )
            "list_apps" -> cur.copy(
                installedApps = DirectCommandResultParser.parseApps(result) ?: cur.installedApps
            )
            "files_roots" -> cur.copy(
                fileRoots = DirectCommandResultParser.parseFileRoots(result) ?: cur.fileRoots
            )
            "files_list" -> cur.copy(
                fileItems = DirectCommandResultParser.parseFileItems(result) ?: cur.fileItems
            )
            "recordings_list" -> cur.copy(
                recordings = DirectCommandResultParser.parseRecordings(result) ?: cur.recordings
            )
            "macros_list" -> cur.copy(
                macros = DirectCommandResultParser.parseMacros(result) ?: cur.macros
            )
            "emi_status" -> cur.copy(
                emiSnapshot = DirectCommandResultParser.parseEmi(result) ?: cur.emiSnapshot
            )
            "get_clipboard" -> {
                val clipText = runCatching {
                    org.json.JSONObject(result).optString("text", "")
                }.getOrDefault("")
                if (clipText.isNotBlank()) {
                    runCatching {
                        val cm = appCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Host Clipboard", clipText))
                    }
                    cur.copy(statusMessage = "Host clipboard copied (${clipText.length} chars): ${clipText.take(60)}")
                } else {
                    cur.copy(statusMessage = "Host clipboard is empty.")
                }
            }
            "get_brightness" -> {
                val pct = runCatching {
                    org.json.JSONObject(result).optInt("brightness", -1)
                }.getOrDefault(-1)
                if (pct in 5..100) {
                    cur.copy(statusMessage = "Host brightness: $pct%")
                } else cur
            }
            else -> cur
        }
    }

    fun sendCommand(type: String, commandText: String = "", useBengali: Boolean = true) {
        val cur = _state.value
        val myUid = cur.userId ?: return
        val hostUid = cur.selectedHostUid.ifBlank { myUid }
        val deviceId = cur.activeDevice?.id ?: "ALL"
        val pinHash = if (hostUid == myUid) "" else cur.activePinHash

        if (hostUid != myUid && pinHash.isBlank()) {
            _state.update {
                it.copy(
                    errorMessage = if (useBengali) "আবার পেয়ারিং পিন দিয়ে যুক্ত করুন।"
                    else "Please re-pair using the Host's Pairing PIN."
                )
            }
            return
        }

        viewModelScope.launch(errHandler) {
            _state.update { it.copy(isSendingCommand = true, errorMessage = null) }

            val lan = activeLanSession
            if (lan != null) {
                val p2p = DirectLanFastClient.sendDirectCommand(
                    session = lan,
                    type = type,
                    commandText = commandText
                )
                if (p2p != null) {
                    val isQuietType = type.lowercase() in setOf("viewer_pause", "viewer_resume")
                    val p2pRecord = DirectCommandRecord(
                        id = "p2p_${System.currentTimeMillis()}",
                        hostUid = hostUid,
                        senderUid = myUid,
                        senderEmail = cur.userEmail,
                        deviceId = deviceId,
                        type = type,
                        commandText = commandText,
                        status = if (p2p.ok) "DONE" else "FAILED",
                        result = p2p.result,
                        createdAt = com.google.firebase.Timestamp.now()
                    )
                    if (!isQuietType) {
                        recordLocalP2pLog(p2pRecord)
                    }
                    _state.update { stateNow ->
                        val parsed = if (p2p.ok) {
                            applyParsedCommandResult(stateNow, type, p2p.result)
                        } else {
                            stateNow
                        }
                        val updatedLogs = if (isQuietType) {
                            parsed.commandLogs
                        } else {
                            listOf(p2pRecord) + parsed.commandLogs.take(49)
                        }
                        parsed.copy(
                            isSendingCommand = false,
                            lanConnected = true,
                            connectionTransport = lan.transport,
                            connectionLatencyMs = p2p.latencyMs,
                            lastCommandChannel = "P2P",
                            commandLogs = updatedLogs,
                            statusMessage = if (p2p.ok) {
                                if (useBengali) "[P2P] কমান্ড সম্পন্ন: $type (${p2p.latencyMs}ms)"
                                else "[P2P] Done: $type (${p2p.latencyMs}ms)"
                            } else {
                                stateNow.statusMessage
                            },
                            errorMessage = if (!p2p.ok) p2p.result.ifBlank { "P2P command rejected" } else null
                        )
                    }
                    return@launch
                } else {
                    // P2P dropped or expired — fall through cleanly to Firestore so no control is ever missed
                    activeLanSession = null
                    lastLanScreenFrameAtMs = 0L
                    lastLanCameraFrameAtMs = 0L
                    _state.update {
                        it.copy(
                            lanConnected = false,
                            lanBaseUrl = "",
                            connectionTransport = "CLOUD",
                            connectionLatencyMs = null
                        )
                    }
                }
            }

            val res = pairRepo.sendDirectCommand(
                hostUid = hostUid,
                pinHash = pinHash,
                deviceId = deviceId,
                type = type,
                commandText = commandText
            )
            res.onSuccess {
                _state.update {
                    it.copy(
                        isSendingCommand = false,
                        lastCommandChannel = "CLOUD",
                        statusMessage = if (useBengali) "ক্লাউডে পাঠানো হয়েছে: $type"
                        else "Sent via Cloud: $type"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSendingCommand = false,
                        errorMessage = err.localizedMessage ?: "Failed to send command"
                    )
                }
            }
        }
    }

    fun toggleLivePaused() {
        val nextPaused = !_state.value.livePaused
        _state.update { it.copy(livePaused = nextPaused) }
        val cur = _state.value
        val hasActiveMedia = cur.activeDevice?.screenMonitoring == true || cur.activeDevice?.cameraStreaming == true
        if (nextPaused) {
            if (hasActiveMedia) {
                sendCommand("viewer_pause", "", useBengali = false)
            }
            stopLiveObservers()
        } else {
            val myUid = cur.userId ?: return
            val hostUid = cur.selectedHostUid.ifBlank { myUid }
            val devId = cur.activeDevice?.id.orEmpty()
            if (hasActiveMedia) {
                sendCommand("viewer_resume", "", useBengali = false)
            }
            if (devId.isNotBlank()) observeLiveFrames(hostUid, devId, myUid)
        }
    }

    fun setStreamMode(mode: String, useBengali: Boolean) {
        val normalized = when (mode.trim().uppercase()) {
            "ECO" -> "ECO"
            "HD" -> "HD"
            else -> "AUTO"
        }
        val ecoFlag = normalized == "ECO"
        _state.update { it.copy(streamMode = normalized, ecoQuality = ecoFlag) }
        sendCommand("stream_quality", normalized.lowercase(), useBengali)
    }

    fun toggleEcoQuality(useBengali: Boolean) {
        val nextMode = when (_state.value.streamMode) {
            "AUTO" -> "ECO"
            "ECO" -> "HD"
            else -> "AUTO"
        }
        setStreamMode(nextMode, useBengali)
    }

    fun reconnectAndSelfHeal(useBengali: Boolean) {
        val cur = _state.value
        val myUid = cur.userId ?: return
        val hostUid = cur.selectedHostUid.ifBlank { myUid }
        val devId = cur.activeDevice?.id.orEmpty()
        _state.update {
            it.copy(
                isReconnecting = true,
                livePaused = false,
                errorMessage = null,
                statusMessage = if (useBengali) "Tailscale / LAN রিকানেক্ট হচ্ছে..." else "Reconnecting Tailscale / LAN..."
            )
        }
        activeLanSession = null
        lastLanScreenFrameAtMs = 0L
        lastLanCameraFrameAtMs = 0L
        sendCommand("refresh_endpoint", "", useBengali)
        if (devId.isNotBlank()) {
            stopLiveObservers()
            observeLiveFrames(hostUid, devId, myUid)
        }
        viewModelScope.launch(errHandler) {
            delay(1800L)
            _state.update {
                val label = when (it.connectionTransport) {
                    "TAILSCALE" -> "Tailscale Mesh"
                    "LAN" -> "LAN FAST"
                    else -> "Cloud"
                }
                val rtt = it.connectionLatencyMs?.let { ms -> " (${ms}ms)" }.orEmpty()
                it.copy(
                    isReconnecting = false,
                    statusMessage = if (useBengali) "কানেকশন: $label$rtt" else "Connected via $label$rtt"
                )
            }
        }
    }

    fun requestSnapshot(isScreen: Boolean, useBengali: Boolean) {
        sendCommand(if (isScreen) "capture_screen" else "capture_camera", "", useBengali)
    }

    fun sendTap(normX: Float, normY: Float, useBengali: Boolean) {
        val lan = activeLanSession
        if (lan != null) {
            viewModelScope.launch(errHandler) {
                val ok = DirectLanFastClient.sendTap(lan, normX, normY)
                if (ok) {
                    _state.update { it.copy(lastCommandChannel = "P2P") }
                } else {
                    val payload = "%.4f,%.4f".format(java.util.Locale.US, normX.coerceIn(0f, 1f), normY.coerceIn(0f, 1f))
                    sendCommand("tap", payload, useBengali)
                }
            }
            return
        }
        val payload = "%.4f,%.4f".format(java.util.Locale.US, normX.coerceIn(0f, 1f), normY.coerceIn(0f, 1f))
        sendCommand("tap", payload, useBengali)
    }

    fun sendSwipe(
        normX1: Float,
        normY1: Float,
        normX2: Float,
        normY2: Float,
        useBengali: Boolean
    ) {
        val lan = activeLanSession
        if (lan != null) {
            viewModelScope.launch(errHandler) {
                val ok = DirectLanFastClient.sendSwipe(lan, normX1, normY1, normX2, normY2)
                if (ok) {
                    _state.update { it.copy(lastCommandChannel = "P2P") }
                } else {
                    val payload = "%.4f,%.4f,%.4f,%.4f,280".format(
                        java.util.Locale.US,
                        normX1.coerceIn(0f, 1f),
                        normY1.coerceIn(0f, 1f),
                        normX2.coerceIn(0f, 1f),
                        normY2.coerceIn(0f, 1f)
                    )
                    sendCommand("swipe", payload, useBengali)
                }
            }
            return
        }
        val payload = "%.4f,%.4f,%.4f,%.4f,280".format(
            java.util.Locale.US,
            normX1.coerceIn(0f, 1f),
            normY1.coerceIn(0f, 1f),
            normX2.coerceIn(0f, 1f),
            normY2.coerceIn(0f, 1f)
        )
        sendCommand("swipe", payload, useBengali)
    }

    fun toggleMicListening() {
        val next = !_state.value.micListening
        _state.update { it.copy(micListening = next, micRmsLevel = if (!next) 0 else it.micRmsLevel) }
        if (!next) {
            micPlayer.release()
        } else {
            lastPlayedMicSeq = -1L
        }
    }

    fun selectFileFolder(treeUri: String, docId: String = "", useBengali: Boolean = true) {
        _state.update { it.copy(currentFileTreeUri = treeUri, currentFileDocId = docId, fileItems = emptyList()) }
        sendCommand("files_list", if (docId.isBlank()) treeUri else "$treeUri|$docId", useBengali)
    }

    fun downloadFileIfLan(
        treeUri: String,
        docId: String,
        fileName: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onDone: (Result<String>) -> Unit
    ) {
        val lan = activeLanSession
        if (lan == null) {
            onDone(Result.failure(IllegalStateException("LAN_REQUIRED")))
            return
        }
        viewModelScope.launch(errHandler) {
            val res = DirectLanFastClient.downloadFileToDownloads(
                context = appCtx,
                session = lan,
                treeUri = treeUri,
                docId = docId,
                fileName = fileName,
                onProgress = onProgress
            )
            onDone(res)
        }
    }

    fun downloadFileToCacheIfLan(
        treeUri: String,
        docId: String,
        fileName: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onDone: (Result<java.io.File>) -> Unit
    ) {
        val lan = activeLanSession
        if (lan == null) {
            onDone(Result.failure(IllegalStateException("LAN_REQUIRED")))
            return
        }
        viewModelScope.launch(errHandler) {
            val res = DirectLanFastClient.downloadFileToCacheForPreview(
                context = appCtx,
                session = lan,
                treeUri = treeUri,
                docId = docId,
                fileName = fileName,
                onProgress = onProgress
            )
            onDone(res)
        }
    }

    fun buildRecordingAudioUrlIfLan(recordingId: String): String? {
        val lan = activeLanSession ?: return null
        return DirectLanFastClient.buildRecordingAudioUrl(lan, recordingId)
    }

    fun registerHostLanPin(hostUid: String, pin: String) {
        val clean = DirectPairRepository.normalizePin(pin)
        if (DirectPairRepository.isValidPin(clean) && hostUid.isNotBlank()) {
            cachedPinsByHost[hostUid] = clean
            restartLanFastLoop(hostUid)
        }
    }

    private fun observeLiveFrames(hostUid: String, deviceId: String, myUid: String) {
        if (_state.value.livePaused) return
        val key = "$hostUid|$deviceId|$myUid"
        if (key == lastObservedLiveKey && screenFrameJob?.isActive == true && cameraFrameJob?.isActive == true) {
            return
        }
        stopLiveObservers()
        lastObservedLiveKey = key

        screenFrameJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeLiveFrame(hostUid, deviceId, "screen", myUid).collectLatest { rec ->
                    if (rec == null || rec.frameBase64.isBlank()) {
                        _state.update { it.copy(screenFrame = rec, screenFrameBytes = if (rec == null) null else it.screenFrameBytes) }
                        return@collectLatest
                    }
                    if ((_state.value.lanConnected && System.currentTimeMillis() - lastLanScreenFrameAtMs < 2500L) ||
                        (System.currentTimeMillis() - lastLocalScreenFrameAtMs < 2500L)
                    ) {
                        return@collectLatest
                    }
                    val decodeKey = "${rec.seq}|${rec.ts}|${rec.frameBase64.length}"
                    if (decodeKey != lastDecodedScreenKey) {
                        val decoded = decodeBase64Frame(rec.frameBase64)
                        lastDecodedScreenKey = decodeKey
                        _state.update {
                            it.copy(
                                screenFrame = rec,
                                screenFrameBytes = decoded ?: it.screenFrameBytes
                            )
                        }
                    } else {
                        _state.update { it.copy(screenFrame = rec) }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeLiveFrame(screen) failed", err)
            }
        }

        cameraFrameJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeLiveFrame(hostUid, deviceId, "camera", myUid).collectLatest { rec ->
                    if (rec == null || rec.frameBase64.isBlank()) {
                        _state.update { it.copy(cameraFrame = rec, cameraFrameBytes = if (rec == null) null else it.cameraFrameBytes) }
                        return@collectLatest
                    }
                    if ((_state.value.lanConnected && System.currentTimeMillis() - lastLanCameraFrameAtMs < 2500L) ||
                        (System.currentTimeMillis() - lastLocalCameraFrameAtMs < 2500L)
                    ) {
                        return@collectLatest
                    }
                    val decodeKey = "${rec.seq}|${rec.ts}|${rec.frameBase64.length}"
                    if (decodeKey != lastDecodedCameraKey) {
                        val decoded = decodeBase64Frame(rec.frameBase64)
                        lastDecodedCameraKey = decodeKey
                        _state.update {
                            it.copy(
                                cameraFrame = rec,
                                cameraFrameBytes = decoded ?: it.cameraFrameBytes
                            )
                        }
                    } else {
                        _state.update { it.copy(cameraFrame = rec) }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeLiveFrame(camera) failed", err)
            }
        }

        micFrameJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeLiveFrame(hostUid, deviceId, "mic", myUid).collectLatest { rec ->
                    if (rec == null || !rec.active || rec.frameBase64.isBlank()) {
                        _state.update { it.copy(micRmsLevel = 0) }
                        return@collectLatest
                    }
                    val rms = rec.width.coerceIn(0, 100)
                    _state.update { it.copy(micRmsLevel = rms) }
                    if (_state.value.micListening && rec.seq != lastPlayedMicSeq) {
                        val pcm = decodeBase64Frame(rec.frameBase64)
                        if (pcm != null && pcm.isNotEmpty()) {
                            lastPlayedMicSeq = rec.seq
                            val rate = rec.height.coerceIn(8000, 48000)
                            withContext(Dispatchers.IO) {
                                micPlayer.playChunk(pcm, rate)
                            }
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeLiveFrame(mic) failed", err)
            }
        }

        alertsInitialLoaded = false
        alertsJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeAlerts(hostUid, deviceId, myUid).collectLatest { list ->
                    if (!alertsInitialLoaded) {
                        alertsInitialLoaded = true
                        lastNotifiedAlertId = list.firstOrNull()?.id.orEmpty()
                    } else {
                        val newest = list.firstOrNull()
                        if (newest != null && newest.id.isNotBlank() && newest.id != lastNotifiedAlertId) {
                            lastNotifiedAlertId = newest.id
                            if (newest.severity.equals("critical", ignoreCase = true) ||
                                newest.severity.equals("warning", ignoreCase = true)
                            ) {
                                NotificationHelper.showCriticalHostAlertNotification(
                                    context = appCtx,
                                    title = newest.title,
                                    message = newest.message,
                                    category = newest.category
                                )
                            }
                        }
                    }
                    _state.update { it.copy(alerts = list) }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeAlerts failed", err)
            }
        }

        restartLocalPreviewLoop(hostUid, deviceId, myUid)
        restartLanFastLoop(hostUid)
    }

    private fun restartLocalPreviewLoop(hostUid: String, deviceId: String, myUid: String) {
        localPreviewJob?.cancel()
        localPreviewJob = viewModelScope.launch(errHandler) {
            var lastLocalScreenSeq = -1L
            var lastLocalCamSeq = -1L
            while (isActive && !_state.value.livePaused) {
                if (localDeviceId.isBlank()) {
                    localDeviceId = runCatching {
                        droidRepo?.getSettings()?.deviceId.orEmpty().trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    }.getOrDefault("")
                }
                val isSameDevice = hostUid == myUid && localDeviceId.isNotBlank() && deviceId == localDeviceId
                if (!isSameDevice) {
                    delay(2000L)
                    continue
                }
                val st = ServiceStateBus.state.value
                val now = System.currentTimeMillis()
                if (st.isScreenMonitoring) {
                    val seq = ServiceStateBus.screenFrameSeq.get()
                    val bytes = ServiceStateBus.latestScreenFrame
                    if (bytes != null && bytes.isNotEmpty() && seq != lastLocalScreenSeq) {
                        lastLocalScreenSeq = seq
                        lastLocalScreenFrameAtMs = now
                        _state.update {
                            it.copy(
                                screenFrameBytes = bytes,
                                screenFrame = DirectLiveFrameRecord(
                                    channel = "screen",
                                    seq = seq,
                                    ts = now,
                                    source = "local_direct",
                                    active = true
                                )
                            )
                        }
                    }
                }
                if (st.isCameraStreaming) {
                    val seq = ServiceStateBus.cameraFrameSeq.get()
                    val bytes = ServiceStateBus.latestCameraFrame
                    if (bytes != null && bytes.isNotEmpty() && seq != lastLocalCamSeq) {
                        lastLocalCamSeq = seq
                        lastLocalCameraFrameAtMs = now
                        _state.update {
                            it.copy(
                                cameraFrameBytes = bytes,
                                cameraFrame = DirectLiveFrameRecord(
                                    channel = "camera",
                                    seq = seq,
                                    ts = now,
                                    source = "local_direct",
                                    active = true
                                )
                            )
                        }
                    }
                }
                delay(180L)
            }
        }
    }

    private fun restartLanFastLoop(hostUid: String) {
        lanFastJob?.cancel()
        lanFastJob = viewModelScope.launch(errHandler) {
            var failCount = 0
            var lastPingAtMs = 0L
            while (isActive && !_state.value.livePaused) {
                val cur = _state.value
                val dev = cur.activeDevice
                val tailscaleIp = dev?.tailscaleIp.orEmpty().trim()
                val lanIp = dev?.localIp.orEmpty().trim()
                val pin = cachedPinsByHost[hostUid]
                    ?: if (hostUid == cur.userId) cur.myPairingPin else ""

                var session = activeLanSession
                val isSameAccountHost = !cur.userId.isNullOrBlank() && hostUid == cur.userId && dev != null
                if (session == null && (DirectPairRepository.isValidPin(pin) || isSameAccountHost)) {
                    // Priority: Tailscale Mesh (anywhere, unlimited) -> Local LAN -> Cloud fallback
                    val candidates = buildList {
                        if (tailscaleIp.isNotBlank() && tailscaleIp != "0.0.0.0") {
                            add("TAILSCALE" to tailscaleIp)
                        }
                        if (lanIp.isNotBlank() && lanIp != "0.0.0.0" && lanIp != tailscaleIp) {
                            add("LAN" to lanIp)
                        }
                    }
                    for ((transport, candidateIp) in candidates) {
                        val timeout = if (transport == "TAILSCALE") 1300 else 850
                        var connected = if (DirectPairRepository.isValidPin(pin)) {
                            DirectLanFastClient.authenticateByPin(
                                hostIpOrUrl = candidateIp,
                                pin = pin,
                                timeoutMs = timeout,
                                transport = transport
                            )
                        } else {
                            null
                        }
                        // Zero-PIN auto-connect when both phones use the exact same Google account
                        if (connected == null && isSameAccountHost && dev != null) {
                            connected = DirectLanFastClient.authenticateSameAccountOwner(
                                hostIpOrUrl = candidateIp,
                                ownerUid = cur.userId.orEmpty(),
                                ownerEmail = cur.userEmail,
                                deviceId = dev.id,
                                timeoutMs = timeout,
                                transport = transport
                            )
                        }
                        if (connected != null) {
                            session = connected
                            break
                        }
                    }
                    activeLanSession = session
                    _state.update {
                        it.copy(
                            lanConnected = session != null,
                            lanBaseUrl = session?.baseUrl.orEmpty(),
                            connectionTransport = session?.transport ?: "CLOUD",
                            connectionLatencyMs = session?.latencyMs
                        )
                    }
                    if (session == null) {
                        delay(4500L)
                        continue
                    }
                }

                if (session == null) {
                    _state.update { it.copy(connectionTransport = "CLOUD") }
                    delay(3500L)
                    continue
                }

                var anySuccess = false
                val highQuality = cur.streamMode == "HD" || (cur.streamMode == "AUTO" && session.latencyMs in 1..250)
                if (dev?.screenMonitoring == true) {
                    val timed = DirectLanFastClient.fetchFrameTimed(session, isScreen = true, highQuality = highQuality)
                    if (timed != null) {
                        val (bytes, rttMs) = timed
                        anySuccess = true
                        failCount = 0
                        lastLanScreenFrameAtMs = System.currentTimeMillis()
                        _state.update {
                            it.copy(
                                lanConnected = true,
                                lanBaseUrl = session.baseUrl,
                                connectionTransport = session.transport,
                                connectionLatencyMs = rttMs,
                                screenFrameBytes = bytes,
                                screenFrame = (it.screenFrame ?: DirectLiveFrameRecord(channel = "screen")).copy(
                                    ts = System.currentTimeMillis(),
                                    source = if (session.transport == "TAILSCALE") "tailscale_fast" else "lan_fast",
                                    active = true
                                )
                            )
                        }
                    }
                }
                if (dev?.cameraStreaming == true) {
                    val timed = DirectLanFastClient.fetchFrameTimed(session, isScreen = false)
                    if (timed != null) {
                        val (bytes, rttMs) = timed
                        anySuccess = true
                        failCount = 0
                        lastLanCameraFrameAtMs = System.currentTimeMillis()
                        _state.update {
                            it.copy(
                                lanConnected = true,
                                lanBaseUrl = session.baseUrl,
                                connectionTransport = session.transport,
                                connectionLatencyMs = rttMs,
                                cameraFrameBytes = bytes,
                                cameraFrame = (it.cameraFrame ?: DirectLiveFrameRecord(channel = "camera")).copy(
                                    ts = System.currentTimeMillis(),
                                    source = if (session.transport == "TAILSCALE") "tailscale_fast" else "lan_fast",
                                    active = true
                                )
                            )
                        }
                    }
                }

                val nowMs = System.currentTimeMillis()
                if (!anySuccess && dev?.screenMonitoring != true && dev?.cameraStreaming != true && nowMs - lastPingAtMs >= 5000L) {
                    lastPingAtMs = nowMs
                    val rtt = DirectLanFastClient.pingLatencyMs(session)
                    if (rtt != null) {
                        anySuccess = true
                        failCount = 0
                        _state.update {
                            it.copy(
                                lanConnected = true,
                                connectionTransport = session.transport,
                                connectionLatencyMs = rtt
                            )
                        }
                    } else {
                        failCount++
                    }
                } else if (!anySuccess && (dev?.screenMonitoring == true || dev?.cameraStreaming == true)) {
                    failCount++
                }

                if (failCount >= 3) {
                    activeLanSession = null
                    lastLanScreenFrameAtMs = 0L
                    lastLanCameraFrameAtMs = 0L
                    failCount = 0
                    _state.update {
                        it.copy(
                            lanConnected = false,
                            lanBaseUrl = "",
                            connectionTransport = "CLOUD",
                            connectionLatencyMs = null
                        )
                    }
                }

                delay(
                    when {
                        dev?.screenMonitoring == true || dev?.cameraStreaming == true -> {
                            when (cur.streamMode) {
                                "ECO" -> 850L
                                "HD" -> 220L
                                else -> if ((cur.connectionLatencyMs ?: 0L) > 350L) 650L else 300L
                            }
                        }
                        else -> 3200L
                    }
                )
            }
        }
    }

    private suspend fun decodeBase64Frame(b64: String): ByteArray? = withContext(Dispatchers.Default) {
        try {
            if (b64.isBlank() || b64.length > 350_000) null
            else Base64.decode(b64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun stopLiveObservers() {
        screenFrameJob?.cancel()
        screenFrameJob = null
        cameraFrameJob?.cancel()
        cameraFrameJob = null
        micFrameJob?.cancel()
        micFrameJob = null
        alertsJob?.cancel()
        alertsJob = null
        lanFastJob?.cancel()
        lanFastJob = null
        localPreviewJob?.cancel()
        localPreviewJob = null
        lastLocalScreenFrameAtMs = 0L
        lastLocalCameraFrameAtMs = 0L
        activeLanSession = null
        micPlayer.release()
        _state.update {
            it.copy(
                lanConnected = false,
                lanBaseUrl = "",
                connectionTransport = "CLOUD",
                connectionLatencyMs = null,
                micRmsLevel = 0
            )
        }
        lastObservedLiveKey = ""
        lastDecodedScreenKey = ""
        lastDecodedCameraKey = ""
        lastPlayedMicSeq = -1L
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    private fun stopAllObservers() {
        pairedHostsJob?.cancel()
        devicesJob?.cancel()
        commandsJob?.cancel()
        myLinkJob?.cancel()
        stopLiveObservers()
    }

    override fun onCleared() {
        stopAllObservers()
        micPlayer.release()
        authListener?.let { listener ->
            runCatching { Firebase.auth.removeAuthStateListener(listener) }
        }
        super.onCleared()
    }

    private companion object {
        const val TAG = "DirectPairVM"
    }
}
