package com.example.ui.screens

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
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.auth.attemptAutoSignIn
import com.example.data.auth.onGoogleSignInClicked

@Composable
fun AuthScreen(
    useBengali: Boolean,
    useDarkTheme: Boolean = true,
    savedVercelUrl: String = "",
    savedEmail: String = "",
    onToggleLanguage: () -> Unit,
    onToggleTheme: () -> Unit = {},
    onAuthSuccess: () -> Unit,
    onGmailPasswordSubmit: (
        email: String,
        password: String,
        isRegister: Boolean,
        vercelUrl: String,
        displayName: String,
        onResult: (Result<String>) -> Unit
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isRegisterMode by remember { mutableStateOf(false) }
    var emailInput by remember { mutableStateOf(savedEmail) }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var vercelUrlInput by remember { mutableStateOf(savedVercelUrl) }

    var isSubmittingCreds by remember { mutableStateOf(false) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var quickCreateSuggested by remember { mutableStateOf(false) }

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
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope
        )
    }

    val submitGmailPassword: () -> Unit = {
        focusManager.clearFocus()
        errorMessage = null
        quickCreateSuggested = false
        isSubmittingCreds = true
        onGmailPasswordSubmit(
            emailInput,
            passwordInput,
            isRegisterMode,
            vercelUrlInput,
            ""
        ) { result ->
            isSubmittingCreds = false
            result.onSuccess {
                onAuthSuccess()
            }.onFailure { err ->
                val code = (err as? com.example.ui.AuthFlowException)?.errorCode.orEmpty()
                quickCreateSuggested = !isRegisterMode && code == "ACCOUNT_NOT_FOUND"
                errorMessage = err.localizedMessage ?: if (useBengali) {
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
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("auth_theme_toggle")
                    ) {
                        Icon(
                            imageVector = if (useDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            contentDescription = if (useBengali) "লাইট বা ডার্ক থিম পরিবর্তন করুন" else "Toggle Light / Dark theme"
                        )
                    }
                    FilledTonalButton(
                        onClick = onToggleLanguage,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auth_language_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = "Language",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (useBengali) "EN" else "বাংলা")
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_console_hero),
                        contentDescription = "DroidLink",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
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
                            .align(Alignment.BottomStart)
                            .padding(16.dp)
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
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }

                ConsoleCard(isActive = true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = "Account Sign In",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = if (useBengali) "Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন" else "Sign In with Gmail & Password",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (useBengali) {
                                    "ওয়েবসাইটের Gmail ও পাসওয়ার্ড ব্যবহার করে সরাসরি অ্যাপে লগইন বা নতুন অ্যাকাউন্ট তৈরি করুন।"
                                } else {
                                    "Log in or create an account with your Gmail & password to enter DroidLink."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilterChip(
                            selected = !isRegisterMode,
                            onClick = {
                                isRegisterMode = false
                                errorMessage = null
                                quickCreateSuggested = false
                            },
                            label = {
                                Text(if (useBengali) "লগইন" else "Login")
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("auth_mode_login")
                        )
                        FilterChip(
                            selected = isRegisterMode,
                            onClick = {
                                isRegisterMode = true
                                errorMessage = null
                                quickCreateSuggested = false
                            },
                            label = {
                                Text(if (useBengali) "নতুন অ্যাকাউন্ট" else "Create Account")
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("auth_mode_register")
                        )
                    }

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text(if (useBengali) "Gmail ঠিকানা" else "Gmail Address") },
                        placeholder = { Text("example@gmail.com") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Email, contentDescription = null)
                        },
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
                                    submitGmailPassword()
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
                                    "ওয়েবসাইটের URL দিলে সরাসরি ওয়েবসাইট অ্যাকাউন্ট ও PIN সিঙ্ক হবে; খালি রাখলেও প্রবেশ করা যাবে।"
                                } else {
                                    "Enter your Vercel URL to verify against the website & sync PIN, or leave blank."
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Language, contentDescription = null)
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_vercel_url_input")
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Start
                                )
                                if (quickCreateSuggested) {
                                    FilledTonalButton(
                                        onClick = {
                                            isRegisterMode = true
                                            quickCreateSuggested = false
                                            errorMessage = null
                                            isSubmittingCreds = true
                                            onGmailPasswordSubmit(
                                                emailInput,
                                                passwordInput,
                                                true,
                                                vercelUrlInput,
                                                ""
                                            ) { res ->
                                                isSubmittingCreds = false
                                                res.onSuccess {
                                                    onAuthSuccess()
                                                }.onFailure { err ->
                                                    errorMessage = err.localizedMessage
                                                }
                                            }
                                        },
                                        enabled = !isSubmittingCreds && !isGoogleLoading,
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
                                            if (useBengali) {
                                                "নতুন অ্যাকাউন্ট তৈরি করে প্রবেশ করুন"
                                            } else {
                                                "Create Account & Enter"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = submitGmailPassword,
                        enabled = !isSubmittingCreds && !isGoogleLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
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
                                imageVector = if (isRegisterMode) Icons.Filled.PersonAdd else Icons.Filled.Login,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isRegisterMode && useBengali -> "নতুন অ্যাকাউন্ট তৈরি করে প্রবেশ করুন"
                                    isRegisterMode -> "Create Account & Enter"
                                    useBengali -> "Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন"
                                    else -> "Sign In & Enter App"
                                },
                                style = MaterialTheme.typography.titleSmall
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
                            isGoogleLoading = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isGoogleLoading = false
                                    onAuthSuccess()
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
                                }
                            )
                        },
                        enabled = !isSubmittingCreds && !isGoogleLoading,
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
                                imageVector = Icons.Filled.Login,
                                contentDescription = "Sign in with Google",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (useBengali) "Google ওয়ান-ট্যাপ দিয়ে এগিয়ে যান" else "Sign in with Google",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
