package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.CloudUiState
import com.example.ui.LocalizedText
import com.example.ui.PermissionSnapshot
import com.example.ui.UiFeedback

@Composable
fun SettingsScreen(
    strings: LocalizedText,
    settings: AppSettings,
    permissions: PermissionSnapshot,
    feedback: UiFeedback,
    firebaseEmail: String = "",
    firebaseDisplayName: String = "",
    isFirebaseLinked: Boolean = true,
    cloudDevicesState: CloudUiState<List<CloudDeviceRecord>> = CloudUiState.Loading,
    cloudRecordingsCount: Int = 0,
    onRemoveCloudDevice: (String) -> Unit = {},
    onLinkGoogleAccount: () -> Unit = {},
    onFirebaseSignOut: () -> Unit = {},
    onSaveConfig: (url: String, port: String, pin: String, vercelUrl: String, deviceName: String) -> Unit,
    onTestConnection: (url: String, pin: String) -> Unit,
    onToggleRequirePin: (Boolean) -> Unit,
    onToggleAlwaysOn: (Boolean) -> Unit,
    onToggleHideNotifications: (Boolean) -> Unit = {},
    onToggleTheme: () -> Unit = {},
    onToggleLanguage: () -> Unit,
    onUpdateLowBatteryAlert: (Boolean, Int) -> Unit = { _, _ -> },
    onToggleMuteAudioAlerts: (Boolean) -> Unit = {},
    onToggleEcoBatteryOpt: (Boolean) -> Unit = {},
    webrtcIcePath: String = "Standby",
    webrtcHasTurn: Boolean = false,
    onSaveTurnConfig: (urls: String, username: String, credential: String, forceRelay: Boolean) -> Unit = { _, _, _, _ -> },
    onReconnectWebRtc: () -> Unit = {},
    onRequestPermissions: () -> Unit,
    restorePlan: com.example.service.PermissionRestorePlan = com.example.service.PermissionRestorePlan(),
    autoRestoreActive: Boolean = false,
    onStartAutoRestore: () -> Unit = {},
    onDismissRestore: () -> Unit = {},
    shizukuStatus: com.example.shizuku.ShizukuStatus = com.example.shizuku.ShizukuStatus(),
    onOpenShizuku: () -> Unit = {},
    onRequestShizukuPermission: () -> Unit = {},
    onShizukuAutoGrantAndBoost: () -> Unit = {},
    onShizukuBoostOnly: () -> Unit = {},
    onToggleCalculatorLock: (Boolean) -> Unit = {},
    onSaveCalculatorPin: (String, Boolean) -> Boolean = { _, _ -> false },
    onToggleCalculatorAutoLock: (Boolean) -> Unit = {},
    onLockAppNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var urlInput by remember { mutableStateOf(settings.websiteUploadUrl) }
    var vercelInput by remember { mutableStateOf(settings.vercelRelayUrl) }
    var deviceNameInput by remember { mutableStateOf(settings.deviceName) }
    var portInput by remember { mutableStateOf(settings.portalPort.toString()) }
    var pinInput by remember { mutableStateOf(settings.pairingPin) }
    var turnUrlsInput by remember { mutableStateOf(settings.customTurnUrls) }
    var turnUsernameInput by remember { mutableStateOf(settings.customTurnUsername) }
    var turnCredentialInput by remember { mutableStateOf(settings.customTurnCredential) }
    var forceTurnRelayInput by remember { mutableStateOf(settings.forceTurnRelay) }

    var lastSyncedPort by remember { mutableStateOf(settings.portalPort.toString()) }
    var lastSyncedPin by remember { mutableStateOf(settings.pairingPin) }

    LaunchedEffect(settings) {
        if (urlInput.isEmpty() && settings.websiteUploadUrl.isNotEmpty()) {
            urlInput = settings.websiteUploadUrl
        }
        if (vercelInput.isEmpty() && settings.vercelRelayUrl.isNotEmpty()) {
            vercelInput = settings.vercelRelayUrl
        }
        if (deviceNameInput.isEmpty() && settings.deviceName.isNotEmpty()) {
            deviceNameInput = settings.deviceName
        }
        if (turnUrlsInput.isEmpty() && settings.customTurnUrls.isNotEmpty()) {
            turnUrlsInput = settings.customTurnUrls
        }
        if (turnUsernameInput.isEmpty() && settings.customTurnUsername.isNotEmpty()) {
            turnUsernameInput = settings.customTurnUsername
        }
        if (turnCredentialInput.isEmpty() && settings.customTurnCredential.isNotEmpty()) {
            turnCredentialInput = settings.customTurnCredential
        }
        forceTurnRelayInput = settings.forceTurnRelay
        val nextPort = settings.portalPort.toString()
        if (nextPort != lastSyncedPort) {
            portInput = nextPort
            lastSyncedPort = nextPort
        }
        if (settings.pairingPin != lastSyncedPin) {
            pinInput = settings.pairingPin
            lastSyncedPin = settings.pairingPin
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
            // Firebase Cloud & Google Account
            item {
                ConsoleCard(
                    isActive = firebaseEmail.isNotBlank(),
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.CloudDone,
                        title = strings.firebaseCloudTitle,
                        subtitle = if (firebaseEmail.isNotBlank()) {
                            "${strings.firebaseSignedInAs}: $firebaseEmail"
                        } else {
                            strings.cloudSyncLoading
                        },
                        isActive = cloudDevicesState is CloudUiState.Success,
                        activeLabel = strings.cloudSyncActive,
                        inactiveLabel = "SYNC",
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    if (firebaseDisplayName.isNotBlank() || cloudRecordingsCount > 0) {
                        Text(
                            text = buildString {
                                if (firebaseDisplayName.isNotBlank()) append("$firebaseDisplayName • ")
                                append("${strings.cloudRecordingsCountLabel}: $cloudRecordingsCount")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!isFirebaseLinked) {
                        Text(
                            text = strings.localAccountCloudHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onLinkGoogleAccount,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("link_google_cloud_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = strings.firebaseLinkGoogleBtn,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.firebaseLinkGoogleBtn)
                        }
                    } else {
                        Text(
                            text = strings.cloudFleetTitle,
                            style = MaterialTheme.typography.labelLarge
                        )

                        when (cloudDevicesState) {
                            is CloudUiState.Loading -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = strings.cloudSyncLoading,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            is CloudUiState.Error -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = cloudDevicesState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            is CloudUiState.Success -> {
                                cloudDevicesState.data.forEach { dev ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = dev.deviceName,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${dev.deviceModel} • Android ${dev.androidVersion} • ${dev.batteryPercent}%",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            StatusPill(
                                                text = if (dev.online) strings.onlineBadge else strings.offlineBadge,
                                                active = dev.online
                                            )
                                            if (dev.id.isNotBlank() && dev.id != settings.deviceId) {
                                                IconButton(
                                                    onClick = { onRemoveCloudDevice(dev.id) },
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .testTag("remove_cloud_device_${dev.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.DeleteOutline,
                                                        contentDescription = strings.cloudRemoveDeviceDesc,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onFirebaseSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("firebase_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = strings.firebaseSignOutBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.firebaseSignOutBtn)
                    }
                }
            }

            // Calculator Lock (opt-in privacy screen)
            item {
                CalculatorLockSettingsCard(
                    settings = settings,
                    onToggleEnabled = onToggleCalculatorLock,
                    onSavePin = onSaveCalculatorPin,
                    onToggleAutoLockOnBg = onToggleCalculatorAutoLock,
                    onLockNow = onLockAppNow
                )
            }

            // Website Upload & Portal Settings
            item {
                ConsoleCard(
                    isActive = settings.websiteUploadUrl.isNotBlank(),
                    accentColor = MaterialTheme.colorScheme.secondary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.CloudUpload,
                        title = strings.settingsTitle,
                        subtitle = strings.websiteEndpointHint,
                        isActive = settings.websiteUploadUrl.isNotBlank(),
                        activeLabel = "SET",
                        inactiveLabel = "LOCAL",
                        accentColor = MaterialTheme.colorScheme.secondary
                    )

                    OutlinedTextField(
                        value = deviceNameInput,
                        onValueChange = { deviceNameInput = it },
                        label = { Text(strings.deviceNameLabel) },
                        supportingText = {
                            if (settings.deviceId.isNotBlank()) {
                                Text("${strings.deviceIdLabel}: ${settings.deviceId}")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("device_name_input")
                    )

                    OutlinedTextField(
                        value = vercelInput,
                        onValueChange = { vercelInput = it },
                        label = { Text(strings.vercelUrlLabel) },
                        placeholder = { Text(strings.vercelUrlHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vercel_relay_url_input")
                    )

                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text(strings.websiteEndpointLabel) },
                        placeholder = { Text(strings.websiteEndpointHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("website_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                            label = { Text(strings.portalPortLabel) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("portal_port_input")
                        )
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                            label = { Text(strings.pairingPin) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pairing_pin_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.requirePinLabel,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.requirePinForWebControl,
                            onCheckedChange = onToggleRequirePin,
                            modifier = Modifier.testTag("require_pin_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.alwaysOnHostLabel,
                                style = MaterialTheme.typography.bodyLarge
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
                            modifier = Modifier.testTag("settings_always_on_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.hideNotificationsLabel,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = strings.hideNotificationsDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.hideMobileNotifications,
                            onCheckedChange = onToggleHideNotifications,
                            modifier = Modifier.testTag("settings_hide_notifications_switch")
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.notifOffAlwaysOnBanner,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { openAppNotificationSettings(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_os_notif_button")
                            ) {
                                Text(
                                    text = strings.openOsNotifSettingsBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!feedback.testConnectionResult.isNullOrBlank()) {
                        Text(
                            text = feedback.testConnectionResult,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val probeTarget = urlInput.ifBlank {
                                    vercelInput.trim().trimEnd('/').takeIf { it.isNotBlank() }?.let { "$it/api/health" }.orEmpty()
                                }
                                onTestConnection(probeTarget, pinInput)
                            },
                            enabled = !feedback.isTestingConnection,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_website_url_button")
                        ) {
                            if (feedback.isTestingConnection) {
                                CircularProgressIndicator(modifier = Modifier.height(18.dp))
                            } else {
                                Text(strings.testConnection)
                            }
                        }
                        Button(
                            onClick = { onSaveConfig(urlInput, portInput, pinInput, vercelInput, deviceNameInput) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_settings_button")
                        ) {
                            Text(strings.saveSettings)
                        }
                    }
                }
            }

            // Cross-Network WebRTC & TURN Relay Settings
            item {
                val turnReady = webrtcHasTurn || turnUrlsInput.isNotBlank()
                ConsoleCard(
                    isActive = turnReady,
                    accentColor = MaterialTheme.colorScheme.primary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Public,
                        title = strings.turnConfigTitle,
                        subtitle = strings.turnConfigSub,
                        isActive = turnReady,
                        activeLabel = strings.turnActiveBadge,
                        inactiveLabel = strings.turnStunOnlyBadge,
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.icePathLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusPill(
                            text = webrtcIcePath.ifBlank { "Standby" },
                            active = !webrtcIcePath.equals("Standby", ignoreCase = true),
                            accentColor = MaterialTheme.colorScheme.secondary
                        )
                    }

                    OutlinedTextField(
                        value = turnUrlsInput,
                        onValueChange = { turnUrlsInput = it },
                        label = { Text(strings.turnUrlsLabel) },
                        placeholder = { Text(strings.turnUrlsHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("turn_urls_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = turnUsernameInput,
                            onValueChange = { turnUsernameInput = it },
                            label = { Text(strings.turnUsernameLabel) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("turn_username_input")
                        )
                        OutlinedTextField(
                            value = turnCredentialInput,
                            onValueChange = { turnCredentialInput = it },
                            label = { Text(strings.turnCredentialLabel) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("turn_credential_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.forceTurnRelayLabel,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = strings.forceTurnRelayDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = forceTurnRelayInput,
                            onCheckedChange = { forceTurnRelayInput = it },
                            modifier = Modifier.testTag("force_turn_relay_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onReconnectWebRtc,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("reconnect_webrtc_button")
                        ) {
                            Text(
                                text = strings.reconnectWebRtcBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                onSaveTurnConfig(
                                    turnUrlsInput,
                                    turnUsernameInput,
                                    turnCredentialInput,
                                    forceTurnRelayInput
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_turn_config_button")
                        ) {
                            Text(
                                text = strings.saveTurnConfigBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Appearance & Language Preference
            item {
                ConsoleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (settings.useDarkTheme) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                                contentDescription = strings.themeModeLabel,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = strings.themeModeLabel,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        FilledTonalButton(
                            onClick = onToggleTheme,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_theme_button")
                        ) {
                            Text(
                                if (settings.useDarkTheme) {
                                    "${strings.themeDarkLabel} → ${strings.themeLightLabel}"
                                } else {
                                    "${strings.themeLightLabel} → ${strings.themeDarkLabel}"
                                }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Translate,
                                contentDescription = strings.languageLabel,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = strings.languageLabel,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        FilledTonalButton(
                            onClick = onToggleLanguage,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_language_button")
                        ) {
                            Text(if (settings.useBengaliUi) "বাংলা → EN" else "English → বাংলা")
                        }
                    }
                }
            }

            // Low Battery Threshold Alert Config
            item {
                var sliderThreshold by remember(settings.lowBatteryThresholdPercent) {
                    mutableStateOf(settings.lowBatteryThresholdPercent.toFloat())
                }
                val displayedPct = sliderThreshold.toInt().coerceIn(5, 95)

                ConsoleCard(
                    isActive = settings.lowBatteryAlertEnabled,
                    accentColor = MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.BatteryAlert,
                        title = strings.lowBatAlertTitle,
                        subtitle = strings.lowBatAlertSub,
                        isActive = settings.lowBatteryAlertEnabled,
                        activeLabel = "< $displayedPct%",
                        inactiveLabel = "OFF",
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.lowBatAlertEnableLbl,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.lowBatteryAlertEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateLowBatteryAlert(enabled, displayedPct)
                            },
                            modifier = Modifier.testTag("settings_low_battery_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.lowBatAlertsMutedLbl,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.audioAlertsMuted,
                            onCheckedChange = onToggleMuteAudioAlerts,
                            modifier = Modifier.testTag("settings_low_battery_mute_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.lowBatThresholdLbl,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "$displayedPct%",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Slider(
                        value = sliderThreshold,
                        onValueChange = { sliderThreshold = it },
                        onValueChangeFinished = {
                            onUpdateLowBatteryAlert(settings.lowBatteryAlertEnabled, sliderThreshold.toInt())
                        },
                        valueRange = 5f..95f,
                        enabled = settings.lowBatteryAlertEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_low_battery_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(10, 15, 20, 30, 50).forEach { preset ->
                            FilterChip(
                                selected = displayedPct == preset,
                                onClick = {
                                    sliderThreshold = preset.toFloat()
                                    onUpdateLowBatteryAlert(settings.lowBatteryAlertEnabled, preset)
                                },
                                label = { Text("${preset}%") },
                                enabled = settings.lowBatteryAlertEnabled,
                                modifier = Modifier.testTag("settings_low_battery_preset_$preset")
                            )
                        }
                    }
                }
            }

            // Battery Optimisation & Power Management
            item {
                ConsoleCard(
                    isActive = permissions.batteryUnrestricted || settings.ecoBatteryOptimizationEnabled,
                    accentColor = if (permissions.batteryUnrestricted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.BatteryChargingFull,
                        title = strings.batteryOptCardTitle,
                        subtitle = strings.batteryOptCardSub,
                        isActive = permissions.batteryUnrestricted,
                        activeLabel = strings.batteryOptUnrestrictedBadge,
                        inactiveLabel = strings.batteryOptRestrictedBadge,
                        accentColor = if (permissions.batteryUnrestricted) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.tertiary
                    )

                    if (permissions.powerSaveMode) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = strings.batteryOptPowerSaveOnBadge,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.batteryOptEcoSwitchTitle,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = strings.batteryOptEcoSwitchDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.ecoBatteryOptimizationEnabled,
                            onCheckedChange = onToggleEcoBatteryOpt,
                            modifier = Modifier.testTag("settings_eco_battery_switch")
                        )
                    }

                    Text(
                        text = strings.batteryOptTip,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { openBatteryOptimizationSettings(context) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_battery_opt_list_button")
                        ) {
                            Text(
                                text = strings.batteryOptListBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { openAppInfoSettings(context) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_app_battery_usage_button")
                        ) {
                            Text(
                                text = strings.batteryOptAppUsageBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Permissions Checklist
            item {
                ConsoleCard(
                    isActive = permissions.camera && permissions.microphone && permissions.accessibility
                ) {
                    CardSectionHeader(
                        icon = Icons.Filled.Security,
                        title = strings.permissionsTitle,
                        subtitle = "Camera, Mic, Phone State, Notifications, Accessibility",
                        isActive = permissions.camera && permissions.microphone,
                        activeLabel = "OK",
                        inactiveLabel = "CHECK"
                    )

                    if (restorePlan.hasPendingRestore) {
                        PermissionRestoreCard(
                            plan = restorePlan,
                            strings = strings,
                            autoRestoreActive = autoRestoreActive,
                            onStartAutoRestore = onStartAutoRestore,
                            onDismiss = onDismissRestore
                        )
                    }

                    ShizukuControlCard(
                        status = shizukuStatus,
                        strings = strings,
                        onOpenShizuku = onOpenShizuku,
                        onRequestShizukuPermission = onRequestShizukuPermission,
                        onAutoGrantAndBoost = onShizukuAutoGrantAndBoost,
                        onBoostOnly = onShizukuBoostOnly
                    )

                    PermissionRow("Camera (Remote Camera)", permissions.camera, strings)
                    PermissionRow("Microphone (Call Recording)", permissions.microphone, strings)
                    PermissionRow("Phone State (Auto Call Detect)", permissions.phoneState, strings)
                    if (settings.hideMobileNotifications || !permissions.notifications) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Notifications (${strings.hiddenBadge})",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                text = strings.permNotifHiddenGranted,
                                active = true,
                                accentColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                    } else {
                        PermissionRow("Notifications (Always-On Host)", permissions.notifications, strings)
                    }
                    PermissionRow("Accessibility (Screen Control)", permissions.accessibility, strings)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("grant_runtime_permissions_button")
                        ) {
                            Text(strings.grantPermission)
                        }
                        if (permissions.accessibility) {
                            OutlinedButton(
                                onClick = { openAccessibilitySettings(context) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_accessibility_button")
                            ) {
                                Text("Accessibility")
                            }
                        }
                    }

                    if (!permissions.accessibility) {
                        AccessibilityUnlockControls(
                            strings = strings,
                            tagPrefix = "settings"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    strings: LocalizedText
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(
            text = if (granted) strings.granted else strings.missing,
            active = granted,
            accentColor = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
        )
    }
}
