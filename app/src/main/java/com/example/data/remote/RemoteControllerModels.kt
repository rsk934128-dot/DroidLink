package com.example.data.remote

import com.example.service.AdminMacro
import com.example.service.MacroSchedule

data class RemoteSimInfo(
    val slotIndex: Int = 0,
    val carrierName: String = "",
    val number: String = "",
    val countryIso: String = "",
    val networkType: String = ""
)

data class RemoteDeviceSummary(
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String = "Android",
    val androidVersion: String = "",
    val online: Boolean = false,
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val cameraStreaming: Boolean = false,
    val screenMonitoring: Boolean = false,
    val micActive: Boolean = false,
    val callRecording: Boolean = false,
    val autoRecordPhoneCalls: Boolean = false,
    val autoUploadAfterCall: Boolean = true,
    val pendingRecordingsCount: Int = 0,
    val accessibilityReady: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val shizukuServiceBound: Boolean = false,
    val shizukuMode: String = "",
    val deviceAdminActive: Boolean = false,
    val deviceOwner: Boolean = false,
    val uninstallBlocked: Boolean = false,
    val factoryResetBlocked: Boolean = false,
    val antiBypassLocked: Boolean = false,
    val emiEnabled: Boolean = false,
    val emiLocked: Boolean = false,
    val emiStatus: String = "ACTIVE",
    val emiCustomerName: String = "",
    val emiImei: String = "",
    val emiDueDate: String = "",
    val emiDueAmount: String = "",
    val geofenceEnabled: Boolean = false,
    val geofenceConfigured: Boolean = false,
    val geofenceName: String = "Safe Zone",
    val geofenceInside: Boolean = true,
    val geofenceBreached: Boolean = false,
    val geofenceDistanceMeters: Double? = null,
    val simWatchEnabled: Boolean = true,
    val trustedSimSummary: String = "",
    val currentSimSummary: String = "",
    val simChangeAlertActive: Boolean = false,
    val sirenActive: Boolean = false,
    val localIp: String = "",
    val publicIp: String = "",
    val ipCountry: String = "",
    val ipCity: String = "",
    val ipIsp: String = "",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val masterVolumePercent: Int = 50,
    val mediaVolumePercent: Int = 50,
    val notificationVolumePercent: Int = 50,
    val webrtcIcePath: String = "",
    val webrtcControlConnected: Boolean = false,
    val webrtcScreenConnected: Boolean = false,
    val webrtcCameraConnected: Boolean = false,
    val webrtcMicConnected: Boolean = false,
    val fileManagerReady: Boolean = false,
    val fileManagerFoldersCount: Int = 0,
    val simCards: List<RemoteSimInfo> = emptyList(),
    val updatedAt: Long = 0L
)

data class RemoteStatusPayload(
    val online: Boolean,
    val activeDeviceId: String,
    val pairCode: String,
    val storageMode: String,
    val activeDevice: RemoteDeviceSummary?,
    val devices: List<RemoteDeviceSummary>,
    val cmdResults: List<RemoteCmdResultSignal>
)

data class RemoteCmdResultSignal(
    val command: String,
    val output: String,
    val ok: Boolean,
    val ts: Long
)

data class RemoteFramePayload(
    val available: Boolean,
    val ts: Long = 0L,
    val bytes: ByteArray? = null,
    val width: Int = 0,
    val height: Int = 0,
    val lens: String = "BACK",
    val source: String = ""
)

data class RemoteRecordingItem(
    val id: String,
    val title: String,
    val phoneNumber: String,
    val callMode: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val createdAt: Long,
    val tags: List<String>,
    val notes: String,
    val gpsLat: Double?,
    val gpsLon: Double?,
    val driveFileId: String,
    val deviceName: String
)

data class RemoteFileRoot(
    val treeUri: String,
    val label: String
)

data class RemoteFileEntry(
    val docId: String,
    val name: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModified: Long
)

data class RemoteAuditEntry(
    val id: String,
    val ts: Long,
    val type: String,
    val deviceId: String,
    val sensitive: Boolean,
    val status: String,
    val summary: String
)

