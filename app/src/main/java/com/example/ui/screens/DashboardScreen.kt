package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Videocam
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.AppSettings
import com.example.service.LiveSessionState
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
    onRequestSinglePermission: (String) -> Unit,
    onRequestAllPermissions: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onToggleAutoRecord: (Boolean) -> Unit,
    onToggleAutoUpload: (Boolean) -> Unit,
    onStopAllSessions: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onGrantFileManagerFolder: () -> Unit = {},
    onGrantFileManagerFiles: () -> Unit = {},
    fileManagerRefreshNonce: Int = 0,
    onToggleRemoteControl: (Boolean) -> Unit = {},
    onOpenRecordings: () -> Unit = {},
    restorePlan: com.example.service.PermissionRestorePlan = com.example.service.PermissionRestorePlan(),
    autoRestoreActive: Boolean = false,
    restoreCardDismissed: Boolean = false,
    onStartAutoRestore: () -> Unit = {},
    onDismissRestore: () -> Unit = {},
    shizukuStatus: com.example.shizuku.ShizukuStatus = com.example.shizuku.ShizukuStatus(),
    onOpenShizuku: () -> Unit = {},
    onRequestShizukuPermission: () -> Unit = {},
    onShizukuAutoGrantAndBoost: () -> Unit = {},
    onShizukuBoostOnly: () -> Unit = {},
    onSaveCustomQuickActions: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showFileManagerDialog by remember { mutableStateOf(false) }
    val remoteSessionActive = liveState.isCallRecording ||
        liveState.isCameraStreaming ||
        liveState.isScreenMonitoring ||
        liveState.isMicExchangeActive

    val allRuntimeReady = permissions.camera &&
        permissions.microphone &&
        permissions.phoneState &&
        permissions.location

    val allPermissionsReady = allRuntimeReady && permissions.accessibility

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .testTag("dashboard_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Status Card
            item {
                HeroStatusCard(
                    strings = strings,
                    liveState = liveState,
                    allPermissionsReady = allPermissionsReady
                )
            }

            // 1.0 Compact Daily Fleet Summary, Custom Quick Actions & Report Export
            item {
                HomeFleetSummaryCard(
                    settings = settings,
                    liveState = liveState,
                    onTogglePortal = onTogglePortal,
                    onOpenRecordings = onOpenRecordings,
                    onOpenQrScanner = onOpenQrScanner,
                    onStopAllSessions = onStopAllSessions,
                    onSaveCustomQuickActions = onSaveCustomQuickActions,
                    onStatusMessage = onCopiedMessage
                )
            }

            // 1.05 Visual Battery, Temp & Signal Trend Charts + Smart Alerts
            item {
                HealthTrendChartsCard(
                    useBengali = settings.useBengaliUi,
                    lowBatteryThreshold = settings.lowBatteryThresholdPercent.coerceIn(5, 50)
                )
            }

            // 1a. Guided Setup Checklist Card (collapses cleanly when ready)
            item {
                GuidedSetupChecklistCard(
                    useBengali = settings.useBengaliUi,
                    corePermissionsReady = allRuntimeReady,
                    accessibilityReady = permissions.accessibility,
                    batteryUnrestricted = permissions.batteryUnrestricted,
                    hostServerRunning = liveState.isPortalRunning,
                    folderShared = permissions.fileManagerGranted,
                    onGrantPermissions = onRequestAllPermissions,
                    onOpenAccessibility = { openAccessibilitySettings(context) },
                    onFixBattery = {
                        openBatteryOptimizationSettings(context)
                        onToggleAlwaysOn(true)
                    },
                    onStartHost = onTogglePortal,
                    onShareFolder = onGrantFileManagerFolder
                )
            }

            // 1b. Post-Reinstall Permission Auto-Restore Card
            if (restorePlan.hasPendingRestore && !restoreCardDismissed) {
                item {
                    PermissionRestoreCard(
                        plan = restorePlan,
                        strings = strings,
                        autoRestoreActive = autoRestoreActive,
                        onStartAutoRestore = onStartAutoRestore,
                        onDismiss = onDismissRestore
                    )
                }
            }

            // 1c. Shizuku Privileged Performance Engine Card
            item {
                ShizukuControlCard(
                    status = shizukuStatus,
                    strings = strings,
                    onOpenShizuku = onOpenShizuku,
                    onRequestShizukuPermission = onRequestShizukuPermission,
                    onAutoGrantAndBoost = onShizukuAutoGrantAndBoost,
                    onBoostOnly = onShizukuBoostOnly
                )
            }

            // Active Website Remote Session Safety Stop (only visible when website triggered a session)
            item {
                AnimatedVisibility(visible = remoteSessionActive) {
                    ConsoleCard(
                        isActive = true,
                        accentColor = MaterialTheme.colorScheme.error
                    ) {
                        Text(
                            text = buildList {
                                if (liveState.isCameraStreaming) add("Camera")
                                if (liveState.isScreenMonitoring) add("Screen")
                                if (liveState.isMicExchangeActive) add("Mic")
                                if (liveState.isCallRecording) add("Call Rec")
                            }.joinToString(" • ").ifBlank { "Active" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Button(
                            onClick = onStopAllSessions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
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
            }

            // 2. Permissions Setup Hub (Primary focus inside the app)
            item {
                ConsoleCard(
                    isActive = allPermissionsReady,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Security,
                        title = strings.hostChecklistTitle,
                        subtitle = strings.permissionsHubSubtitle,
                        isActive = allPermissionsReady,
                        activeLabel = "READY",
                        inactiveLabel = "SETUP",
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    PermissionActionRow(
                        icon = Icons.Filled.Videocam,
                        label = strings.permCameraLabel,
                        granted = permissions.camera,
                        strings = strings,
                        testTag = "perm_camera_button",
                        onGrant = { onRequestSinglePermission(Manifest.permission.CAMERA) }
                    )

                    PermissionActionRow(
                        icon = Icons.Filled.Mic,
                        label = strings.permMicLabel,
                        granted = permissions.microphone,
                        strings = strings,
                        testTag = "perm_mic_button",
                        onGrant = { onRequestSinglePermission(Manifest.permission.RECORD_AUDIO) }
                    )

                    PermissionActionRow(
                        icon = Icons.Filled.PhoneInTalk,
                        label = strings.permPhoneLabel,
                        granted = permissions.phoneState,
                        strings = strings,
                        testTag = "perm_phone_button",
                        onGrant = { onRequestSinglePermission(Manifest.permission.READ_PHONE_STATE) }
                    )

                    PermissionActionRow(
                        icon = Icons.Filled.LocationOn,
                        label = strings.permLocationLabel,
                        granted = permissions.location,
                        strings = strings,
                        testTag = "perm_location_button",
                        onGrant = { onRequestSinglePermission(Manifest.permission.ACCESS_FINE_LOCATION) }
                    )

                    if (settings.hideMobileNotifications ||
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
                        !permissions.notifications
                    ) {
                        val notifDisabledOrHidden = settings.hideMobileNotifications || !permissions.notifications
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Notifications,
                                        contentDescription = strings.permNotifLabel,
                                        tint = if (notifDisabledOrHidden) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = strings.permNotifLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (notifDisabledOrHidden) {
                                            Text(
                                                text = strings.permNotifOffActiveNote,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                if (notifDisabledOrHidden) {
                                    StatusPill(
                                        text = strings.permNotifHiddenGranted,
                                        active = true,
                                        accentColor = MaterialTheme.colorScheme.secondary
                                    )
                                } else {
                                    StatusPill(
                                        text = strings.granted,
                                        active = true,
                                        accentColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (!settings.hideMobileNotifications && !permissions.notifications) {
                                OutlinedButton(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            onRequestSinglePermission(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            openAppNotificationSettings(context)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("perm_notif_button")
                                ) {
                                    Text(
                                        text = strings.openOsNotifSettingsBtn,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 1-Time Screen Share Standby for 0-touch Website Screen Streaming
                    val screenStandbyReady = liveState.isScreenProjectionArmed || liveState.isScreenMonitoring
                    PermissionActionRow(
                        icon = Icons.AutoMirrored.Filled.ScreenShare,
                        label = strings.permScreenStandbyLabel,
                        granted = screenStandbyReady,
                        strings = strings,
                        grantedText = strings.armedReadyBadge,
                        actionText = strings.allowOnceBtn,
                        testTag = "perm_screen_standby_button",
                        onGrant = {
                            runCatching {
                                context.startActivity(
                                    com.example.service.ScreenConsentActivity.createArmIntent(context)
                                )
                            }
                        }
                    )

                    // Play-Compliant Storage Access Framework Folder Grant for Remote File Manager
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
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = strings.permFileManagerLabel,
                                        tint = if (permissions.fileManagerGranted) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.tertiary
                                    )
                                    Text(
                                        text = strings.permFileManagerLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                StatusPill(
                                    text = if (permissions.fileManagerGranted) {
                                        "${strings.granted} (${permissions.fileManagerFoldersCount})"
                                    } else {
                                        strings.missing
                                    },
                                    active = permissions.fileManagerGranted,
                                    accentColor = if (permissions.fileManagerGranted) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Text(
                                text = strings.permFileManagerGuide,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onGrantFileManagerFolder,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("perm_file_manager_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = strings.permFileManagerLabel,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (permissions.fileManagerGranted) strings.permFileManagerAddMoreBtn
                                        else strings.permFileManagerGrantBtn,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = onGrantFileManagerFiles,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("perm_file_manager_files_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.UploadFile,
                                        contentDescription = strings.permFileManagerSelectFilesBtn,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = strings.permFileManagerSelectFilesBtn,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Button(
                                onClick = { showFileManagerDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("perm_open_file_manager_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = strings.permFileManagerOpenBtn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = strings.permFileManagerOpenBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Accessibility Permission + Android 13+ Restricted Setting Unlock
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                        contentDescription = strings.permAccessLabel,
                                        tint = if (permissions.accessibility) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.tertiary
                                    )
                                    Column {
                                        Text(
                                            text = strings.permAccessLabel,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = if (permissions.accessibility) strings.remoteControlReady
                                            else strings.remoteControlNeedsSetup,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                StatusPill(
                                    text = when {
                                        !permissions.accessibility -> strings.missing
                                        !settings.remoteControlEnabled -> strings.remoteControlOffBadge
                                        else -> strings.remoteControlOnBadge
                                    },
                                    active = permissions.accessibility && settings.remoteControlEnabled,
                                    accentColor = when {
                                        !permissions.accessibility -> MaterialTheme.colorScheme.tertiary
                                        !settings.remoteControlEnabled -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                            }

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
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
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
                                    modifier = Modifier.testTag("dashboard_remote_control_switch")
                                )
                            }

                            if (!permissions.accessibility) {
                                AccessibilityUnlockControls(
                                    strings = strings,
                                    tagPrefix = "dashboard"
                                )
                            } else {
                                if (liveState.lastWebEvent != null) {
                                    Text(
                                        text = "Last Web Command (#${liveState.remoteControlCommandCount}): ${liveState.lastWebEvent}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (settings.remoteControlEnabled) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.error
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!settings.remoteControlEnabled) {
                                                onCopiedMessage(
                                                    if (settings.useBengaliUi) "ড্রয়েডলিংক রিমোট কন্ট্রোল বন্ধ আছে — আগে সুইচ ON করুন"
                                                    else "DroidLink Remote Control is turned OFF — switch it ON first"
                                                )
                                            } else {
                                                val ok = com.example.service.RemoteControlAccessibilityService.instance
                                                    ?.performGlobalNav("RECENTS") == true
                                                onCopiedMessage(
                                                    if (ok) "Accessibility working!"
                                                    else "Accessibility not responding — toggle OFF & ON"
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("dashboard_test_accessibility_button")
                                    ) {
                                        Text(
                                            text = strings.testAccessibilityBtn,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { openAccessibilitySettings(context) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("dashboard_open_accessibility_active_button")
                                    ) {
                                        Text(
                                            text = strings.openAccessibilityOnOffBtn,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val bgMediaArmed = (liveState.isBackgroundCameraArmed && liveState.isBackgroundMicArmed) ||
                        permissions.accessibility
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = strings.backgroundMediaArmedLabel,
                                tint = if (bgMediaArmed) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.backgroundMediaArmedLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            text = if (bgMediaArmed) strings.armedReadyBadge else strings.missing,
                            active = bgMediaArmed,
                            accentColor = if (bgMediaArmed) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !permissions.autoRevokeExempt) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }.onFailure {
                                    openAppInfoSettings(context)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("dashboard_auto_revoke_fix_button")
                        ) {
                            Text(
                                text = strings.autoRevokeFixBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.permPersistTip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!allRuntimeReady) {
                            Button(
                                onClick = onRequestAllPermissions,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dashboard_grant_permissions_button")
                            ) {
                                Text(
                                    text = strings.grantAllPermissionsBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { openAppInfoSettings(context) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dashboard_open_app_info_perms_button")
                            ) {
                                Text(
                                    text = strings.openAppPermissionsBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { openBatteryOptimizationSettings(context) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_battery_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BatteryChargingFull,
                                contentDescription = strings.permBatteryLabel,
                                tint = if (permissions.batteryUnrestricted) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (permissions.batteryUnrestricted) "${strings.batterySettingsLabel} ✓"
                                else strings.batterySettingsLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Battery Optimization Status Card (Unrestricted vs Doze + Power Saver + App Battery Usage)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (permissions.batteryUnrestricted) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                        },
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
                                        imageVector = Icons.Filled.BatteryChargingFull,
                                        contentDescription = strings.permBatteryLabel,
                                        tint = if (permissions.batteryUnrestricted) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.tertiary
                                    )
                                    Column {
                                        Text(
                                            text = strings.permBatteryLabel,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        if (permissions.powerSaveMode) {
                                            Text(
                                                text = strings.batteryOptPowerSaveOnBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                StatusPill(
                                    text = if (permissions.batteryUnrestricted) strings.batteryOptUnrestrictedBadge
                                    else strings.batteryOptRestrictedBadge,
                                    active = permissions.batteryUnrestricted,
                                    accentColor = if (permissions.batteryUnrestricted) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.tertiary
                                )
                            }

                            Text(
                                text = strings.batteryOptTip,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedButton(
                                onClick = { openAppInfoSettings(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("dashboard_app_battery_usage_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BatteryChargingFull,
                                    contentDescription = strings.batteryOptAppUsageBtn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.batteryOptAppUsageBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Background Phone Call Auto-Record & Website Auto-Sync Toggles (no manual in-app recorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.autoRecordGsm, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                strings.autoUploadDesc,
                                style = MaterialTheme.typography.bodySmall,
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
                                "Website Auto-Sync (Local / Cloud)"
                            } else {
                                "Auto-Sync: ${settings.websiteUploadUrl}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Switch(
                            checked = settings.autoUploadAfterCall,
                            onCheckedChange = onToggleAutoUpload,
                            modifier = Modifier.testTag("auto_upload_switch")
                        )
                    }
                }
            }

            // 3. Website Host & Pairing Bridge Card
            item {
                ConsoleCard(
                    isActive = liveState.isPortalRunning,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    val bridgeSubtitle = buildString {
                        append(liveState.portalUrl ?: strings.webPortalStopped)
                        if (liveState.webrtcControlConnected) {
                            append(" • WebRTC Control")
                            liveState.webrtcRttMs?.let { append(" (${it}ms)") }
                        } else if (liveState.vercelConnected || liveState.isPortalRunning) {
                            append(" • ${strings.webrtcStandbyLabel}")
                        }
                    }
                    CardSectionHeader(
                        icon = Icons.Filled.Language,
                        title = strings.webPortalTitle,
                        subtitle = bridgeSubtitle,
                        isActive = liveState.isPortalRunning || liveState.vercelConnected,
                        activeLabel = when {
                            liveState.webrtcControlConnected -> "WEBRTC LIVE"
                            liveState.vercelConnected -> "RELAY • STANDBY"
                            else -> strings.webrtcStandbyBadge
                        },
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.alwaysOnHostLabel,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = strings.alwaysOnHostDesc,
                                style = MaterialTheme.typography.bodySmall,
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
                                if (settings.vercelRelayUrl.isNotBlank() || !liveState.vercelStatusMessage.isNullOrBlank()) {
                                    val relayStatus = liveState.vercelStatusMessage
                                        ?: if (liveState.vercelConnected) "LIVE" else "SYNCING"
                                    Text(
                                        text = if (settings.vercelRelayUrl.isNotBlank()) {
                                            "Vercel: ${settings.vercelRelayUrl} • $relayStatus"
                                        } else {
                                            "Vercel: $relayStatus"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (liveState.vercelConnected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.error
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
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("DroidLink URL", liveState.portalUrl))
                                        onCopiedMessage("URL copied: ${liveState.portalUrl}")
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("copy_portal_url_button")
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onTogglePortal,
                            modifier = Modifier
                                .weight(1f)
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
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (liveState.isPortalRunning) strings.stopPortal else strings.startPortal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(
                            onClick = onOpenQrScanner,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_scan_qr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = strings.scanQrBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.scanQrBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 4. Website-Controlled Programs Summary (Read-Only Status — No In-App Launchers or Camera Previews)
            item {
                ConsoleCard(
                    isActive = liveState.isPortalRunning && allPermissionsReady,
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Cast,
                        title = strings.websiteControlledTitle,
                        subtitle = strings.websiteControlledSubtitle,
                        isActive = liveState.isPortalRunning,
                        activeLabel = "WEB READY",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )

                    RemoteProgramStatusRow(
                        icon = Icons.Filled.Videocam,
                        title = strings.remoteCameraTitle,
                        ready = permissions.camera,
                        activeOnWeb = liveState.isCameraStreaming,
                        strings = strings
                    )
                    RemoteProgramStatusRow(
                        icon = Icons.AutoMirrored.Filled.ScreenShare,
                        title = strings.screenMonitorTitle,
                        ready = liveState.isScreenProjectionArmed ||
                            liveState.isScreenMonitoring ||
                            (permissions.accessibility && liveState.isPortalRunning),
                        activeOnWeb = liveState.isScreenMonitoring,
                        strings = strings
                    )
                    RemoteProgramStatusRow(
                        icon = Icons.Filled.TouchApp,
                        title = strings.remoteControlTitle,
                        ready = permissions.accessibility,
                        activeOnWeb = liveState.webrtcControlConnected,
                        strings = strings
                    )
                    RemoteProgramStatusRow(
                        icon = Icons.Filled.GraphicEq,
                        title = strings.remoteMicTitle,
                        ready = permissions.microphone,
                        activeOnWeb = liveState.isMicExchangeActive,
                        strings = strings
                    )
                    RemoteProgramStatusRow(
                        icon = Icons.Filled.Call,
                        title = strings.callRecorderTitle,
                        ready = permissions.microphone && permissions.phoneState,
                        activeOnWeb = liveState.isCallRecording,
                        strings = strings
                    )
                    RemoteProgramStatusRow(
                        icon = Icons.Filled.FolderOpen,
                        title = strings.permFileManagerLabel,
                        ready = permissions.fileManagerGranted,
                        activeOnWeb = permissions.fileManagerGranted && liveState.isPortalRunning,
                        strings = strings
                    )
                    FilledTonalButton(
                        onClick = onOpenRecordings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dashboard_open_recordings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = strings.openRecordingsBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.openRecordingsBtn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showFileManagerDialog) {
        FileManagerDialog(
            useBengali = settings.useBengaliUi,
            refreshNonce = fileManagerRefreshNonce,
            onDismiss = { showFileManagerDialog = false },
            onGrantFolder = onGrantFileManagerFolder,
            onGrantFiles = onGrantFileManagerFiles,
            onMessage = onCopiedMessage
        )
    }
}

@Composable
private fun PermissionActionRow(
    icon: ImageVector,
    label: String,
    granted: Boolean,
    strings: LocalizedText,
    testTag: String,
    grantedText: String = strings.granted,
    actionText: String = strings.grantPermission,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            StatusPill(
                text = grantedText,
                active = true,
                accentColor = MaterialTheme.colorScheme.primary
            )
        } else {
            FilledTonalButton(
                onClick = onGrant,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(testTag)
            ) {
                Text(actionText)
            }
        }
    }
}

@Composable
private fun RemoteProgramStatusRow(
    icon: ImageVector,
    title: String,
    ready: Boolean,
    activeOnWeb: Boolean,
    strings: LocalizedText
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = when {
                    activeOnWeb -> MaterialTheme.colorScheme.primary
                    ready -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(
            text = when {
                activeOnWeb -> strings.programActiveWebLabel
                ready -> strings.programReadyLabel
                else -> strings.missing
            },
            active = activeOnWeb || ready,
            accentColor = when {
                activeOnWeb -> MaterialTheme.colorScheme.primary
                ready -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.tertiary
            }
        )
    }
}

@Composable
private fun HeroStatusCard(
    strings: LocalizedText,
    liveState: LiveSessionState,
    allPermissionsReady: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(156.dp)
            .clip(RoundedCornerShape(22.dp))
    ) {
        val heroBitmap = rememberSampledDrawableBitmap(R.drawable.img_console_hero)
        if (heroBitmap != null) {
            Image(
                bitmap = heroBitmap,
                contentDescription = strings.appTitle,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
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
                        liveState.vercelConnected -> "${strings.vercelLiveBadge} • STANDBY"
                        webrtcAny && liveState.webrtcRttMs != null -> "WEBRTC • ${liveState.webrtcRttMs}ms"
                        webrtcAny -> "WEBRTC LIVE"
                        liveState.isPortalRunning && allPermissionsReady -> strings.webrtcStandbyBadge
                        liveState.isPortalRunning -> "PORTAL ON"
                        else -> "STANDBY"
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

@Composable
private fun GuidedSetupChecklistCard(
    useBengali: Boolean,
    corePermissionsReady: Boolean,
    accessibilityReady: Boolean,
    batteryUnrestricted: Boolean,
    hostServerRunning: Boolean,
    folderShared: Boolean,
    onGrantPermissions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onFixBattery: () -> Unit,
    onStartHost: () -> Unit,
    onShareFolder: () -> Unit
) {
    val steps = listOf(
        Triple(
            if (useBengali) "ক্যামেরা, মাইক, ফোন ও লোকেশন অনুমতি" else "Core permissions (Cam, Mic, Phone, GPS)",
            corePermissionsReady,
            onGrantPermissions
        ),
        Triple(
            if (useBengali) "রিমোট কন্ট্রোল (Accessibility)" else "Accessibility remote control",
            accessibilityReady,
            onOpenAccessibility
        ),
        Triple(
            if (useBengali) "ব্যাটারি অপ্টিমাইজেশন বন্ধ (Keep-Alive)" else "Unrestricted battery / Keep-Alive",
            batteryUnrestricted,
            onFixBattery
        ),
        Triple(
            if (useBengali) "হোস্ট সার্ভার চালু করুন" else "Host server running",
            hostServerRunning,
            onStartHost
        ),
        Triple(
            if (useBengali) "ফাইল ব্রাউজারের জন্য ফোল্ডার শেয়ার (ঐচ্ছিক)" else "Share folder for File Browser (optional)",
            folderShared,
            onShareFolder
        )
    )
    val doneCount = steps.count { it.second }
    var expanded by remember(doneCount == steps.size) { mutableStateOf(doneCount < steps.size) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (doneCount == steps.size) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (doneCount == steps.size) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("guided_setup_checklist_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        imageVector = if (doneCount == steps.size) Icons.Filled.CheckCircle else Icons.Filled.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = if (useBengali) "গাইডেড সেটআপ চেকলিস্ট" else "Guided Setup Checklist",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$doneCount / ${steps.size} ${if (useBengali) "প্রস্তুত" else "Ready"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                androidx.compose.material3.IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("guided_setup_toggle_btn")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand"
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    steps.forEach { (label, done, action) ->
                        Surface(
                            onClick = { if (!done) action() },
                            shape = RoundedCornerShape(12.dp),
                            color = if (done) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (done) FontWeight.Medium else FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!done) {
                                    Text(
                                        text = if (useBengali) "সেট করুন" else "FIX",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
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
}
