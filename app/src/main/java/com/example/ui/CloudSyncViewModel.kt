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
import kotlinx.coroutines.launch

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
            runCatching {
                recordings.take(25).forEach { rec ->
                    cloudRepo.upsertRecordingLog(rec, deviceId, deviceName)
                }
            }
        }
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
