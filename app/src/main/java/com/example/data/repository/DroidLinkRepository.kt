package com.example.data.repository

import android.content.Context
import com.example.data.auth.AuthManager
import com.example.data.local.CallRecordingDao
import com.example.data.model.CallRecordingEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.SettingsPreferences
import com.example.data.remote.UploadResult
import com.example.data.remote.WebsiteSyncManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.File

class DroidLinkRepository(
    private val context: Context,
    private val dao: CallRecordingDao,
    private val prefs: SettingsPreferences,
    val syncManager: WebsiteSyncManager,
    val authManager: AuthManager
) {
    val recordingsFlow: Flow<List<CallRecordingEntity>> = dao.observeAll()
    val settingsFlow: Flow<AppSettings> = prefs.settingsFlow

    suspend fun getSettings(): AppSettings = prefs.settingsFlow.first()

    suspend fun insertRecording(entity: CallRecordingEntity): Long = dao.insert(entity)

    suspend fun updateRecording(entity: CallRecordingEntity) = dao.update(entity)

    suspend fun getRecordingById(id: Long): CallRecordingEntity? = dao.getById(id)

    suspend fun updateRecordingTags(id: Long, tags: List<String>): List<String> {
        val clean = CallRecordingEntity.normalizeTags(tags)
        dao.updateTags(id, CallRecordingEntity.encodeTags(clean))
        return clean
    }

    suspend fun updateRecordingNotes(id: Long, rawNotes: String): String {
        val clean = CallRecordingEntity.normalizeNotes(rawNotes)
        dao.updateNotes(id, clean)
        return clean
    }

    suspend fun deleteRecording(recording: CallRecordingEntity) {
        runCatching { File(recording.filePath).delete() }
        dao.deleteById(recording.id)
    }

    fun resolveRecordingUploadUrl(settings: AppSettings): String {
        val direct = settings.websiteUploadUrl.trim()
        if (direct.isNotBlank()) return direct
        val vercel = settings.vercelRelayUrl.trim().trimEnd('/')
        return if (vercel.startsWith("http://") || vercel.startsWith("https://")) {
            "$vercel/api/recordings"
        } else {
            ""
        }
    }

    private fun resolveAccountEmail(settings: AppSettings): String {
        return settings.pairedAccountEmail
            .ifBlank { settings.loggedInAccountEmail }
            .trim()
            .lowercase()
    }

    suspend fun uploadRecordingNow(recordingId: Long): UploadResult {
        val entity = dao.getById(recordingId)
            ?: return UploadResult.Failure("Recording not found")
        prefs.ensureDeviceIdentity()
        val settings = getSettings()
        return syncManager.uploadRecording(
            recording = entity,
            websiteUrl = resolveRecordingUploadUrl(settings),
            token = settings.pairingPin,
            accountEmail = resolveAccountEmail(settings),
            deviceId = settings.deviceId,
            deviceName = settings.deviceName,
            accountProof = settings.cloudAccountProof.trim()
        )
    }

    suspend fun syncAllPending(): Int {
        prefs.ensureDeviceIdentity()
        val settings = getSettings()
        return syncManager.syncPendingQueue(
            websiteUrl = resolveRecordingUploadUrl(settings),
            token = settings.pairingPin,
            accountEmail = resolveAccountEmail(settings),
            deviceId = settings.deviceId,
            deviceName = settings.deviceName,
            accountProof = settings.cloudAccountProof.trim(),
            isCurrentlyRecording = com.example.service.ServiceStateBus.state.value.isCallRecording
        )
    }

    suspend fun getUnsyncedRecordingsForStatus(): List<CallRecordingEntity> {
        val isRecording = com.example.service.ServiceStateBus.state.value.isCallRecording
        if (!isRecording) {
            runCatching { syncManager.recoverStuckRecordings(isCurrentlyRecording = false) }
        }
        return dao.getUnsyncedQueueSnapshot().filterNot {
            it.syncStatus == com.example.data.model.SyncStatus.FAILED.name &&
                it.errorMessage == "Audio file missing or empty"
        }
    }

    suspend fun testWebsiteConnection(url: String, token: String): Result<String> {
        return syncManager.testEndpoint(url, token)
    }

    suspend fun ensureDeviceIdentity() = prefs.ensureDeviceIdentity()
    suspend fun updateDeviceName(name: String) = prefs.setDeviceName(name)
    suspend fun updateWebsiteUrl(url: String) = prefs.setWebsiteUploadUrl(url)
    suspend fun regeneratePin(): String = prefs.regeneratePairingPin()
    suspend fun updatePin(pin: String) = prefs.setPairingPin(pin)
    suspend fun updatePortalPort(port: Int) = prefs.setPortalPort(port)
    suspend fun updateAutoRecordPhoneCalls(enabled: Boolean) = prefs.setAutoRecordPhoneCalls(enabled)
    suspend fun updateAutoUploadAfterCall(enabled: Boolean) = prefs.setAutoUploadAfterCall(enabled)
    suspend fun updateUseBengaliUi(useBengali: Boolean) = prefs.setUseBengaliUi(useBengali)
    suspend fun updateUseDarkTheme(darkTheme: Boolean) = prefs.setUseDarkTheme(darkTheme)
    suspend fun updateRequirePinForWebControl(required: Boolean) = prefs.setRequirePinForWebControl(required)
    suspend fun updateKeepAlwaysOn(enabled: Boolean) = prefs.setKeepAlwaysOn(enabled)
    suspend fun updatePairedAccountEmail(email: String) = prefs.setPairedAccountEmail(email)
    suspend fun updateVercelRelayUrl(url: String) = prefs.setVercelRelayUrl(url)
    suspend fun updateLoggedInAccount(email: String, displayName: String) = prefs.setLoggedInAccount(email, displayName)
    suspend fun updateCloudAccountProof(proof: String) = prefs.setCloudAccountProof(proof)
    suspend fun clearLoggedInAccount() = prefs.clearLoggedInAccount()
    suspend fun updateAdminLockPin(pin: String) = prefs.setAdminLockPin(pin)
    suspend fun setActiveAppPartition(partition: String) = prefs.setActiveAppPartition(partition)
    suspend fun saveControllerDefaults(vercelUrl: String, email: String) =
        prefs.saveControllerDefaults(vercelUrl, email)
    suspend fun setControllerDataSaverEnabled(enabled: Boolean) =
        prefs.setControllerDataSaverEnabled(enabled)
    suspend fun saveControllerLockConfig(
        enabled: Boolean? = null,
        pinSalt: String? = null,
        pinHash: String? = null,
        biometricEnabled: Boolean? = null,
        autoLockOnBg: Boolean? = null
    ) = prefs.saveControllerLockConfig(
        enabled = enabled,
        pinSalt = pinSalt,
        pinHash = pinHash,
        biometricEnabled = biometricEnabled,
        autoLockOnBg = autoLockOnBg
    )

    suspend fun saveCalculatorLockConfig(
        enabled: Boolean? = null,
        pinSalt: String? = null,
        pinHash: String? = null,
        autoLockOnBg: Boolean? = null
    ) = prefs.saveCalculatorLockConfig(
        enabled = enabled,
        pinSalt = pinSalt,
        pinHash = pinHash,
        autoLockOnBg = autoLockOnBg
    )

    suspend fun saveEmiConfig(
        enabled: Boolean,
        customerName: String,
        imei: String,
        dueDate: String,
        dueAmount: String,
        paymentDetails: String,
        supportPhone: String,
        status: String? = null,
        locked: Boolean? = null
    ) = prefs.saveEmiConfig(
        enabled = enabled,
        customerName = customerName,
        imei = imei,
        dueDate = dueDate,
        dueAmount = dueAmount,
        paymentDetails = paymentDetails,
        supportPhone = supportPhone,
        status = status,
        locked = locked
    )

    suspend fun setEmiLockState(locked: Boolean, status: String) = prefs.setEmiLockState(locked, status)

    suspend fun markEmiPaidAndUnlock(nextDueDate: String? = null) = prefs.markEmiPaidAndUnlock(nextDueDate)

    suspend fun saveGeofenceConfig(
        enabled: Boolean,
        name: String,
        lat: Double,
        lon: Double,
        radiusMeters: Int
    ) = prefs.saveGeofenceConfig(enabled, name, lat, lon, radiusMeters)

    suspend fun setSimWatchEnabled(enabled: Boolean) = prefs.setSimWatchEnabled(enabled)

    suspend fun setTrustedSimBaseline(signature: String, summary: String) =
        prefs.setTrustedSimBaseline(signature, summary)

    suspend fun setHideMobileNotifications(hidden: Boolean) =
        prefs.setHideMobileNotifications(hidden)

    suspend fun setPermissionsGrantedOnce(granted: Boolean) =
        prefs.setPermissionsGrantedOnce(granted)

    suspend fun setLowBatteryAlertConfig(enabled: Boolean, thresholdPercent: Int) =
        prefs.setLowBatteryAlertConfig(enabled, thresholdPercent)

    suspend fun setAudioAlertsMuted(muted: Boolean) =
        prefs.setAudioAlertsMuted(muted)

    suspend fun setEcoBatteryOptimizationEnabled(enabled: Boolean) =
        prefs.setEcoBatteryOptimizationEnabled(enabled)

    suspend fun saveAdminMacrosJson(json: String) =
        prefs.saveAdminMacrosJson(json)

    suspend fun saveMacroSchedulesJson(json: String) =
        prefs.saveMacroSchedulesJson(json)

    suspend fun setRemoteControlEnabled(enabled: Boolean) =
        prefs.setRemoteControlEnabled(enabled)

    suspend fun saveTurnConfig(
        urls: String,
        username: String,
        credential: String,
        forceRelay: Boolean
    ) = prefs.saveTurnConfig(urls, username, credential, forceRelay)

    suspend fun setPairedPermission(feature: String, allowed: Boolean) =
        prefs.setPairedPermission(feature, allowed)

    suspend fun setControllerInactivityLockMinutes(minutes: Int) =
        prefs.setControllerInactivityLockMinutes(minutes)

    suspend fun setRecordingAutoDeleteDays(days: Int) =
        prefs.setRecordingAutoDeleteDays(days)

    suspend fun toggleStarredRecording(recordingId: Long): Set<Long> =
        prefs.toggleStarredRecording(recordingId)

    suspend fun setCustomQuickActions(actionCsv: String) =
        prefs.setCustomQuickActions(actionCsv)

    fun recordingsDir(): File {
        return File(context.filesDir, "call_recordings").apply {
            mkdirs()
            runCatching {
                val noMedia = File(this, ".nomedia")
                if (!noMedia.exists()) noMedia.createNewFile()
            }
        }
    }

    fun cloudCacheDir(): File {
        return File(context.cacheDir, "cloud_recordings_hidden").apply {
            mkdirs()
            runCatching {
                val noMedia = File(this, ".nomedia")
                if (!noMedia.exists()) noMedia.createNewFile()
            }
        }
    }
}
