package com.example.ui.screens.controller

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.auth.GoogleIdTokenResult
import com.example.data.auth.requestGoogleIdToken
import com.example.data.remote.RemoteControllerClient
import com.example.data.remote.RemoteControllerUiState
import com.example.ui.screens.rememberSampledDrawableBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ControllerAuthMode {
    LOGIN,
    REGISTER,
    OTP_PIN
}

@Composable
fun ControllerAuthView(
    uiState: RemoteControllerUiState,
    useBengali: Boolean,
    onLoginSubmit: (vercelUrl: String, email: String, password: String, isRegister: Boolean) -> Unit,
    onGoogleTokenSubmit: (vercelUrl: String, idToken: String) -> Unit,
    onPinSubmit: (vercelUrl: String, email: String, pin: String) -> Unit = { _, _, _ -> },
    onCheckGoogleConfig: (vercelUrl: String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val textToolbar = LocalTextToolbar.current
    val credentialManager = remember(context) { runCatching { CredentialManager.create(context) }.getOrNull() }

    DisposableEffect(textToolbar) {
        onDispose { runCatching { textToolbar.hide() } }
    }

    var authMode by remember { mutableStateOf(ControllerAuthMode.LOGIN) }
    var vercelUrl by remember { mutableStateOf(uiState.vercelUrl) }
    var email by remember { mutableStateOf(uiState.email) }
    var password by remember { mutableStateOf("") }
    var otpPin by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showOtpPin by remember { mutableStateOf(true) }
    var showAdvancedPinFields by remember { mutableStateOf(false) }
    var localGoogleError by remember { mutableStateOf<String?>(null) }
    var localGoogleErrorCode by remember { mutableStateOf("") }
    var isGoogleBusy by remember { mutableStateOf(false) }

    val isRegister = authMode == ControllerAuthMode.REGISTER
    val isOtpMode = authMode == ControllerAuthMode.OTP_PIN
    val effectiveUrl = vercelUrl.ifBlank { uiState.vercelUrl }.ifBlank { RemoteControllerClient.DEFAULT_CLOUD_URL }
    val isLocalUrl = remember(effectiveUrl) { RemoteControllerClient.isLocalHostUrl(effectiveUrl) }

    LaunchedEffect(uiState.vercelUrl) {
        if (vercelUrl.isBlank() && uiState.vercelUrl.isNotBlank()) vercelUrl = uiState.vercelUrl
    }
    LaunchedEffect(uiState.email) {
        if (email.isBlank() && uiState.email.isNotBlank()) email = uiState.email
    }
    LaunchedEffect(vercelUrl) {
        val clean = RemoteControllerClient.normalizeOriginUrl(vercelUrl)
        if (clean.isNotBlank() && !RemoteControllerClient.isLocalHostUrl(clean)) {
            delay(550L)
            onCheckGoogleConfig(clean)
        }
    }

    val combinedError = localGoogleError ?: uiState.authError

    fun triggerGoogleSignIn() {
        localGoogleError = null
        localGoogleErrorCode = ""
        val cleanUrl = RemoteControllerClient.normalizeOriginUrl(effectiveUrl)
        if (cleanUrl.isBlank()) {
            localGoogleError = if (useBengali) {
                "বৈধ Vercel ওয়েবসাইট URL দিন (যেমন: https://droidlink-sage.vercel.app)।"
            } else {
                "Enter a valid Vercel website URL (e.g. https://droidlink-sage.vercel.app)."
            }
            return
        }
        isGoogleBusy = true
        scope.launch {
            try {
                // Prefer the server's live GOOGLE_CLIENT_ID so APK and website always verify the same audience.
                val liveServerClientId = uiState.googleServerClientId.takeIf { it.isNotBlank() }
                    ?: RemoteControllerClient.fetchGoogleConfig(cleanUrl).getOrNull()?.clientId.orEmpty()
                val fallbackClientId = runCatching { context.getString(R.string.default_web_client_id) }.getOrNull().orEmpty()
                val resolvedClientId = liveServerClientId.ifBlank { fallbackClientId }

                when (val result = requestGoogleIdToken(context, credentialManager, resolvedClientId, useBengali)) {
                    is GoogleIdTokenResult.Success -> {
                        onGoogleTokenSubmit(cleanUrl, result.idToken)
                    }
                    is GoogleIdTokenResult.Cancelled -> {
                        // User dismissed account picker silently.
                    }
                    is GoogleIdTokenResult.Failure -> {
                        localGoogleError = result.message
                        localGoogleErrorCode = result.errorCode
                    }
                }
            } finally {
                isGoogleBusy = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .clip(RoundedCornerShape(20.dp))
            ) {
                val hero = rememberSampledDrawableBitmap(R.drawable.img_console_hero)
                if (hero != null) {
                    Image(
                        bitmap = hero,
                        contentDescription = "Remote Controller",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x5506293D), Color(0xEE0B101B))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DevicesOther,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (useBengali) "রিমোট কন্ট্রোলার পার্টিশন" else "Remote Controller Partition",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (useBengali) {
                            "লগইন করে অন্য সব DroidLink ফোন এখান থেকেই কন্ট্রোল করুন"
                        } else {
                            "Sign in to control all paired DroidLink phones right from this app"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        maxLines = 2
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        @Composable
                        fun ModeTab(
                            mode: ControllerAuthMode,
                            label: String,
                            icon: androidx.compose.ui.graphics.vector.ImageVector,
                            tag: String
                        ) {
                            val active = authMode == mode
                            Surface(
                                onClick = {
                                    authMode = mode
                                    localGoogleError = null
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag(tag)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = null,
                                        tint = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        ModeTab(
                            mode = ControllerAuthMode.LOGIN,
                            label = if (useBengali) "লগইন" else "Log In",
                            icon = Icons.AutoMirrored.Filled.Login,
                            tag = "controller_auth_tab_login"
                        )
                        ModeTab(
                            mode = ControllerAuthMode.OTP_PIN,
                            label = if (useBengali) "OTP/পিন" else "OTP / PIN",
                            icon = Icons.Filled.Pin,
                            tag = "controller_auth_tab_otp"
                        )
                        ModeTab(
                            mode = ControllerAuthMode.REGISTER,
                            label = if (useBengali) "একাউন্ট" else "Sign Up",
                            icon = Icons.Filled.PersonAdd,
                            tag = "controller_auth_tab_register"
                        )
                    }

                    if (!isOtpMode || showAdvancedPinFields) {
                        OutlinedTextField(
                            value = vercelUrl,
                            onValueChange = {
                                vercelUrl = it
                                localGoogleError = null
                            },
                            label = {
                                Text(if (useBengali) "Vercel ওয়েবসাইট URL" else "Vercel Website URL")
                            },
                            placeholder = { Text(RemoteControllerClient.DEFAULT_CLOUD_URL) },
                            leadingIcon = { Icon(Icons.Filled.Language, contentDescription = null) },
                            trailingIcon = {
                                if (uiState.googleConfigChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else if (uiState.googleConfigChecked && uiState.googleSignInReady) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Google Ready",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            supportingText = {
                                val hintText = when {
                                    uiState.googleConfigChecking && useBengali -> "সার্ভার ও Google লগইন যাচাই করা হচ্ছে..."
                                    uiState.googleConfigChecking -> "Checking server & Google Sign-In..."
                                    uiState.googleConfigChecked && uiState.googleSignInReady && useBengali -> "সার্ভার যুক্ত — Google দিয়ে এক-ট্যাপ লগইন প্রস্তুত"
                                    uiState.googleConfigChecked && uiState.googleSignInReady -> "Server ready — one-tap Google Sign-In enabled"
                                    uiState.googleConfigChecked && uiState.googleConfigSource == "unreachable" && useBengali -> "সার্ভারে পৌঁছানো যায়নি — URL ও ইন্টারনেট চেক করুন"
                                    uiState.googleConfigChecked && uiState.googleConfigSource == "unreachable" -> "Server unreachable — check URL & connection"
                                    useBengali -> "ওয়েবসাইটের একই একাউন্ট ও Google লগইন এখানে সিঙ্ক হবে"
                                    else -> "Syncs directly with your website account & Google Sign-In"
                                }
                                Text(
                                    text = hintText,
                                    color = if (uiState.googleConfigChecked && uiState.googleSignInReady) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("controller_vercel_url_input")
                        )
                    }

                    if (!isOtpMode) {
                        Button(
                            onClick = { triggerGoogleSignIn() },
                            enabled = !uiState.isAuthLoading && !isGoogleBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("controller_google_signin_button")
                        ) {
                            if (isGoogleBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(19.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (useBengali) "Google দিয়ে দ্রুত লগইন করুন" else "Continue with Google",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f))
                            Text(
                                text = if (useBengali) "অথবা Gmail ও পাসওয়ার্ড" else "OR EMAIL & PASSWORD",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f))
                        }

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(if (useBengali) "Gmail ঠিকানা" else "Gmail Address") },
                            placeholder = { Text("example@gmail.com") },
                            leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("controller_email_input")
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(if (useBengali) "পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)" else "Password (min 6 chars)") },
                            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPassword = !showPassword },
                                    modifier = Modifier.testTag("controller_password_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    runCatching { textToolbar.hide() }
                                    focusManager.clearFocus()
                                    localGoogleError = null
                                    onLoginSubmit(vercelUrl, email, password, isRegister)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("controller_password_input")
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = when {
                                    isLocalUrl && useBengali -> "লোকাল হোস্ট শনাক্ত হয়েছে — শুধু পেয়ারিং নাম্বার দিলেই লগইন হবে।"
                                    isLocalUrl -> "Local host detected — enter the Pairing Number only."
                                    useBengali -> "কোনো লিংক বা Gmail ছাড়াই শুধু আপনার পেয়ারিং নাম্বার (বা OTP) লিখে লগইন করুন।"
                                    else -> "Just enter your Pairing Number (or OTP) — no link or Gmail needed."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        OutlinedTextField(
                            value = otpPin,
                            onValueChange = { next ->
                                otpPin = next.filter { it.isDigit() }.take(8)
                                localGoogleError = null
                            },
                            label = {
                                Text(
                                    if (useBengali) "পেয়ারিং নাম্বার / OTP (৪–৮ সংখ্যা)"
                                    else "Pairing Number / OTP (4-8 digits)"
                                )
                            },
                            placeholder = { Text("482910") },
                            leadingIcon = { Icon(Icons.Filled.Pin, contentDescription = null) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showOtpPin = !showOtpPin },
                                    modifier = Modifier.testTag("controller_otp_visibility_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (showOtpPin) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showOtpPin) "Hide PIN" else "Show PIN"
                                    )
                                }
                            },
                            visualTransformation = if (showOtpPin) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    runCatching { textToolbar.hide() }
                                    focusManager.clearFocus()
                                    localGoogleError = null
                                    onPinSubmit(
                                        if (showAdvancedPinFields) effectiveUrl else "",
                                        if (isLocalUrl || !showAdvancedPinFields) "" else email,
                                        otpPin
                                    )
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("controller_otp_pin_input")
                        )

                        androidx.compose.material3.TextButton(
                            onClick = { showAdvancedPinFields = !showAdvancedPinFields },
                            modifier = Modifier
                                .align(Alignment.Start)
                                .heightIn(min = 48.dp)
                                .testTag("controller_otp_advanced_toggle")
                        ) {
                            Text(
                                text = when {
                                    showAdvancedPinFields && useBengali -> "সার্ভার লিংক ও Gmail লুকান"
                                    showAdvancedPinFields -> "Hide server link & Gmail"
                                    useBengali -> "অন্য সার্ভার লিংক বা Gmail দিন (ঐচ্ছিক)"
                                    else -> "Custom server link or Gmail (optional)"
                                },
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        if (showAdvancedPinFields && !isLocalUrl) {
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = {
                                    Text(if (useBengali) "Gmail ঠিকানা (ঐচ্ছিক)" else "Gmail Address (optional)")
                                },
                                placeholder = { Text("example@gmail.com") },
                                leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Done
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("controller_otp_email_input")
                            )
                        }
                    }

                    AnimatedVisibility(visible = !combinedError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = combinedError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                if (localGoogleErrorCode.isNotBlank() || uiState.authErrorCode.startsWith("GOOGLE_")) {
                                    OutlinedButton(
                                        onClick = { triggerGoogleSignIn() },
                                        enabled = !uiState.isAuthLoading && !isGoogleBusy,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("controller_google_retry_button")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (useBengali) "Google আবার চেষ্টা করুন" else "Retry Google Sign-In")
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            runCatching { textToolbar.hide() }
                            focusManager.clearFocus()
                            localGoogleError = null
                            if (isOtpMode) {
                                onPinSubmit(
                                    if (showAdvancedPinFields) effectiveUrl else "",
                                    if (isLocalUrl || !showAdvancedPinFields) "" else email,
                                    otpPin
                                )
                            } else {
                                onLoginSubmit(effectiveUrl, email, password, isRegister)
                            }
                        },
                        enabled = !uiState.isAuthLoading && !isGoogleBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("controller_submit_button")
                    ) {
                        if (uiState.isAuthLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        } else {
                            Icon(
                                imageVector = when {
                                    isOtpMode -> Icons.Filled.Pin
                                    isRegister -> Icons.Filled.PersonAdd
                                    else -> Icons.AutoMirrored.Filled.Login
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isOtpMode && useBengali -> "OTP / পিন দিয়ে লগইন করুন"
                                    isOtpMode -> "Log In with OTP / PIN"
                                    isRegister && useBengali -> "কন্ট্রোলার একাউন্ট তৈরি করুন"
                                    isRegister -> "Create Controller Account"
                                    useBengali -> "রিমোট কন্ট্রোলারে প্রবেশ করুন"
                                    else -> "Enter Remote Controller"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
