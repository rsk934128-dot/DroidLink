package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.CallRecordingEntity
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.CloudRecordingLog
import com.example.data.remote.CloudUiState
import com.example.data.remote.FirebaseCloudRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class CloudSyncViewModel(
    private val cloudRepo: FirebaseCloudRepository,
    private val currentUserId: String
) : ViewModel() {

    private val syncExceptionHandler = CoroutineExceptionHandler { _, err ->
        Log.w(TAG, "Cloud sync coroutine error", err)
    }

    val devicesState: StateFlow<CloudUiState<List<CloudDeviceRecord>>> =
        cloudRepo.observeDevices(currentUserId)
            .map<List<CloudDeviceRecord>, CloudUiState<List<CloudDeviceRecord>>> { list ->
                CloudUiState.Success(list.sortedByDescending { it.updatedAt?.seconds ?: 0L })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud devices", rootError)
                emit(CloudUiState.Error(rootError.message ?: "Failed to load cloud devices"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading
            )

    val recordingsState: StateFlow<CloudUiState<List<CloudRecordingLog>>> =
        cloudRepo.observeRecordingLogs(currentUserId)
            .map<List<CloudRecordingLog>, CloudUiState<List<CloudRecordingLog>>> { list ->
                CloudUiState.Success(list.sortedByDescending { it.createdAt?.seconds ?: 0L })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud recordings", rootError)
                emit(CloudUiState.Error(rootError.message ?: "Failed to load cloud recordings"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading
            )

    private val _lastSyncError = MutableStateFlow<String?>(null)
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    private val _audioUploadingIds = MutableStateFlow<Set<String>>(emptySet())
    val audioUploadingIds: StateFlow<Set<String>> = _audioUploadingIds.asStateFlow()

    private val _lastBackupMessage = MutableStateFlow<String?>(null)
    val lastBackupMessage: StateFlow<String?> = _lastBackupMessage.asStateFlow()

    private val autoBackedUpDocIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun syncCurrentDevice(
        deviceId: String,
        deviceName: String,
        deviceModel: String,
        androidVersion: String,
        online: Boolean,
        batteryPercent: Int,
        accessibilityReady: Boolean,
        vercelUrl: String
    ) {
        if (deviceId.isBlank()) return
        viewModelScope.launch(syncExceptionHandler) {
            runCatching {
                val result = cloudRepo.upsertDevice(
                    deviceId = deviceId,
                    deviceName = deviceName,
                    deviceModel = deviceModel,
                    androidVersion = androidVersion,
                    online = online,
                    batteryPercent = batteryPercent,
                    accessibilityReady = accessibilityReady,
                    vercelUrl = vercelUrl
                )
                _lastSyncError.value = result.exceptionOrNull()?.localizedMessage
            }
        }
    }

    fun syncRecordingsMetadata(
        recordings: List<CallRecordingEntity>,
        deviceId: String,
        deviceName: String
    ) {
        if (deviceId.isBlank() || recordings.isEmpty()) return
        viewModelScope.launch(syncExceptionHandler) {
            val cloudList = (recordingsState.value as? CloudUiState.Success)?.data.orEmpty()
            val backedUpIds = cloudList.filter { it.hasCloudAudio }.map { it.id }.toSet()
            runCatching {
                recordings.take(25).forEach { rec ->
                    val docId = "rec_${rec.id}"
                    cloudRepo.upsertRecordingLog(rec, deviceId, deviceName)
                    val localFile = File(rec.filePath)
                    val canAutoBackup = rec.syncStatus != "RECORDING" &&
                        localFile.exists() &&
                        localFile.length() in 1L..FirebaseCloudRepository.MAX_CLOUD_AUDIO_BYTES &&
                        docId !in backedUpIds &&
                        docId !in autoBackedUpDocIds
                    if (canAutoBackup) {
                        autoBackedUpDocIds.add(docId)
                        uploadAudioInternal(rec, deviceId, deviceName, silent = true)
                    }
                }
            }
        }
    }

    fun backupRecordingAudioNow(
        recording: CallRecordingEntity,
        deviceId: String,
        deviceName: String
    ) {
        if (deviceId.isBlank()) return
        val docId = "rec_${recording.id}"
        if (docId in _audioUploadingIds.value) return
        viewModelScope.launch(syncExceptionHandler) {
            uploadAudioInternal(recording, deviceId, deviceName, silent = false)
        }
    }

    private suspend fun uploadAudioInternal(
        recording: CallRecordingEntity,
        deviceId: String,
        deviceName: String,
        silent: Boolean
    ) {
        val docId = "rec_${recording.id}"
        _audioUploadingIds.update { it + docId }
        val result = cloudRepo.uploadRecordingAudio(recording, deviceId, deviceName)
        _audioUploadingIds.update { it - docId }
        result.onSuccess {
            autoBackedUpDocIds.add(docId)
            if (!silent) {
                _lastBackupMessage.value = "Saved recording privately to your Google account."
            }
        }.onFailure { err ->
            autoBackedUpDocIds.remove(docId)
            if (!silent) {
                _lastSyncError.value = err.localizedMessage ?: "Failed to save audio to account"
            }
        }
    }

    fun downloadCloudAudioToHiddenCache(
        recordingDocId: String,
        cacheDir: File,
        onReady: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        val safeName = recordingDocId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "rec" }
        val target = File(cacheDir, "$safeName.m4a")
        if (target.exists() && target.length() > 0L) {
            onReady(target)
            return
        }
        viewModelScope.launch(syncExceptionHandler) {
            val res = cloudRepo.downloadRecordingAudioToHiddenFile(recordingDocId, target)
            res.onSuccess { file -> onReady(file) }
                .onFailure { err -> onError(err.localizedMessage ?: "Could not load account recording") }
        }
    }

    fun deleteCloudRecording(recordingDocId: String) {
        if (recordingDocId.isBlank()) return
        viewModelScope.launch(syncExceptionHandler) {
            cloudRepo.deleteRecordingLog(recordingDocId)
                .onFailure { err -> _lastSyncError.value = err.localizedMessage }
        }
    }

    fun clearBackupMessage() {
        _lastBackupMessage.value = null
    }

    fun removeCloudDevice(deviceId: String) {
        if (deviceId.isBlank()) return
        viewModelScope.launch(syncExceptionHandler) {
            runCatching {
                val result = cloudRepo.deleteDevice(deviceId)
                _lastSyncError.value = result.exceptionOrNull()?.localizedMessage
            }
        }
    }

    private companion object {
        const val TAG = "CloudSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
