package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.auth.attemptAutoSignIn
import com.example.data.auth.onGoogleSignInClicked
import com.example.ui.AuthFlowException
import com.example.ui.screens.controller.PartitionSwitcherBar

@Composable
fun AuthScreen(
    useBengali: Boolean,
    useDarkTheme: Boolean = true,
    savedVercelUrl: String = "",
    savedEmail: String = "",
    savedPairingPin: String = "",
    onToggleLanguage: () -> Unit,
    onToggleTheme: () -> Unit = {},
    onAuthSuccess: () -> Unit,
    onHostPinUnlock: () -> Unit = {},
    onGmailPasswordSubmit: (
        email: String,
        password: String,
        isRegister: Boolean,
        vercelUrl: String,
        displayName: String,
        skipWebsiteCheck: Boolean,
        onResult: (Result<String>) -> Unit
    ) -> Unit,
    onSwitchToController: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val textToolbar = LocalTextToolbar.current
    val credentialManager = remember(context) {
        runCatching { CredentialManager.create(context) }.getOrNull()
    }

    DisposableEffect(textToolbar) {
        onDispose { runCatching { textToolbar.hide() } }
    }

    var isRegisterMode by remember { mutableStateOf(false) }
    var emailInput by remember { mutableStateOf(savedEmail) }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var vercelUrlInput by remember { mutableStateOf(savedVercelUrl) }

    var showHostPinUnlock by remember { mutableStateOf(false) }
    var hostPinInput by remember { mutableStateOf("") }
    var hostPinError by remember { mutableStateOf<String?>(null) }

    var isSubmittingCreds by remember { mutableStateOf(false) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var authCompleted by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorCode by remember { mutableStateOf("") }

    fun verifyAndUnlockHostPin() {
        runCatching { textToolbar.hide() }
        focusManager.clearFocus()
        val entered = hostPinInput.filter { it.isDigit() }.trim()
        val expected = savedPairingPin.filter { it.isDigit() }.trim()
        if (entered.length < 4) {
            hostPinError = if (useBengali) "৪–৮ সংখ্যার সঠিক পেয়ারিং পিন দিন।" else "Enter a valid 4–8 digit Pairing PIN."
            return
        }
        val matched = expected.isNotBlank() && java.security.MessageDigest.isEqual(
            entered.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
        if (matched) {
            hostPinError = null
            onHostPinUnlock()
        } else {
            hostPinError = if (useBengali) {
                "পেয়ারিং পিন মেলেনি। এই ফোনের সঠিক পিন দিন (নতুন অ্যাপে ডিফল্ট: 482910)।"
            } else {
                "Pairing PIN does not match. Enter this device's PIN (default on fresh install: 482910)."
            }
        }
    }

    fun completeAuthOnce() {
        if (!authCompleted) {
            authCompleted = true
            onAuthSuccess()
        }
    }

    LaunchedEffect(savedEmail) {
        if (emailInput.isBlank() && savedEmail.isNotBlank()) {
            emailInput = savedEmail
        }
    }

    LaunchedEffect(savedVercelUrl) {
        if (vercelUrlInput.isBlank() && savedVercelUrl.isNotBlank()) {
            vercelUrlInput = savedVercelUrl
        }
    }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                if (!isSubmittingCreds && !isGoogleLoading) {
                    completeAuthOnce()
                }
            },
            onUnauthenticated = {},
            scope = scope
        )
    }

    fun executeCredSubmit(registerOverride: Boolean = isRegisterMode, skipWebsiteCheck: Boolean = false) {
        runCatching { textToolbar.hide() }
        focusManager.clearFocus()
        errorMessage = null
        errorCode = ""
        isSubmittingCreds = true
        onGmailPasswordSubmit(
            emailInput,
            passwordInput,
            registerOverride,
            vercelUrlInput,
            "",
            skipWebsiteCheck
        ) { result ->
            isSubmittingCreds = false
            result.onSuccess {
                completeAuthOnce()
            }.onFailure { err ->
                val flowEx = err as? AuthFlowException
                errorCode = flowEx?.errorCode.orEmpty()
                errorMessage = err.localizedMessage?.takeIf { it.isNotBlank() } ?: if (useBengali) {
                    "লগইন ব্যর্থ হয়েছে"
                } else {
                    "Authentication failed"
                }
            }
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    val heroBitmap = rememberSampledDrawableBitmap(R.drawable.img_console_hero)
                    if (heroBitmap != null) {
                        Image(
                            bitmap = heroBitmap,
                            contentDescription = "DroidLink",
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
                                        Color(0x550B101B),
                                        Color(0xEB0B101B)
                                    )
                                )
                            )
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onToggleTheme,
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x990F172A),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("auth_theme_toggle")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (useDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                    contentDescription = if (useBengali) "লাইট বা ডার্ক থিম পরিবর্তন করুন" else "Toggle Light / Dark theme",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = onToggleLanguage,
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x990F172A),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("auth_language_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Translate,
                                    contentDescription = "Language",
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (useBengali) "EN" else "বাংলা",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = if (useBengali) "ড্রয়েডলিংক" else "DroidLink",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = if (useBengali) {
                                "পারমিশন হাব, ওয়েব পোর্টাল ও ক্লাউড রিমোট হোস্ট"
                            } else {
                                "Permissions Hub, Web Portal & Cloud Remote Host"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (onSwitchToController != null) {
                    PartitionSwitcherBar(
                        isControllerActive = false,
                        useBengali = useBengali,
                        onSelectHost = { },
                        onSelectController = onSwitchToController,
                        modifier = Modifier.padding(horizontal = 0.dp)
                    )
                }

                ConsoleCard(isActive = true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = "Account Sign In",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (useBengali) "Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন" else "Sign In with Gmail & Password",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (useBengali) {
                                    "ওয়েবসাইটের অ্যাকাউন্ট দিয়ে সরাসরি লগইন অথবা নতুন অ্যাকাউন্ট তৈরি করুন।"
                                } else {
                                    "Log in or create an account with your Gmail & password."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AuthModeTab(
                                selected = !isRegisterMode,
                                icon = Icons.AutoMirrored.Filled.Login,
                                label = if (useBengali) "লগইন" else "Login",
                                onClick = {
                                    isRegisterMode = false
                                    errorMessage = null
                                    errorCode = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("auth_mode_login")
                            )
                            AuthModeTab(
                                selected = isRegisterMode,
                                icon = Icons.Filled.PersonAdd,
                                label = if (useBengali) "নতুন অ্যাকাউন্ট" else "Create Account",
                                onClick = {
                                    isRegisterMode = true
                                    errorMessage = null
                                    errorCode = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("auth_mode_register")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text(if (useBengali) "Gmail ঠিকানা" else "Gmail Address") },
                        placeholder = { Text("example@gmail.com") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Email, contentDescription = null)
                        },
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_email_input")
                    )

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = {
                            Text(
                                if (useBengali) {
                                    "পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)"
                                } else {
                                    "Password (min 6 chars)"
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Lock, contentDescription = null)
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showPassword = !showPassword },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isSubmittingCreds && !isGoogleLoading) {
                                    executeCredSubmit()
                                }
                            }
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_password_input")
                    )

                    OutlinedTextField(
                        value = vercelUrlInput,
                        onValueChange = { vercelUrlInput = it },
                        label = {
                            Text(
                                if (useBengali) {
                                    "Vercel ওয়েবসাইট URL (ঐচ্ছিক)"
                                } else {
                                    "Vercel Website URL (Optional)"
                                }
                            )
                        },
                        placeholder = { Text("https://your-droidlink.vercel.app") },
                        supportingText = {
                            Text(
                                if (useBengali) {
                                    "URL দিলে ওয়েবসাইট অ্যাকাউন্ট ও PIN সিঙ্ক হবে; খালি রাখলেও প্রবেশ করা যাবে।"
                                } else {
                                    "Optional: verifies against your website & syncs PIN automatically."
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Language, contentDescription = null)
                        },
                        trailingIcon = {
                            if (vercelUrlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        vercelUrlInput = ""
                                        if (errorCode == "NETWORK_UNREACHABLE") {
                                            errorMessage = null
                                            errorCode = ""
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = if (useBengali) "URL মুছুন" else "Clear URL",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_vercel_url_input")
                    )

                    val isNetworkUnreachable = errorCode == "NETWORK_UNREACHABLE"
                    val isAccountNotFound = !isRegisterMode && errorCode == "ACCOUNT_NOT_FOUND"
                    val isGoogleAuthError = errorCode == "GOOGLE_REAUTH_FAILED" || errorCode == "GOOGLE_NO_CREDENTIAL"

                    AnimatedVisibility(
                        visible = !errorMessage.isNullOrBlank(),
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(150)) + shrinkVertically()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isNetworkUnreachable) Icons.Filled.CloudOff else Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = when {
                                            isNetworkUnreachable && useBengali -> "সার্ভারে সংযোগ পাওয়া যায়নি"
                                            isNetworkUnreachable -> "Website Server Unreachable"
                                            isGoogleAuthError && useBengali -> "Google সাইন-ইন ব্যর্থ হয়েছে"
                                            isGoogleAuthError -> "Google Sign-In Failed"
                                            isAccountNotFound && useBengali -> "অ্যাকাউন্ট পাওয়া যায়নি"
                                            isAccountNotFound -> "Account Not Found"
                                            useBengali -> "লগইন তথ্য যাচাই করুন"
                                            else -> "Unable to Sign In"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }

                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Start
                                )

                                if (isNetworkUnreachable) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { executeCredSubmit(skipWebsiteCheck = false) },
                                            enabled = !isSubmittingCreds && !isGoogleLoading,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.45f)
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("auth_retry_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (useBengali) "আবার চেষ্টা" else "Retry",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        FilledTonalButton(
                                            onClick = { executeCredSubmit(skipWebsiteCheck = true) },
                                            enabled = !isSubmittingCreds && !isGoogleLoading,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            modifier = Modifier
                                                .weight(1.35f)
                                                .height(48.dp)
                                                .testTag("auth_continue_offline_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.OfflineBolt,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (useBengali) "অফলাইনে প্রবেশ" else "Enter Offline",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (isAccountNotFound) {
                                    FilledTonalButton(
                                        onClick = {
                                            isRegisterMode = true
                                            executeCredSubmit(registerOverride = true, skipWebsiteCheck = false)
                                        },
                                        enabled = !isSubmittingCreds && !isGoogleLoading,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("auth_quick_create_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (useBengali) {
                                                "অ্যাকাউন্ট তৈরি ও প্রবেশ করুন"
                                            } else {
                                                "Create Account & Enter"
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { executeCredSubmit() },
                        enabled = !isSubmittingCreds && !isGoogleLoading,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("gmail_password_submit_button")
                    ) {
                        if (isSubmittingCreds) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isRegisterMode) Icons.Filled.PersonAdd else Icons.AutoMirrored.Filled.Login,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isRegisterMode && useBengali -> "অ্যাকাউন্ট তৈরি ও প্রবেশ করুন"
                                    isRegisterMode -> "Create Account & Enter"
                                    useBengali -> "লগইন করে প্রবেশ করুন"
                                    else -> "Sign In & Enter App"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                            text = if (useBengali) "অথবা" else "OR",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f))
                    }

                    OutlinedButton(
                        onClick = {
                            errorMessage = null
                            errorCode = ""
                            isGoogleLoading = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isGoogleLoading = false
                                    completeAuthOnce()
                                },
                                onAuthError = { msg ->
                                    isGoogleLoading = false
                                    errorMessage = msg
                                },
                                scope = scope,
                                onAuthCancelled = { hint ->
                                    isGoogleLoading = false
                                    if (!hint.isNullOrBlank()) {
                                        errorMessage = hint
                                    }
                                },
                                useBengali = useBengali,
                                onAuthErrorCode = { code ->
                                    errorCode = code
                                }
                            )
                        },
                        enabled = !isSubmittingCreds && !isGoogleLoading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("google_sign_in_button")
                    ) {
                        if (isGoogleLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Login,
                                contentDescription = "Sign in with Google",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (useBengali) "Google ওয়ান-ট্যাপ দিয়ে এগিয়ে যান" else "Sign in with Google",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

                    OutlinedButton(
                        onClick = {
                            showHostPinUnlock = !showHostPinUnlock
                            hostPinError = null
                        },
                        enabled = !isSubmittingCreds && !isGoogleLoading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("host_pin_unlock_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Pin,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (useBengali) "Google ছাড়াই পিন দিয়ে হোস্ট খুলুন"
                            else "Open Host with PIN (No Google)",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    AnimatedVisibility(visible = showHostPinUnlock) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (useBengali) {
                                    "একই Wi-Fi বা হটস্পটে Google লগইন ছাড়াই লোকাল হোস্ট চালু হবে। (ইন্টারনেট দিয়ে একাউন্ট-টু-একাউন্ট সিঙ্কের জন্য Google লগইন লাগবে।)"
                                } else {
                                    "Starts local Host mode on Wi-Fi / Hotspot without Google Sign-In. (Google Sign-In is only needed for internet cloud sync.)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = hostPinInput,
                                onValueChange = { next ->
                                    hostPinInput = next.filter { it.isDigit() }.take(8)
                                    hostPinError = null
                                },
                                label = {
                                    Text(if (useBengali) "হোস্ট পেয়ারিং পিন" else "Host Pairing PIN")
                                },
                                placeholder = { Text("482910") },
                                leadingIcon = { Icon(Icons.Filled.Pin, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { verifyAndUnlockHostPin() }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("host_pin_unlock_input")
                            )
                            AnimatedVisibility(visible = !hostPinError.isNullOrBlank()) {
                                Text(
                                    text = hostPinError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Button(
                                onClick = { verifyAndUnlockHostPin() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("host_pin_unlock_submit")
                            ) {
                                Icon(Icons.Filled.OfflineBolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (useBengali) "পিন দিয়ে হোস্ট চালু করুন" else "Unlock Local Host",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthModeTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(180),
        label = "authTabBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "authTabFg"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
        } else {
            null
        },
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
