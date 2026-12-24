package com.example.ui.screens.controller

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.DirectCommandRecord
import com.example.data.remote.DirectLiveFrameRecord
import com.example.ui.DirectPairUiState
import kotlinx.coroutines.launch

enum class DirectProgram(
    val titleBn: String,
    val titleEn: String,
    val subtitleBn: String,
    val subtitleEn: String,
    val icon: ImageVector,
    val testTag: String
) {
    SCREEN("লাইভ স্ক্রিন", "Live Screen", "স্ক্রিন ও নেভিগেশন", "Share & remote nav", Icons.Filled.ScreenShare, "direct_prog_screen"),
    CAMERA("ক্যামেরা", "Camera", "ফ্রন্ট/ব্যাক ও ফ্ল্যাশ", "Lens & flashlight", Icons.Filled.Videocam, "direct_prog_camera"),
    MIC("মাইক ও অডিও", "Remote Mic", "লাইভ অডিও শুনুন", "Live listen & mute", Icons.Filled.Mic, "direct_prog_mic"),
    ALERTS("অ্যালার্ট ফিড", "Live Alerts", "SIM, জিও ও ব্যাটারি", "SIM, geo & battery", Icons.Filled.NotificationsActive, "direct_prog_alerts"),
    TOOLS("সিস্টেম টুলস", "System Tools", "ভলিউম, আলো ও অ্যাপ", "Vol, light & apps", Icons.Filled.Tune, "direct_prog_tools"),
    FILES("ফাইল ব্রাউজার", "File Browser", "ফোল্ডার ও ডাউনলোড", "Browse & download", Icons.Filled.FolderOpen, "direct_prog_files"),
    RECORDINGS("কল রেকর্ডিং", "Recordings", "তালিকা ও প্লেব্যাক", "List & audio play", Icons.Filled.GraphicEq, "direct_prog_recordings"),
    MACROS("ম্যাক্রো বাটন", "Macros", "১-ট্যাপ অটো কমান্ড", "1-tap automations", Icons.Filled.Bolt, "direct_prog_macros"),
    SECURITY("অ্যালার্ম ও লক", "Security & Alarm", "সাইরেন, লক ও স্টপ", "Siren, lock & panic", Icons.Filled.Security, "direct_prog_security"),
    EMI("EMI কিয়স্ক", "EMI Kiosk", "লক ও পেমেন্ট আনলক", "Lock & paid unlock", Icons.Filled.Lock, "direct_prog_emi"),
    LOCATION("লোকেশন ও IP", "Location & IP", "GPS ও ম্যাপ ভিউ", "Live GPS & network", Icons.Filled.LocationOn, "direct_prog_location"),
    DEVICE("ডিভাইস তথ্য", "Device Info", "ব্যাটারি ও স্ট্যাটাস", "Battery & health", Icons.Filled.PhoneAndroid, "direct_prog_device"),
    TERMINAL("টার্মিনাল", "Terminal", "কাস্টম কমান্ড চালান", "Run allowlisted cmds", Icons.Filled.Terminal, "direct_prog_terminal"),
    LOGS("অ্যাক্টিভিটি লগ", "Activity Logs", "সব কমান্ড রেজাল্ট", "Live command history", Icons.Filled.History, "direct_prog_logs")
}

