package com.example.ui.screens.controller

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.TravelExplore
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.remote.ControllerTab
import com.example.ui.AppStrings
import com.example.ui.DirectPairViewModel
import com.example.ui.RemoteControllerViewModel
import com.example.ui.screens.QrScanClassifier
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.ScannedQrAction
import com.example.ui.screens.StatusPill

private data class ControllerNavItem(
    val tab: ControllerTab,
    val labelBn: String,
    val labelEn: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteControllerShell(
    controllerVm: RemoteControllerViewModel,
    useBengali: Boolean,
    useDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit,
    onSwitchToHost: () -> Unit
) {
    val state by controllerVm.state.collectAsStateWithLifecycle()
    val directVm: DirectPairViewModel = viewModel()
    val directState by directVm.state.collectAsStateWithLifecycle()
    var useDirectMode by rememberSaveable { mutableStateOf(!state.isAuthenticated) }
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val droidRepo = remember(context) { (context.applicationContext as? com.example.DroidLinkApp)?.repository }
    val appSettings by (droidRepo?.settingsFlow ?: kotlinx.coroutines.flow.flowOf(com.example.data.prefs.AppSettings()))
        .collectAsStateWithLifecycle(initialValue = com.example.data.prefs.AppSettings())
    val shellScope = rememberCoroutineScope()
    var lastTouchAtMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDirectQrScanner by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    if (showDirectQrScanner) {
        Dialog(
            onDismissRequest = { showDirectQrScanner = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            QrScannerScreen(
                strings = AppStrings.forLang(useBengali),
                hasCameraPermission = hasCameraPermission,
                onRequestCameraPermission = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                onPairDroidLink = { rawPayload ->
                    val action = QrScanClassifier.classify(rawPayload)
                    if (action is ScannedQrAction.DroidLinkPairing && action.code.length >= 4) {
                        showDirectQrScanner = false
                        directVm.joinByPairingPin(action.code, useBengali)
                        true
                    } else {
                        false
                    }
                },
                onShowMessage = { msg ->
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                },
                onManualPair = { _, pin, url ->
                    showDirectQrScanner = false
                    if (pin.length >= 4) {
                        if (directState.isSignedIn) {
                            directVm.joinByPairingPin(pin, useBengali)
                        } else if (url.isNotBlank()) {
                            controllerVm.loginWithPin(url, "", pin, useBn = useBengali)
                        }
                    }
                },
                onClose = { showDirectQrScanner = false }
            )
        }
    }

    LaunchedEffect(directState.statusMessage) {
        val msg = directState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            directVm.clearMessages()
        }
    }

    LaunchedEffect(state.isAuthenticated) {
        if (state.isAuthenticated) {
            useDirectMode = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        controllerVm.setPartitionVisible(true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controllerVm.setPartitionVisible(true)
                Lifecycle.Event.ON_STOP -> controllerVm.setPartitionVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controllerVm.setPartitionVisible(false)
        }
    }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            controllerVm.clearFeedback()
        }
    }

    BackHandler(enabled = state.isAuthenticated && !state.isControllerLocked && state.activeTab != ControllerTab.FLEET) {
        controllerVm.selectTab(ControllerTab.FLEET)
    }

    val navItems = remember {
        listOf(
            ControllerNavItem(
                tab = ControllerTab.FLEET,
                labelBn = "ডিভাইস",
                labelEn = "Fleet",
                selectedIcon = Icons.Filled.DevicesOther,
                unselectedIcon = Icons.Outlined.DevicesOther,
                testTag = "ctrl_nav_fleet"
            ),
            ControllerNavItem(
                tab = ControllerTab.LIVE,
                labelBn = "লাইভ",
                labelEn = "Live",
                selectedIcon = Icons.Filled.ScreenShare,
                unselectedIcon = Icons.Outlined.ScreenShare,
                testTag = "ctrl_nav_live"
            ),
            ControllerNavItem(
                tab = ControllerTab.CALLS,
                labelBn = "কল",
                labelEn = "Calls",
                selectedIcon = Icons.Filled.GraphicEq,
                unselectedIcon = Icons.Outlined.GraphicEq,
                testTag = "ctrl_nav_calls"
            ),
            ControllerNavItem(
                tab = ControllerTab.MAP_FILES,
                labelBn = "ম্যাপ/ফাইল",
                labelEn = "Map/Files",
                selectedIcon = Icons.Filled.TravelExplore,
                unselectedIcon = Icons.Outlined.TravelExplore,
                testTag = "ctrl_nav_map_files"
            ),
            ControllerNavItem(
                tab = ControllerTab.ADMIN,
                labelBn = "এডমিন",
                labelEn = "Admin",
                selectedIcon = Icons.Filled.AdminPanelSettings,
                unselectedIcon = Icons.Outlined.AdminPanelSettings,
                testTag = "ctrl_nav_admin"
            )
        )
    }

    LaunchedEffect(
        state.isAuthenticated,
        state.lockEnabled,
        state.isControllerLocked,
        appSettings.controllerInactivityLockMinutes
    ) {
        val timeoutMin = appSettings.controllerInactivityLockMinutes
        if (!state.isAuthenticated || !state.lockEnabled || state.isControllerLocked || timeoutMin <= 0) {
            return@LaunchedEffect
        }
        val timeoutMs = timeoutMin * 60_000L
        lastTouchAtMs = System.currentTimeMillis()
        while (true) {
            delay(10_000L)
            if (System.currentTimeMillis() - lastTouchAtMs >= timeoutMs) {
                controllerVm.lockController(useBengali)
                break
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(pass = PointerEventPass.Initial)
                        lastTouchAtMs = System.currentTimeMillis()
                    }
                }
            }
    ) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    navigationIcon = {
                        if (state.isAuthenticated) {
                            StatusPill(
                                text = if (state.serverOnline) {
                                    if (useBengali) "অনলাইন" else "ONLINE"
                                } else {
                                    if (useBengali) "অফলাইন" else "OFFLINE"
                                },
                                active = state.serverOnline,
                                accentColor = if (state.serverOnline) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    title = {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text(
                                text = if (useBengali) "রিমোট কন্ট্রোলার" else "Remote Controller",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.isAuthenticated && state.activeDevice != null) {
                                Text(
                                    text = state.activeDevice?.deviceName.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        if (!useDirectMode && state.isAuthenticated && !state.isControllerLocked) {
                            if (state.lockEnabled) {
                                FilledTonalIconButton(
                                    onClick = { controllerVm.lockController(useBengali) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("ctrl_topbar_lock")
                                ) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = if (useBengali) "লক করুন" else "Lock"
                                    )
                                }
                            }
                            FilledTonalIconButton(
                                onClick = { controllerVm.refreshStatus() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("ctrl_topbar_refresh")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = if (useBengali) "রিফ্রেশ" else "Refresh")
                            }
                            FilledTonalIconButton(
                                onClick = { controllerVm.logout(useBengali) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("ctrl_topbar_logout")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = if (useBengali) "লগআউট" else "Logout"
                                )
                            }
                        }
                        FilledTonalIconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ctrl_topbar_theme")
                        ) {
                            Icon(
                                if (useDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = if (useBengali) "থিম" else "Theme"
                            )
                        }
                        FilledTonalButton(
                            onClick = onToggleLanguage,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .testTag("ctrl_topbar_lang")
                        ) {
                            Text(if (useBengali) "EN" else "বাংলা")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useDirectMode && state.isAuthenticated && !state.isControllerLocked && !useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = state.activeTab == item.tab
                            val label = if (useBengali) item.labelBn else item.labelEn
                            NavigationBarItem(
                                selected = selected,
                                onClick = { controllerVm.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    isControllerActive = true,
                    useBengali = useBengali,
                    onSelectHost = onSwitchToHost,
                    onSelectController = { }
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                useDirectMode = true
                                directVm.refreshAuthAndPin()
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (useDirectMode) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ctrl_mode_direct")
                        ) {
                            Text(
                                text = if (useBengali) "Direct (Vercel ছাড়া)" else "Direct (No Vercel)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (useDirectMode) FontWeight.Bold else FontWeight.Medium,
                                color = if (useDirectMode) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                            )
                        }
                        Surface(
                            onClick = { useDirectMode = false },
                            shape = RoundedCornerShape(8.dp),
                            color = if (!useDirectMode) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ctrl_mode_vercel")
                        ) {
                            Text(
                                text = if (useBengali) "Vercel / LAN" else "Vercel / LAN",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (!useDirectMode) FontWeight.Bold else FontWeight.Medium,
                                color = if (!useDirectMode) MaterialTheme.colorScheme.onSecondaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                            )
                        }
                    }
                }

                NetworkStatusBanner(
                    useBengali = useBengali,
                    dataSaverEnabled = state.dataSaverMode,
                    onToggleDataSaver = { controllerVm.toggleDataSaverMode(useBengali) }
                )

                if (useDirectMode) {
                    DirectControllerPanel(
                        state = directState,
                        useBengali = useBengali,
                        onSignedIn = { directVm.refreshAuthAndPin() },
                        onPublishMyPin = { directVm.publishMyPairingPin(useBengali) },
                        onRotateMyPin = { directVm.rotateMyPairingPin(useBengali) },
                        onRevokeControllers = { directVm.revokeAllControllers(useBengali) },
                        onJoinByPin = { directVm.joinByPairingPin(it, useBengali) },
                        onSelectHost = { directVm.selectHost(it) },
                        onRemoveHost = { directVm.removePairedHost(it, useBengali) },
                        onSelectDevice = { directVm.selectDevice(it) },
                        onSendCommand = { type, cmdText -> directVm.sendCommand(type, cmdText, useBengali) },
                        onToggleLivePaused = { directVm.toggleLivePaused() },
                        onToggleEcoQuality = { directVm.toggleEcoQuality(useBengali) },
                        onSetStreamMode = { mode -> directVm.setStreamMode(mode, useBengali) },
                        onReconnect = { directVm.reconnectAndSelfHeal(useBengali) },
                        onRequestSnapshot = { isScreen -> directVm.requestSnapshot(isScreen, useBengali) },
                        onTapNormalized = { x, y -> directVm.sendTap(x, y, useBengali) },
                        onSwipeNormalized = { x1, y1, x2, y2 -> directVm.sendSwipe(x1, y1, x2, y2, useBengali) },
                        onToggleMicListening = { directVm.toggleMicListening() },
                        onSelectFileFolder = { treeUri, docId -> directVm.selectFileFolder(treeUri, docId, useBengali) },
                        onDownloadFile = { treeUri, docId, fileName, onDone ->
                            directVm.downloadFileIfLan(treeUri, docId, fileName, onDone = onDone)
                        },
                        onBuildRecordingUrl = { recId -> directVm.buildRecordingAudioUrlIfLan(recId) },
                        onOpenQrScanner = {
                            hasCameraPermission = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            showDirectQrScanner = true
                        },
                        onLocalPinLogin = { localUrl, pin ->
                            controllerVm.loginWithPin(localUrl, "", pin, useBn = useBengali)
                        },
                        localPinLoading = state.isAuthLoading,
                        localPinError = state.authError
                    )
                } else if (!state.isAuthenticated) {
                    ControllerAuthView(
                        uiState = state,
                        useBengali = useBengali,
                        onLoginSubmit = { url, email, pass, reg ->
                            controllerVm.loginWithEmailPassword(url, email, pass, reg, useBn = useBengali)
                        },
                        onGoogleTokenSubmit = { url, token ->
                            controllerVm.loginWithGoogleIdToken(url, token, useBn = useBengali)
                        },
                        onPinSubmit = { url, email, pin ->
                            controllerVm.loginWithPin(url, email, pin, useBn = useBengali)
                        },
                        onCheckGoogleConfig = { url -> controllerVm.checkGoogleConfig(url) }
                    )
                } else if (state.isControllerLocked) {
                    ControllerLockOverlay(
                        state = state,
                        useBengali = useBengali,
                        onSubmitPin = { pin -> controllerVm.unlockWithPin(pin, useBn = useBengali) },
                        onBiometricUnlocked = { controllerVm.unlockWithBiometric() },
                        onSignOut = { controllerVm.logout(useBengali) }
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (useRail) {
                            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                                navItems.forEach { item ->
                                    val selected = state.activeTab == item.tab
                                    val label = if (useBengali) item.labelBn else item.labelEn
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { controllerVm.selectTab(item.tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label, maxLines = 1) },
                                        modifier = Modifier.testTag(item.testTag)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            verticalArrangement = Arrangement.Top
                        ) {
                            when (state.activeTab) {
                                ControllerTab.FLEET -> ControllerFleetTab(
                                    state = state,
                                    useBengali = useBengali,
                                    onSelectDevice = { controllerVm.selectDevice(it) },
                                    onOpenTab = { controllerVm.selectTab(it) },
                                    onRenameDevice = { name ->
                                        controllerVm.sendCommand("rename_device", mapOf("name" to name))
                                    },
                                    onRemoveDevice = { controllerVm.removeDevice(it, useBengali) },
                                    onRemoveOffline = { controllerVm.removeOfflineDevices(useBengali) },
                                    onQuickCommand = { type, extras -> controllerVm.sendCommand(type, extras) },
                                    onRefresh = { controllerVm.refreshStatus() },
                                    onToggleDataSaver = { controllerVm.toggleDataSaverMode(useBengali) },
                                    onGenerateOtp = { controllerVm.generateLoginOtp(useBengali) }
                                )

                                ControllerTab.LIVE -> ControllerLiveTab(
                                    state = state,
                                    useBengali = useBengali,
                                    onSelectSubTab = { controllerVm.selectLiveSubTab(it) },
                                    onCommand = { type, extras -> controllerVm.sendCommand(type, extras) },
                                    onTap = { x, y -> controllerVm.sendTap(x, y) },
                                    onSwipe = { x1, y1, x2, y2 -> controllerVm.sendSwipe(x1, y1, x2, y2) },
                                    onFlipCamera = { controllerVm.toggleCameraLens() },
                                    onToggleTorch = { controllerVm.toggleCameraTorch() },
                                    onToggleMicMute = { controllerVm.toggleMicMute() },
                                    onToggleSpeaker = { controllerVm.toggleSpeaker() },
                                    onToggleDataSaver = { controllerVm.toggleDataSaverMode(useBengali) },
                                    onToggleLivePaused = { controllerVm.toggleLivePaused() }
                                )

                                ControllerTab.CALLS -> ControllerCallsTab(
                                    state = state,
                                    useBengali = useBengali,
                                    onRefresh = { controllerVm.refreshRecordings() },
                                    onSearchChange = { controllerVm.setRecordingSearch(it) },
                                    onTogglePlay = { controllerVm.togglePlayRecording(it, useBengali) },
                                    onDelete = { controllerVm.deleteRecording(it, useBengali) },
                                    onSaveNotes = { id, notes -> controllerVm.updateRecordingNotes(id, notes, useBengali) },
                                    onCommand = { type, extras -> controllerVm.sendCommand(type, extras) }
                                )

                                ControllerTab.MAP_FILES -> ControllerMapFilesTab(
                                    state = state,
                                    useBengali = useBengali,
                                    onSelectSubTab = { controllerVm.selectMapFilesSubTab(it) },
                                    onRefreshTelemetry = { controllerVm.sendCommand("refresh_location") },
                                    onClearGeoAlerts = { controllerVm.sendCommand("geofence_clear_alerts") },
                                    onLoadRoots = { controllerVm.loadFileRoots() },
                                    onOpenFolder = { uri, docId, name -> controllerVm.openFileFolder(uri, docId, name) },
                                    onNavigateUp = { controllerVm.navigateUpFolder() },
                                    onCreateFolder = { controllerVm.createRemoteFolder(it) },
                                    onDeleteFile = { controllerVm.deleteRemoteFile(it) },
                                    onRequestGrant = { controllerVm.sendCommand("files_request_grant") }
                                )

                                ControllerTab.ADMIN -> ControllerAdminTab(
                                    state = state,
                                    useBengali = useBengali,
                                    onCommand = { type, extras -> controllerVm.sendCommand(type, extras) },
                                    onRunTerminalCmd = { controllerVm.runAdminCommand(it, useBengali) },
                                    onClearTerminal = { controllerVm.clearTerminal() },
                                    onRunMacro = { controllerVm.runMacro(it) },
                                    onSaveMacro = { name, cmds -> controllerVm.saveMacro(name, cmds, useBengali) },
                                    onDeleteMacro = { controllerVm.deleteMacro(it, useBengali) },
                                    onRefreshMacros = { controllerVm.refreshMacrosAndSchedules() },
                                    onSaveSchedule = { macro, mode, time, mins ->
                                        controllerVm.saveSchedule(macro, mode, time, mins, useBengali)
                                    },
                                    onToggleSchedule = { id, en -> controllerVm.toggleSchedule(id, en) },
                                    onDeleteSchedule = { controllerVm.deleteSchedule(it) },
                                    onRefreshAudit = { controllerVm.refreshAuditLog() },
                                    onClearAudit = { controllerVm.clearAuditLog() },
                                    onToggleLockEnabled = { controllerVm.setControllerLockEnabled(it, useBengali) },
                                    onSavePin = { controllerVm.saveControllerPin(it, useBengali) },
                                    onRemovePin = { controllerVm.removeControllerPin(useBengali) },
                                    onToggleBiometricLock = { controllerVm.setControllerBiometricEnabled(it, useBengali) },
                                    onToggleAutoLockBg = { controllerVm.setControllerAutoLockOnBackground(it) },
                                    inactivityLockMinutes = appSettings.controllerInactivityLockMinutes,
                                    onSetInactivityLockMinutes = { mins ->
                                        shellScope.launch {
                                            droidRepo?.setControllerInactivityLockMinutes(mins)
                                        }
                                    },
                                    onLockNow = { controllerVm.lockController(useBengali) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
