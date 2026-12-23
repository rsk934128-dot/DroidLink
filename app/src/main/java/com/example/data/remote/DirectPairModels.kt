package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class PairLinkRecord(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val ownerEmail: String? = null,
    val ownerName: String = "",
    val pinHash: String = "",
    val controllerUids: List<String> = emptyList(),
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PairedHostRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val hostUid: String = "",
    val hostEmail: String? = null,
    val hostName: String = "",
    val pinHash: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectCommandRecord(
    @DocumentId val id: String = "",
    val hostUid: String = "",
    val senderUid: String = "",
    val senderEmail: String? = null,
    val deviceId: String = "",
    val pinHash: String? = null,
    val type: String = "",
    val commandText: String? = null,
    val status: String = "PENDING",
    val result: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DirectDeviceTelemetry(
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String,
    val androidVersion: String,
    val online: Boolean,
    val batteryPercent: Int,
    val accessibilityReady: Boolean,
    val vercelUrl: String = "",
    val controllerUids: List<String> = emptyList(),
    val localIp: String = "",
    val tailscaleIp: String = "",
    val lastEvent: String = "",
    val sirenActive: Boolean = false,
    val cameraStreaming: Boolean = false,
    val screenMonitoring: Boolean = false,
    val micActive: Boolean = false,
    val emiLocked: Boolean = false,
    val shizukuReady: Boolean = false,
    val gpsLat: Double? = null,
    val gpsLon: Double? = null
)

@Keep
@IgnoreExtraProperties
data class DirectLiveFrameRecord(
    @DocumentId val id: String = "",
    val channel: String = "screen",
    val frameBase64: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val seq: Long = 0L,
    val ts: Long = 0L,
    val lens: String = "",
    val source: String = "",
    val active: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectAlertRecord(
    @DocumentId val id: String = "",
    val category: String = "system",
    val severity: String = "info",
    val title: String = "",
    val message: String = "",
    val ts: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DirectVolumeSnapshot(
    val masterPercent: Int = 50,
    val mediaPercent: Int = 50,
    val notificationPercent: Int = 50
)

data class DirectAppItem(
    val label: String,
    val packageName: String
)

data class DirectFileRoot(
    val treeUri: String,
    val docId: String,
    val name: String,
    val writable: Boolean
)

data class DirectFileItem(
    val docId: String,
    val name: String,
    val mimeType: String,
    val isDir: Boolean,
    val sizeBytes: Long
)

data class DirectRecordingItem(
    val id: String,
    val title: String,
    val callMode: String,
    val durationMs: Long,
    val fileSizeBytes: Long
)

data class DirectMacroItem(
    val id: String,
    val name: String,
    val commands: List<String>
)

data class DirectEmiSnapshot(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val status: String = "INACTIVE",
    val customerName: String = "",
    val dueDate: String = "",
    val dueAmount: String = ""
)


