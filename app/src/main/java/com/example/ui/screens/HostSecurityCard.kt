package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.prefs.AppSettings
import com.example.data.remote.DirectPairHostBridge
import com.example.data.remote.HostAuditEntry
import com.example.data.remote.HostAuditLogStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HostSecurityCard(
    settings: AppSettings,
    onSetPairedPermission: (feature: String, allowed: Boolean) -> Unit,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val useBn = settings.useBengaliUi
    val activeViewers by DirectPairHostBridge.activeControllersFlow.collectAsStateWithLifecycle()
    val auditEntries by HostAuditLogStore.entries.collectAsStateWithLifecycle()
    var showAuditLog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        HostAuditLogStore.ensureLoaded(context)
    }

    ConsoleCard(
        isActive = activeViewers.isNotEmpty(),
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = modifier
    ) {
        CardSectionHeader(
            icon = Icons.Filled.Security,
            title = if (useBn) "সিকিউরিটি, ভিউয়ার ও অডিট লগ" else "Security, Viewers & Audit Log",
            subtitle = if (useBn) {
                "সক্রিয় পেয়ার্ড ডিভাইস কিক করুন, ফিচার পারমিশন নিয়ন্ত্রণ করুন ও অ্যাকশন লগ দেখুন"
            } else {
                "Kick active viewers, control per-feature permissions, and inspect remote actions"
            },
            isActive = activeViewers.isNotEmpty(),
            activeLabel = "${activeViewers.size} LIVE",
            inactiveLabel = "SECURE",
            accentColor = MaterialTheme.colorScheme.secondary
        )

        // 1. Active paired viewers with instant Kick
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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
                    Text(
                        text = if (useBn) {
                            "সক্রিয় পেয়ার্ড ভিউয়ার (${activeViewers.size})"
                        } else {
                            "Active Paired Viewers (${activeViewers.size})"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (activeViewers.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                if (settings.pairingPin.isNotBlank()) {
                                    DirectPairHostBridge.revokeAllControllers(settings.pairingPin) { _, msg ->
                                        onStatusMessage(msg)
                                    }
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("host_security_revoke_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Block,
                                contentDescription = "Revoke all",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (useBn) "সব বাতিল" else "Revoke All")
                        }
                    }
                }
                if (activeViewers.isEmpty()) {
                    Text(
                        text = if (useBn) {
                            "এখন কোনো অতিরিক্ত পেয়ার্ড কন্ট্রোলার যুক্ত নেই (শুধু আপনার অ্যাকাউন্ট সক্রিয়)।"
                        } else {
                            "No external paired controllers connected (owner account only)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    activeViewers.forEach { uid ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Viewer ${uid.take(12)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (useBn) "পেয়ার্ড কন্ট্রোলার" else "Paired controller",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    if (settings.pairingPin.isNotBlank()) {
                                        DirectPairHostBridge.kickSingleController(settings.pairingPin, uid) { _, msg ->
                                            onStatusMessage(msg)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("host_kick_viewer_${uid.take(8)}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PersonRemove,
                                    contentDescription = "Kick viewer",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (useBn) "কিক" else "Kick")
                            }
                        }
                    }
                }
            }
        }

        // 2. Per-feature permission toggles for paired devices
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (useBn) {
                    "পেয়ার্ড ডিভাইসের ফিচার পারমিশন"
                } else {
                    "Paired Device Feature Permissions"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            PermissionToggleRow(
                icon = Icons.Filled.ScreenShare,
                label = if (useBn) "স্ক্রিন শেয়ার ও টাচ" else "Screen & Touch",
                checked = settings.allowPairedScreen,
                testTag = "perm_paired_screen_switch",
                onCheckedChange = { onSetPairedPermission("screen", it) }
            )
            PermissionToggleRow(
                icon = Icons.Filled.Videocam,
                label = if (useBn) "রিমোট ক্যামেরা" else "Remote Camera",
                checked = settings.allowPairedCamera,
                testTag = "perm_paired_camera_switch",
                onCheckedChange = { onSetPairedPermission("camera", it) }
            )
            PermissionToggleRow(
                icon = Icons.Filled.Mic,
                label = if (useBn) "মাইক ও কল রেকর্ডিং" else "Mic & Recordings",
                checked = settings.allowPairedMic,
                testTag = "perm_paired_mic_switch",
                onCheckedChange = { onSetPairedPermission("mic", it) }
            )
            PermissionToggleRow(
                icon = Icons.Filled.FolderOpen,
                label = if (useBn) "ফাইল ম্যানেজার" else "File Access",
                checked = settings.allowPairedFiles,
                testTag = "perm_paired_files_switch",
                onCheckedChange = { onSetPairedPermission("files", it) }
            )
            PermissionToggleRow(
                icon = Icons.Filled.AdminPanelSettings,
                label = if (useBn) "এডমিন, লক ও সাইরেন" else "Admin, Lock & Siren",
                checked = settings.allowPairedAdmin,
                testTag = "perm_paired_admin_switch",
                onCheckedChange = { onSetPairedPermission("admin", it) }
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // 3. Audit log & report export
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = { showAuditLog = !showAuditLog },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("host_audit_log_toggle_button")
            ) {
                Icon(Icons.Filled.History, contentDescription = "Audit log", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (useBn) "অডিট লগ (${auditEntries.size})" else "Audit Log (${auditEntries.size})",
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (showAuditLog) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (showAuditLog) "Collapse" else "Expand",
                    modifier = Modifier.size(18.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (auditEntries.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            HostAuditLogStore.clear(context)
                            onStatusMessage(if (useBn) "অডিট লগ মুছে ফেলা হয়েছে।" else "Audit log cleared.")
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("host_audit_log_clear_button")
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear audit log")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val report = HostAuditLogStore.buildTextReport(
                            deviceName = settings.deviceName,
                            deviceId = settings.deviceId,
                            entries = auditEntries
                        )
                        HostAuditLogStore.shareTextReport(
                            context = context,
                            title = "DroidLink Security Report",
                            reportText = report
                        )
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("host_export_audit_report_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Export report", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (useBn) "রিপোর্ট" else "Export")
                }
            }
        }

        AnimatedVisibility(visible = showAuditLog) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (auditEntries.isEmpty()) {
                    Text(
                        text = if (useBn) "এখনও কোনো রিমোট অ্যাকশন রেকর্ড হয়নি।" else "No remote actions recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    auditEntries.take(25).forEach { entry ->
                        AuditLogRow(entry = entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun AuditLogRow(entry: HostAuditEntry) {
    val timeText = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss dd MMM", Locale.getDefault()).format(Date(entry.timestampMs))
    }
    val outcomeColor = when (entry.outcome) {
        "BLOCKED" -> MaterialTheme.colorScheme.error
        "ERROR" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.commandType.ifBlank { "action" },
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    text = entry.outcome,
                    active = entry.outcome == "OK",
                    accentColor = outcomeColor
                )
            }
            val actor = when {
                entry.senderEmail.isNotBlank() -> entry.senderEmail
                entry.isOwner -> "Owner"
                entry.senderUid.isNotBlank() -> "Paired ${entry.senderUid.take(8)}"
                else -> "Remote"
            }
            Text(
                text = "$actor • $timeText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry.detail.isNotBlank()) {
                Text(
                    text = entry.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
