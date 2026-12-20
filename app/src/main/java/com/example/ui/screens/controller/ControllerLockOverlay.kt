package com.example.ui.screens.controller

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.remote.ControllerLockSecurity
import com.example.data.remote.RemoteControllerUiState
import kotlinx.coroutines.delay

@Composable
fun ControllerLockOverlay(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onSubmitPin: (String) -> Unit,
    onBiometricUnlocked: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var cooldownSec by remember { mutableIntStateOf(0) }

    val keyguardManager = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    val canUseDeviceLock = remember(keyguardManager, state.lockBiometricEnabled) {
        state.lockBiometricEnabled && (keyguardManager?.isDeviceSecure == true)
    }

    @Suppress("DEPRECATION")
    val deviceLockLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pinInput = ""
            onBiometricUnlocked()
        }
    }

    LaunchedEffect(state.lockCooldownUntilMs) {
        while (true) {
            val remaining = ControllerLockSecurity.remainingCooldownSeconds(state.lockCooldownUntilMs)
            cooldownSec = remaining
            if (remaining <= 0) break
            delay(500L)
        }
    }

    LaunchedEffect(state.lockError) {
        if (!state.lockError.isNullOrBlank()) {
            pinInput = ""
        }
    }

    fun launchDeviceUnlock() {
        @Suppress("DEPRECATION")
        val intent = keyguardManager?.createConfirmDeviceCredentialIntent(
            if (useBengali) "রিমোট কন্ট্রোলার আনলক" else "Unlock Remote Controller",
            if (useBengali) "ফিঙ্গারপ্রিন্ট বা ফোনের লক দিয়ে যাচাই করুন" else "Verify with fingerprint, face, or screen lock"
        )
        if (intent != null) {
            runCatching { deviceLockLauncher.launch(intent) }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = if (useBengali) "লক করা" else "Locked",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(30.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (useBengali) "রিমোট কন্ট্রোলার লক আছে" else "Remote Controller Locked",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        state.lockHasPin && canUseDeviceLock && useBengali -> "আনলক করতে PIN লিখুন অথবা বায়োমেট্রিক ব্যবহার করুন"
                        state.lockHasPin && canUseDeviceLock -> "Enter your PIN or use device biometric to unlock"
                        state.lockHasPin && useBengali -> "আনলক করতে আপনার নিরাপত্তা PIN লিখুন"
                        state.lockHasPin -> "Enter your security PIN to continue"
                        useBengali -> "ফোনের ফিঙ্গারপ্রিন্ট বা স্ক্রিন লক দিয়ে আনলক করুন"
                        else -> "Use your device biometric or screen lock to unlock"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (state.lockHasPin) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    val slotCount = ControllerLockSecurity.MAX_PIN_LENGTH
                    for (i in 0 until slotCount) {
                        val filled = i < pinInput.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                        )
                    }
                }
            }

            AnimatedVisibility(visible = cooldownSec > 0 || !state.lockError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (cooldownSec > 0) {
                            if (useBengali) "অনেকবার ভুল চেষ্টা। $cooldownSec সেকেন্ড পরে চেষ্টা করুন।"
                            else "Too many failed attempts. Retry in ${cooldownSec}s."
                        } else {
                            state.lockError.orEmpty()
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (state.lockHasPin) {
                val keys = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLEAR", "0", "BACK")
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    keys.forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            row.forEach { key ->
                                Surface(
                                    onClick = {
                                        if (cooldownSec > 0) return@Surface
                                        when (key) {
                                            "CLEAR" -> pinInput = ""
                                            "BACK" -> if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                            else -> if (pinInput.length < ControllerLockSecurity.MAX_PIN_LENGTH) {
                                                pinInput += key
                                            }
                                        }
                                    },
                                    enabled = cooldownSec <= 0,
                                    shape = CircleShape,
                                    color = if (key == "CLEAR" || key == "BACK") {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .size(66.dp)
                                        .testTag("ctrl_lock_key_$key")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (key == "BACK") {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                                contentDescription = if (useBengali) "মুছুন" else "Backspace",
                                                modifier = Modifier.size(22.dp)
                                            )
                                        } else {
                                            Text(
                                                text = if (key == "CLEAR") (if (useBengali) "C" else "C") else key,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { onSubmitPin(pinInput) },
                    enabled = cooldownSec <= 0 && pinInput.length >= ControllerLockSecurity.MIN_PIN_LENGTH,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("ctrl_lock_unlock_pin_btn")
                ) {
                    Text(
                        text = if (useBengali) "PIN দিয়ে আনলক করুন" else "Unlock with PIN",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (canUseDeviceLock) {
                OutlinedButton(
                    onClick = { launchDeviceUnlock() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("ctrl_lock_biometric_btn")
                ) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (useBengali) "বায়োমেট্রিক / ফোনের লক দিয়ে আনলক" else "Unlock with Biometric / Device Lock",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            TextButton(
                onClick = onSignOut,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("ctrl_lock_logout_btn")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (useBengali) "সাইন আউট করুন" else "Sign out instead")
            }
        }
    }
}
