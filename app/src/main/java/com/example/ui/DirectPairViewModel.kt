package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DroidLinkApp
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.DirectCommandRecord
import com.example.data.remote.DirectPairHostBridge
import com.example.data.remote.DirectPairRepository
import com.example.data.remote.PairedHostRecord
import com.example.service.WebPortalService
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    private var myLinkJob: Job? = null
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
            val pin = runCatching { droidRepo?.getSettings()?.pairingPin.orEmpty() }.getOrDefault("")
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
        runCatching { DirectPairHostBridge.wakeNow() }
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
                errorMessage = null
            )
        }
        observeTargetHost(target, myUid)
    }

    fun selectDevice(deviceId: String) {
        _state.update { it.copy(selectedDeviceId = deviceId) }
    }

    private fun observeTargetHost(hostUid: String, myUid: String) {
        devicesJob?.cancel()
        commandsJob?.cancel()
        devicesJob = viewModelScope.launch(errHandler) {
            runCatching {
                pairRepo.observeHostDevices(hostUid, myUid).collectLatest { list ->
                    _state.update { cur ->
                        val nextSelected = if (list.any { it.id == cur.selectedDeviceId }) {
                            cur.selectedDeviceId
                        } else {
                            list.firstOrNull()?.id.orEmpty()
                        }
                        cur.copy(
                            hostDevices = list,
                            selectedDeviceId = nextSelected
                        )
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
                    _state.update { it.copy(commandLogs = list) }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeSentCommands failed", err)
            }
        }
    }

    fun publishMyPairingPin(useBengali: Boolean) {
        val myUid = _state.value.userId ?: return
        viewModelScope.launch(errHandler) {
            _state.update { it.copy(isPublishingPin = true, errorMessage = null) }
            try {
                val repo = droidRepo
                val settings = repo?.getSettings()
                val pin = settings?.pairingPin.orEmpty().ifBlank { _state.value.myPairingPin }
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
                val res = pairRepo.publishHostPairLink(
                    pin = pin,
                    ownerEmail = pairRepo.currentUserEmail(),
                    ownerName = settings?.deviceName?.ifBlank { pairRepo.currentUserName() } ?: pairRepo.currentUserName(),
                    active = true
                )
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
                            statusMessage = if (useBengali) {
                                "পেয়ারিং পিন লাইভ! অন্য ফোন এই পিন দিয়ে সরাসরি কানেক্ট করতে পারবে।"
                            } else {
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
                        statusMessage = if (useBengali) "কমান্ড পাঠানো হয়েছে: $type"
                        else "Command sent: $type"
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

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    private fun stopAllObservers() {
        pairedHostsJob?.cancel()
        devicesJob?.cancel()
        commandsJob?.cancel()
        myLinkJob?.cancel()
    }

    override fun onCleared() {
        stopAllObservers()
        authListener?.let { listener ->
            runCatching { Firebase.auth.removeAuthStateListener(listener) }
        }
        super.onCleared()
    }

    private companion object {
        const val TAG = "DirectPairVM"
    }
}
