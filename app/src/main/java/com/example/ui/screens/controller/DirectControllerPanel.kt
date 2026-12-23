package com.example.ui.screens.controller

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.credentials.CredentialManager
import com.example.data.auth.onGoogleSignInClicked
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.DirectCommandRecord
import com.example.service.ServiceStateBus
import com.example.ui.DirectPairUiState
import com.example.web.QrCodeGenerator

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DirectControllerPanel(
    state: DirectPairUiState,
    useBengali: Boolean,
    onSignedIn: () -> Unit,
    onPublishMyPin: () -> Unit,
    onRotateMyPin: () -> Unit,
    onRevokeControllers: () -> Unit,
    onJoinByPin: (String) -> Unit,
    onSelectHost: (String) -> Unit,
    onRemoveHost: (String) -> Unit,
    onSelectDevice: (String) -> Unit,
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
    onBuildRecordingUrl: (String) -> String? = { null },
    onOpenQrScanner: () -> Unit = {},
    onLocalPinLogin: (localUrl: String, pin: String) -> Unit = { _, _ -> },
    localPinLoading: Boolean = false,
    localPinError: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val credentialManager = remember(context) { runCatching { CredentialManager.create(context) }.getOrNull() }

    var isGoogleBusy by remember { mutableStateOf(false) }
    var googleError by remember { mutableStateOf<String?>(null) }
    var joinPinInput by remember { mutableStateOf("") }
    var showLocalLanLogin by remember { mutableStateOf(false) }
    var localHostInput by remember { mutableStateOf("http://192.168.43.1:8080") }
    var localLanPin by remember { mutableStateOf("") }
    var openProgram by remember { mutableStateOf<DirectProgram?>(null) }
    var showShareQrDialog by remember { mutableStateOf(false) }

    if (showShareQrDialog && state.myPairingPin.isNotBlank()) {
        val myIp = ServiceStateBus.state.value.localIpAddress
        val qrPayload = remember(state.myPairingPin, myIp) {
            val ipPart = if (myIp.isNotBlank() && myIp != "0.0.0.0") "&ip=$myIp&port=8080" else ""
            "droidlink://pair?pin=${state.myPairingPin}$ipPart"
        }
        val qrBitmap = remember(qrPayload) {
            QrCodeGenerator.toBitmap(qrPayload, 512)?.asImageBitmap()
        }
        Dialog(onDismissRequest = { showShareQrDialog = false }) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (useBengali) "পেয়ারিং QR কোড" else "Pairing QR Code",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(220.dp)
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = if (useBengali) "পেয়ারিং QR কোড" else "Pairing QR Code",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        text = state.myPairingPin,
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (useBengali) {
                            "অন্য ফোন থেকে 'Scan QR' দিয়ে স্ক্যান করলেই সাথে সাথে পেয়ার ও ফাস্ট LAN যুক্ত হবে।"
                        } else {
                            "Scan this from the other phone to pair and auto-enable Fast LAN."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { showShareQrDialog = false },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(if (useBengali) "বন্ধ করুন" else "Close")
                    }
                }
            }
        }
    }

    openProgram?.let { activeProg ->
        DirectProgramFullScreen(
            program = activeProg,
            state = state,
            useBengali = useBengali,
            onDismiss = { openProgram = null },
            onSendCommand = onSendCommand,
            onToggleLivePaused = onToggleLivePaused,
            onToggleEcoQuality = onToggleEcoQuality,
            onSetStreamMode = onSetStreamMode,
            onReconnect = onReconnect,
            onRequestSnapshot = onRequestSnapshot,
            onTapNormalized = onTapNormalized,
            onSwipeNormalized = onSwipeNormalized,
            onToggleMicListening = onToggleMicListening,
            onSelectFileFolder = onSelectFileFolder,
            onDownloadFile = onDownloadFile,
            onBuildRecordingUrl = onBuildRecordingUrl
        )
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(
            context,
            if (useBengali) "কপি হয়েছে: $text" else "Copied: $text",
            Toast.LENGTH_SHORT
        ).show()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        if (!state.isSignedIn) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = if (useBengali) "ডাইরেক্ট একাউন্ট-টু-একাউন্ট কন্ট্রোল"
                                else "Direct Account-to-Account Control",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (useBengali) {
                                "Vercel বা কোনো আলাদা সার্ভার লিংক ছাড়াই কাজ করবে। দুটি ফোনেই একবার Google লগইন করুন, তারপর ৬ সংখ্যার পেয়ারিং পিন দিয়েই সরাসরি রিমোট কন্ট্রোল চালু হবে।"
                            } else {
                                "Works independently with no Vercel URL or external database. Sign in with Google on both phones, then link and control directly with the 6-digit Pairing PIN."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        AnimatedVisibility(visible = !googleError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = googleError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                googleError = null
                                isGoogleBusy = true
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    useBengali = useBengali,
                                    onAuthSuccess = {
                                        isGoogleBusy = false
                                        onSignedIn()
                                    },
                                    onAuthError = { msg ->
                                        isGoogleBusy = false
                                        googleError = msg
                                    },
                                    onAuthCancelled = {
                                        isGoogleBusy = false
                                    }
                                )
                            },
                            enabled = !isGoogleBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("direct_google_signin_button")
                        ) {
                            if (isGoogleBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Filled.AccountCircle, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (useBengali) "Google দিয়ে চালু করুন" else "Continue with Google",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        HorizontalDivider()

                        OutlinedButton(
                            onClick = { showLocalLanLogin = !showLocalLanLogin },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("direct_local_lan_toggle")
                        ) {
                            Icon(Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (useBengali) "Google ছাড়াই পিন লগইন (Wi-Fi / Hotspot)"
                                else "PIN Login without Google (Wi-Fi / Hotspot)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        AnimatedVisibility(visible = showLocalLanLogin) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (useBengali) {
                                        "হোস্ট ফোনে দেখানো IP লিংক ও পেয়ারিং পিন দিন — কোনো Google লগইন বা Vercel লাগবে না।"
                                    } else {
                                        "Enter the Host phone's local IP address and Pairing PIN — no Google Sign-In or Vercel needed."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = localHostInput,
                                    onValueChange = { localHostInput = it },
                                    label = { Text(if (useBengali) "হোস্ট ফোনের IP / লিংক" else "Host IP / URL") },
                                    placeholder = { Text("http://192.168.43.1:8080") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("direct_local_host_input")
                                )
                                val myIp = ServiceStateBus.state.value.localIpAddress
                                val subnetPrefix = remember(myIp) {
                                    val parts = myIp.split(".")
                                    if (parts.size == 4 && myIp != "0.0.0.0") "${parts[0]}.${parts[1]}.${parts[2]}.1" else ""
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AssistChip(
                                        onClick = { localHostInput = "http://192.168.43.1:8080" },
                                        label = { Text(if (useBengali) "হটস্পট 43.1" else "Hotspot 43.1") },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                    AssistChip(
                                        onClick = { localHostInput = "http://192.168.137.1:8080" },
                                        label = { Text(if (useBengali) "হটস্পট 137.1" else "Hotspot 137.1") },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                    if (subnetPrefix.isNotBlank()) {
                                        AssistChip(
                                            onClick = { localHostInput = "http://$subnetPrefix:8080" },
                                            label = { Text(if (useBengali) "এই Wi-Fi ($subnetPrefix)" else "Wi-Fi $subnetPrefix") },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = localLanPin,
                                    onValueChange = { next -> localLanPin = next.filter { it.isDigit() }.take(8) },
                                    label = { Text(if (useBengali) "পেয়ারিং পিন" else "Pairing PIN") },
                                    placeholder = { Text("482910") },
                                    leadingIcon = { Icon(Icons.Filled.Pin, contentDescription = null) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            focusManager.clearFocus()
                                            onLocalPinLogin(localHostInput.trim(), localLanPin.trim())
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("direct_local_pin_input")
                                )
                                AnimatedVisibility(visible = !localPinError.isNullOrBlank()) {
                                    Text(
                                        text = localPinError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onLocalPinLogin(localHostInput.trim(), localLanPin.trim())
                                    },
                                    enabled = !localPinLoading && localLanPin.length >= 4 && localHostInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary,
                                        contentColor = MaterialTheme.colorScheme.onSecondary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("direct_local_pin_submit")
                                ) {
                                    if (localPinLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onSecondary
                                        )
                                    } else {
                                        Text(
                                            text = if (useBengali) "পিন দিয়ে কানেক্ট করুন" else "Connect with PIN",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return@Box
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AnimatedVisibility(visible = !state.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                text = state.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Critical Live Alert Banner (1-tap jump to Alerts feed)
            val topCriticalAlert = state.alerts.firstOrNull { it.severity == "critical" }
            if (topCriticalAlert != null) {
                item {
                    Surface(
                        onClick = { openProgram = DirectProgram.ALERTS },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_critical_alert_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = topCriticalAlert.title.ifBlank { if (useBengali) "জরুরি অ্যালার্ট" else "Critical Alert" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (topCriticalAlert.message.isNotBlank()) {
                                    Text(
                                        text = topCriticalAlert.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = if (useBengali) "দেখুন" else "VIEW",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // 1. Pair with another account using Pairing PIN (No URL, No Gmail)
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (useBengali) "অন্য একাউন্টের ফোন যুক্ত করুন (পিন দিয়ে)"
                            else "Pair Another Account by PIN",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (useBengali) {
                                "হোস্ট ফোনের ৬ সংখ্যার পেয়ারিং পিন দিন — কোনো URL বা Gmail লাগবে না।"
                            } else {
                                "Enter the Host phone's Pairing PIN — no URL or Gmail required."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = joinPinInput,
                                onValueChange = { next -> joinPinInput = next.filter { it.isDigit() }.take(8) },
                                label = { Text(if (useBengali) "পেয়ারিং পিন" else "Pairing PIN") },
                                placeholder = { Text("482910") },
                                leadingIcon = { Icon(Icons.Filled.Pin, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        onJoinByPin(joinPinInput)
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("direct_join_pin_input")
                            )
                            IconButton(
                                onClick = onOpenQrScanner,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("direct_scan_qr_button")
                            ) {
                                Icon(
                                    Icons.Filled.QrCodeScanner,
                                    contentDescription = if (useBengali) "QR স্ক্যান" else "Scan QR",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    onJoinByPin(joinPinInput)
                                },
                                enabled = !state.isJoining && joinPinInput.length >= 4,
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("direct_join_pin_button")
                            ) {
                                if (state.isJoining) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (useBengali) "যুক্ত" else "Pair")
                                }
                            }
                        }
                    }
                }
            }

            // 2. Host Account Selector Chips (My Account + Paired Host Accounts)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (useBengali) "সংযুক্ত একাউন্ট" else "Connected Accounts",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val mySelected = state.isViewingOwnAccount
                        FilterChip(
                            selected = mySelected,
                            onClick = { onSelectHost(state.userId.orEmpty()) },
                            label = {
                                Text(
                                    if (useBengali) "আমার একাউন্ট" else "My Account",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = { Icon(Icons.Filled.AccountCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("direct_host_chip_self")
                        )
                        state.pairedHosts.forEach { host ->
                            val selected = state.selectedHostUid == host.hostUid
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectHost(host.hostUid) },
                                label = {
                                    Text(
                                        text = host.hostName.ifBlank { host.hostEmail ?: "Host" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { onRemoveHost(host.hostUid) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = if (useBengali) "সরিয়ে দিন" else "Remove",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("direct_host_chip_${host.hostUid}")
                            )
                        }
                    }
                }
            }

            // 3. Devices under Selected Host Account
            if (state.hostDevices.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Filled.PhoneAndroid,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = if (useBengali) "এখনো কোনো হোস্ট ডিভাইস পাওয়া যায়নি"
                                else "No host devices visible yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (useBengali) {
                                    "হোস্ট ফোনে Google লগইন করে Host সার্ভিস চালু করুন এবং পেয়ারিং পিন লাইভ রাখুন।"
                                } else {
                                    "Sign in with Google on the Host phone, keep Host service running, and publish its Pairing PIN."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.hostDevices, key = { it.id }) { dev ->
                    DirectDeviceCard(
                        device = dev,
                        selected = dev.id == state.activeDevice?.id,
                        lanConnected = dev.id == state.activeDevice?.id && state.lanConnected,
                        useBengali = useBengali,
                        onSelect = { onSelectDevice(dev.id) }
                    )
                }
            }

            // 3.5. Live Screen & Camera Preview Thumbnails (when active or frame received)
            item {
                DirectLiveOverviewStrip(
                    state = state,
                    useBengali = useBengali,
                    onOpenProgram = { prog -> openProgram = prog }
                )
            }

            // 4. A-to-Z Full-Screen Program Launcher Grid
            item {
                val activeDev = state.activeDevice
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (useBengali) "সব রিমোট প্রোগ্রাম (ফুল স্ক্রিন)" else "All Remote Programs (Full Screen)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (useBengali) "ট্যাপ করুন" else "Tap to open",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val allPrograms = remember { DirectProgram.entries }
                    allPrograms.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { prog ->
                                val isLive = when (prog) {
                                    DirectProgram.SCREEN -> activeDev?.screenMonitoring == true
                                    DirectProgram.CAMERA -> activeDev?.cameraStreaming == true
                                    DirectProgram.MIC -> activeDev?.micActive == true
                                    DirectProgram.ALERTS -> state.alerts.any { it.severity == "critical" }
                                    DirectProgram.TOOLS -> false
                                    DirectProgram.FILES -> state.fileRoots.isNotEmpty()
                                    DirectProgram.RECORDINGS -> state.recordings.isNotEmpty()
                                    DirectProgram.MACROS -> state.macros.isNotEmpty()
                                    DirectProgram.SECURITY -> activeDev?.sirenActive == true
                                    DirectProgram.EMI -> activeDev?.emiLocked == true || state.emiSnapshot.locked
                                    DirectProgram.LOCATION -> activeDev?.gpsLat != null && activeDev.gpsLon != null
                                    DirectProgram.DEVICE -> activeDev?.online == true
                                    DirectProgram.TERMINAL -> false
                                    DirectProgram.LOGS -> state.commandLogs.any { it.status == "PENDING" }
                                }
                                val badgeText = when (prog) {
                                    DirectProgram.SCREEN -> if (isLive) (if (useBengali) "চালু" else "LIVE") else ""
                                    DirectProgram.CAMERA -> if (isLive) (if (useBengali) "চালু" else "LIVE") else ""
                                    DirectProgram.MIC -> if (state.micListening) (if (useBengali) "শুনছে" else "LISTEN") else if (isLive) (if (useBengali) "চালু" else "LIVE") else ""
                                    DirectProgram.ALERTS -> if (state.alerts.isNotEmpty()) "${state.alerts.size}" else ""
                                    DirectProgram.TOOLS -> if (state.installedApps.isNotEmpty()) "${state.installedApps.size}" else ""
                                    DirectProgram.FILES -> if (state.fileRoots.isNotEmpty()) "${state.fileRoots.size}" else ""
                                    DirectProgram.RECORDINGS -> if (state.recordings.isNotEmpty()) "${state.recordings.size}" else ""
                                    DirectProgram.MACROS -> if (state.macros.isNotEmpty()) "${state.macros.size}" else ""
                                    DirectProgram.SECURITY -> if (isLive) (if (useBengali) "সাইরেন" else "SIREN") else ""
                                    DirectProgram.EMI -> if (isLive) "LOCK" else ""
                                    DirectProgram.LOCATION -> if (isLive) "GPS" else ""
                                    DirectProgram.DEVICE -> activeDev?.let { "${it.batteryPercent}%" } ?: ""
                                    DirectProgram.TERMINAL -> "CLI"
                                    DirectProgram.LOGS -> if (state.commandLogs.isNotEmpty()) "${state.commandLogs.size}" else ""
                                }
                                ProgramLauncherTile(
                                    program = prog,
                                    isActive = isLive,
                                    badge = badgeText,
                                    useBengali = useBengali,
                                    onClick = { openProgram = prog },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // 5. My Pairing PIN Sharing Card (so THIS phone can also be controlled by another account!)
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (useBengali) "এই ফোনের পেয়ারিং পিন" else "This Phone's Pairing PIN",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (state.myPinPublished) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = if (state.myPinPublished) {
                                        if (useBengali) "লাইভ (${state.myPinControllersCount})" else "LIVE (${state.myPinControllersCount})"
                                    } else {
                                        if (useBengali) "অফলাইন" else "OFF"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.myPinPublished) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = state.myPairingPin.ifBlank { "------" },
                                style = MaterialTheme.typography.headlineMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (state.myPairingPin.isNotBlank()) showShareQrDialog = true
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("direct_share_qr_button")
                            ) {
                                Icon(Icons.Filled.QrCode2, contentDescription = if (useBengali) "QR দেখান" else "Show QR")
                            }
                            IconButton(
                                onClick = {
                                    if (state.myPairingPin.isNotBlank()) copyText("Pairing PIN", state.myPairingPin)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("direct_copy_my_pin")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = if (useBengali) "কপি" else "Copy")
                            }
                            IconButton(
                                onClick = onRotateMyPin,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("direct_rotate_my_pin")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = if (useBengali) "নতুন পিন" else "New PIN")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onPublishMyPin,
                                enabled = !state.isPublishingPin,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("direct_publish_pin_button")
                            ) {
                                if (state.isPublishingPin) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Text(if (useBengali) "পিন লাইভ করুন" else "Publish PIN")
                                }
                            }
                            if (state.myPinControllersCount > 0) {
                                OutlinedButton(
                                    onClick = onRevokeControllers,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("direct_revoke_controllers_button")
                                ) {
                                    Text(if (useBengali) "বাতিল" else "Revoke")
                                }
                            }
                        }
                    }
                }
            }

            // 6. Live Command Log
            if (state.commandLogs.isNotEmpty()) {
                item {
                    Text(
                        text = if (useBengali) "সাম্প্রতিক কমান্ড রেজাল্ট" else "Recent Command Results",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(state.commandLogs.take(10), key = { it.id }) { cmd ->
                    DirectCommandLogCard(cmd = cmd)
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DirectDeviceCard(
    device: CloudDeviceRecord,
    selected: Boolean,
    lanConnected: Boolean = false,
    useBengali: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("direct_device_card_${device.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.PhoneAndroid,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = device.deviceName.ifBlank { device.deviceModel },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${device.deviceModel} • ${device.androidVersion}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Filled.BatteryChargingFull,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${device.batteryPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            val metaParts = buildList {
                if (lanConnected) add("LAN FAST")
                if (device.online) add(if (useBengali) "অনলাইন" else "Online")
                if (!device.localIp.isNullOrBlank()) add("IP: ${device.localIp}")
                if (device.gpsLat != null && device.gpsLon != null) {
                    add("%.4f, %.4f".format(device.gpsLat, device.gpsLon))
                }
                if (device.sirenActive) add(if (useBengali) "অ্যালার্ম চালু" else "SIREN")
                if (device.cameraStreaming) add(if (useBengali) "ক্যামেরা" else "CAM")
                if (device.screenMonitoring) add(if (useBengali) "স্ক্রিন" else "SCR")
                if (device.micActive) add(if (useBengali) "মাইক" else "MIC")
                if (device.shizukuReady) add("Shizuku")
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!device.lastEvent.isNullOrBlank()) {
                Text(
                    text = device.lastEvent,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ProgramLauncherTile(
    program: DirectProgram,
    isActive: Boolean,
    badge: String,
    useBengali: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .heightIn(min = 104.dp)
            .testTag(program.testTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = program.icon,
                        contentDescription = null,
                        tint = if (isActive) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(9.dp)
                    )
                }
                if (badge.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isActive) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (useBengali) program.titleBn else program.titleEn,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (useBengali) program.subtitleBn else program.subtitleEn,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DirectCommandLogCard(cmd: DirectCommandRecord) {
    val badgeColor = when (cmd.status) {
        "DONE" -> MaterialTheme.colorScheme.primary
        "FAILED" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (!cmd.commandText.isNullOrBlank()) "${cmd.type}: ${cmd.commandText}" else cmd.type,
                    style = MaterialTheme.typography.labelMedium,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
