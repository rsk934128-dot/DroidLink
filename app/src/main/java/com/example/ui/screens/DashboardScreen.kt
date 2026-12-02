package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.camera.core.CameraSelector
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CallMode
import com.example.data.prefs.AppSettings
import com.example.service.LiveSessionState
import com.example.service.ServiceStateBus
import com.example.ui.LocalizedText
import com.example.ui.PermissionSnapshot

@Composable
fun DashboardScreen(
    strings: LocalizedText,
    liveState: LiveSessionState,
    settings: AppSettings,
    permissions: PermissionSnapshot,
    onTogglePortal: () -> Unit,
    onToggleAlwaysOn: (Boolean) -> Unit,
    onRequestAllPermissions: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onStartRecording: (CallMode) -> Unit,
    onStopRecording: () -> Unit,
    onToggleAutoRecord: (Boolean) -> Unit,
    onToggleAutoUpload: (Boolean) -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleTorch: () -> Unit,
    onToggleScreenMonitor: () -> Unit,
    onToggleRemoteMic: () -> Unit,
    onToggleRemoteMicMute: () -> Unit,
    onToggleRemoteMicSpeaker: () -> Unit,
    onStopAllSessions: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val anyActive = liveState.isPortalRunning ||
        liveState.isCallRecording ||
        liveState.isCameraStreaming ||
        liveState.isScreenMonitoring ||
        liveState.isMicExchangeActive

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Banner Card
            item {
                HeroStatusCard(
                    strings = strings,
                    liveState = liveState
                )
            }

            // Always-On Mobile Host & QR Pairing Card
            item {
                val allPermsReady = permissions.camera &&
                    permissions.microphone &&
                    permissions.phoneState &&
                    permissions.notifications &&
                    permissions.accessibility

                ConsoleCard(
                    isActive = settings.keepAlwaysOn && liveState.isPortalRunning,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.alwaysOnHostLabel,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = strings.alwaysOnHostDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.keepAlwaysOn,
                            onCheckedChange = onToggleAlwaysOn,
                            modifier = Modifier.testTag("always_on_host_switch")
                        )
                    }

                    if (settings.pairedAccountEmail.isNotBlank() || settings.vercelRelayUrl.isNotBlank() || settings.deviceId.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (settings.deviceName.isNotBlank() || settings.deviceId.isNotBlank()) {
                                    Text(
                                        text = "${settings.deviceName} (${settings.deviceId.ifBlank { "auto" }})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                if (settings.pairedAccountEmail.isNotBlank()) {
                                    Text(
                                        text = "${strings.pairedAccountLabel}: ${settings.pairedAccountEmail}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                if (settings.vercelRelayUrl.isNotBlank()) {
                                    Text(
                                        text = "Vercel: ${settings.vercelRelayUrl} • ${if (liveState.vercelConnected) "LIVE" else "SYNCING"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Text(
                                    text = strings.multiDeviceReadyHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onOpenQrScanner,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dashboard_scan_qr_button")
                    ) {
                        Text(strings.scanQrBtn)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!allPermsReady) {
                            FilledTonalButton(
                                onClick = onRequestAllPermissions,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dashboard_grant_permissions_button")
                            ) {
                                Text(strings.grantPermission)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_battery_settings_button")
                        ) {
                            Text(strings.batterySettingsLabel, maxLines = 1)
                        }
                    }
                }
            }

            // Emergency Stop All Button
            item {
                AnimatedVisibility(visible = anyActive) {
                    Button(
                        onClick = onStopAllSessions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stop_all_sessions_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = strings.stopAllSessions
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.stopAllSessions, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 1. Web Portal Bridge Card
            item {
                ConsoleCard(
                    isActive = liveState.isPortalRunning,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    val webrtcPortalStatus = buildString {
                        append(liveState.portalUrl ?: strings.webPortalStopped)
                        if (liveState.webrtcControlConnected) {
                            append(" • WebRTC Control")
                            liveState.webrtcRttMs?.let { append(" (${it}ms)") }
                        }
                    }
                    CardSectionHeader(
                        icon = Icons.Filled.Language,
                        title = strings.webPortalTitle,
                        subtitle = webrtcPortalStatus,
                        isActive = liveState.isPortalRunning,
                        activeLabel = if (liveState.webrtcControlConnected) "WEBRTC" else "LIVE",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    if (liveState.isPortalRunning && liveState.portalUrl != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = liveState.portalUrl,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = "${strings.pairingPin}: ${settings.pairingPin}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("DroidLink URL", liveState.portalUrl))
                                        onCopiedMessage("URL copied: ${liveState.portalUrl}")
                                    },
                                    modifier = Modifier.testTag("copy_portal_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = strings.copyUrl,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.copyUrl)
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onTogglePortal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("toggle_web_portal_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (liveState.isPortalRunning)
                                MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondary,
                            contentColor = if (liveState.isPortalRunning)
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(
                            imageVector = if (liveState.isPortalRunning) Icons.Filled.Stop else Icons.Filled.Cast,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (liveState.isPortalRunning) strings.stopPortal else strings.startPortal)
                    }
                }
            }

            // 2. Call Recording & Website Sync Card
            item {
                ConsoleCard(
                    isActive = liveState.isCallRecording,
                    accentColor = MaterialTheme.colorScheme.error
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Call,
                        title = strings.callRecorderTitle,
                        subtitle = if (liveState.isCallRecording) {
                            "${liveState.activeRecordingTitle ?: "Recording"} • ${formatDuration(liveState.recordingElapsedMs)}"
                        } else {
                            strings.callRecorderDesc
                        },
                        isActive = liveState.isCallRecording,
                        activeLabel = formatDuration(liveState.recordingElapsedMs),
                        inactiveLabel = "READY",
                        accentColor = MaterialTheme.colorScheme.error
                    )

                    if (liveState.isCallRecording) {
                        Button(
                            onClick = onStopRecording,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("stop_recording_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = strings.stopRecording)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.stopRecording)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onStartRecording(CallMode.OFFLINE_GSM) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_offline_call_rec_button")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.startOfflineCallRec, maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = { onStartRecording(CallMode.ONLINE_VOIP) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_online_call_rec_button")
                            ) {
                                Icon(Icons.Filled.PhoneInTalk, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.startOnlineCallRec, maxLines = 1)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.autoRecordGsm, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                strings.autoUploadDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoRecordPhoneCalls,
                            onCheckedChange = onToggleAutoRecord,
                            modifier = Modifier.testTag("auto_record_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (settings.websiteUploadUrl.isBlank()) {
                                "Website URL: Local Portal Only"
                            } else {
                                "Auto-Sync: ${settings.websiteUploadUrl}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.autoUploadAfterCall,
                            onCheckedChange = onToggleAutoUpload,
                            modifier = Modifier.testTag("auto_upload_switch")
                        )
                    }
                }
            }

            // 3. Remote Camera Access Card
            item {
                ConsoleCard(
                    isActive = liveState.isCameraStreaming,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Videocam,
                        title = strings.remoteCameraTitle,
                        subtitle = strings.remoteCameraDesc,
                        isActive = liveState.isCameraStreaming,
                        activeLabel = if (liveState.cameraLensFacing == CameraSelector.LENS_FACING_FRONT) "FRONT" else "BACK",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    AnimatedVisibility(visible = liveState.isCameraStreaming) {
                        LiveJpegPreviewBox(
                            isActive = liveState.isCameraStreaming,
                            frameProvider = { ServiceStateBus.latestCameraFrame },
                            emptyIcon = Icons.Filled.Videocam,
                            emptyLabel = strings.liveCameraPreview
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onToggleCamera,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_remote_camera_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveState.isCameraStreaming)
                                    MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.primary,
                                contentColor = if (liveState.isCameraStreaming)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(if (liveState.isCameraStreaming) strings.stopCamera else strings.startCamera)
                        }
                        if (liveState.isCameraStreaming) {
                            FilledTonalButton(
                                onClick = onSwitchCamera,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("switch_camera_lens_button")
                            ) {
                                Icon(Icons.Filled.Cameraswitch, contentDescription = strings.switchLens)
                            }
                            FilledTonalButton(
                                onClick = onToggleTorch,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("toggle_camera_torch_button")
                            ) {
                                Icon(
                                    Icons.Filled.FlashlightOn,
                                    contentDescription = strings.toggleFlash,
                                    tint = if (liveState.isTorchEnabled) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 3b. Remote Microphone Exchange Card
            item {
                ConsoleCard(
                    isActive = liveState.isMicExchangeActive,
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    val micSubtitle = when {
                        liveState.webrtcMicConnected -> "Two-way WebRTC audio active • ${if (liveState.isMicMuted) "Mic Muted" else "Mic Live"} • ${if (liveState.isSpeakerphoneOn) "Speaker On" else "Earpiece"}"
                        liveState.isMicExchangeActive -> "Ready for WebRTC two-way audio on LAN & Vercel"
                        else -> strings.remoteMicDesc
                    }
                    CardSectionHeader(
                        icon = Icons.Filled.GraphicEq,
                        title = strings.remoteMicTitle,
                        subtitle = micSubtitle,
                        isActive = liveState.isMicExchangeActive,
                        activeLabel = if (liveState.webrtcMicConnected) "WEBRTC" else "MIC LIVE",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onToggleRemoteMic,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_remote_mic_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveState.isMicExchangeActive)
                                    MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.tertiary,
                                contentColor = if (liveState.isMicExchangeActive)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onTertiary
                            )
                        ) {
                            Icon(
                                imageVector = if (liveState.isMicExchangeActive) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (liveState.isMicExchangeActive) strings.stopMicExchange else strings.startMicExchange,
                                maxLines = 1
                            )
                        }

                        if (liveState.isMicExchangeActive) {
                            FilledTonalButton(
                                onClick = onToggleRemoteMicMute,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("toggle_remote_mic_mute_button")
                            ) {
                                Icon(
                                    imageVector = if (liveState.isMicMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                    contentDescription = if (liveState.isMicMuted) strings.unmuteMicLabel else strings.muteMicLabel,
                                    tint = if (liveState.isMicMuted) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary
                                )
                            }
                            FilledTonalButton(
                                onClick = onToggleRemoteMicSpeaker,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("toggle_remote_mic_speaker_button")
                            ) {
                                Icon(
                                    imageVector = if (liveState.isSpeakerphoneOn) Icons.AutoMirrored.Filled.VolumeUp
                                    else Icons.AutoMirrored.Filled.VolumeOff,
                                    contentDescription = if (liveState.isSpeakerphoneOn) strings.speakerOnLabel else strings.speakerOffLabel,
                                    tint = if (liveState.isSpeakerphoneOn) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 4. Screen Monitor & Remote Screen Control Card
            item {
                ConsoleCard(
                    isActive = liveState.isScreenMonitoring || permissions.accessibility,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.ScreenShare,
                        title = strings.screenMonitorTitle,
                        subtitle = if (liveState.isScreenMonitoring) {
                            "${liveState.screenWidth}x${liveState.screenHeight} • ${strings.screenMonitorDesc}"
                        } else {
                            strings.screenMonitorDesc
                        },
                        isActive = liveState.isScreenMonitoring,
                        activeLabel = "SHARING",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    Button(
                        onClick = onToggleScreenMonitor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("toggle_screen_monitor_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (liveState.isScreenMonitoring)
                                MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondary,
                            contentColor = if (liveState.isScreenMonitoring)
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(
                            imageVector = if (liveState.isScreenMonitoring) Icons.Filled.Stop else Icons.Filled.ScreenShare,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (liveState.isScreenMonitoring) strings.stopScreenMonitor else strings.startScreenMonitor)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.TouchApp,
                                        contentDescription = strings.remoteControlTitle,
                                        tint = if (permissions.accessibility) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.tertiary
                                    )
                                    Column {
                                        Text(
                                            text = strings.remoteControlTitle,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = if (permissions.accessibility) strings.remoteControlReady
                                            else strings.remoteControlNeedsSetup,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                StatusPill(
                                    text = if (permissions.accessibility) "READY" else "SETUP",
                                    active = permissions.accessibility
                                )
                            }

                            if (!permissions.accessibility) {
                                OutlinedButton(
                                    onClick = {
                                        context.startActivity(
                                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("open_accessibility_settings_button")
                                ) {
                                    Text(strings.openAccessibilitySettings)
                                }
                            } else if (liveState.lastWebEvent != null) {
                                Text(
                                    text = "Last Web Command (#${liveState.remoteControlCommandCount}): ${liveState.lastWebEvent}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    strings: LocalizedText,
    liveState: LiveSessionState
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(156.dp)
            .clip(RoundedCornerShape(22.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_console_hero),
            contentDescription = strings.appTitle,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x660B101B),
                            Color(0xE60B101B)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = if (liveState.isOnline) strings.onlineBadge else strings.offlineBadge,
                    active = liveState.isOnline,
                    accentColor = if (liveState.isOnline) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary
                )
                val webrtcAny = liveState.webrtcControlConnected ||
                    liveState.webrtcScreenConnected ||
                    liveState.webrtcCameraConnected ||
                    liveState.webrtcMicConnected
                StatusPill(
                    text = when {
                        liveState.vercelConnected && webrtcAny -> "VERCEL + WEBRTC"
                        liveState.vercelConnected -> strings.vercelLiveBadge
                        webrtcAny && liveState.webrtcRttMs != null -> "WEBRTC • ${liveState.webrtcRttMs}ms"
                        webrtcAny -> "WEBRTC LIVE"
                        liveState.isPortalRunning -> "WEB READY"
                        else -> "WEB STANDBY"
                    },
                    active = liveState.isPortalRunning || webrtcAny || liveState.vercelConnected,
                    accentColor = if (webrtcAny || liveState.vercelConnected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Text(
                    text = strings.heroSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFCBD5E1),
                    maxLines = 2
                )
            }
        }
    }
}
