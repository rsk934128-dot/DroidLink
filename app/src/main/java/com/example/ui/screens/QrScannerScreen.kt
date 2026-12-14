package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.LocalizedText
import com.google.mlkit.common.sdkinternal.MlKitContext
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun QrScannerScreen(
    strings: LocalizedText,
    hasCameraPermission: Boolean,
    initialEmail: String = "",
    initialPin: String = "",
    initialVercelUrl: String = "",
    onRequestCameraPermission: () -> Unit,
    onPairDroidLink: (String) -> Boolean,
    onShowMessage: (String) -> Unit,
    onManualPair: (email: String, pin: String, vercelUrl: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showQrCamera by remember { mutableStateOf(true) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRetryNonce by remember { mutableIntStateOf(0) }
    var scannedAction by remember { mutableStateOf<ScannedQrAction?>(null) }

    var emailInput by remember(initialEmail) { mutableStateOf(initialEmail) }
    var pinInput by remember(initialPin) { mutableStateOf(initialPin) }
    var vercelUrlInput by remember(initialVercelUrl) { mutableStateOf(initialVercelUrl) }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember(context) { obtainBarcodeScanner(context) }

    val handleDetectedRaw: (String) -> Unit = { raw ->
        val action = QrScanClassifier.classify(raw)
        if (action != null) {
            when (action) {
                is ScannedQrAction.DroidLinkPairing -> {
                    if (!onPairDroidLink(action.rawText)) {
                        scannedAction = ScannedQrAction.PlainText(action.rawText)
                    }
                }
                is ScannedQrAction.WebLink -> {
                    scannedAction = action
                    torchEnabled = false
                    runCatching { activeCamera?.cameraControl?.enableTorch(false) }
                    val opened = openScannedUriInBrowser(context, action.normalizedUrl)
                    if (!opened) {
                        onShowMessage(strings.qrNoBrowserMsg)
                    }
                }
                is ScannedQrAction.ExternalUri -> {
                    scannedAction = action
                    torchEnabled = false
                    runCatching { activeCamera?.cameraControl?.enableTorch(false) }
                    val opened = openScannedUriInBrowser(context, action.uriString)
                    if (!opened) {
                        onShowMessage(strings.qrNoBrowserMsg)
                    }
                }
                is ScannedQrAction.WifiNetwork,
                is ScannedQrAction.PlainText -> {
                    scannedAction = action
                    torchEnabled = false
                    runCatching { activeCamera?.cameraControl?.enableTorch(false) }
                }
            }
        }
    }

    val pickQrPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val zxingFirst: () -> Unit = {
                val decoded = decodeQrWithZxingFromUri(context, uri)
                if (decoded.isNullOrBlank()) {
                    onShowMessage(strings.qrNoCodeInPhotoMsg)
                } else {
                    handleDetectedRaw(decoded)
                }
            }
            val scanner = barcodeScanner
            if (scanner != null) {
                runCatching { InputImage.fromFilePath(context, uri) }
                    .onSuccess { inputImage ->
                        scanner.process(inputImage)
                            .addOnSuccessListener { barcodes ->
                                val raw = extractBestBarcodeRaw(barcodes)
                                if (!raw.isNullOrBlank()) {
                                    handleDetectedRaw(raw)
                                } else {
                                    zxingFirst()
                                }
                            }
                            .addOnFailureListener { zxingFirst() }
                    }
                    .onFailure { zxingFirst() }
            } else {
                zxingFirst()
            }
        }
    }

    DisposableEffect(showQrCamera, hasCameraPermission, useFrontCamera, cameraRetryNonce) {
        onDispose {
            activeCamera = null
            torchEnabled = false
            hasFlashUnit = false
            if (showQrCamera && hasCameraPermission) {
                runCatching {
                    val future = ProcessCameraProvider.getInstance(context)
                    future.addListener({
                        runCatching { future.get().unbindAll() }
                    }, ContextCompat.getMainExecutor(context))
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            runCatching { barcodeScanner?.close() }
        }
    }

    val copyToClipboard: (String, String) -> Unit = { label, text ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        onShowMessage("Copied: ${text.take(48)}")
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("qr_scanner_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.qrScreenTitle,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 1. Live QR Camera Scanner Card (First & Immediate)
            ConsoleCard(
                isActive = showQrCamera && hasCameraPermission && scannedAction == null,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                Text(
                    text = strings.scanQrTitle,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = strings.scanQrGuide,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val detected = scannedAction
                if (detected != null) {
                    ScannedResultPanel(
                        action = detected,
                        strings = strings,
                        onOpenLink = { url ->
                            if (!openScannedUriInBrowser(context, url)) {
                                onShowMessage(strings.qrNoBrowserMsg)
                            }
                        },
                        onCopyText = { text -> copyToClipboard("QR Result", text) },
                        onUseAsDroidLinkUrl = { url ->
                            if (!onPairDroidLink(url)) {
                                onShowMessage(strings.qrNoBrowserMsg)
                            }
                        },
                        onSearchWeb = { query ->
                            val searchUrl = QrScanClassifier.buildGoogleSearchUrl(query)
                            if (!openScannedUriInBrowser(context, searchUrl)) {
                                onShowMessage(strings.qrNoBrowserMsg)
                            }
                        },
                        onScanAgain = {
                            scannedAction = null
                            showQrCamera = true
                            cameraRetryNonce++
                        }
                    )
                } else if (!hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(18.dp)
                            )
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = strings.scanQrTitle,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = strings.qrCameraPermissionPrompt,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    showQrCamera = true
                                    onRequestCameraPermission()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("qr_grant_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.openQrCameraBtn)
                            }
                        }
                    }
                } else if (showQrCamera) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black)
                            .border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(18.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (cameraError != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = cameraError.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        cameraError = null
                                        cameraRetryNonce++
                                    },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.qrCameraRetryBtn)
                                }
                            }
                        } else {
                            key(useFrontCamera, cameraRetryNonce) {
                                AndroidView(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("qr_camera_preview"),
                                    factory = { ctx ->
                                        val previewView = PreviewView(ctx).apply {
                                            scaleType = PreviewView.ScaleType.FILL_CENTER
                                        }
                                        val mainExecutor = ContextCompat.getMainExecutor(ctx)
                                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                        cameraProviderFuture.addListener({
                                            val provider = runCatching { cameraProviderFuture.get() }
                                                .onFailure { err ->
                                                    cameraError = err.localizedMessage ?: "Camera unavailable"
                                                }
                                                .getOrNull() ?: return@addListener

                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }

                                            val resolutionSelector = ResolutionSelector.Builder()
                                                .setResolutionStrategy(
                                                    ResolutionStrategy(
                                                        Size(1280, 720),
                                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                                    )
                                                )
                                                .build()

                                            val analysis = ImageAnalysis.Builder()
                                                .setResolutionSelector(resolutionSelector)
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()

                                            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                                val mediaImage = imageProxy.image
                                                val scanner = barcodeScanner
                                                if (mediaImage != null && scannedAction == null && scanner != null) {
                                                    val inputImage = InputImage.fromMediaImage(
                                                        mediaImage,
                                                        imageProxy.imageInfo.rotationDegrees
                                                    )
                                                    scanner.process(inputImage)
                                                        .addOnSuccessListener { barcodes ->
                                                            val raw = extractBestBarcodeRaw(barcodes)
                                                                ?: decodeQrWithZxingFromYuv(imageProxy)
                                                            if (!raw.isNullOrBlank() && scannedAction == null) {
                                                                mainExecutor.execute {
                                                                    if (scannedAction == null) {
                                                                        handleDetectedRaw(raw)
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        .addOnFailureListener {
                                                            val raw = decodeQrWithZxingFromYuv(imageProxy)
                                                            if (!raw.isNullOrBlank() && scannedAction == null) {
                                                                mainExecutor.execute {
                                                                    if (scannedAction == null) {
                                                                        handleDetectedRaw(raw)
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        .addOnCompleteListener {
                                                            imageProxy.close()
                                                        }
                                                } else if (scannedAction == null) {
                                                    val raw = decodeQrWithZxingFromYuv(imageProxy)
                                                    if (!raw.isNullOrBlank() && scannedAction == null) {
                                                        mainExecutor.execute {
                                                            if (scannedAction == null) {
                                                                handleDetectedRaw(raw)
                                                            }
                                                        }
                                                    }
                                                    imageProxy.close()
                                                } else {
                                                    imageProxy.close()
                                                }
                                            }

                                            val desiredSelector = if (useFrontCamera) {
                                                CameraSelector.DEFAULT_FRONT_CAMERA
                                            } else {
                                                CameraSelector.DEFAULT_BACK_CAMERA
                                            }
                                            val fallbackSelector = if (useFrontCamera) {
                                                CameraSelector.DEFAULT_BACK_CAMERA
                                            } else {
                                                CameraSelector.DEFAULT_FRONT_CAMERA
                                            }
                                            val resolvedSelector = when {
                                                runCatching { provider.hasCamera(desiredSelector) }.getOrDefault(false) -> desiredSelector
                                                runCatching { provider.hasCamera(fallbackSelector) }.getOrDefault(false) -> fallbackSelector
                                                else -> desiredSelector
                                            }

                                            runCatching {
                                                provider.unbindAll()
                                                val camera = provider.bindToLifecycle(
                                                    lifecycleOwner,
                                                    resolvedSelector,
                                                    preview,
                                                    analysis
                                                )
                                                activeCamera = camera
                                                hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                                                torchEnabled = false
                                                cameraError = null
                                            }.onFailure { err ->
                                                cameraError = err.localizedMessage ?: "Failed to start camera"
                                            }
                                        }, mainExecutor)
                                        previewView
                                    }
                                )
                            }

                            // Crisp QR corner-bracket reticle overlay
                            val bracketColor = MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val boxSize = size.minDimension * 0.62f
                                val left = (size.width - boxSize) / 2f
                                val top = (size.height - boxSize) / 2f
                                val right = left + boxSize
                                val bottom = top + boxSize
                                val cornerLen = boxSize * 0.18f
                                val strokePx = 4.dp.toPx()

                                // Top-Left
                                drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
                                drawLine(bracketColor, Offset(left, top), Offset(left, top + cornerLen), strokePx, StrokeCap.Round)
                                // Top-Right
                                drawLine(bracketColor, Offset(right, top), Offset(right - cornerLen, top), strokePx, StrokeCap.Round)
                                drawLine(bracketColor, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
                                // Bottom-Left
                                drawLine(bracketColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
                                drawLine(bracketColor, Offset(left, bottom), Offset(left, bottom - cornerLen), strokePx, StrokeCap.Round)
                                // Bottom-Right
                                drawLine(bracketColor, Offset(right, bottom), Offset(right - cornerLen, bottom), strokePx, StrokeCap.Round)
                                drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
                            }

                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 10.dp, start = 12.dp, end = 12.dp)
                            ) {
                                Text(
                                    text = strings.qrCameraReadyHint,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalIconButton(
                                    onClick = {
                                        val next = !torchEnabled
                                        val cam = activeCamera
                                        if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                                            cam.cameraControl.enableTorch(next)
                                            torchEnabled = next
                                        }
                                    },
                                    enabled = hasFlashUnit,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .testTag("qr_torch_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                                        contentDescription = strings.qrFlashBtn
                                    )
                                }

                                FilledTonalIconButton(
                                    onClick = {
                                        torchEnabled = false
                                        useFrontCamera = !useFrontCamera
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .testTag("qr_switch_camera_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Cameraswitch,
                                        contentDescription = strings.qrSwitchCameraBtn
                                    )
                                }
                            }
                        }
                    }
                }

                // Controls below viewfinder: Photo Picker & Toggle Camera
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            pickQrPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("qr_pick_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = strings.qrPickPhotoBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.qrPickPhotoBtn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (!hasCameraPermission) {
                                showQrCamera = true
                                onRequestCameraPermission()
                            } else {
                                scannedAction = null
                                showQrCamera = !showQrCamera
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_qr_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = strings.scanQrTitle,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                !hasCameraPermission -> strings.grantPermission
                                showQrCamera -> strings.hideQrCameraBtn
                                else -> strings.openQrCameraBtn
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2. Manual Website Pairing Card
            ConsoleCard(
                isActive = false,
                accentColor = MaterialTheme.colorScheme.secondary
            ) {
                Text(
                    text = strings.manualPairTitle,
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it },
                    label = { Text("Gmail (example@gmail.com)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_pair_email_input")
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                    label = { Text(strings.pairingPin) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_pair_pin_input")
                )
                OutlinedTextField(
                    value = vercelUrlInput,
                    onValueChange = { vercelUrlInput = it },
                    label = { Text(strings.vercelUrlLabel) },
                    placeholder = { Text(strings.vercelUrlHint) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_pair_vercel_url_input")
                )
                Button(
                    onClick = { onManualPair(emailInput, pinInput, vercelUrlInput) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_pair_connect_button")
                ) {
                    Text(strings.connectAccountBtn)
                }
            }
        }
    }
}

@Composable
private fun ScannedResultPanel(
    action: ScannedQrAction,
    strings: LocalizedText,
    onOpenLink: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onUseAsDroidLinkUrl: (String) -> Unit,
    onSearchWeb: (String) -> Unit,
    onScanAgain: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.5.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("qr_scanned_result_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.qrDetectedLinkTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            when (action) {
                is ScannedQrAction.WebLink -> {
                    SelectionContainer {
                        Text(
                            text = action.normalizedUrl,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onOpenLink(action.normalizedUrl) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_open_link_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.qrOpenLinkBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onCopyText(action.normalizedUrl) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("qr_copy_result_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = strings.copyUrl, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (action.isHttpOrHttps) {
                        TextButton(
                            onClick = { onUseAsDroidLinkUrl(action.normalizedUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("qr_use_as_server_button")
                        ) {
                            Text(strings.qrUseAsServerBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                is ScannedQrAction.ExternalUri -> {
                    Text(
                        text = action.schemeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    SelectionContainer {
                        Text(
                            text = action.uriString,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onOpenLink(action.uriString) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_open_link_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.qrOpenLinkBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onCopyText(action.uriString) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("qr_copy_result_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = strings.copyUrl, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                is ScannedQrAction.WifiNetwork -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(
                                text = "Wi-Fi: ${action.ssid} (${action.securityType})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (action.password.isNotBlank()) {
                                SelectionContainer {
                                    Text(
                                        text = "Password: ${action.password}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                    if (action.password.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onCopyText(action.password) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("qr_copy_result_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Wi-Fi Password")
                        }
                    }
                }
                is ScannedQrAction.PlainText -> {
                    SelectionContainer {
                        Text(
                            text = action.rawText,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSearchWeb(action.rawText) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_search_web_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.qrSearchWebBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onCopyText(action.rawText) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("qr_copy_result_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = strings.copyUrl, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                is ScannedQrAction.DroidLinkPairing -> Unit
            }

            FilledTonalButton(
                onClick = onScanAgain,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("qr_scan_again_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.qrScanAgainBtn)
            }
        }
    }
}

private fun obtainBarcodeScanner(context: Context): BarcodeScanner? {
    return runCatching {
        runCatching { MlKitContext.initializeIfNeeded(context.applicationContext) }
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
        BarcodeScanning.getClient(options)
    }.getOrNull()
}

private fun extractBestBarcodeRaw(barcodes: List<Barcode>): String? {
    for (barcode in barcodes) {
        val urlValue = barcode.url?.url?.trim()
        if (!urlValue.isNullOrEmpty()) return urlValue
        val raw = barcode.rawValue?.trim()
        if (!raw.isNullOrEmpty()) return raw
        val display = barcode.displayValue?.trim()
        if (!display.isNullOrEmpty()) return display
    }
    return null
}
