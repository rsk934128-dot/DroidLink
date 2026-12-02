package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.CallMode
import com.example.ui.AppStrings
import com.example.ui.DroidLinkViewModel
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.PortalScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.RecordingsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.DroidLinkTheme

object Routes {
    const val ROUTE_DASHBOARD = "dashboard"
    const val ROUTE_RECORDINGS = "recordings"
    const val ROUTE_PORTAL = "portal"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_QR_SCANNER = "qr_scanner"
}

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DroidLinkTheme {
                DroidLinkRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroidLinkRoot(viewModel: DroidLinkViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    val strings = AppStrings.forLang(settings.useBengaliUi)

    // Refresh permission and accessibility status whenever user returns to app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(feedback.message) {
        feedback.message?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    // Runtime permission launchers
    val allRuntimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val pendingCallMode = remember { androidx.compose.runtime.mutableStateOf<CallMode?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        val mode = pendingCallMode.value
        pendingCallMode.value = null
        if (granted && mode != null) {
            viewModel.startCallRecording(mode)
        } else if (!granted) {
            viewModel.showMessage("Microphone permission required to record calls")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            viewModel.startRemoteCamera()
        } else {
            viewModel.showMessage("Camera permission required for remote camera")
        }
    }

    val micExchangePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            viewModel.startRemoteMic()
        } else {
            viewModel.showMessage("Microphone permission required for remote mic exchange")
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
            viewModel.showMessage("Phone State & Microphone permissions required")
        }
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startScreenMonitor(result.resultCode, result.data!!)
        } else {
            viewModel.showMessage("Screen capture consent cancelled")
        }
    }

    val requestAllPermissions: () -> Unit = {
        val perms = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        allRuntimePermissionsLauncher.launch(perms)
    }

    val navItems = listOf(
        NavDestinationItem(
            route = Routes.ROUTE_DASHBOARD,
            label = strings.navConsole,
            selectedIcon = Icons.Filled.Dashboard,
            unselectedIcon = Icons.Outlined.Dashboard,
            testTag = "nav_dashboard"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_RECORDINGS,
            label = strings.navRecordings,
            selectedIcon = Icons.Filled.Call,
            unselectedIcon = Icons.Outlined.Call,
            testTag = "nav_recordings"
        ),
        NavDestinationItem(
            route = Routes.ROUTE_PORTAL,
            label = strings.navPortal,
            selectedIcon = Icons.Filled.Language,
            unselectedIcon = Icons.Outlined.Language,
            testTag = "nav_portal"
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = strings.appTitle,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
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
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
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
                            onRequestAllPermissions = requestAllPermissions,
                            onOpenQrScanner = {
                                if (liveState.isCameraStreaming) viewModel.stopRemoteCamera()
                                navController.navigate(Routes.ROUTE_QR_SCANNER)
                            },
                            onStartRecording = { mode ->
                                if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                ) {
                                    viewModel.startCallRecording(mode)
                                } else {
                                    pendingCallMode.value = mode
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onStopRecording = { viewModel.stopCallRecording() },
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
                            onToggleCamera = {
                                if (liveState.isCameraStreaming) {
                                    viewModel.stopRemoteCamera()
                                } else if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                ) {
                                    viewModel.startRemoteCamera()
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onSwitchCamera = { viewModel.switchCameraLens() },
                            onToggleTorch = { viewModel.toggleCameraTorch() },
                            onToggleScreenMonitor = {
                                if (liveState.isScreenMonitoring) {
                                    viewModel.stopScreenMonitor()
                                } else {
                                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                                        as MediaProjectionManager
                                    screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
                                }
                            },
                            onToggleRemoteMic = {
                                if (liveState.isMicExchangeActive) {
                                    viewModel.stopRemoteMic()
                                } else if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                ) {
                                    viewModel.startRemoteMic()
                                } else {
                                    micExchangePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onToggleRemoteMicMute = { viewModel.toggleRemoteMicMute() },
                            onToggleRemoteMicSpeaker = { viewModel.toggleRemoteMicSpeaker() },
                            onStopAllSessions = { viewModel.stopAllSessions() },
                            onCopiedMessage = { viewModel.showMessage(it) }
                        )
                    }

                    composable(Routes.ROUTE_RECORDINGS) {
                        RecordingsScreen(
                            strings = strings,
                            recordings = recordings,
                            selectedFilter = feedback.selectedFilter,
                            playingId = feedback.playingRecordingId,
                            onSelectFilter = { viewModel.setFilter(it) },
                            onTogglePlay = { viewModel.toggleAudioPlayback(it) },
                            onUploadNow = { viewModel.uploadRecordingNow(it) },
                            onSyncAll = { viewModel.syncAllPending() },
                            onDelete = { viewModel.deleteRecording(it) }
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
                                if (liveState.isCameraStreaming) viewModel.stopRemoteCamera()
                                navController.navigate(Routes.ROUTE_QR_SCANNER)
                            },
                            onCopiedMessage = { viewModel.showMessage(it) }
                        )
                    }

                    composable(Routes.ROUTE_QR_SCANNER) {
                        QrScannerScreen(
                            strings = strings,
                            hasCameraPermission = permissions.camera,
                            onRequestCameraPermission = {
                                allRuntimePermissionsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                            },
                            onQrScanned = { raw ->
                                if (viewModel.applyScannedQr(raw)) {
                                    navController.popBackStack()
                                } else {
                                    viewModel.showMessage("Unrecognized QR code")
                                }
                            },
                            onManualPair = { email, pin, vercelUrl ->
                                viewModel.connectManualPairing(email, pin, vercelUrl)
                                navController.popBackStack()
                            },
                            onClose = { navController.popBackStack() }
                        )
                    }

                    composable(Routes.ROUTE_SETTINGS) {
                        SettingsScreen(
                            strings = strings,
                            settings = settings,
                            permissions = permissions,
                            feedback = feedback,
                            onSaveConfig = { url, port, pin, vercelUrl, deviceName ->
                                viewModel.saveWebsiteConfig(url, port, pin, vercelUrl, deviceName)
                            },
                            onTestConnection = { url, pin ->
                                viewModel.testWebsiteUrl(url, pin)
                            },
                            onToggleRequirePin = { viewModel.setRequirePin(it) },
                            onToggleAlwaysOn = { viewModel.setKeepAlwaysOn(it) },
                            onToggleLanguage = { viewModel.toggleLanguage() },
                            onRequestPermissions = requestAllPermissions
                        )
                    }
                }
            }
        }
    }
}
