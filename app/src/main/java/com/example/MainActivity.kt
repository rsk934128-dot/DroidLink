package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.auth.onGoogleSignInClicked
import com.example.data.auth.signOutFromGoogle
import com.example.data.auth.verifyFirebaseSessionToken
import com.example.data.remote.CloudDeviceRecord
import com.example.data.remote.CloudRecordingLog
import com.example.data.remote.CloudUiState
import com.example.data.remote.FirebaseCloudRepository
import com.example.ui.AppStrings
import com.example.ui.CloudSyncViewModel
import com.example.ui.DroidLinkViewModel
import com.example.ui.RemoteControllerViewModel
import com.example.ui.screens.ActiveViewerDrawerContainer
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CalculatorLockScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.NetworkMapScreen
import com.example.ui.screens.PortalScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.RecordingsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TopBarActiveViewersButton
import com.example.ui.screens.WebRtcSignalDialog
import com.example.ui.screens.WebRtcSignalIndicator
import com.example.ui.screens.controller.PartitionSwitcherBar
import com.example.ui.screens.controller.RemoteControllerShell
import com.example.ui.theme.DroidLinkTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Routes {
    const val ROUTE_DASHBOARD = "dashboard"
    const val ROUTE_PORTAL = "portal"
    const val ROUTE_MAP = "network_map"
    const val ROUTE_ADMIN = "admin"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_QR_SCANNER = "qr_scanner"
    const val ROUTE_RECORDINGS = "recordings"
}

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    companion object {
        val fileGrantTriggerNonce = MutableStateFlow(0)
    }

    private var pendingPermissionAction: String? = null
    private var activeFloatingActionMode: android.view.ActionMode? = null

    private fun finishActiveFloatingActionMode() {
        val mode = activeFloatingActionMode ?: return
        activeFloatingActionMode = null
        runCatching { mode.finish() }
    }

    override fun onActionModeStarted(mode: android.view.ActionMode?) {
        super.onActionModeStarted(mode)
        if (mode?.type == android.view.ActionMode.TYPE_FLOATING) {
            activeFloatingActionMode = mode
        }
    }

    override fun onActionModeFinished(mode: android.view.ActionMode?) {
        if (activeFloatingActionMode === mode) {
            activeFloatingActionMode = null
        }
        super.onActionModeFinished(mode)
    }

    override fun onPause() {
        finishActiveFloatingActionMode()
        super.onPause()
    }

    override fun onDestroy() {
        finishActiveFloatingActionMode()
        super.onDestroy()
    }

    private val deepLinkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted && action != null) {
            executeActionTarget(action)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
        setContent {
            val mainViewModel: DroidLinkViewModel = viewModel()
            val rootSettings by mainViewModel.settings.collectAsStateWithLifecycle()
            val useDarkTheme = rootSettings.useDarkTheme
            LaunchedEffect(useDarkTheme) {
                runCatching {
                    enableEdgeToEdge(
                        statusBarStyle = if (useDarkTheme) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        },
                        navigationBarStyle = if (useDarkTheme) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        }
                    )
                }
            }
            DroidLinkTheme(darkTheme = useDarkTheme) {
                DroidLinkRoot(viewModel = mainViewModel)
            }
        }
        runCatching { handleActionDeepLink(intent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleActionDeepLink(intent)
    }

    private fun handleActionDeepLink(incoming: Intent?) {
        val uri = incoming?.data ?: return
        if (!uri.scheme.equals("droidlink", ignoreCase = true) ||
            !uri.host.equals("action", ignoreCase = true)
        ) {
            return
        }
        val target = uri.path.orEmpty().trim('/').lowercase()
        // Consume once so config/theme recreation never replays background moveTaskToBack()
        incoming.data = null
        executeActionTarget(target)
    }

    private fun executeActionTarget(target: String) {
        val decor = window?.decorView
        when (target) {
            "screen" -> {
                if (!com.example.service.ServiceStateBus.state.value.isScreenMonitoring) {
                    runCatching {
                        startActivity(Intent(this, com.example.service.ScreenConsentActivity::class.java))
                    }
                } else {
                    decor?.postDelayed({ runCatching { moveTaskToBack(true) } }, 200L)
                }
            }
            "accessibility" -> {
                com.example.ui.screens.openAccessibilitySettings(this)
            }
            "admin" -> {
                runCatching {
                    startActivity(com.example.service.DroidLinkDeviceAdminReceiver.buildActivateIntent(this))
                }
            }
            "camera" -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching {
                        com.example.service.RemoteCameraService.start(applicationContext, fromBridge = true)
                    }
                    awaitServiceAndReturnToBrowser(decor) {
                        com.example.service.ServiceStateBus.state.value.isCameraStreaming
                    }
                } else {
                    pendingPermissionAction = "camera"
                    deepLinkPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }
            "mic" -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching {
                        com.example.service.RemoteMicService.start(applicationContext, fromBridge = true)
                    }
                    awaitServiceAndReturnToBrowser(decor) {
                        com.example.service.ServiceStateBus.state.value.isMicExchangeActive
                    }
                } else {
                    pendingPermissionAction = "mic"
                    deepLinkPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            "rec" -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching {
                        com.example.service.CallRecorderService.start(
                            applicationContext,
                            com.example.data.model.CallMode.ONLINE_VOIP,
                            fromBridge = true
                        )
                    }
                    awaitServiceAndReturnToBrowser(decor) {
                        com.example.service.ServiceStateBus.state.value.isCallRecording
                    }
                } else {
                    pendingPermissionAction = "rec"
                    deepLinkPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            "files" -> {
                fileGrantTriggerNonce.value = fileGrantTriggerNonce.value + 1
            }
        }
    }

    private fun awaitServiceAndReturnToBrowser(
        decor: android.view.View?,
        attempt: Int = 0,
        isReady: () -> Boolean
    ) {
        if (decor == null) return
        if (isReady()) {
            decor.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    runCatching { moveTaskToBack(true) }
                }
            }, 220L)
        } else if (attempt < 24) {
            decor.postDelayed({ awaitServiceAndReturnToBrowser(decor, attempt + 1, isReady) }, 100L)
        }
    }
}

private fun safeFirebaseAuth(): FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()

