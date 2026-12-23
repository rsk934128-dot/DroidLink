package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.prefs.AppSettings
import com.example.data.remote.DirectPairHostBridge
import com.example.data.remote.HostAuditLogStore
import com.example.service.LiveSessionState
import com.example.ui.DirectPairViewModel

private data class QuickActionSpec(
    val id: String,
    val labelBn: String,
    val labelEn: String,
    val icon: ImageVector
)

private val ALL_QUICK_ACTIONS = listOf(
    QuickActionSpec("portal", "পোর্টাল", "Portal", Icons.Filled.Language),
    QuickActionSpec("recordings", "রেকর্ডিং", "Recordings", Icons.Filled.GraphicEq),
    QuickActionSpec("qr", "QR স্ক্যান", "Scan QR", Icons.Filled.QrCodeScanner),
    QuickActionSpec("heal", "রিস্টার্ট", "Heal Host", Icons.Filled.Refresh),
    QuickActionSpec("stop_all", "সব বন্ধ", "Stop All", Icons.Filled.PowerSettingsNew),
    QuickActionSpec("export", "রিপোর্ট", "Export", Icons.Filled.Share)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeFleetSummaryCard(
    settings: AppSettings,
    liveState: LiveSessionState,
    onTogglePortal: () -> Unit,
    onOpenRecordings: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onStopAllSessions: () -> Unit,
    onSaveCustomQuickActions: (String) -> Unit,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val useBn = settings.useBengaliUi
    val directVm: DirectPairViewModel = viewModel()
    val directState by directVm.state.collectAsStateWithLifecycle()
    val auditEntries by HostAuditLogStore.entries.collectAsStateWithLifecycle()
    val activeViewers by DirectPairHostBridge.activeControllersFlow.collectAsStateWithLifecycle()
    var customizing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        HostAuditLogStore.ensureLoaded(context)
    }

    val devices = directState.hostDevices
    val onlineCount = devices.count { it.online }
    val lowBatCount = devices.count { it.batteryPercent in 1..20 }
    val activeStreamCount = devices.count { it.screenMonitoring || it.cameraStreaming || it.micActive }
    val latestAlert = directState.alerts.firstOrNull()

    val selectedActionIds = remember(settings.customQuickActions) {
        val parsed = settings.customQuickActions
            .split(",")
            .map { it.trim().lowercase() }
            .filter { id -> ALL_QUICK_ACTIONS.any { it.id == id } }
        parsed.ifEmpty { listOf("portal", "recordings", "qr", "export") }
    }

    val doExportReport = {
        val telemetryDevices = devices.map { d ->
            com.example.data.remote.DirectDeviceTelemetry(
                deviceId = d.id,
                deviceName = d.deviceName,
                deviceModel = d.deviceModel,
                androidVersion = d.androidVersion,
                online = d.online,
                batteryPercent = d.batteryPercent.toInt(),
                accessibilityReady = d.accessibilityReady,
                sirenActive = d.sirenActive,
                cameraStreaming = d.cameraStreaming,
                screenMonitoring = d.screenMonitoring,
                micActive = d.micActive
            )
        }
        val report = HostAuditLogStore.buildTextReport(
            deviceName = settings.deviceName,
            deviceId = settings.deviceId,
            entries = auditEntries,
            alerts = directState.alerts,
            devices = telemetryDevices,
            extraSummary = "Paired Viewers: ${activeViewers.size} | Host Portal: ${if (liveState.isPortalRunning) "LIVE" else "OFF"}"
        )
        HostAuditLogStore.shareTextReport(
            context = context,
            title = "DroidLink Daily Report",
            reportText = report
        )
    }

    ConsoleCard(
        isActive = onlineCount > 0 || activeStreamCount > 0,
        accentColor = MaterialTheme.colorScheme.primary,
        modifier = modifier.testTag("home_fleet_summary_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.DevicesOther,
                    contentDescription = "Paired phones summary",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = if (useBn) "ডেইলি ফ্লিট সারসংক্ষেপ" else "Daily Fleet Summary",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (useBn) {
                            "অনলাইন: $onlineCount/${devices.size} • ভিউয়ার: ${activeViewers.size}"
                        } else {
                            "Online: $onlineCount/${devices.size} • Viewers: ${activeViewers.size}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = { customizing = !customizing },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("customize_quick_actions_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Customize quick actions",
                    tint = if (customizing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryMetricChip(
                label = if (useBn) "অনলাইন" else "Online",
                value = "$onlineCount/${devices.size}",
                highlighted = onlineCount > 0,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricChip(
                label = if (useBn) "স্ট্রীম" else "Streams",
                value = "$activeStreamCount",
                highlighted = activeStreamCount > 0,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricChip(
                label = if (useBn) "লো ব্যাটারি" else "Low Bat",
                value = "$lowBatCount",
                highlighted = lowBatCount > 0,
                isWarning = lowBatCount > 0,
                modifier = Modifier.weight(1f)
            )
        }

        if (latestAlert != null) {
            val isCrit = latestAlert.severity.equals("critical", ignoreCase = true)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isCrit) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isCrit) Icons.Filled.Warning else Icons.Filled.BatteryAlert,
                        contentDescription = "Latest alert",
                        tint = if (isCrit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = latestAlert.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = latestAlert.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = customizing) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (useBn) "হোম কুইক-অ্যাকশন বাছাই করুন" else "Choose home quick actions",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ALL_QUICK_ACTIONS.forEach { spec ->
                            val selected = spec.id in selectedActionIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected && selectedActionIds.size > 1) {
                                        selectedActionIds - spec.id
                                    } else if (!selected) {
                                        selectedActionIds + spec.id
                                    } else {
                                        selectedActionIds
                                    }
                                    onSaveCustomQuickActions(next.joinToString(","))
                                },
                                label = { Text(if (useBn) spec.labelBn else spec.labelEn) },
                                modifier = Modifier.testTag("toggle_quick_action_${spec.id}")
                            )
                        }
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            selectedActionIds.forEach { id ->
                val spec = ALL_QUICK_ACTIONS.firstOrNull { it.id == id } ?: return@forEach
                val onClick: () -> Unit = when (spec.id) {
                    "portal" -> onTogglePortal
                    "recordings" -> onOpenRecordings
                    "qr" -> onOpenQrScanner
                    "heal" -> {
                        {
                            directVm.reconnectAndSelfHeal(useBn)
                            onStatusMessage(if (useBn) "কানেকশন রিফ্রেশ হচ্ছে..." else "Refreshing connection...")
                        }
                    }
                    "stop_all" -> onStopAllSessions
                    "export" -> doExportReport
                    else -> ({})
                }
                if (spec.id == "export") {
                    OutlinedButton(
                        onClick = onClick,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_quick_action_${spec.id}")
                    ) {
                        Icon(spec.icon, contentDescription = spec.labelEn, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (useBn) spec.labelBn else spec.labelEn, maxLines = 1)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onClick,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_quick_action_${spec.id}")
                    ) {
                        Icon(spec.icon, contentDescription = spec.labelEn, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (useBn) spec.labelBn else spec.labelEn, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricChip(
    label: String,
    value: String,
    highlighted: Boolean,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg = when {
        isWarning -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        highlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    val border = when {
        isWarning -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
