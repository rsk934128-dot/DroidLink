package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class CallMode {
    OFFLINE_GSM,
    ONLINE_VOIP,
    MANUAL_AUDIO
}

enum class SyncStatus {
    RECORDING,
    PENDING,
    UPLOADING,
    SYNCED,
    FAILED
}

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val phoneNumber: String = "",
    val callMode: String = CallMode.OFFLINE_GSM.name,
    val filePath: String,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING.name,
    val remoteUrl: String? = null,
    val errorMessage: String? = null,
    val retryCount: Int = 0
)