@Composable
fun DroidLinkRoot(viewModel: DroidLinkViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) {
        runCatching { CredentialManager.create(context) }.getOrNull()
    }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var currentUser by remember { mutableStateOf(safeFirebaseAuth()?.currentUser) }
    var lastCrashReport by remember { mutableStateOf(DroidLinkApp.peekLastCrashReport(context)) }
    var copiedCrashReport by remember { mutableStateOf(false) }

    lastCrashReport?.takeIf { it.isNotBlank() }?.let { report ->
        AlertDialog(
            onDismissRequest = {
                DroidLinkApp.clearLastCrashReport(context)
                lastCrashReport = null
            },
            modifier = Modifier.testTag("startup_crash_report_dialog"),
            title = {
                Text(
                    text = if (settings.useBengaliUi) "আগের অ্যাপ ক্র্যাশ রিপোর্ট" else "Previous App Crash Report",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (settings.useBengaliUi) {
                            "আগের বার অ্যাপটি বন্ধ হওয়ার কারণ নিচে পাওয়া গেছে:"
                        } else {
                            "Captured error from the previous unexpected stop:"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = report,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        runCatching {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("DroidLink Crash", report))
                            copiedCrashReport = true
                        }
                    },
                    modifier = Modifier.testTag("crash_dialog_copy_button")
                ) {
                    Text(
                        if (copiedCrashReport) {
                            if (settings.useBengaliUi) "কপি হয়েছে" else "Copied"
                        } else {
                            if (settings.useBengaliUi) "কপি করুন" else "Copy"
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        DroidLinkApp.clearLastCrashReport(context)
                        lastCrashReport = null
                    },
                    modifier = Modifier.testTag("crash_dialog_dismiss_button")
                ) {
                    Text(if (settings.useBengaliUi) "বন্ধ করুন" else "Dismiss")
                }
            }
        )
    }

    LaunchedEffect(settings.emiLocked) {
        if (settings.emiLocked && !com.example.service.EmiKioskLockActivity.isShowing) {
            runCatching { com.example.service.EmiLockManager.launchKioskLockScreen(context, settings) }
        }
    }

    DisposableEffect(Unit) {
        val firebaseAuth = safeFirebaseAuth()
        if (firebaseAuth == null) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            firebaseAuth.addAuthStateListener(listener)
            onDispose { runCatching { firebaseAuth.removeAuthStateListener(listener) } }
        }
    }

    var unlockedCalculatorSession by rememberSaveable { mutableStateOf(false) }
    val latestSettings by rememberUpdatedState(settings)

    DisposableEffect(lifecycleOwner, credentialManager) {
        val observer = LifecycleEventObserver { _, event ->
            val firebaseAuth = safeFirebaseAuth()
            if (event == Lifecycle.Event.ON_STOP &&
                latestSettings.calculatorLockEnabled &&
                latestSettings.calculatorPinHash.isNotBlank() &&
                latestSettings.calculatorAutoLockOnBg
            ) {
                unlockedCalculatorSession = false
            }
            if (event == Lifecycle.Event.ON_START && firebaseAuth?.currentUser != null) {
                verifyFirebaseSessionToken(
                    context = context,
                    credentialManager = credentialManager,
                    scope = coroutineScope,
                    onSessionValid = {
                        currentUser = safeFirebaseAuth()?.currentUser
                    },
                    onSessionInvalid = {
                        currentUser = null
                        viewModel.signOutLocalAccount()
                    }
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var hostUnlockedWithPin by rememberSaveable { mutableStateOf(false) }

    val shouldShowCalculatorLock =
        settings.calculatorLockEnabled &&
            settings.calculatorPinHash.isNotBlank() &&
            !unlockedCalculatorSession
    if (shouldShowCalculatorLock) {
        CalculatorLockScreen(
            pinSalt = settings.calculatorPinSalt,
            pinHash = settings.calculatorPinHash,
            onUnlock = { unlockedCalculatorSession = true }
        )
        return
    }

    val controllerVm: RemoteControllerViewModel = viewModel()
    val isControllerPartition = settings.activeAppPartition == "CONTROLLER"

    if (isControllerPartition) {
        RemoteControllerShell(
            controllerVm = controllerVm,
            useBengali = settings.useBengaliUi,
            useDarkTheme = settings.useDarkTheme,
            onToggleTheme = { viewModel.toggleTheme() },
            onToggleLanguage = { viewModel.toggleLanguage() },
            onSwitchToHost = { viewModel.setActiveAppPartition("HOST") }
        )
        return
    }

    val user = currentUser
    val isSignedIn = user != null || settings.loggedInAccountEmail.isNotBlank() || hostUnlockedWithPin
    if (!isSignedIn) {
        AuthScreen(
            useBengali = settings.useBengaliUi,
            useDarkTheme = settings.useDarkTheme,
            savedVercelUrl = settings.vercelRelayUrl,
            savedEmail = settings.pairedAccountEmail,
            savedPairingPin = settings.pairingPin,
            onToggleLanguage = { viewModel.toggleLanguage() },
            onToggleTheme = { viewModel.toggleTheme() },
            onAuthSuccess = {
                currentUser = safeFirebaseAuth()?.currentUser
            },
            onHostPinUnlock = {
                hostUnlockedWithPin = true
                runCatching { com.example.service.WebPortalService.start(context) }
            },
            onGmailPasswordSubmit = { email, password, isRegister, vercelUrl, name, skipWebsiteCheck, onResult ->
                viewModel.authenticateWithGmailPassword(
                    email = email,
                    password = password,
                    isRegister = isRegister,
                    vercelUrl = vercelUrl,
                    displayName = name,
                    skipWebsiteCheck = skipWebsiteCheck,
                    onResult = onResult
                )
            },
            onSwitchToController = { viewModel.setActiveAppPartition("CONTROLLER") }
        )
    } else {
        val sessionKey = user?.uid ?: if (hostUnlockedWithPin) "local_pin_host" else "local:${settings.loggedInAccountEmail}"
        key(sessionKey) {
            DroidLinkAuthenticatedShell(
                viewModel = viewModel,
                firebaseUserId = user?.uid,
                userEmail = user?.email?.takeIf { it.isNotBlank() }
                    ?: settings.loggedInAccountEmail.ifBlank { "Local PIN Host" },
                userDisplayName = user?.displayName?.takeIf { it.isNotBlank() }
                    ?: settings.loggedInAccountName.ifBlank { "Local Host" },
                onFirebaseAuthUpdated = {
                    val refreshed = safeFirebaseAuth()?.currentUser
                    currentUser = refreshed
                    if (refreshed == null) {
                        hostUnlockedWithPin = false
                    }
                },
                onLockAppNow = { unlockedCalculatorSession = false },
                onCalculatorUnlockedSession = { unlockedCalculatorSession = true }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DroidLinkAuthenticatedShell(
    viewModel: DroidLinkViewModel,
    firebaseUserId: String?,
    userEmail: String,
    userDisplayName: String,
    onFirebaseAuthUpdated: () -> Unit,
    onLockAppNow: () -> Unit = {},
    onCalculatorUnlockedSession: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) {
        runCatching { CredentialManager.create(context) }.getOrNull()
    }

    val cloudViewModel: CloudSyncViewModel? = if (!firebaseUserId.isNullOrBlank()) {
        val firestoreDb = remember(firebaseUserId) {
            runCatching {
                FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
            }.getOrNull()
        }
        if (firestoreDb != null) {
            viewModel(
                key = firebaseUserId,
                factory = viewModelFactory {
                    initializer {
                        CloudSyncViewModel(FirebaseCloudRepository(firestoreDb), firebaseUserId)
                    }
                }
            )
        } else {
            null
        }
    } else {
        null
    }

    val emptyDevicesFlow = remember {
        MutableStateFlow<CloudUiState<List<CloudDeviceRecord>>>(CloudUiState.Success(emptyList()))
    }
    val emptyRecordingsFlow = remember {
        MutableStateFlow<CloudUiState<List<CloudRecordingLog>>>(CloudUiState.Success(emptyList()))
    }
    val emptySyncErrorFlow = remember { MutableStateFlow<String?>(null) }
    val emptyUploadingIdsFlow = remember { MutableStateFlow<Set<String>>(emptySet()) }
    val emptyBackupMsgFlow = remember { MutableStateFlow<String?>(null) }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val restorePlan by viewModel.restorePlan.collectAsStateWithLifecycle()
    val shizukuStatus by com.example.shizuku.ShizukuManager.status.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val networkSearch by viewModel.networkSearch.collectAsStateWithLifecycle()
    val cloudDevicesState by (cloudViewModel?.devicesState ?: emptyDevicesFlow).collectAsStateWithLifecycle()
    val cloudRecordingsState by (cloudViewModel?.recordingsState ?: emptyRecordingsFlow).collectAsStateWithLifecycle()
    val lastSyncError by (cloudViewModel?.lastSyncError ?: emptySyncErrorFlow).collectAsStateWithLifecycle()
    val audioUploadingIds by (cloudViewModel?.audioUploadingIds ?: emptyUploadingIdsFlow).collectAsStateWithLifecycle()
    val lastBackupMessage by (cloudViewModel?.lastBackupMessage ?: emptyBackupMsgFlow).collectAsStateWithLifecycle()

    val strings = AppStrings.forLang(settings.useBengaliUi)

    val batteryState by produceState(initialValue = 100 to false) {
        while (true) {
            val snapshot = runCatching {
                val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val pct = if (level >= 0 && scale > 0) {
                    ((level * 100f) / scale).toInt().coerceIn(0, 100)
                } else {
                    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                    bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 100
                }
                pct to charging
            }.getOrDefault(100 to false)
            value = snapshot
            delay(15_000L)
        }
    }
    val batteryPct = batteryState.first
    val isBatteryCharging = batteryState.second
    val isLowBatteryAlertActive = settings.lowBatteryAlertEnabled && batteryPct < settings.lowBatteryThresholdPercent
    var dismissedBatThreshold by rememberSaveable { mutableStateOf(-1) }
    LaunchedEffect(isLowBatteryAlertActive, settings.lowBatteryThresholdPercent) {
        if (!isLowBatteryAlertActive) {
            dismissedBatThreshold = -1
        }
    }
    var lastAlertedLowBattery by remember { mutableStateOf(false) }
    LaunchedEffect(isLowBatteryAlertActive, settings.lowBatteryThresholdPercent) {
        if (isLowBatteryAlertActive && !lastAlertedLowBattery) {
            lastAlertedLowBattery = true
            if (!settings.audioAlertsMuted) {
                var tg: ToneGenerator? = null
                try {
                    tg = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75) }.getOrNull()
                    if (tg != null) {
                        tg.startTone(ToneGenerator.TONE_PROP_BEEP, 220)
                        delay(260L)
                    }
                } finally {
                    runCatching { tg?.release() }
                }
            }
            val alertText = "${strings.lowBatBannerTitle}: $batteryPct% (< ${settings.lowBatteryThresholdPercent}%)"
            snackbarHostState.showSnackbar(alertText)
        } else if (!isLowBatteryAlertActive) {
            lastAlertedLowBattery = false
        }
    }
    val deviceModel = remember { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
    val androidVersion = remember { Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString() }

    LaunchedEffect(
        firebaseUserId,
        settings.deviceId,
        settings.deviceName,
        settings.vercelRelayUrl,
        permissions.accessibility,
        liveState.isPortalRunning
    ) {
        if (cloudViewModel != null && settings.deviceId.isNotBlank()) {
            cloudViewModel.syncCurrentDevice(
                deviceId = settings.deviceId,
                deviceName = settings.deviceName,
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                online = liveState.isPortalRunning || liveState.isOnline,
                batteryPercent = batteryPct,
                accessibilityReady = permissions.accessibility,
                vercelUrl = settings.vercelRelayUrl
            )
        }
    }

    LaunchedEffect(firebaseUserId, recordings, settings.deviceId, settings.deviceName) {
        if (cloudViewModel != null && settings.deviceId.isNotBlank() && recordings.isNotEmpty()) {
            cloudViewModel.syncRecordingsMetadata(
                recordings = recordings,
                deviceId = settings.deviceId,
                deviceName = settings.deviceName
            )
        }
    }

    LaunchedEffect(firebaseUserId, userEmail) {
        if (userEmail.isNotBlank()) {
            viewModel.ensurePairedEmail(userEmail)
        }
    }

    LaunchedEffect(lastSyncError) {
        lastSyncError?.let { err ->
            snackbarHostState.showSnackbar(err)
        }
    }

    LaunchedEffect(lastBackupMessage) {
        lastBackupMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            cloudViewModel?.clearBackupMessage()
        }
    }

    // Refresh permission and accessibility status whenever user returns to app or service binds/unbinds
    LaunchedEffect(liveState.isAccessibilityEnabled) {
        viewModel.refreshPermissions()
    }
    val currentLiveState by rememberUpdatedState(liveState)
    val currentSettings by rememberUpdatedState(settings)
    var autoRestoreActive by remember { mutableStateOf(false) }
    var restoreCardDismissed by rememberSaveable { mutableStateOf(false) }
    var attemptedRestoreSteps by remember {
        mutableStateOf(emptySet<com.example.service.PermissionRestoreStep>())
    }
    var restoreResumeNonce by remember { mutableStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                com.example.shizuku.ShizukuManager.refreshStatus(context)
                if (autoRestoreActive) {
                    restoreResumeNonce++
                }
                if (currentLiveState.isPortalRunning || com.example.service.WebPortalService.isServiceActive) {
                    com.example.service.WebPortalService.refreshPrivilegedCapabilities(context)
                } else if (currentSettings.keepAlwaysOn) {
                    viewModel.startWebPortal()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val lastCrash = DroidLinkApp.peekLastCrashReport(context)
        if (!lastCrash.isNullOrBlank()) {
            val firstLine = lastCrash.lineSequence().firstOrNull().orEmpty().take(90)
            com.example.service.ServiceStateBus.setLastWebEvent("Recovered from prior error: $firstLine")
        }
    }

    LaunchedEffect(feedback.message) {
        feedback.message?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    val activity = context as? android.app.Activity
    val askedPermPrefs = remember(context) {
        context.getSharedPreferences("droidlink_perm_asked", Context.MODE_PRIVATE)
    }
    var lastSinglePermission by remember { mutableStateOf<String?>(null) }

    // Runtime permission launchers (Permissions only; remote tools run from Website)
    val allRuntimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshPermissions()
        com.example.service.WebPortalService.refreshPrivilegedCapabilities(context)
        val essentialPerms = setOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val deniedEssential = results.filter { (perm, granted) ->
            !granted && perm in essentialPerms
        }.keys
        if (deniedEssential.isNotEmpty() && activity != null) {
            val permanentlyDenied = deniedEssential.any { perm ->
                askedPermPrefs.getBoolean("asked_$perm", false) &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
            }
            if (permanentlyDenied) {
                viewModel.showMessage(
                    if (settings.useBengaliUi) "ফোনের App Info -> Permissions থেকে অনুমতি চালু করে 'While using app' দিন"
                    else "Enable Permissions in App Info -> Permissions (select While using app)"
                )
            }
        }
        if (autoRestoreActive) {
            restoreResumeNonce++
        }
    }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        com.example.service.WebPortalService.refreshPrivilegedCapabilities(context)
        val requested = lastSinglePermission
        if (!granted) {
            val permanentlyDenied = requested != null && activity != null &&
                askedPermPrefs.getBoolean("asked_$requested", false) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, requested)
            if (permanentlyDenied) {
                viewModel.showMessage(
                    if (settings.useBengaliUi) "অ্যান্ড্রয়েড পপআপ বন্ধ করেছে — App Info -> Permissions থেকে চালু করুন"
                    else "OS dialog suppressed — enable permission in App Info -> Permissions"
                )
                com.example.ui.screens.openAppInfoSettings(context)
            } else {
                viewModel.showMessage(
                    if (settings.useBengaliUi) "ওয়েবসাইট রিমোটের জন্য এই পারমিশন প্রয়োজন"
                    else "Permission needed for Website remote access"
                )
            }
        }
    }

    val phoneStateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshPermissions()
        val phoneOk = results[Manifest.permission.READ_PHONE_STATE] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (phoneOk && micOk) {
            viewModel.setAutoRecordCalls(true)
        } else {
            viewModel.setAutoRecordCalls(false)
            val permanentlyDenied = activity != null && (
                (!phoneOk && askedPermPrefs.getBoolean("asked_${Manifest.permission.READ_PHONE_STATE}", false) &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_PHONE_STATE)) ||
                    (!micOk && askedPermPrefs.getBoolean("asked_${Manifest.permission.RECORD_AUDIO}", false) &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO))
                )
            if (permanentlyDenied) {
                viewModel.showMessage(
                    if (settings.useBengaliUi) "App Info -> Permissions থেকে Phone এবং Microphone অনুমতি দিন"
                    else "Grant Phone & Microphone in App Info -> Permissions"
                )
                com.example.ui.screens.openAppInfoSettings(context)
            } else {
                viewModel.showMessage("Phone State & Microphone permissions required")
            }
        }
    }

    var fileManagerRefreshNonce by remember { mutableStateOf(0) }
    val remoteFileGrantNonce by MainActivity.fileGrantTriggerNonce.collectAsStateWithLifecycle()

    val openDocumentTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val res = com.example.service.StorageFileManager.persistFolderGrant(context, uri)
            viewModel.refreshPermissions()
            com.example.service.WebPortalService.refreshPrivilegedCapabilities(context)
            fileManagerRefreshNonce++
            res.onSuccess { label ->
                viewModel.showMessage(
                    if (settings.useBengaliUi) "ফোল্ডার যুক্ত হয়েছে: $label"
                    else "Folder access granted: $label"
                )
            }.onFailure { err ->
                viewModel.showMessage(
                    err.localizedMessage ?: if (settings.useBengaliUi) "ফোল্ডার এক্সেস দেওয়া যায়নি" else "Could not persist folder access"
                )
            }
        }
    }

    val openMultipleDocumentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val res = com.example.service.StorageFileManager.persistDocumentGrants(context, uris)
            viewModel.refreshPermissions()
            com.example.service.WebPortalService.refreshPrivilegedCapabilities(context)
            fileManagerRefreshNonce++
            res.onSuccess { count ->
                viewModel.showMessage(
                    if (settings.useBengaliUi) "${count}টি ফাইল ফাইল ম্যানেজারে যুক্ত হয়েছে"
                    else "Added $count file(s) to File Manager"
                )
            }.onFailure { err ->
                viewModel.showMessage(err.localizedMessage ?: "Could not add selected files")
            }
        }
    }

    LaunchedEffect(remoteFileGrantNonce) {
        if (remoteFileGrantNonce > 0) {
            runCatching {
                openDocumentTreeLauncher.launch(
                    com.example.service.StorageFileManager.buildExternalStorageInitialUri()
                )
            }
        }
    }

    val requestAllPermissions: () -> Unit = {
        val perms = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.CAMERA)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.READ_PHONE_STATE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.READ_PHONE_NUMBERS)
                }
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (!settings.hideMobileNotifications &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        if (perms.isNotEmpty()) {
            askedPermPrefs.edit().apply {
                perms.forEach { p -> putBoolean("asked_$p", true) }
            }.apply()
            allRuntimePermissionsLauncher.launch(perms)
        } else {
            viewModel.markPermissionsGrantedOnce()
            viewModel.refreshPermissions()
        }
    }

    val readCurrentSnapshotNow: () -> com.example.ui.PermissionSnapshot = {
        val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val loc = com.example.service.DeviceTelemetryHelper.hasLocationPermission(context)
        val notif = com.example.service.NotificationHelper.isSystemNotificationsEnabled(context)
        val access = com.example.service.RemoteControlAccessibilityService.isServiceBound()
        val batSnap = com.example.service.DeviceTelemetryHelper.readBatteryOptimizationSnapshot(context)
        val autoRevokeOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.packageManager.isAutoRevokeWhitelisted }.getOrDefault(true)
        } else {
            true
        }
        com.example.ui.PermissionSnapshot(
            camera = cam,
            microphone = mic,
            phoneState = phone,
            location = loc,
            notifications = notif,
            accessibility = access,
            batteryUnrestricted = batSnap.batteryUnrestricted,
            powerSaveMode = batSnap.powerSaveMode,
            autoRevokeExempt = autoRevokeOk
        )
    }

    val advanceAutoRestore: () -> Unit = {
        val freshSnap = readCurrentSnapshotNow()
        val profile = com.example.service.PermissionProfileStore.loadProfile(context)
        val planNow = com.example.service.PermissionProfileStore.computeRestorePlan(
            profile = profile,
            current = freshSnap,
            hideMobileNotifications = currentSettings.hideMobileNotifications
        )
        when {
            !planNow.hasPendingRestore -> {
                autoRestoreActive = false
                attemptedRestoreSteps = emptySet()
                restoreCardDismissed = false
                viewModel.showMessage(strings.permRestoreDoneMsg)
            }
            planNow.missingRuntimePermissions.isNotEmpty() &&
                com.example.service.PermissionRestoreStep.RUNTIME !in attemptedRestoreSteps -> {
                attemptedRestoreSteps = attemptedRestoreSteps + com.example.service.PermissionRestoreStep.RUNTIME
                val perms = planNow.missingRuntimePermissions.toTypedArray()
                askedPermPrefs.edit().apply {
                    perms.forEach { p -> putBoolean("asked_$p", true) }
                }.apply()
                allRuntimePermissionsLauncher.launch(perms)
            }
            planNow.needsBatteryUnrestricted &&
                com.example.service.PermissionRestoreStep.BATTERY !in attemptedRestoreSteps -> {
                attemptedRestoreSteps = attemptedRestoreSteps + com.example.service.PermissionRestoreStep.BATTERY
                com.example.ui.screens.openBatteryOptimizationSettings(context)
            }
            planNow.needsAutoRevokeExempt &&
                com.example.service.PermissionRestoreStep.AUTO_REVOKE !in attemptedRestoreSteps -> {
                attemptedRestoreSteps = attemptedRestoreSteps + com.example.service.PermissionRestoreStep.AUTO_REVOKE
                com.example.ui.screens.openAutoRevokeSettings(context)
            }
            planNow.needsAccessibility &&
                com.example.service.PermissionRestoreStep.ACCESSIBILITY !in attemptedRestoreSteps -> {
                attemptedRestoreSteps = attemptedRestoreSteps + com.example.service.PermissionRestoreStep.ACCESSIBILITY
                com.example.ui.screens.openAccessibilitySettings(context)
            }
            else -> {
                autoRestoreActive = false
                attemptedRestoreSteps = emptySet()
            }
        }
    }

    val startAutoRestore: () -> Unit = {
        restoreCardDismissed = false
        attemptedRestoreSteps = emptySet()
        autoRestoreActive = true
        advanceAutoRestore()
    }

    val dismissAutoRestore: () -> Unit = {
        autoRestoreActive = false
        attemptedRestoreSteps = emptySet()
        restoreCardDismissed = true
    }

    val openShizukuAction: () -> Unit = {
        com.example.shizuku.ShizukuManager.openShizukuApp(context)
    }

    val requestShizukuPermissionAction: () -> Unit = {
        val requested = com.example.shizuku.ShizukuManager.requestPermission(context)
        if (!requested) {
            viewModel.showMessage(strings.shizukuNotRunningBadge)
        }
    }

    val shizukuAutoGrantAndBoostAction: () -> Unit = {
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.example.shizuku.ShizukuManager.applyMaxPerformanceAndPermissions(context)
            }
            viewModel.refreshPermissions()
            result.onSuccess { summary ->
                viewModel.showMessage("${strings.shizukuAutoSetupDoneMsg} ($summary)")
            }.onFailure { err ->
                viewModel.showMessage(err.message ?: strings.shizukuNotRunningBadge)
            }
        }
    }

    val shizukuBoostOnlyAction: () -> Unit = {
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.example.shizuku.ShizukuManager.applyKeepAliveBoost(context)
            }
            result.onSuccess { summary ->
                viewModel.showMessage("${strings.shizukuBoostDoneMsg} ($summary)")
            }.onFailure { err ->
                viewModel.showMessage(err.message ?: strings.shizukuNotRunningBadge)
            }
        }
    }

    LaunchedEffect(restoreResumeNonce) {
        if (restoreResumeNonce > 0 && autoRestoreActive) {
            delay(350L)
            if (autoRestoreActive) {
                advanceAutoRestore()
            }
        }
    }

    // Automatically detect restored backup profile on first launch after reinstall:
    // if Shizuku is already privileged active, restore permissions silently without popups;
    // otherwise fall back to the single OS runtime permission prompt once.
    LaunchedEffect(restorePlan.hasPendingRestore, shizukuStatus.isPrivilegedActive) {
        if (!restorePlan.hasPendingRestore) return@LaunchedEffect
        if (shizukuStatus.isPrivilegedActive &&
            !com.example.service.PermissionProfileStore.hasShizukuAutoGrantedThisInstall(context)
        ) {
            com.example.service.PermissionProfileStore.markShizukuAutoGrantedThisInstall(context)
            com.example.service.PermissionProfileStore.markAutoPromptedThisInstall(context)
            val result = withContext(Dispatchers.IO) {
                com.example.shizuku.ShizukuManager.applyMaxPerformanceAndPermissions(context)
            }
            viewModel.refreshPermissions()
            result.onSuccess {
                restoreCardDismissed = true
                viewModel.showMessage(strings.shizukuSilentRestoreMsg)
            }
            return@LaunchedEffect
        }
        if (shizukuStatus.running && shizukuStatus.granted && !shizukuStatus.serviceBound) {
            return@LaunchedEffect
        }
        if (!shizukuStatus.isPrivilegedActive &&
            !com.example.service.PermissionProfileStore.hasAutoPromptedThisInstall(context)
        ) {
            com.example.service.PermissionProfileStore.markAutoPromptedThisInstall(context)
            restoreCardDismissed = false
            val missingRuntime = restorePlan.missingRuntimePermissions
            if (missingRuntime.isNotEmpty()) {
                val perms = missingRuntime.toTypedArray()
                askedPermPrefs.edit().apply {
                    perms.forEach { p -> putBoolean("asked_$p", true) }
                }.apply()
                allRuntimePermissionsLauncher.launch(perms)
            }
        }
    }

    val navItems = listOf(
        NavDestinationItem(
            route = Routes.ROUTE_DASHBOARD,
            label = strings.navConsole,
            selectedIcon = Icons.Filled.Security,
            unselectedIcon = Icons.Outlined.Security,
            testTag = "nav_dashboard"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_PORTAL,
            label = strings.navPortal,
            selectedIcon = Icons.Filled.Language,
            unselectedIcon = Icons.Outlined.Language,
            testTag = "nav_portal"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_MAP,
            label = strings.navMap,
            selectedIcon = Icons.Filled.Map,
            unselectedIcon = Icons.Outlined.Map,
            testTag = "nav_map"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_ADMIN,
            label = strings.navAdmin,
            selectedIcon = Icons.Filled.AdminPanelSettings,
            unselectedIcon = Icons.Outlined.AdminPanelSettings,
            testTag = "nav_admin"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_SETTINGS,
            label = strings.navSettings,
            selectedIcon = Icons.Filled.Settings,
            unselectedIcon = Icons.Outlined.Settings,
            testTag = "nav_settings"
        )
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: Routes.ROUTE_DASHBOARD

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    var showSignalDialog by remember { mutableStateOf(false) }
    val isWebRtcLive = liveState.webrtcControlConnected ||
        liveState.webrtcScreenConnected ||
        liveState.webrtcCameraConnected ||
        liveState.webrtcMicConnected

    if (showSignalDialog) {
        WebRtcSignalDialog(
            liveState = liveState,
            strings = strings,
            onDismiss = { showSignalDialog = false }
        )
    }

    val viewerDrawerState = androidx.compose.material3.rememberDrawerState(
        initialValue = androidx.compose.material3.DrawerValue.Closed
    )
    val droidApp = remember(context) { context.applicationContext as? DroidLinkApp }
    val activeWebRtcPeers by (droidApp?.webRtcHost?.activePeersFlow
        ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val activePairedControllers by com.example.data.remote.DirectPairHostBridge
        .activeControllersFlow
        .collectAsStateWithLifecycle()
    val totalActiveViewers = activeWebRtcPeers.size + activePairedControllers.size

    ActiveViewerDrawerContainer(
        drawerState = viewerDrawerState,
        useBengali = settings.useBengaliUi,
        activePeers = activeWebRtcPeers,
        pairedControllers = activePairedControllers,
        onCloseDrawer = {
            coroutineScope.launch { viewerDrawerState.close() }
        },
        onKickPeerSession = { sessionId ->
            val kicked = droidApp?.webRtcHost?.kickPeerSession(sessionId) == true
            if (kicked) {
                com.example.data.remote.HostAuditLogStore.record(
                    context = context,
                    senderUid = firebaseUserId.orEmpty(),
                    senderEmail = "Host",
                    commandType = "kick_webrtc_peer",
                    outcome = "OK",
                    detail = "Disconnected WebRTC peer ${sessionId.take(8)}",
                    isOwner = true
                )
            }
            viewModel.showMessage(
                if (kicked) {
                    if (settings.useBengaliUi) "রিমোট পিয়ার সেশন ডিসকানেক্ট করা হয়েছে।"
                    else "Remote peer session disconnected."
                } else {
                    if (settings.useBengaliUi) "সেশনটি আগেই বন্ধ হয়ে গেছে।"
                    else "Peer session already closed."
                }
            )
        },
        onKickPairedController = { targetUid ->
            if (settings.pairingPin.isNotBlank()) {
                com.example.data.remote.DirectPairHostBridge.kickSingleController(
                    pin = settings.pairingPin,
                    targetUid = targetUid
                ) { _, msg ->
                    viewModel.showMessage(msg)
                }
            }
        },
        onKickAll = {
            val peerCount = activeWebRtcPeers.size
            droidApp?.webRtcHost?.closeAll()
            if (peerCount > 0) {
                com.example.data.remote.HostAuditLogStore.record(
                    context = context,
                    senderUid = firebaseUserId.orEmpty(),
                    senderEmail = "Host",
                    commandType = "kick_all_peers",
                    outcome = "OK",
                    detail = "Disconnected $peerCount WebRTC peer session(s)",
                    isOwner = true
                )
            }
            if (activePairedControllers.isNotEmpty() && settings.pairingPin.isNotBlank()) {
                com.example.data.remote.DirectPairHostBridge.revokeAllControllers(settings.pairingPin) { _, msg ->
                    viewModel.showMessage(msg)
                }
            } else {
                viewModel.showMessage(
                    if (settings.useBengaliUi) "সব রিমোট পিয়ার ডিসকানেক্ট করা হয়েছে।"
                    else "All remote peer sessions disconnected."
                )
            }
            coroutineScope.launch { viewerDrawerState.close() }
        }
    ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    navigationIcon = {
                        WebRtcSignalIndicator(
                            isConnected = isWebRtcLive,
                            rttMs = liveState.webrtcRttMs,
                            strings = strings,
                            onClick = { showSignalDialog = true },
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    },
                    title = {
                        Text(
                            text = strings.appTitle,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                    },
                    actions = {
                        TopBarActiveViewersButton(
                            totalCount = totalActiveViewers,
                            useBengali = settings.useBengaliUi,
                            onClick = {
                                coroutineScope.launch { viewerDrawerState.open() }
                            },
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        if (currentRoute != Routes.ROUTE_QR_SCANNER) {
                            FilledTonalIconButton(
                                onClick = { navController.navigate(Routes.ROUTE_QR_SCANNER) },
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(48.dp)
                                    .testTag("topbar_qr_scanner_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = strings.scanQrBtn
                                )
                            }
                        }
                        FilledTonalIconButton(
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(48.dp)
                                .testTag("topbar_theme_toggle")
                        ) {
                            Icon(
                                imageVector = if (settings.useDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = strings.toggleThemeDesc
                            )
                        }
                        FilledTonalButton(
                            onClick = { viewModel.toggleLanguage() },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("topbar_language_toggle")
                        ) {
                            Text(if (settings.useBengaliUi) "EN" else "বাংলা")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                PartitionSwitcherBar(
                    isControllerActive = false,
                    useBengali = settings.useBengaliUi,
                    onSelectHost = { },
                    onSelectController = { viewModel.setActiveAppPartition("CONTROLLER") }
                )
                AnimatedVisibility(
                    visible = isLowBatteryAlertActive && dismissedBatThreshold != settings.lowBatteryThresholdPercent,
                    enter = fadeIn(animationSpec = tween(240)) + expandVertically(animationSpec = tween(260)),
                    exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(animationSpec = tween(200))
                ) {
                    val pulseTransition = rememberInfiniteTransition(label = "lowBatteryBannerPulse")
                    val pulseProgress by pulseTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "lowBatteryPulseProgress"
                    )
                    val bannerColor = lerp(
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.24f),
                        pulseProgress * 0.55f
                    )
                    val bannerBorder = BorderStroke(
                        width = (1.2f + 0.8f * pulseProgress).dp,
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.45f + 0.45f * pulseProgress)
                    )

                    Surface(
                        color = bannerColor,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = bannerBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("low_battery_alert_banner")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BatteryAlert,
                                    contentDescription = strings.lowBatBannerTitle,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.graphicsLayer {
                                        val s = 1f + 0.13f * pulseProgress
                                        scaleX = s
                                        scaleY = s
                                        alpha = 0.72f + 0.28f * pulseProgress
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${strings.lowBatBannerTitle}: $batteryPct%${if (isBatteryCharging) " ⚡" else ""}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${strings.lowBatThresholdLbl}: < ${settings.lowBatteryThresholdPercent}%",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (settings.audioAlertsMuted) {
                                                Icons.AutoMirrored.Filled.VolumeOff
                                            } else {
                                                Icons.AutoMirrored.Filled.VolumeUp
                                            },
                                            contentDescription = strings.lowBatAlertsMutedLbl,
                                            tint = if (settings.audioAlertsMuted) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = strings.lowBatMuteAlertsLbl,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        androidx.compose.material3.Switch(
                                            checked = settings.audioAlertsMuted,
                                            onCheckedChange = { viewModel.setAudioAlertsMuted(it) },
                                            modifier = Modifier.testTag("low_battery_banner_mute_switch")
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (currentRoute != Routes.ROUTE_SETTINGS) {
                                    TextButton(
                                        onClick = { navigateTo(Routes.ROUTE_SETTINGS) },
                                        modifier = Modifier.testTag("low_battery_banner_settings_button")
                                    ) {
                                        Text(strings.lowBatSettingsBtn)
                                    }
                                }
                                TextButton(
                                    onClick = { dismissedBatThreshold = settings.lowBatteryThresholdPercent },
                                    modifier = Modifier.testTag("low_battery_banner_dismiss_button")
                                ) {
                                    Text(strings.lowBatBannerDismiss)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Routes.ROUTE_DASHBOARD,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(Routes.ROUTE_DASHBOARD) {
                        DashboardScreen(
                            strings = strings,
                            liveState = liveState,
                            settings = settings,
                            permissions = permissions,
                            onTogglePortal = {
                                if (liveState.isPortalRunning) viewModel.stopWebPortal()
                                else viewModel.startWebPortal()
                            },
                            onToggleAlwaysOn = { viewModel.setKeepAlwaysOn(it) },
                            onRequestSinglePermission = { permission ->
                                lastSinglePermission = permission
                                askedPermPrefs.edit().putBoolean("asked_$permission", true).apply()
                                singlePermissionLauncher.launch(permission)
                            },
                            onRequestAllPermissions = requestAllPermissions,
                            restorePlan = restorePlan,
                            autoRestoreActive = autoRestoreActive,
                            restoreCardDismissed = restoreCardDismissed,
                            onStartAutoRestore = startAutoRestore,
                            onDismissRestore = dismissAutoRestore,
                            shizukuStatus = shizukuStatus,
                            onOpenShizuku = openShizukuAction,
                            onRequestShizukuPermission = requestShizukuPermissionAction,
                            onShizukuAutoGrantAndBoost = shizukuAutoGrantAndBoostAction,
                            onShizukuBoostOnly = shizukuBoostOnlyAction,
                            onOpenQrScanner = {
                                navController.navigate(Routes.ROUTE_QR_SCANNER)
                            },
                            onToggleAutoRecord = { enabled ->
                                if (!enabled) {
                                    viewModel.setAutoRecordCalls(false)
                                } else {
                                    val phoneOk = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.READ_PHONE_STATE
                                    ) == PackageManager.PERMISSION_GRANTED
                                    val micOk = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (phoneOk && micOk) {
                                        viewModel.setAutoRecordCalls(true)
                                    } else {
                                        phoneStateLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.READ_PHONE_STATE,
                                                Manifest.permission.RECORD_AUDIO
                                            )
                                        )
                                    }
                                }
                            },
                            onToggleAutoUpload = { viewModel.setAutoUpload(it) },
                            onStopAllSessions = { viewModel.stopAllSessions() },
                            onCopiedMessage = { viewModel.showMessage(it) },
                            onGrantFileManagerFolder = {
                                runCatching {
                                    openDocumentTreeLauncher.launch(
                                        com.example.service.StorageFileManager.buildExternalStorageInitialUri()
                                    )
                                }.onFailure { err ->
                                    viewModel.showMessage(err.localizedMessage ?: "No folder picker found")
                                }
                            },
                            onGrantFileManagerFiles = {
                                runCatching {
                                    openMultipleDocumentsLauncher.launch(arrayOf("*/*"))
                                }.onFailure { err ->
                                    viewModel.showMessage(err.localizedMessage ?: "No file picker found")
                                }
                            },
                            fileManagerRefreshNonce = fileManagerRefreshNonce,
                            onToggleRemoteControl = { viewModel.setRemoteControlEnabled(it) },
                            onOpenRecordings = { navController.navigate(Routes.ROUTE_RECORDINGS) },
                            onSaveCustomQuickActions = { viewModel.setCustomQuickActions(it) }
                        )
                    }

                    composable(Routes.ROUTE_PORTAL) {
                        PortalScreen(
                            strings = strings,
                            liveState = liveState,
                            settings = settings,
                            onTogglePortal = {
                                if (liveState.isPortalRunning) viewModel.stopWebPortal()
                                else viewModel.startWebPortal()
                            },
                            onRegeneratePin = { viewModel.regeneratePin() },
                            onOpenQrScanner = {
                                navController.navigate(Routes.ROUTE_QR_SCANNER)
                            },
                            onCopiedMessage = { viewModel.showMessage(it) },
                            onToggleRemoteControl = { viewModel.setRemoteControlEnabled(it) },
                            onSetPairedPermission = { feature, allowed ->
                                viewModel.setPairedPermission(feature, allowed)
                            }
                        )
                    }

                    composable(Routes.ROUTE_MAP) {
                        NetworkMapScreen(
                            strings = strings,
                            liveState = liveState,
                            settings = settings,
                            permissions = permissions,
                            searchState = networkSearch,
                            onRequestLocationPermission = {
                                lastSinglePermission = Manifest.permission.ACCESS_FINE_LOCATION
                                singlePermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                            },
                            onRefreshTelemetry = { viewModel.refreshNetworkTelemetry() },
                            onSearchIp = { viewModel.searchIpAddress(it) },
                            onSearchSim = { viewModel.searchSimNumber(it) },
                            onSaveGeofence = { enabled, name, lat, lon, radius ->
                                viewModel.saveGeofence(enabled, name, lat, lon, radius)
                            },
                            onClearGeofenceAlerts = { viewModel.clearGeofenceAlerts() },
                            onShowMessage = { viewModel.showMessage(it) }
                        )
                    }

                    composable(Routes.ROUTE_ADMIN) {
                        AdminScreen(
                            strings = strings,
                            liveState = liveState,
                            settings = settings,
                            onLockDeviceNow = { viewModel.lockDeviceViaAdmin() },
                            onToggleUninstallBlock = { viewModel.toggleEnterpriseUninstallBlock(it) },
                            onToggleFactoryResetBlock = { viewModel.toggleEnterpriseFactoryResetBlock(it) },
                            onToggleAntiBypassLock = { viewModel.toggleAntiBypassLock(it) },
                            onUpdateLockScreenNotice = { viewModel.updateLockScreenNotice(it) },
                            onRestartHost = { viewModel.restartWebPortalHost() },
                            onStopAllSessions = { viewModel.stopAllSessions() },
                            onSyncRecordings = { viewModel.syncAllPending() },
                            onSaveAdminPin = { viewModel.saveAdminLockPin(it) },
                            onClearAudits = { viewModel.clearAdminAuditLogs() },
                            onCopiedMessage = { viewModel.showMessage(it) },
                            onSaveEmiConfig = { enabled, customer, imei, dueDate, dueAmount, paymentDetails, supportPhone ->
                                viewModel.saveEmiConfiguration(
                                    enabled = enabled,
                                    customerName = customer,
                                    imei = imei,
                                    dueDate = dueDate,
                                    dueAmount = dueAmount,
                                    paymentDetails = paymentDetails,
                                    supportPhone = supportPhone
                                )
                            },
                            onLockEmiKioskNow = { viewModel.lockEmiKioskNow() },
                            onMarkEmiPaidAndUnlock = { viewModel.markEmiPaidAndUnlock() },
                            onDetectImei = { viewModel.detectDeviceImei() },
                            onToggleSimWatch = { viewModel.toggleSimWatch(it) },
                            onTrustCurrentSims = { viewModel.trustCurrentSimBaseline() },
                            onClearSimAlerts = { viewModel.clearSimAlerts() },
                            onStartSiren = { viewModel.startAntiTheftSiren() },
                            onStopSiren = { viewModel.stopAntiTheftSiren() },
                            onRunAdminCommand = { cmd, done ->
                                viewModel.runAdminCommand(cmd) { done(Unit) }
                            },
                            onClearAdminCmdHistory = { viewModel.clearAdminCommandHistory() },
                            onRunAdminMacro = { macro, done ->
                                viewModel.runAdminMacro(macro) { done(Unit) }
                            },
                            onSaveAdminMacro = { name, cmds ->
                                viewModel.saveAdminMacro(name, cmds)
                            },
                            onDeleteAdminMacro = { id ->
                                viewModel.deleteAdminMacro(id)
                            },
                            onSyncAdminMacros = {
                                viewModel.syncAdminMacrosNow()
                            },
                            onSaveMacroSchedule = { macro, mode, dailyTime, intervalMin ->
                                viewModel.saveMacroSchedule(macro, mode, dailyTime, intervalMin)
                            },
                            onToggleMacroSchedule = { id, enabled ->
                                viewModel.toggleMacroSchedule(id, enabled)
                            },
                            onDeleteMacroSchedule = { id ->
                                viewModel.deleteMacroSchedule(id)
                            },
                            onSyncMacroSchedules = {
                                viewModel.syncMacroSchedulesNow()
                            }
                        )
                    }

                    composable(Routes.ROUTE_QR_SCANNER) {
                        QrScannerScreen(
                            strings = strings,
                            hasCameraPermission = permissions.camera,
                            initialEmail = settings.pairedAccountEmail.ifBlank { userEmail },
                            initialPin = settings.pairingPin,
                            initialVercelUrl = settings.vercelRelayUrl,
                            onRequestCameraPermission = {
                                lastSinglePermission = Manifest.permission.CAMERA
                                askedPermPrefs.edit().putBoolean("asked_${Manifest.permission.CAMERA}", true).apply()
                                singlePermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onPairDroidLink = { raw ->
                                val paired = viewModel.applyScannedQr(raw)
                                if (paired) {
                                    navController.popBackStack()
                                }
                                paired
                            },
                            onShowMessage = { msg -> viewModel.showMessage(msg) },
                            onManualPair = { email, pin, vercelUrl ->
                                viewModel.connectManualPairing(email, pin, vercelUrl)
                                navController.popBackStack()
                            },
                            onClose = { navController.popBackStack() }
                        )
                    }

                    composable(Routes.ROUTE_RECORDINGS) {
                        val starredIds = remember(settings.starredRecordingIds) {
                            settings.starredRecordingIds
                                .split(",")
                                .mapNotNull { it.trim().toLongOrNull() }
                                .toSet()
                        }
                        LaunchedEffect(settings.recordingAutoDeleteDays) {
                            viewModel.runRecordingAutoCleanupIfNeeded()
                        }
                        val cloudRecordingsList = (cloudRecordingsState as? CloudUiState.Success)?.data.orEmpty()
                        RecordingsScreen(
                            strings = strings,
                            recordings = recordings,
                            selectedFilter = feedback.selectedFilter,
                            playingId = feedback.playingRecordingId,
                            onSelectFilter = { viewModel.setFilter(it) },
                            onTogglePlay = { viewModel.toggleAudioPlayback(it) },
                            onUploadNow = { viewModel.uploadRecordingNow(it) },
                            onSyncAll = {
                                viewModel.syncAllPending()
                                if (cloudViewModel != null && settings.deviceId.isNotBlank()) {
                                    cloudViewModel.syncRecordingsMetadata(
                                        recordings = recordings,
                                        deviceId = settings.deviceId,
                                        deviceName = settings.deviceName
                                    )
                                }
                            },
                            onDelete = { viewModel.deleteRecording(it) },
                            selectedMinDuration = feedback.selectedMinDuration,
                            onSelectMinDuration = { viewModel.setMinDurationFilter(it) },
                            selectedDateFilter = feedback.selectedDateFilter,
                            onSelectDateFilter = { viewModel.setDateFilter(it) },
                            selectedSortOrder = feedback.selectedSortOrder,
                            onSelectSortOrder = { viewModel.setSortOrder(it) },
                            phoneSearchOnly = feedback.phoneSearchOnly,
                            onTogglePhoneSearchOnly = { viewModel.setPhoneSearchOnly(it) },
                            searchQuery = feedback.recordingsSearchQuery,
                            onSearchQueryChange = { viewModel.setRecordingsSearchQuery(it) },
                            specificDateFilter = feedback.specificDateFilter,
                            onSpecificDateFilterChange = { viewModel.setSpecificDateFilter(it) },
                            phoneNumberFilter = feedback.phoneNumberFilter,
                            onPhoneNumberFilterChange = { viewModel.setPhoneNumberFilter(it) },
                            onAddTag = { id, tag -> viewModel.addRecordingTag(id, tag) },
                            onRemoveTag = { id, tag -> viewModel.removeRecordingTag(id, tag) },
                            onSaveNotes = { id, notes -> viewModel.updateRecordingNotes(id, notes) },
                            onBack = { navController.popBackStack() },
                            playingPositionMs = feedback.playingPositionMs,
                            playingDurationMs = feedback.playingDurationMs,
                            playbackSpeed = feedback.playbackSpeed,
                            onChangePlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                            onSeekPlaybackFraction = { viewModel.seekPlaybackTo(it) },
                            starredIds = starredIds,
                            onToggleStar = { viewModel.toggleStarredRecording(it) },
                            retentionDays = settings.recordingAutoDeleteDays,
                            onSetRetentionDays = { viewModel.setRecordingAutoDeleteDays(it) },
                            portalBaseUrl = liveState.portalUrl,
                            cloudRecordings = cloudRecordingsList,
                            audioUploadingIds = audioUploadingIds,
                            isAccountSignedIn = cloudViewModel != null,
                            onBackupRecordingToAccount = { rec ->
                                if (cloudViewModel != null && settings.deviceId.isNotBlank()) {
                                    cloudViewModel.backupRecordingAudioNow(
                                        recording = rec,
                                        deviceId = settings.deviceId,
                                        deviceName = settings.deviceName
                                    )
                                }
                            },
                            onPlayCloudRecording = { cloudRec ->
                                val cloudKey = -100_000L - kotlin.math.abs(cloudRec.id.hashCode().toLong() % 1_000_000L)
                                if (feedback.playingRecordingId == cloudKey) {
                                    viewModel.toggleAudioFilePlayback(cloudKey, java.io.File(""), cloudRec.durationMs)
                                } else {
                                    cloudViewModel?.downloadCloudAudioToHiddenCache(
                                        recordingDocId = cloudRec.id,
                                        cacheDir = viewModel.cloudCacheDir(),
                                        onReady = { file ->
                                            viewModel.toggleAudioFilePlayback(cloudKey, file, cloudRec.durationMs)
                                        },
                                        onError = { err ->
                                            viewModel.showMessage(err)
                                        }
                                    )
                                }
                            },
                            onDeleteCloudRecording = { cloudRec ->
                                cloudViewModel?.deleteCloudRecording(cloudRec.id)
                            }
                        )
                    }

                    composable(Routes.ROUTE_SETTINGS) {
                        val cloudRecordingsCount = (cloudRecordingsState as? CloudUiState.Success)
                            ?.data?.size ?: 0
                        SettingsScreen(
                            strings = strings,
                            settings = settings,
                            permissions = permissions,
                            feedback = feedback,
                            firebaseEmail = userEmail,
                            firebaseDisplayName = userDisplayName,
                            isFirebaseLinked = !firebaseUserId.isNullOrBlank(),
                            cloudDevicesState = cloudDevicesState,
                            cloudRecordingsCount = cloudRecordingsCount,
                            onRemoveCloudDevice = { devId ->
                                cloudViewModel?.removeCloudDevice(devId)
                            },
                            onLinkGoogleAccount = {
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = {
                                        onFirebaseAuthUpdated()
                                        viewModel.showMessage(strings.cloudSyncActive)
                                    },
                                    onAuthError = { msg -> viewModel.showMessage(msg) },
                                    scope = coroutineScope,
                                    onAuthCancelled = { hint ->
                                        if (!hint.isNullOrBlank()) viewModel.showMessage(hint)
                                    },
                                    useBengali = settings.useBengaliUi
                                )
                            },
                            onFirebaseSignOut = {
                                viewModel.signOutLocalAccount()
                                signOutFromGoogle(credentialManager, coroutineScope) {
                                    onFirebaseAuthUpdated()
                                }
                            },
                            onSaveConfig = { url, port, pin, vercelUrl, deviceName ->
                                viewModel.saveWebsiteConfig(url, port, pin, vercelUrl, deviceName)
                            },
                            onTestConnection = { url, pin ->
                                viewModel.testWebsiteUrl(url, pin)
                            },
                            onToggleRequirePin = { viewModel.setRequirePin(it) },
                            onToggleAlwaysOn = { viewModel.setKeepAlwaysOn(it) },
                            onToggleHideNotifications = { viewModel.setHideMobileNotifications(it) },
                            onToggleTheme = { viewModel.toggleTheme() },
                            onToggleLanguage = { viewModel.toggleLanguage() },
                            onUpdateLowBatteryAlert = { enabled, pct ->
                                viewModel.setLowBatteryAlertConfig(enabled, pct)
                            },
                            onToggleMuteAudioAlerts = { viewModel.setAudioAlertsMuted(it) },
                            onToggleEcoBatteryOpt = { viewModel.setEcoBatteryOptimization(it) },
                            webrtcIcePath = liveState.webrtcIcePath,
                            webrtcHasTurn = liveState.webrtcHasTurn,
                            onSaveTurnConfig = { urls, user, cred, forceRelay ->
                                viewModel.saveTurnConfig(urls, user, cred, forceRelay)
                            },
                            onReconnectWebRtc = { viewModel.reconnectWebRtcNow() },
                            onRequestPermissions = requestAllPermissions,
                            restorePlan = restorePlan,
                            autoRestoreActive = autoRestoreActive,
                            onStartAutoRestore = startAutoRestore,
                            onDismissRestore = dismissAutoRestore,
                            shizukuStatus = shizukuStatus,
                            onOpenShizuku = openShizukuAction,
                            onRequestShizukuPermission = requestShizukuPermissionAction,
                            onShizukuAutoGrantAndBoost = shizukuAutoGrantAndBoostAction,
                            onShizukuBoostOnly = shizukuBoostOnlyAction,
                            onToggleCalculatorLock = { enabled ->
                                if (enabled) onCalculatorUnlockedSession()
                                viewModel.setCalculatorLockEnabled(enabled)
                            },
                            onSaveCalculatorPin = { pin, enableLock ->
                                val ok = viewModel.saveCalculatorPin(pin, enableLock)
                                if (ok && enableLock) onCalculatorUnlockedSession()
                                ok
                            },
                            onToggleCalculatorAutoLock = { enabled ->
                                viewModel.setCalculatorAutoLockOnBg(enabled)
                            },
                            onLockAppNow = onLockAppNow
                        )
                    }
                }
            }
            }
        }
    }
    }
}
