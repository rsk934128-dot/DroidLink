package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.provider.Settings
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.service.DroidLinkDeviceAdminReceiver
import com.example.service.LiveSessionState
import com.example.ui.LocalizedText
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun AdminScreen(
    strings: LocalizedText,
    liveState: LiveSessionState,
    settings: AppSettings,
    onLockDeviceNow: () -> Unit,
    onToggleUninstallBlock: (Boolean) -> Unit,
    onToggleFactoryResetBlock: (Boolean) -> Unit,
    onToggleAntiBypassLock: (Boolean) -> Unit,
    onUpdateLockScreenNotice: (String) -> Unit,
    onRestartHost: () -> Unit,
    onStopAllSessions: () -> Unit,
    onSyncRecordings: () -> Unit,
    onSaveAdminPin: (String) -> Unit,
    onClearAudits: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onSaveEmiConfig: (Boolean, String, String, String, String, String, String) -> Unit,
    onLockEmiKioskNow: () -> Unit,
    onMarkEmiPaidAndUnlock: () -> Unit,
    onDetectImei: () -> String,
    onToggleSimWatch: (Boolean) -> Unit,
    onTrustCurrentSims: () -> Unit,
    onClearSimAlerts: () -> Unit,
    onStartSiren: () -> Unit,
    onStopSiren: () -> Unit,
    onRunAdminCommand: (String, (Unit) -> Unit) -> Unit = { _, done -> done(Unit) },
    onClearAdminCmdHistory: () -> Unit = {},
    onRunAdminMacro: (com.example.service.AdminMacro, (Unit) -> Unit) -> Unit = { _, done -> done(Unit) },
    onSaveAdminMacro: (String, List<String>) -> Unit = { _, _ -> },
    onDeleteAdminMacro: (String) -> Unit = {},
    onSyncAdminMacros: () -> Unit = {},
    onSaveMacroSchedule: (com.example.service.AdminMacro, String, String, Int) -> Unit = { _, _, _, _ -> },
    onToggleMacroSchedule: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteMacroSchedule: (String) -> Unit = {},
    onSyncMacroSchedules: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hasPinGate = settings.adminLockPin.isNotBlank()
    var unlocked by remember(hasPinGate) { mutableStateOf(!hasPinGate) }
    var gateInput by remember { mutableStateOf("") }
    var gateError by remember { mutableStateOf<String?>(null) }

    var pinEditor by remember(settings.adminLockPin) { mutableStateOf(settings.adminLockPin) }
    var noticeEditor by remember(liveState.lockScreenMessage) { mutableStateOf(liveState.lockScreenMessage) }
    var emiEnabledInput by remember(settings.emiEnabled) { mutableStateOf(settings.emiEnabled) }
    var emiCustomerInput by remember(settings.emiCustomerName) { mutableStateOf(settings.emiCustomerName) }
    var emiImeiInput by remember(settings.emiImei) { mutableStateOf(settings.emiImei) }
    var emiDueDateInput by remember(settings.emiDueDate) { mutableStateOf(settings.emiDueDate) }
    var emiDueAmountInput by remember(settings.emiDueAmount) { mutableStateOf(settings.emiDueAmount) }
    var emiPaymentInput by remember(settings.emiPaymentDetails) { mutableStateOf(settings.emiPaymentDetails) }
    var emiSupportPhoneInput by remember(settings.emiSupportPhone) { mutableStateOf(settings.emiSupportPhone) }
    var apkUrlInput by remember(settings.vercelRelayUrl) {
        mutableStateOf(
            if (settings.vercelRelayUrl.startsWith("http")) {
                "${settings.vercelRelayUrl.trimEnd('/')}/droidlink.apk"
            } else {
                ""
            }
        )
    }
    var showEnterpriseQr by remember { mutableStateOf(false) }
    var isRunningAdminCmd by remember { mutableStateOf(false) }

    val provisionCmd = remember(context) {
        DroidLinkDeviceAdminReceiver.enterpriseProvisionCommand(context)
    }

    val enterpriseQrJson = remember(
        apkUrlInput,
        settings.pairedAccountEmail,
        settings.pairingPin,
        settings.vercelRelayUrl
    ) {
        DroidLinkDeviceAdminReceiver.buildEnterpriseProvisionQrJson(
            context = context,
            apkDownloadUrl = apkUrlInput,
            pairedEmail = settings.pairedAccountEmail,
            pairingPin = settings.pairingPin,
            vercelUrl = settings.vercelRelayUrl
        )
    }

    val enterpriseQrBitmap: ImageBitmap? = remember(showEnterpriseQr, enterpriseQrJson) {
        if (!showEnterpriseQr) null else renderQrBitmap(enterpriseQrJson, 560)
    }

    LaunchedEffect(settings.adminLockPin) {
        if (settings.adminLockPin.isBlank()) {
            unlocked = true
        }
    }

    if (!unlocked && hasPinGate) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            ConsoleCard(
                modifier = Modifier.widthIn(max = 460.dp),
                isActive = true,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                CardSectionHeader(
                    icon = Icons.Filled.Lock,
                    title = strings.adminPinGateTitle,
                    subtitle = strings.adminPinGateSubtitle,
                    isActive = true,
                    activeLabel = "LOCKED",
                    inactiveLabel = "LOCKED",
                    accentColor = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = gateInput,
                    onValueChange = {
                        gateInput = it.filter { ch -> ch.isDigit() }.take(6)
                        gateError = null
                    },
                    label = { Text(strings.adminPinTitle) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = gateError != null,
                    supportingText = gateError?.let { err -> { Text(err) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_gate_pin_input")
                )

                Button(
                    onClick = {
                        if (gateInput == settings.adminLockPin) {
                            unlocked = true
                            gateInput = ""
                            gateError = null
                        } else {
                            gateError = strings.adminPinWrongMsg
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_gate_unlock_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = strings.adminUnlockBtn,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.adminUnlockBtn)
                }
            }
        }
        return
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
            // Card 0: Interactive Admin Command Console
            item {
                AdminCommandConsoleCard(
                    useBengali = settings.useBengaliUi,
                    shizukuActive = liveState.shizukuRunning && liveState.shizukuGranted && liveState.shizukuServiceBound,
                    lastResult = liveState.lastAdminCmdResult,
                    history = liveState.adminCmdHistory,
                    isRunning = isRunningAdminCmd,
                    onRunCommand = { cmd ->
                        isRunningAdminCmd = true
                        onRunAdminCommand(cmd) {
                            isRunningAdminCmd = false
                        }
                    },
                    onClearHistory = onClearAdminCmdHistory,
                    onCopiedMessage = onCopiedMessage
                )
            }

            // Card 0.5: Synced Admin Command Macros
            item {
                val parsedMacros = remember(settings.adminMacrosJson) {
                    com.example.service.AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                }
                AdminMacrosCard(
                    useBengali = settings.useBengaliUi,
                    macros = parsedMacros,
                    isCloudConnected = liveState.vercelConnected,
                    isRunning = isRunningAdminCmd,
                    onRunMacro = { macro ->
                        isRunningAdminCmd = true
                        onRunAdminMacro(macro) {
                            isRunningAdminCmd = false
                        }
                    },
                    onSaveMacro = onSaveAdminMacro,
                    onDeleteMacro = onDeleteAdminMacro,
                    onSyncMacros = onSyncAdminMacros
                )
            }

            // Card 0.6: Scheduled Macros (Daily / Interval)
            item {
                val parsedMacros = remember(settings.adminMacrosJson) {
                    com.example.service.AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                }
                val parsedSchedules = remember(settings.macroSchedulesJson) {
                    com.example.service.MacroScheduleStore.parseFromJson(settings.macroSchedulesJson)
                }
                AdminMacroSchedulesCard(
                    useBengali = settings.useBengaliUi,
                    macros = parsedMacros,
                    schedules = parsedSchedules,
                    isCloudConnected = liveState.vercelConnected,
                    onSaveSchedule = onSaveMacroSchedule,
                    onToggleSchedule = onToggleMacroSchedule,
                    onDeleteSchedule = onDeleteMacroSchedule,
                    onSyncSchedules = onSyncMacroSchedules
                )
            }

            // Card 1: Device Admin & Uninstall Guard
            item {
                ConsoleCard(
                    isActive = liveState.isDeviceAdminActive,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.AdminPanelSettings,
                        title = strings.adminProtectionTitle,
                        subtitle = if (liveState.isDeviceAdminActive) {
                            strings.adminProtectionActiveDesc
                        } else {
                            strings.adminProtectionInactiveDesc
                        },
                        isActive = liveState.isDeviceAdminActive,
                        activeLabel = strings.statusProtectedLabel,
                        inactiveLabel = strings.statusUnprotectedLabel,
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!liveState.isDeviceAdminActive) {
                                    runCatching {
                                        context.startActivity(
                                            DroidLinkDeviceAdminReceiver.buildActivateIntent(context).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                            )
                                        }
                                    }
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_activate_device_admin_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = strings.activateDeviceAdminBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (liveState.isDeviceAdminActive) {
                                    strings.manageDeviceAdminBtn
                                } else {
                                    strings.activateDeviceAdminBtn
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = onLockDeviceNow,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_lock_device_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhonelinkLock,
                                contentDescription = strings.lockDeviceNowBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.lockDeviceNowBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Card 2: EMI Auto-Lock & Custom Kiosk Payment Screen
            item {
                val emiStatusText = liveState.emiStatus.ifBlank { settings.emiStatus }
                val isLockedOrOverdue = liveState.isEmiLocked || settings.emiLocked ||
                    emiStatusText.equals("LOCKED", ignoreCase = true) ||
                    emiStatusText.equals("OVERDUE", ignoreCase = true)
                val accent = if (isLockedOrOverdue) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
                ConsoleCard(
                    isActive = settings.emiEnabled || isLockedOrOverdue,
                    accentColor = accent
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Payments,
                        title = strings.emiKioskTitle,
                        subtitle = strings.emiKioskSubtitle,
                        isActive = settings.emiEnabled || isLockedOrOverdue,
                        activeLabel = emiStatusText,
                        inactiveLabel = "OFF",
                        accentColor = accent
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.emiAutoLockSwitchLabel,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = emiEnabledInput,
                            onCheckedChange = { emiEnabledInput = it },
                            modifier = Modifier.testTag("admin_emi_enabled_switch")
                        )
                    }

                    OutlinedTextField(
                        value = emiCustomerInput,
                        onValueChange = { emiCustomerInput = it.take(80) },
                        label = { Text(strings.emiCustomerNameLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_emi_customer_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = emiImeiInput,
                            onValueChange = { emiImeiInput = it.take(32) },
                            label = { Text(strings.emiImeiLabel) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_emi_imei_input")
                        )
                        FilledTonalButton(
                            onClick = {
                                val detected = onDetectImei()
                                if (detected.isNotBlank()) {
                                    emiImeiInput = detected
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("admin_emi_detect_imei_button")
                        ) {
                            Text(strings.emiDetectImeiBtn)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = emiDueDateInput,
                            onValueChange = { emiDueDateInput = it.take(20) },
                            label = { Text(strings.emiDueDateLabel) },
                            placeholder = { Text("2026-12-10") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_emi_due_date_input")
                        )
                        OutlinedTextField(
                            value = emiDueAmountInput,
                            onValueChange = { emiDueAmountInput = it.take(48) },
                            label = { Text(strings.emiDueAmountLabel) },
                            placeholder = { Text("5,500 BDT") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_emi_due_amount_input")
                        )
                    }

                    OutlinedTextField(
                        value = emiPaymentInput,
                        onValueChange = { emiPaymentInput = it.take(240) },
                        label = { Text(strings.emiPaymentInfoLabel) },
                        placeholder = { Text("bKash Personal: 01XXXXXXXXX (Ref: IMEI)") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_emi_payment_details_input")
                    )

                    OutlinedTextField(
                        value = emiSupportPhoneInput,
                        onValueChange = { emiSupportPhoneInput = it.take(32) },
                        label = { Text(strings.emiSupportPhoneLabel) },
                        placeholder = { Text("01XXXXXXXXX") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_emi_support_phone_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onSaveEmiConfig(
                                    emiEnabledInput,
                                    emiCustomerInput,
                                    emiImeiInput,
                                    emiDueDateInput,
                                    emiDueAmountInput,
                                    emiPaymentInput,
                                    emiSupportPhoneInput
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_emi_save_button")
                        ) {
                            Text(
                                text = strings.emiSaveConfigBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = onLockEmiKioskNow,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_emi_lock_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = strings.emiLockKioskNowBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.emiLockKioskNowBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = onMarkEmiPaidAndUnlock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("admin_emi_mark_paid_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LockOpen,
                            contentDescription = strings.emiMarkPaidUnlockBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.emiMarkPaidUnlockBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Card 2B: Anti-Theft SIM Change Alert & Remote Siren
            item {
                val simDanger = liveState.sirenActive || liveState.simChangeAlertActive
                val sirenAccent = if (simDanger) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
                val badgeLabel = when {
                    liveState.sirenActive -> strings.sirenRingingBadge
                    liveState.simChangeAlertActive -> strings.simSwapAlertBadge
                    else -> "WATCH ON"
                }
                ConsoleCard(
                    isActive = simDanger || settings.simWatchEnabled,
                    accentColor = sirenAccent
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.NotificationsActive,
                        title = strings.antiTheftSimSirenTitle,
                        subtitle = strings.antiTheftSimSirenSub,
                        isActive = simDanger || settings.simWatchEnabled,
                        activeLabel = badgeLabel,
                        inactiveLabel = "OFF",
                        accentColor = sirenAccent
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.simWatchSwitchLabel,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.simWatchEnabled,
                            onCheckedChange = onToggleSimWatch,
                            modifier = Modifier.testTag("admin_sim_watch_switch")
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (liveState.simChangeAlertActive) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SimCard,
                                    contentDescription = strings.trustedSimLabel,
                                    tint = sirenAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${strings.trustedSimLabel}: ${
                                        liveState.trustedSimSummary.ifBlank { settings.trustedSimSummary }.ifBlank { "Auto-detecting..." }
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = "${strings.currentSimLabel}: ${liveState.currentSimSummary.ifBlank { "Reading SIM..." }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (liveState.simChangeAlertActive) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    if (liveState.sirenActive) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = strings.sirenActiveBannerText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = if (liveState.sirenActive) onStopSiren else onStartSiren,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_siren_toggle_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveState.sirenActive) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                contentColor = if (liveState.sirenActive) {
                                    MaterialTheme.colorScheme.onSecondary
                                } else {
                                    MaterialTheme.colorScheme.onError
                                }
                            )
                        ) {
                            Icon(
                                imageVector = if (liveState.sirenActive) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = if (liveState.sirenActive) strings.stopSirenBtn else strings.startSirenBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (liveState.sirenActive) strings.stopSirenBtn else strings.startSirenBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onTrustCurrentSims,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_sim_trust_button")
                        ) {
                            Text(
                                text = strings.trustCurrentSimBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (liveState.simChangeAlerts.isNotEmpty() || liveState.simChangeAlertActive) {
                            OutlinedButton(
                                onClick = onClearSimAlerts,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("admin_sim_clear_alerts_button")
                            ) {
                                Text(strings.clearSimAlertsBtn)
                            }
                        }
                    }

                    if (liveState.simChangeAlerts.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            liveState.simChangeAlerts.take(5).forEach { alertLine ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = alertLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = strings.noSimAlertsYet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Card 3: Enterprise Device Owner & Anti-Bypass EMI Lock
            item {
                ConsoleCard(
                    isActive = liveState.isDeviceOwner,
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.VerifiedUser,
                        title = strings.enterpriseOwnerTitle,
                        subtitle = if (liveState.isDeviceOwner) {
                            strings.enterpriseOwnerReadyDesc
                        } else {
                            strings.enterpriseOwnerNeedSetupDesc
                        },
                        isActive = liveState.isDeviceOwner,
                        activeLabel = strings.statusOwnerLabel,
                        inactiveLabel = strings.statusStandardLabel,
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.emiAntiBypassLabel,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = strings.emiAntiBypassDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = liveState.isAntiBypassLocked,
                            onCheckedChange = onToggleAntiBypassLock,
                            modifier = Modifier.testTag("admin_anti_bypass_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.enterpriseUninstallLockLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = liveState.isUninstallBlocked,
                            onCheckedChange = onToggleUninstallBlock,
                            modifier = Modifier.testTag("admin_uninstall_block_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.enterpriseFactoryResetLockLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = liveState.isFactoryResetBlocked,
                            onCheckedChange = onToggleFactoryResetBlock,
                            modifier = Modifier.testTag("admin_factory_reset_lock_switch")
                        )
                    }

                    OutlinedTextField(
                        value = noticeEditor,
                        onValueChange = { noticeEditor = it.take(120) },
                        label = { Text(strings.lockScreenNoticeLabel) },
                        placeholder = { Text(strings.lockScreenNoticeHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_lock_notice_input")
                    )

                    FilledTonalButton(
                        onClick = { onUpdateLockScreenNotice(noticeEditor) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("admin_apply_lock_notice_button")
                    ) {
                        Text(strings.applyLockNoticeBtn)
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.emiZeroTouchExplain,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.enterpriseOsHonestNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = strings.enterpriseAdbTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = provisionCmd,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("DroidLink Device Owner", provisionCmd))
                                    onCopiedMessage("Copied: $provisionCmd")
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("admin_copy_dpm_command_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = strings.copyCommandBtn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.copyCommandBtn)
                            }
                        }
                    }
                }
            }

            // Card 3: Enterprise 6-Tap Setup Wizard QR Generator
            item {
                ConsoleCard(
                    isActive = showEnterpriseQr,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.QrCode2,
                        title = strings.enterpriseQrTitle,
                        subtitle = strings.enterpriseQrDesc,
                        isActive = showEnterpriseQr,
                        activeLabel = "QR READY",
                        inactiveLabel = "6-TAP SETUP",
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    OutlinedTextField(
                        value = apkUrlInput,
                        onValueChange = { apkUrlInput = it },
                        label = { Text(strings.apkDownloadUrlLabel) },
                        placeholder = { Text("https://your-site.vercel.app/droidlink.apk") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_enterprise_apk_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showEnterpriseQr = !showEnterpriseQr },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_generate_enterprise_qr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCode2,
                                contentDescription = strings.generateEnterpriseQrBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.generateEnterpriseQrBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Enterprise Provisioning JSON", enterpriseQrJson))
                                onCopiedMessage("Enterprise QR JSON copied")
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("admin_copy_qr_json_button")
                        ) {
                            Text(strings.copyQrJsonBtn)
                        }
                    }

                    if (showEnterpriseQr && enterpriseQrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(androidx.compose.ui.graphics.Color.White)
                                    .padding(12.dp)
                            ) {
                                Image(
                                    bitmap = enterpriseQrBitmap,
                                    contentDescription = strings.enterpriseQrTitle,
                                    modifier = Modifier.size(240.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Card 4: Host Management & Admin PIN
            item {
                ConsoleCard(
                    isActive = liveState.isPortalRunning || hasPinGate,
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Lock,
                        title = strings.hostManageTitle,
                        subtitle = strings.adminPinDesc,
                        isActive = liveState.isPortalRunning,
                        activeLabel = "LIVE",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onRestartHost,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_restart_host_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = strings.restartHostBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.restartHostBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = onSyncRecordings,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_sync_recordings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudSync,
                                contentDescription = strings.syncRecordingsNowBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.syncRecordingsNowBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = onStopAllSessions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("admin_stop_all_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = strings.stopAllSessions,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.stopAllSessions, fontWeight = FontWeight.Bold)
                    }

                    OutlinedTextField(
                        value = pinEditor,
                        onValueChange = { pinEditor = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text(strings.adminPinPlaceholder) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_pin_editor_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSaveAdminPin(pinEditor) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_save_pin_button")
                        ) {
                            Text(strings.saveAdminPinBtn)
                        }
                        if (hasPinGate) {
                            OutlinedButton(
                                onClick = {
                                    pinEditor = ""
                                    onSaveAdminPin("")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_remove_pin_button")
                            ) {
                                Text(strings.removeAdminPinBtn)
                            }
                        }
                    }
                }
            }

            // Card 5: Admin Audit Log
            item {
                ConsoleCard(
                    isActive = liveState.adminAuditLogs.isNotEmpty(),
                    accentColor = MaterialTheme.colorScheme.primary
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
                                imageVector = Icons.Filled.History,
                                contentDescription = strings.adminAuditTitle,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = strings.adminAuditTitle,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (liveState.adminAuditLogs.isNotEmpty()) {
                            TextButton(
                                onClick = onClearAudits,
                                modifier = Modifier.testTag("admin_clear_audit_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = strings.clearAuditBtn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.clearAuditBtn)
                            }
                        }
                    }

                    if (liveState.adminAuditLogs.isEmpty()) {
                        Text(
                            text = strings.noAuditLogsYet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            liveState.adminAuditLogs.forEach { entry ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = entry,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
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

private fun renderQrBitmap(payload: String, sizePx: Int): ImageBitmap? {
    return runCatching {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        bmp.asImageBitmap()
    }.getOrNull()
}