@Composable
fun DirectProgramFullScreen(
    program: DirectProgram,
    state: DirectPairUiState,
    useBengali: Boolean,
    onDismiss: () -> Unit,
    onSendCommand: (type: String, commandText: String) -> Unit,
    onToggleLivePaused: () -> Unit = {},
    onToggleEcoQuality: () -> Unit = {},
    onSetStreamMode: (String) -> Unit = {},
    onReconnect: () -> Unit = {},
    onRequestSnapshot: (isScreen: Boolean) -> Unit = {},
    onTapNormalized: (Float, Float) -> Unit = { _, _ -> },
    onSwipeNormalized: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    onToggleMicListening: () -> Unit = {},
    onSelectFileFolder: (treeUri: String, docId: String) -> Unit = { _, _ -> },
    onDownloadFile: (treeUri: String, docId: String, fileName: String, onDone: (Result<String>) -> Unit) -> Unit = { _, _, _, cb ->
        cb(Result.failure(IllegalStateException("LAN_REQUIRED")))
    },
    onBuildRecordingUrl: (String) -> String? = { null }
) {
    val dev = state.activeDevice
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Full-screen Top Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("direct_fullscreen_back")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = if (useBengali) "ফিরে যান" else "Back"
                            )
                        }
                        Icon(
                            imageVector = program.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (useBengali) program.titleBn else program.titleEn,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = dev?.deviceName?.ifBlank { dev.deviceModel }
                                    ?: if (useBengali) "সিলেক্টেড হোস্ট" else "Selected Host",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val online = dev?.online == true
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (online) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = if (online) (if (useBengali) "অনলাইন" else "ONLINE")
                                else (if (useBengali) "অপেক্ষমান" else "WAIT"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (online) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Spacious full-screen body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    when (program) {
                        DirectProgram.SCREEN -> ScreenProgramBody(
                            dev = dev,
                            frame = state.screenFrame,
                            frameBytes = state.screenFrameBytes,
                            paused = state.livePaused,
                            ecoQuality = state.ecoQuality,
                            lanConnected = state.lanConnected,
                            streamMode = state.streamMode,
                            connectionTransport = state.connectionTransport,
                            lastCommandChannel = state.lastCommandChannel,
                            connectionLatencyMs = state.connectionLatencyMs,
                            isReconnecting = state.isReconnecting,
                            logs = state.commandLogs,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand,
                            onToggleLivePaused = onToggleLivePaused,
                            onToggleEcoQuality = onToggleEcoQuality,
                            onSetStreamMode = onSetStreamMode,
                            onReconnect = onReconnect,
                            onRefreshSnapshot = { onRequestSnapshot(true) },
                            onTapNormalized = onTapNormalized,
                            onSwipeNormalized = onSwipeNormalized
                        )
                        DirectProgram.CAMERA -> CameraProgramBody(
                            dev = dev,
                            frame = state.cameraFrame,
                            frameBytes = state.cameraFrameBytes,
                            paused = state.livePaused,
                            ecoQuality = state.ecoQuality,
                            lanConnected = state.lanConnected,
                            streamMode = state.streamMode,
                            connectionTransport = state.connectionTransport,
                            lastCommandChannel = state.lastCommandChannel,
                            connectionLatencyMs = state.connectionLatencyMs,
                            isReconnecting = state.isReconnecting,
                            logs = state.commandLogs,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand,
                            onToggleLivePaused = onToggleLivePaused,
                            onToggleEcoQuality = onToggleEcoQuality,
                            onSetStreamMode = onSetStreamMode,
                            onReconnect = onReconnect,
                            onRefreshSnapshot = { onRequestSnapshot(false) }
                        )
                        DirectProgram.MIC -> MicProgramBody(
                            dev = dev,
                            micListening = state.micListening,
                            rmsLevel = state.micRmsLevel,
                            logs = state.commandLogs,
                            useBengali = useBengali,
                            onToggleMicListening = onToggleMicListening,
                            onSendCommand = onSendCommand
                        )
                        DirectProgram.ALERTS -> AlertsProgramBody(
                            alerts = state.alerts,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand
                        )
                        DirectProgram.TOOLS -> ToolsProgramBody(
                            volume = state.volumeSnapshot,
                            apps = state.installedApps,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand
                        )
                        DirectProgram.FILES -> FilesProgramBody(
                            roots = state.fileRoots,
                            items = state.fileItems,
                            currentTreeUri = state.currentFileTreeUri,
                            lanConnected = state.lanConnected,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand,
                            onSelectFolder = onSelectFileFolder,
                            onDownloadFile = onDownloadFile
                        )
                        DirectProgram.RECORDINGS -> RecordingsProgramBody(
                            recordings = state.recordings,
                            lanConnected = state.lanConnected,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand,
                            onBuildRecordingUrl = onBuildRecordingUrl,
                            connectionTransport = state.connectionTransport,
                            isViewingOwnAccount = state.isViewingOwnAccount
                        )
                        DirectProgram.MACROS -> MacrosProgramBody(
                            macros = state.macros,
                            logs = state.commandLogs,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand
                        )
                        DirectProgram.SECURITY -> SecurityProgramBody(dev, state.commandLogs, useBengali, onSendCommand)
                        DirectProgram.EMI -> EmiProgramBody(
                            emi = state.emiSnapshot,
                            deviceLocked = dev?.emiLocked == true,
                            useBengali = useBengali,
                            onSendCommand = onSendCommand
                        )
                        DirectProgram.LOCATION -> LocationProgramBody(dev, state.commandLogs, useBengali, onSendCommand)
                        DirectProgram.DEVICE -> DeviceProgramBody(dev, state.commandLogs, useBengali, onSendCommand)
                        DirectProgram.TERMINAL -> TerminalProgramBody(state.commandLogs, state.isSendingCommand, useBengali, onSendCommand)
                        DirectProgram.LOGS -> LogsProgramBody(state.commandLogs, useBengali)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramHeroCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    badge: String
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun ScreenProgramBody(
    dev: CloudDeviceRecord?,
    frame: DirectLiveFrameRecord?,
    frameBytes: ByteArray?,
    paused: Boolean,
    ecoQuality: Boolean,
    lanConnected: Boolean,
    streamMode: String,
    connectionTransport: String,
    lastCommandChannel: String,
    connectionLatencyMs: Long?,
    isReconnecting: Boolean,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit,
    onToggleLivePaused: () -> Unit,
    onToggleEcoQuality: () -> Unit,
    onSetStreamMode: (String) -> Unit,
    onReconnect: () -> Unit,
    onRefreshSnapshot: () -> Unit,
    onTapNormalized: (Float, Float) -> Unit,
    onSwipeNormalized: (Float, Float, Float, Float) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = dev?.screenMonitoring == true
    var showMediaFullscreen by remember { mutableStateOf(false) }

    fun savePng(bytes: ByteArray) {
        scope.launch {
            saveScreenFrameToGallery(context, bytes, prefix = "droidlink-screen")
                .onSuccess { (w, h, location) ->
                    Toast.makeText(
                        context,
                        if (useBengali) "সেভ হয়েছে ($w×$h): $location" else "Saved ($w×$h): $location",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .onFailure {
                    Toast.makeText(
                        context,
                        if (useBengali) "সেভ করতে সমস্যা হয়েছে" else "Failed to save screenshot",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }

    if (showMediaFullscreen) {
        DirectFullscreenMediaDialog(
            isScreen = true,
            deviceName = dev?.deviceName?.ifBlank { dev.deviceModel }.orEmpty(),
            frame = frame,
            frameBytes = frameBytes,
            streamActive = active,
            paused = paused,
            useBengali = useBengali,
            onDismiss = { showMediaFullscreen = false },
            onSendCommand = onSendCommand,
            onRefreshSnapshot = onRefreshSnapshot,
            onSavePng = ::savePng,
            onTogglePaused = onToggleLivePaused,
            onTapNormalized = onTapNormalized,
            onSwipeNormalized = onSwipeNormalized
        )
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            DirectLiveViewportCard(
                isScreen = true,
                frame = frame,
                frameBytes = frameBytes,
                streamActive = active,
                paused = paused,
                ecoQuality = ecoQuality,
                useBengali = useBengali,
                onRefreshSnapshot = onRefreshSnapshot,
                onSavePng = ::savePng,
                onTogglePaused = onToggleLivePaused,
                onToggleEcoQuality = onToggleEcoQuality,
                onOpenFullscreen = { showMediaFullscreen = true },
                onTapNormalized = onTapNormalized,
                onSwipeNormalized = onSwipeNormalized,
                lanConnected = lanConnected,
                streamMode = streamMode,
                connectionTransport = connectionTransport,
                lastCommandChannel = lastCommandChannel,
                connectionLatencyMs = connectionLatencyMs,
                isReconnecting = isReconnecting,
                onSetStreamMode = onSetStreamMode,
                onReconnect = onReconnect,
                statusHint = dev?.lastEvent?.takeIf { it.isNotBlank() } ?: logs.firstOrNull {
                    it.type in setOf("screen_start", "screen_stop", "capture_screen")
                }?.result,
                onRetryStream = { onSendCommand("screen_start", "") }
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSendCommand("screen_start", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("direct_screen_start_btn")
                ) {
                    Icon(Icons.Filled.ScreenShare, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "স্ক্রিন চালু" else "Start Screen", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onSendCommand("screen_stop", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("direct_screen_stop_btn")
                ) {
                    Icon(Icons.Filled.StopCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "বন্ধ করুন" else "Stop Screen")
                }
            }
        }
        item {
            Text(
                text = if (useBengali) "রিমোট নেভিগেশন কন্ট্রোল" else "Remote Navigation Controls",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = { onSendCommand("back", "") }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "ব্যাক" else "Back")
                }
                FilledTonalButton(onClick = { onSendCommand("home", "") }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.Home, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "হোম" else "Home")
                }
                FilledTonalButton(onClick = { onSendCommand("recents", "") }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.ViewCarousel, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "রিসেন্ট" else "Recents")
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = { onSendCommand("wake", "") }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.PowerSettingsNew, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "স্ক্রিন অন" else "Wake")
                }
                FilledTonalButton(onClick = { onSendCommand("admin_lock", "") }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.Lock, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "স্ক্রিন লক" else "Lock")
                }
            }
        }
        item {
            RecentOutputSection(
                logs.filter {
                    it.type in setOf("screen_start", "screen_stop", "capture_screen", "tap", "swipe", "home", "back", "recents", "wake", "admin_lock")
                }.take(5),
                useBengali
            )
        }
    }
}

@Composable
private fun CameraProgramBody(
    dev: CloudDeviceRecord?,
    frame: DirectLiveFrameRecord?,
    frameBytes: ByteArray?,
    paused: Boolean,
    ecoQuality: Boolean,
    lanConnected: Boolean,
    streamMode: String,
    connectionTransport: String,
    lastCommandChannel: String,
    connectionLatencyMs: Long?,
    isReconnecting: Boolean,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit,
    onToggleLivePaused: () -> Unit,
    onToggleEcoQuality: () -> Unit,
    onSetStreamMode: (String) -> Unit,
    onReconnect: () -> Unit,
    onRefreshSnapshot: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = dev?.cameraStreaming == true
    var showMediaFullscreen by remember { mutableStateOf(false) }

    fun savePng(bytes: ByteArray) {
        scope.launch {
            saveScreenFrameToGallery(context, bytes, prefix = "droidlink-camera")
                .onSuccess { (w, h, location) ->
                    Toast.makeText(
                        context,
                        if (useBengali) "ফটো সেভ হয়েছে ($w×$h): $location" else "Photo saved ($w×$h): $location",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .onFailure {
                    Toast.makeText(
                        context,
                        if (useBengali) "ফটো সেভ ব্যর্থ হয়েছে" else "Failed to save photo",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }

    if (showMediaFullscreen) {
        DirectFullscreenMediaDialog(
            isScreen = false,
            deviceName = dev?.deviceName?.ifBlank { dev.deviceModel }.orEmpty(),
            frame = frame,
            frameBytes = frameBytes,
            streamActive = active,
            paused = paused,
            useBengali = useBengali,
            onDismiss = { showMediaFullscreen = false },
            onSendCommand = onSendCommand,
            onRefreshSnapshot = onRefreshSnapshot,
            onSavePng = ::savePng,
            onTogglePaused = onToggleLivePaused,
            onTapNormalized = { _, _ -> },
            onSwipeNormalized = { _, _, _, _ -> }
        )
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            DirectLiveViewportCard(
                isScreen = false,
                frame = frame,
                frameBytes = frameBytes,
                streamActive = active,
                paused = paused,
                ecoQuality = ecoQuality,
                useBengali = useBengali,
                onRefreshSnapshot = onRefreshSnapshot,
                onSavePng = ::savePng,
                onTogglePaused = onToggleLivePaused,
                onToggleEcoQuality = onToggleEcoQuality,
                onOpenFullscreen = { showMediaFullscreen = true },
                lanConnected = lanConnected,
                streamMode = streamMode,
                connectionTransport = connectionTransport,
                lastCommandChannel = lastCommandChannel,
                connectionLatencyMs = connectionLatencyMs,
                isReconnecting = isReconnecting,
                onSetStreamMode = onSetStreamMode,
                onReconnect = onReconnect,
                statusHint = dev?.lastEvent?.takeIf { it.isNotBlank() } ?: logs.firstOrNull {
                    it.type in setOf("camera_start", "camera_stop", "capture_camera", "camera_switch")
                }?.result,
                onRetryStream = { onSendCommand("camera_start", "") }
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSendCommand("camera_start", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("direct_camera_start_btn")
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "ক্যামেরা চালু" else "Start Camera", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onSendCommand("camera_stop", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("direct_camera_stop_btn")
                ) {
                    Icon(Icons.Filled.VideocamOff, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "বন্ধ করুন" else "Stop Camera")
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = { onSendCommand("camera_switch", "") }, modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                    Icon(Icons.Filled.Cameraswitch, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "ক্যামেরা ফ্লিপ" else "Flip Lens")
                }
                FilledTonalButton(onClick = { onSendCommand("camera_torch", "") }, modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                    Icon(Icons.Filled.FlashlightOn, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (useBengali) "ফ্ল্যাশলাইট" else "Flashlight")
                }
            }
        }
        item { RecentOutputSection(logs.filter { it.type.startsWith("camera_") || it.type == "capture_camera" }.take(5), useBengali) }
    }
}

@Composable
private fun MicProgramBody(
    dev: CloudDeviceRecord?,
    micListening: Boolean,
    rmsLevel: Int,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onToggleMicListening: () -> Unit,
    onSendCommand: (String, String) -> Unit
) {
    val active = dev?.micActive == true
    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
        item {
            ProgramHeroCard(
                icon = Icons.Filled.Mic,
                title = if (useBengali) "রিমোট মাইক ও লাইভ অডিও" else "Remote Mic & Live Audio",
                subtitle = if (useBengali) "হোস্ট ফোনের মাইক্রোফোন চালু করে সরাসরি শুনুন"
                else "Start host mic capture and listen live right here",
                active = active,
                badge = if (active && micListening) (if (useBengali) "শুনছে" else "LISTEN")
                else if (active) (if (useBengali) "চালু" else "LIVE")
                else (if (useBengali) "বন্ধ" else "OFF")
            )
        }
        item {
            DirectMicWaveformCard(
                active = active,
                useBengali = useBengali,
                rmsLevel = rmsLevel,
                micListening = micListening
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSendCommand("mic_start", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("direct_mic_start_btn")
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "মাইক চালু" else "Start Mic", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onSendCommand("mic_stop", "") },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("direct_mic_stop_btn")
                ) {
                    Icon(Icons.Filled.MicOff, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "মাইক বন্ধ" else "Stop Mic")
                }
            }
        }
        item {
            FilledTonalButton(
                onClick = onToggleMicListening,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("direct_mic_listen_toggle_btn")
            ) {
                Icon(
                    imageVector = if (micListening) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = null,
                    tint = if (micListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (micListening) {
                        if (useBengali) "লাইভ শোনা বন্ধ করুন (মিউট)" else "Mute Live Listening"
                    } else {
                        if (useBengali) "লাইভ অডিও শুনুন (Listen)" else "Listen Live Audio"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
        item {
            OutlinedButton(
                onClick = { onSendCommand("admin_stop_all", "") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) {
                Icon(Icons.Filled.StopCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (useBengali) "সব মিডিয়া সেশন বন্ধ করুন" else "Stop All Active Sessions")
            }
        }
        item { RecentOutputSection(logs.filter { it.type.startsWith("mic_") || it.type == "admin_stop_all" }.take(5), useBengali) }
    }
}

@Composable
private fun SecurityProgramBody(
    dev: CloudDeviceRecord?,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    val sirenOn = dev?.sirenActive == true
    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
        item {
            ProgramHeroCard(
                icon = Icons.Filled.Security,
                title = if (useBengali) "অ্যালার্ম ও নিরাপত্তা কন্ট্রোল" else "Security & Anti-Theft",
                subtitle = if (useBengali) "জরুরি সাইরেন, স্ক্রিন লক ও সব সেশন বন্ধ"
                else "Emergency siren, instant lock & kill switch",
                active = sirenOn,
                badge = if (sirenOn) (if (useBengali) "সাইরেন চালু" else "SIREN ON") else (if (useBengali) "নিরাপদ" else "ARMED")
            )
        }
        item {
            Button(
                onClick = { onSendCommand("siren_on", "") },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
            ) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (useBengali) "অ্যালার্ম / সাইরেন চালু করুন (১২০ সে.)" else "Start Alarm Siren (120s)", fontWeight = FontWeight.Bold)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onSendCommand("siren_off", "") }, modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                    Icon(Icons.Filled.NotificationsOff, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "সাইরেন বন্ধ" else "Stop Siren")
                }
                FilledTonalButton(onClick = { onSendCommand("admin_lock", "") }, modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                    Icon(Icons.Filled.Lock, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "ফোন লক" else "Lock Phone")
                }
            }
        }
        item {
            FilledTonalButton(onClick = { onSendCommand("admin_stop_all", "") }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Icon(Icons.Filled.StopCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (useBengali) "সব রিমোট সেশন বন্ধ করুন" else "Stop All Remote Sessions")
            }
        }
        item { RecentOutputSection(logs.filter { it.type in setOf("siren_on", "siren_off", "admin_lock", "admin_stop_all") }.take(5), useBengali) }
    }
}

@Composable
private fun LocationProgramBody(
    dev: CloudDeviceRecord?,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    val context = LocalContext.current
    val lat = dev?.gpsLat
    val lon = dev?.gpsLon
    val hasGps = lat != null && lon != null

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
        item {
            ProgramHeroCard(
                icon = Icons.Filled.LocationOn,
                title = if (useBengali) "লাইভ লোকেশন ও নেটওয়ার্ক" else "Live Location & Network",
                subtitle = if (hasGps) "%.5f, %.5f".format(lat, lon)
                else (if (useBengali) "রিফ্রেশ চাপুন — GPS পাওয়া যাবে" else "Tap Refresh to fetch latest GPS"),
                active = hasGps,
                badge = if (hasGps) "GPS" else "WAIT"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow(if (useBengali) "অক্ষাংশ (Lat)" else "Latitude", lat?.let { "%.6f".format(it) } ?: "—")
                    InfoRow(if (useBengali) "দ্রাঘিমাংশ (Lon)" else "Longitude", lon?.let { "%.6f".format(it) } ?: "—")
                    InfoRow(if (useBengali) "লোকাল IP" else "Local IP", dev?.localIp?.ifBlank { "—" } ?: "—")
                }
            }
        }
        item {
            Button(
                onClick = { onSendCommand("refresh_location", "") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (useBengali) "লোকেশন ও IP রিফ্রেশ করুন" else "Refresh Location & IP", fontWeight = FontWeight.Bold)
            }
        }
        if (hasGps) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(dev?.deviceName ?: "Host")})")
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (useBengali) "ম্যাপে দেখুন" else "Open Map")
                    }
                    OutlinedButton(
                        onClick = {
                            val text = "$lat,$lon"
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("GPS", text))
                            Toast.makeText(context, if (useBengali) "কপি হয়েছে: $text" else "Copied: $text", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (useBengali) "কপি" else "Copy")
                    }
                }
            }
        }
        item { RecentOutputSection(logs.filter { it.type in setOf("refresh_location", "locate") }.take(5), useBengali) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceProgramBody(
    dev: CloudDeviceRecord?,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
        item {
            ProgramHeroCard(
                icon = Icons.Filled.BatteryChargingFull,
                title = dev?.deviceName?.ifBlank { dev.deviceModel } ?: "DroidLink Phone",
                subtitle = "${dev?.deviceModel ?: "—"} • ${dev?.androidVersion ?: "—"}",
                active = dev?.online == true,
                badge = "${dev?.batteryPercent ?: 0}%"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow(if (useBengali) "ব্যাটারি" else "Battery", "${dev?.batteryPercent ?: 0}%")
                    InfoRow(if (useBengali) "লোকাল IP" else "Local IP", dev?.localIp?.ifBlank { "—" } ?: "—")
                    InfoRow("Accessibility", if (dev?.accessibilityReady == true) "ON" else "OFF")
                    InfoRow("Shizuku", if (dev?.shizukuReady == true) "ACTIVE" else "OFF")
                    InfoRow(if (useBengali) "EMI লক" else "EMI Lock", if (dev?.emiLocked == true) "LOCKED" else "OFF")
                    InfoRow(if (useBengali) "সর্বশেষ ইভেন্ট" else "Last Event", dev?.lastEvent?.ifBlank { "—" } ?: "—")
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("status", "device", "battery", "network", "apps", "dpm", "boost").forEach { preset ->
                    AssistChip(
                        onClick = { onSendCommand("admin_run_cmd", preset) },
                        label = { Text(preset) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
        item { RecentOutputSection(logs.take(5), useBengali) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TerminalProgramBody(
    logs: List<DirectCommandRecord>,
    sending: Boolean,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var cmdInput by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("status", "battery", "network", "apps", "top", "dpm", "boost", "wake", "sleep", "help").forEach { preset ->
                AssistChip(
                    onClick = { onSendCommand("admin_run_cmd", preset) },
                    label = { Text(preset) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(logs.take(25), key = { it.id }) { cmd ->
                FullScreenLogRow(cmd)
            }
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = cmdInput,
                onValueChange = { cmdInput = it.take(240) },
                label = { Text(if (useBengali) "কমান্ড লিখুন (যেমন: brightness 70)" else "Type command (e.g. brightness 70)") },
                leadingIcon = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val clean = cmdInput.trim()
                    if (clean.isNotEmpty()) {
                        focusManager.clearFocus()
                        onSendCommand("admin_run_cmd", clean)
                        cmdInput = ""
                    }
                }),
                modifier = Modifier.weight(1f).testTag("direct_terminal_input")
            )
            Button(
                onClick = {
                    val clean = cmdInput.trim()
                    if (clean.isNotEmpty()) {
                        focusManager.clearFocus()
                        onSendCommand("admin_run_cmd", clean)
                        cmdInput = ""
                    }
                },
                enabled = !sending && cmdInput.isNotBlank(),
                modifier = Modifier.heightIn(min = 52.dp).testTag("direct_terminal_send")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (useBengali) "পাঠান" else "Send")
            }
        }
    }
}

@Composable
private fun LogsProgramBody(logs: List<DirectCommandRecord>, useBengali: Boolean) {
    if (logs.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (useBengali) "এখনো কোনো কমান্ড পাঠানো হয়নি" else "No commands sent yet",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(logs, key = { it.id }) { cmd -> FullScreenLogRow(cmd) }
        }
    }
}

@Composable
private fun RecentOutputSection(logs: List<DirectCommandRecord>, useBengali: Boolean) {
    if (logs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = if (useBengali) "সাম্প্রতিক রেজাল্ট" else "Recent Results",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        logs.forEach { cmd -> FullScreenLogRow(cmd) }
    }
}

@Composable
private fun FullScreenLogRow(cmd: DirectCommandRecord) {
    val badgeColor = when (cmd.status) {
        "DONE" -> MaterialTheme.colorScheme.primary
        "FAILED" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (!cmd.commandText.isNullOrBlank()) "${cmd.type}: ${cmd.commandText}" else cmd.type,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = cmd.status,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor
                )
            }
            if (!cmd.result.isNullOrBlank()) {
                Text(
                    text = cmd.result,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
