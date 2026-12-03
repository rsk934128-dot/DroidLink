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

    suspend fun deleteRecording(recording: CallRecordingEntity) {
        runCatching { File(recording.filePath).delete() }
        dao.deleteById(recording.id)
    }

    suspend fun uploadRecordingNow(recordingId: Long): UploadResult {
        val entity = dao.getById(recordingId)
            ?: return UploadResult.Failure("Recording not found")
        prefs.ensureDeviceIdentity()
        val settings = getSettings()
        return syncManager.uploadRecording(
            recording = entity,
            websiteUrl = settings.websiteUploadUrl,
            token = settings.pairingPin,
            accountEmail = settings.pairedAccountEmail,
            deviceId = settings.deviceId,
            deviceName = settings.deviceName
        )
    }

    suspend fun syncAllPending(): Int {
        prefs.ensureDeviceIdentity()
        val settings = getSettings()
        return syncManager.syncPendingQueue(
            websiteUrl = settings.websiteUploadUrl,
            token = settings.pairingPin,
            accountEmail = settings.pairedAccountEmail,
            deviceId = settings.deviceId,
            deviceName = settings.deviceName
        )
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
    suspend fun updateRequirePinForWebControl(required: Boolean) = prefs.setRequirePinForWebControl(required)
    suspend fun updateKeepAlwaysOn(enabled: Boolean) = prefs.setKeepAlwaysOn(enabled)
    suspend fun updatePairedAccountEmail(email: String) = prefs.setPairedAccountEmail(email)
    suspend fun updateVercelRelayUrl(url: String) = prefs.setVercelRelayUrl(url)
    suspend fun updateLoggedInAccount(email: String, displayName: String) = prefs.setLoggedInAccount(email, displayName)
    suspend fun clearLoggedInAccount() = prefs.clearLoggedInAccount()

    fun recordingsDir(): File {
        return File(context.filesDir, "call_recordings").apply { mkdirs() }
    }
}