data class RemoteAuthSession(
    val token: String,
    val email: String,
    val displayName: String,
    val pairCode: String,
    val authProvider: String,
    val vercelUrl: String
)

data class RemoteGoogleConfig(
    val enabled: Boolean,
    val clientId: String,
    val source: String = "",
    val reachable: Boolean = true
)

data class RemoteLoginOtp(
    val otp: String,
    val expiresAtMs: Long,
    val ttlSeconds: Int = 300
)

data class RemoteTerminalLine(
    val id: Long,
    val command: String,
    val output: String,
    val ok: Boolean,
    val ts: Long
)

enum class ControllerTab {
    FLEET,
    LIVE,
    CALLS,
    MAP_FILES,
    ADMIN
}

enum class ControllerLiveSubTab {
    SCREEN,
    CAMERA,
    MIC_VOL
}

enum class ControllerMapFilesSubTab {
    MAP_SIM,
    FILES
}

data class RemoteControllerUiState(
    val isAuthenticated: Boolean = false,
    val vercelUrl: String = "",
    val email: String = "",
    val displayName: String = "",
    val pairCode: String = "",
    val authProvider: String = "",
    val isAuthLoading: Boolean = false,
    val authError: String? = null,
    val activeTab: ControllerTab = ControllerTab.FLEET,
    val liveSubTab: ControllerLiveSubTab = ControllerLiveSubTab.SCREEN,
    val mapFilesSubTab: ControllerMapFilesSubTab = ControllerMapFilesSubTab.MAP_SIM,
    val isRefreshingStatus: Boolean = false,
    val serverOnline: Boolean = false,
    val storageMode: String = "",
    val selectedDeviceId: String = "",
    val manualDeviceSelection: Boolean = false,
    val activeDevice: RemoteDeviceSummary? = null,
    val devices: List<RemoteDeviceSummary> = emptyList(),
    val screenFrame: RemoteFramePayload? = null,
    val cameraFrame: RemoteFramePayload? = null,
    val cameraLens: String = "BACK",
    val cameraTorchOn: Boolean = false,
    val micMuted: Boolean = false,
    val speakerOn: Boolean = false,
    val recordings: List<RemoteRecordingItem> = emptyList(),
    val isLoadingRecordings: Boolean = false,
    val playingRecordingId: String? = null,
    val recordingSearch: String = "",
    val fileRoots: List<RemoteFileRoot> = emptyList(),
    val currentTreeUri: String = "",
    val currentDocId: String = "",
    val currentFolderName: String = "",
    val folderStack: List<Pair<String, String>> = emptyList(),
    val fileEntries: List<RemoteFileEntry> = emptyList(),
    val isLoadingFiles: Boolean = false,
    val fileError: String? = null,
    val macros: List<AdminMacro> = emptyList(),
    val schedules: List<MacroSchedule> = emptyList(),
    val auditEntries: List<RemoteAuditEntry> = emptyList(),
    val terminalLines: List<RemoteTerminalLine> = emptyList(),
    val isSendingCommand: Boolean = false,
    val feedbackMessage: String? = null,
    val lastSyncAtMs: Long = 0L,
    val dataSaverMode: Boolean = false,
    val livePaused: Boolean = false,
    val serverLatencyMs: Long = 0L,
    val googleConfigChecking: Boolean = false,
    val googleConfigChecked: Boolean = false,
    val googleSignInReady: Boolean = false,
    val googleServerClientId: String = "",
    val googleConfigSource: String = "",
    val authErrorCode: String = "",
    val savedFramesSkipped: Int = 0,
    val lockEnabled: Boolean = false,
    val lockHasPin: Boolean = false,
    val lockBiometricEnabled: Boolean = false,
    val lockAutoOnBackground: Boolean = true,
    val isControllerLocked: Boolean = false,
    val lockError: String? = null,
    val lockFailedAttempts: Int = 0,
    val lockCooldownUntilMs: Long = 0L,
    val loginOtpCode: String = "",
    val loginOtpExpiresAtMs: Long = 0L,
    val isCreatingOtp: Boolean = false
)
