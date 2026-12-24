package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.service.LiveSessionState
import com.example.service.ServiceStateBus
import com.example.ui.LocalizedText

@Composable
fun PortalScreen(
    strings: LocalizedText,
    liveState: LiveSessionState,
    settings: AppSettings,
    onTogglePortal: () -> Unit,
    onRegeneratePin: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onToggleRemoteControl: (Boolean) -> Unit = {},
    onSetPairedPermission: (String, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val displayUrl = liveState.portalUrl
        ?: "http://${liveState.localIpAddress}:${settings.portalPort}"
    val qrPayload = remember(displayUrl, settings.pairedAccountEmail, settings.pairingPin) {
        "droidlink://pair?url=${android.net.Uri.encode(displayUrl)}" +
            "&email=${android.net.Uri.encode(settings.pairedAccountEmail)}" +
            "&code=${android.net.Uri.encode(settings.pairingPin)}"
    }
    val qrBitmap = remember(qrPayload) {
        com.example.web.QrCodeGenerator.toBitmap(qrPayload, 360)?.let { bmp ->
            bmp.asImageBitmap()
        }
    }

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
            item {
                ConsoleCard(
                    isActive = liveState.isPortalRunning,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Language,
                        title = strings.portalInstructionsTitle,
                        subtitle = strings.portalInstructionsBody,
                        isActive = liveState.isPortalRunning,
                        activeLabel = "LIVE",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = displayUrl,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "${strings.pairingPin}: ${settings.pairingPin}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (settings.deviceName.isNotBlank() || settings.deviceId.isNotBlank()) {
                                Text(
                                    text = "${strings.deviceIdLabel}: ${settings.deviceName} (${settings.deviceId.ifBlank { "auto" }})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (settings.pairedAccountEmail.isNotBlank()) {
                                Text(
                                    text = "${strings.pairedAccountLabel}: ${settings.pairedAccountEmail}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (settings.vercelRelayUrl.isNotBlank() || !liveState.vercelStatusMessage.isNullOrBlank()) {
                                val relayStatus = liveState.vercelStatusMessage
                                    ?: if (liveState.vercelConnected) "CONNECTED" else "CONNECTING..."
                                Text(
                                    text = if (settings.vercelRelayUrl.isNotBlank()) {
                                        "Vercel Cloud: ${settings.vercelRelayUrl} ($relayStatus)"
                                    } else {
                                        "Vercel Cloud: $relayStatus"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (liveState.vercelConnected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (settings.vercelRelayUrl.isBlank()) {
                                Text(
                                    text = strings.portalWifiVsCloudHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("portal_wifi_vs_cloud_hint")
                                )
                            }
                            if (qrBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier
                                        .align(Alignment.CenterHorizontally)
                                        .padding(vertical = 6.dp)
                                ) {
                                    androidx.compose.foundation.Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "DroidLink QR Code",
                                        modifier = Modifier
                                            .size(150.dp)
                                            .padding(8.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("DroidLink URL", displayUrl))
                                        onCopiedMessage("Copied $displayUrl")
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("portal_copy_url_button")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.copyUrl)
                                }
                                FilledTonalButton(
                                    onClick = onRegeneratePin,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("portal_regen_pin_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("New PIN")
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onOpenQrScanner,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("portal_scan_qr_button")
                    ) {
                        Text(strings.scanQrBtn)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onTogglePortal,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("portal_screen_toggle_button")
                        ) {
                            Text(if (liveState.isPortalRunning) strings.stopPortal else strings.startPortal)
                        }
                        if (liveState.isPortalRunning) {
                            FilledTonalButton(
                                onClick = {
                                    val localUrl = "http://127.0.0.1:${settings.portalPort}"
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse(localUrl)
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("portal_open_browser_button")
                            ) {
                                Text(strings.openWebsiteLabel)
                            }
                        }
                    }
                }
            }

            val hasActiveMediaNow = liveState.isCameraStreaming ||
                liveState.isMicExchangeActive ||
                liveState.isScreenMonitoring
            if (hasActiveMediaNow) {
                item(key = "active_media_stop_banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("portal_active_media_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = "Active camera or microphone session",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                val activeLabels = buildList {
                                    if (liveState.isCameraStreaming) add(if (settings.useBengaliUi) "ক্যামেরা" else "Camera")
                                    if (liveState.isMicExchangeActive) add(if (settings.useBengaliUi) "মাইক্রোফোন" else "Mic")
                                    if (liveState.isScreenMonitoring) add(if (settings.useBengaliUi) "স্ক্রিন" else "Screen")
                                }.joinToString(" • ")
                                Text(
                                    text = if (settings.useBengaliUi) {
                                        "সেশন চালু আছে: $activeLabels"
                                    } else {
                                        "Active now: $activeLabels"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = if (settings.useBengaliUi) {
                                        "ভিউয়ার বন্ধ হলে অটো-বন্ধ হবে, অথবা এখনই বন্ধ করুন।"
                                    } else {
                                        "Auto-stops when viewer leaves, or tap to stop right now."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                )
                            }
                            Button(
                                onClick = {
                                    com.example.service.RemoteSessionWatchdog.stopAllRemoteMedia(
                                        context,
                                        "Camera, mic & screen stopped by owner"
                                    )
                                    onCopiedMessage(
                                        if (settings.useBengaliUi) "ক্যামেরা, মাইক ও স্ক্রিন বন্ধ করা হয়েছে।"
                                        else "Camera, mic & screen stopped."
                                    )
                                },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("portal_stop_all_media_button")
                            ) {
                                Text(if (settings.useBengaliUi) "বন্ধ করুন" else "Stop All")
                            }
                        }
                    }
                }
            }

            item {
                ConnectionDiagnosticsCard(
                    liveState = liveState,
                    settings = settings,
                    onCopiedMessage = onCopiedMessage
                )
            }

            item {
                HostSecurityCard(
                    settings = settings,
                    onSetPairedPermission = onSetPairedPermission,
                    onStatusMessage = onCopiedMessage
                )
            }

            // Read-Only Website Stream Status (No in-app camera or screen preview)
            item {
                ConsoleCard(
                    isActive = liveState.isScreenMonitoring,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.AutoMirrored.Filled.ScreenShare,
                        title = strings.screenMonitorTitle,
                        subtitle = when {
                            liveState.webrtcScreenConnected -> "Streaming to Website via WebRTC PeerConnection"
                            liveState.isScreenMonitoring -> "Active on Website (/api/screen/stream)"
                            else -> strings.programReadyLabel
                        },
                        isActive = liveState.isScreenMonitoring,
                        activeLabel = if (liveState.webrtcScreenConnected) "WEBRTC" else "ON WEB",
                        inactiveLabel = "IDLE",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            item {
                ConsoleCard(
                    isActive = liveState.isCameraStreaming,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Videocam,
                        title = strings.remoteCameraTitle,
                        subtitle = when {
                            liveState.webrtcCameraConnected -> "Streaming to Website via WebRTC PeerConnection"
                            liveState.isCameraStreaming -> "Active on Website (/api/camera/stream)"
                            else -> strings.programReadyLabel
                        },
                        isActive = liveState.isCameraStreaming,
                        activeLabel = if (liveState.webrtcCameraConnected) "WEBRTC" else "ON WEB",
                        inactiveLabel = "IDLE",
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Remote Control Telemetry & ON/OFF Switch
            item {
                val remoteControlReady = liveState.isAccessibilityEnabled && settings.remoteControlEnabled
                ConsoleCard(
                    isActive = remoteControlReady,
                    accentColor = if (!settings.remoteControlEnabled) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.TouchApp,
                        title = strings.remoteControlTitle,
                        subtitle = buildString {
                            if (!settings.remoteControlEnabled) {
                                append(strings.remoteControlToggleDesc)
                            } else {
                                append(liveState.lastWebEvent ?: "Commands executed: ${liveState.remoteControlCommandCount}")
                                if (liveState.webrtcControlConnected) {
                                    append(" • DataChannel Connected")
                                }
                            }
                        },
                        isActive = remoteControlReady,
                        activeLabel = "${strings.remoteControlOnBadge} • ${liveState.remoteControlCommandCount} CMD",
                        inactiveLabel = if (!liveState.isAccessibilityEnabled) "DISABLED" else strings.remoteControlOffBadge,
                        accentColor = if (!settings.remoteControlEnabled) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        ) {
                            Text(
                                text = strings.remoteControlToggleLabel,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = strings.remoteControlToggleDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.remoteControlEnabled,
                            onCheckedChange = onToggleRemoteControl,
                            modifier = Modifier.testTag("portal_remote_control_switch")
                        )
                    }

                    OutlinedButton(
                        onClick = { openAccessibilitySettings(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("portal_accessibility_on_off_button")
                    ) {
                        Text(strings.openAccessibilityOnOffBtn)
                    }
                }
            }

            // Remote Mic Audio Telemetry
            item {
                ConsoleCard(
                    isActive = liveState.isMicExchangeActive,
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.GraphicEq,
                        title = strings.remoteMicTitle,
                        subtitle = when {
                            liveState.webrtcMicConnected -> "WebRTC two-way audio connected • ${if (liveState.isMicMuted) "Muted" else "Live"}"
                            liveState.isMicExchangeActive -> "Listening on WebRTC mic channel"
                            else -> "Inactive"
                        },
                        isActive = liveState.isMicExchangeActive,
                        activeLabel = if (liveState.webrtcMicConnected) "WEBRTC" else "MIC LIVE",
                        inactiveLabel = "IDLE",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}
