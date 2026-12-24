package com.example.ui.screens.controller

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.ControllerTab
import com.example.data.remote.RemoteControllerUiState
import com.example.data.remote.RemoteDeviceSummary
import com.example.ui.screens.ConsoleCard
import com.example.ui.screens.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerFleetTab(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onSelectDevice: (String) -> Unit,
    onOpenTab: (ControllerTab) -> Unit,
    onRenameDevice: (String) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onRemoveOffline: () -> Unit,
    onQuickCommand: (String, Map<String, Any?>) -> Unit,
    onRefresh: () -> Unit,
    onToggleDataSaver: () -> Unit = {},
    onGenerateOtp: () -> Unit = {}
) {
    val context = LocalContext.current
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var pendingDeleteDevice by remember { mutableStateOf<RemoteDeviceSummary?>(null) }

    val active = state.activeDevice
    val offlineCount = remember(state.devices) { state.devices.count { !it.online } }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    if (showRenameDialog && active != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(if (useBengali) "ডিভাইসের নাম পরিবর্তন" else "Rename Device") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text(if (useBengali) "নতুন নাম" else "New Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(onClick = {
                    val clean = renameInput.trim()
                    if (clean.isNotBlank()) onRenameDevice(clean)
                    showRenameDialog = false
                }) {
                    Text(if (useBengali) "সেভ" else "Save")
                }
            }
        )
    }

    pendingDeleteDevice?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDevice = null },
            title = { Text(if (useBengali) "ডিভাইস সরাবেন?" else "Remove Device?") },
            text = {
                Text(
                    if (useBengali) "'${target.deviceName}' ডিভাইসটি ফ্লিট তালিকা থেকে মুছে ফেলা হবে।"
                    else "Remove '${target.deviceName}' from your fleet list?"
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDevice = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRemoveDevice(target.deviceId)
                    pendingDeleteDevice = null
                }) {
                    Text(if (useBengali) "সরান" else "Remove")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ConsoleCard(
                isActive = state.serverOnline,
                accentColor = MaterialTheme.colorScheme.secondary
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.email,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("PIN: ${state.pairCode.ifBlank { "------" }}")
                                if (state.authProvider.contains("google", ignoreCase = true)) append(" • Google")
                                if (state.serverLatencyMs > 0L) append(" • ${state.serverLatencyMs}ms")
                                if (state.lastSyncAtMs > 0L) append(" • ${timeFmt.format(Date(state.lastSyncAtMs))}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        text = "${state.devices.count { it.online }}/${state.devices.size}",
                        active = state.devices.any { it.online },
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("ctrl_fleet_refresh_btn")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (useBengali) "রিফ্রেশ" else "Refresh")
                    }
                    if (state.pairCode.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("DroidLink PIN", state.pairCode))
                                Toast.makeText(
                                    context,
                                    if (useBengali) "PIN কপি হয়েছে: ${state.pairCode}" else "PIN copied: ${state.pairCode}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.testTag("ctrl_fleet_copy_pin_btn")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (useBengali) "PIN কপি" else "Copy PIN")
                        }
                    }
                    FilledTonalButton(
                        onClick = onToggleDataSaver,
                        modifier = Modifier.testTag("ctrl_fleet_datasaver_btn")
                    ) {
                        Icon(
                            imageVector = if (state.dataSaverMode) Icons.Filled.DataSaverOn else Icons.Filled.Speed,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.dataSaverMode) {
                                if (useBengali) "ইকো চালু" else "Eco ON"
                            } else {
                                if (useBengali) "ডাটা সেভার" else "Data Saver"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = onGenerateOtp,
                        enabled = !state.isCreatingOtp,
                        modifier = Modifier.testTag("ctrl_fleet_generate_otp_btn")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                state.isCreatingOtp && useBengali -> "তৈরি হচ্ছে..."
                                state.isCreatingOtp -> "Generating..."
                                useBengali -> "OTP তৈরি"
                                else -> "New OTP"
                            }
                        )
                    }
                    if (offlineCount > 0) {
                        OutlinedButton(
                            onClick = onRemoveOffline,
                            modifier = Modifier.testTag("ctrl_fleet_clean_offline_btn")
                        ) {
                            Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (useBengali) "অফলাইন মুছুন ($offlineCount)" else "Clean Offline ($offlineCount)")
                        }
                    }
                }

                if (state.loginOtpCode.isNotBlank() && state.loginOtpExpiresAtMs > System.currentTimeMillis()) {
                    var remainingSec by remember(state.loginOtpExpiresAtMs) {
                        mutableStateOf(((state.loginOtpExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L))
                    }
                    androidx.compose.runtime.LaunchedEffect(state.loginOtpExpiresAtMs) {
                        while (remainingSec > 0L) {
                            kotlinx.coroutines.delay(1000L)
                            remainingSec = ((state.loginOtpExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                        }
                    }
                    if (remainingSec > 0L) {
                        val mm = remainingSec / 60L
                        val ss = remainingSec % 60L
                        val timeText = String.format(Locale.US, "%d:%02d", mm, ss)
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (useBengali) "ওয়ান-টাইম লগইন OTP (${timeText})" else "One-Time Login OTP ($timeText)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = state.loginOtpCode,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("DroidLink OTP", state.loginOtpCode))
                                        Toast.makeText(
                                            context,
                                            if (useBengali) "OTP কপি হয়েছে: ${state.loginOtpCode}" else "OTP copied: ${state.loginOtpCode}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.testTag("ctrl_fleet_copy_otp_btn")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (useBengali) "কপি" else "Copy")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.devices.isNotEmpty()) {
            item {
                val simAlerts = state.devices.filter { it.simChangeAlertActive }
                val geoAlerts = state.devices.filter { it.geofenceBreached }
                val lowBatDevs = state.devices.filter { it.online && !it.isCharging && it.batteryPercent in 1..20 }
                val offlineDevs = state.devices.filter { !it.online }
                val emiLockedDevs = state.devices.filter { it.emiLocked }
                val totalAlerts = simAlerts.size + geoAlerts.size + lowBatDevs.size + offlineDevs.size + emiLockedDevs.size

                ConsoleCard(
                    isActive = totalAlerts > 0,
                    accentColor = if (totalAlerts > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (totalAlerts > 0) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (totalAlerts > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (totalAlerts > 0) {
                                    if (useBengali) "নিরাপত্তা সতর্কতা ($totalAlerts)" else "Security Alerts ($totalAlerts)"
                                } else {
                                    if (useBengali) "সব ডিভাইস নিরাপদ ও স্বাভাবিক" else "All Devices Clear"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (totalAlerts > 0) {
                            StatusPill(
                                text = "$totalAlerts",
                                active = true,
                                accentColor = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    if (totalAlerts > 0) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            simAlerts.forEach { d ->
                                StatusPill(
                                    text = if (useBengali) "${d.deviceName}: সিম পরিবর্তন" else "${d.deviceName}: SIM changed",
                                    active = true,
                                    accentColor = MaterialTheme.colorScheme.error
                                )
                            }
                            geoAlerts.forEach { d ->
                                StatusPill(
                                    text = if (useBengali) "${d.deviceName}: জিওফেন্স বাইরে" else "${d.deviceName}: Geofence breach",
                                    active = true,
                                    accentColor = MaterialTheme.colorScheme.error
                                )
                            }
                            emiLockedDevs.forEach { d ->
                                StatusPill(
                                    text = if (useBengali) "${d.deviceName}: EMI লক" else "${d.deviceName}: EMI locked",
                                    active = true,
                                    accentColor = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            lowBatDevs.forEach { d ->
                                StatusPill(
                                    text = "${d.deviceName}: ${d.batteryPercent}%",
                                    active = true,
                                    accentColor = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (offlineDevs.isNotEmpty()) {
                                StatusPill(
                                    text = if (useBengali) "${offlineDevs.size}টি অফলাইন" else "${offlineDevs.size} offline",
                                    active = false,
                                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (geoAlerts.isNotEmpty() || simAlerts.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (geoAlerts.isNotEmpty()) {
                                    OutlinedButton(onClick = { onQuickCommand("geofence_clear_alerts", emptyMap()) }) {
                                        Text(if (useBengali) "জিও অ্যালার্ট ক্লিয়ার" else "Clear Geo Alert")
                                    }
                                }
                                FilledTonalButton(onClick = { onQuickCommand("admin_siren_start", mapOf("durationSec" to 60)) }) {
                                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (useBengali) "সাইরেন" else "Siren")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            com.example.ui.screens.HealthTrendChartsCard(
                useBengali = useBengali,
                offlineDeviceNames = state.devices.filter { !it.online }.map { it.deviceName }
            )
        }

        if (active != null) {
            item {
                ConsoleCard(
                    isActive = active.online,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = active.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${active.deviceModel} • Android ${active.androidVersion.ifBlank { "?" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                renameInput = active.deviceName
                                showRenameDialog = true
                            },
                            modifier = Modifier.testTag("ctrl_fleet_rename_btn")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = if (useBengali) "নাম পরিবর্তন" else "Rename")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill(
                            text = "${active.batteryPercent}%${if (active.isCharging) " ⚡" else ""}",
                            active = active.batteryPercent > 20,
                            accentColor = if (active.batteryPercent <= 20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        StatusPill(
                            text = if (active.accessibilityReady) {
                                if (useBengali) "টাচ রেডি" else "Touch Ready"
                            } else {
                                if (useBengali) "টাচ বন্ধ" else "No Touch"
                            },
                            active = active.accessibilityReady,
                            accentColor = MaterialTheme.colorScheme.secondary
                        )
                        StatusPill(
                            text = if (active.shizukuGranted) "Shizuku ON" else "Shizuku OFF",
                            active = active.shizukuGranted,
                            accentColor = MaterialTheme.colorScheme.tertiary
                        )
                        if (active.pendingRecordingsCount > 0) {
                            StatusPill(
                                text = "${active.pendingRecordingsCount} pending",
                                active = true,
                                accentColor = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    if (active.publicIp.isNotBlank() || active.localIp.isNotBlank()) {
                        Text(
                            text = "IP: ${active.publicIp.ifBlank { "-" }} • LAN: ${active.localIp.ifBlank { "-" }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = if (useBengali) "প্রোগ্রামসমূহ (ট্যাপ করে চালান)" else "Programs (Tap to Launch)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickProgramTile(
                            icon = Icons.Filled.ScreenShare,
                            label = if (useBengali) "স্ক্রিন" else "Screen",
                            active = active.screenMonitoring,
                            onClick = { onOpenTab(ControllerTab.LIVE) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickProgramTile(
                            icon = Icons.Filled.Videocam,
                            label = if (useBengali) "ক্যামেরা" else "Camera",
                            active = active.cameraStreaming,
                            onClick = { onOpenTab(ControllerTab.LIVE) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickProgramTile(
                            icon = Icons.Filled.Mic,
                            label = if (useBengali) "মাইক" else "Mic",
                            active = active.micActive,
                            onClick = { onOpenTab(ControllerTab.LIVE) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickProgramTile(
                            icon = Icons.Filled.GraphicEq,
                            label = if (useBengali) "রেকর্ডিং" else "Calls",
                            active = active.callRecording,
                            onClick = { onOpenTab(ControllerTab.CALLS) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickProgramTile(
                            icon = Icons.Filled.LocationOn,
                            label = if (useBengali) "ম্যাপ/ফাইল" else "Map/Files",
                            active = active.gpsLat != null,
                            onClick = { onOpenTab(ControllerTab.MAP_FILES) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickProgramTile(
                            icon = Icons.Filled.AdminPanelSettings,
                            label = if (useBengali) "এডমিন" else "Admin",
                            active = active.deviceAdminActive,
                            onClick = { onOpenTab(ControllerTab.ADMIN) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = { onQuickCommand("admin_lock", emptyMap()) }) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "লক" else "Lock")
                        }
                        FilledTonalButton(onClick = { onQuickCommand("admin_sync_now", emptyMap()) }) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "সিঙ্ক" else "Sync")
                        }
                        FilledTonalButton(onClick = { onQuickCommand("admin_siren_start", mapOf("durationSec" to 60)) }) {
                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "সাইরেন" else "Siren")
                        }
                        FilledTonalButton(onClick = { onOpenTab(ControllerTab.MAP_FILES) }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "ফাইল" else "Files")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = if (useBengali) "সংযুক্ত সকল ডিভাইস (${state.devices.size})" else "Paired Fleet (${state.devices.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (state.devices.isEmpty()) {
            item {
                ConsoleCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.DevicesOther,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (useBengali) "এখনো কোনো ডিভাইস যুক্ত নেই" else "No paired devices yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (useBengali) {
                                "অন্য ফোনের Host Phone পার্টিশনে এই একই Gmail ও PIN (${state.pairCode}) দিয়ে পেয়ার করুন।"
                            } else {
                                "Pair another phone in Host Phone mode with the same Gmail and PIN (${state.pairCode})."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(state.devices, key = { it.deviceId }) { dev ->
                val isSelected = dev.deviceId == state.selectedDeviceId ||
                    (state.selectedDeviceId.isBlank() && dev.deviceId == active?.deviceId)
                Surface(
                    onClick = { onSelectDevice(dev.deviceId) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        if (isSelected) 1.5.dp else 1.dp,
                        if (isSelected) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ctrl_device_card_${dev.deviceId}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (dev.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dev.deviceName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${dev.deviceModel} • ${dev.batteryPercent}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (dev.isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                            contentDescription = null,
                            tint = if (dev.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        StatusPill(
                            text = if (dev.online) (if (useBengali) "অনলাইন" else "ON") else (if (useBengali) "অফ" else "OFF"),
                            active = dev.online
                        )
                        IconButton(onClick = { pendingDeleteDevice = dev }) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = if (useBengali) "মুছুন" else "Remove",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun QuickProgramTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier.heightIn(min = 64.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
