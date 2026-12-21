package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.data.remote.ControllerLockSecurity

@Composable
fun CalculatorLockSettingsCard(
    settings: AppSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSavePin: (String, Boolean) -> Boolean,
    onToggleAutoLockOnBg: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val useBn = settings.useBengaliUi
    val hasPin = settings.calculatorPinHash.isNotBlank()
    val isActive = settings.calculatorLockEnabled && hasPin

    var showPinDialog by remember { mutableStateOf(false) }
    var enableAfterSave by remember { mutableStateOf(true) }

    ConsoleCard(
        isActive = isActive,
        accentColor = MaterialTheme.colorScheme.tertiary,
        modifier = modifier
    ) {
        CardSectionHeader(
            icon = Icons.Filled.Calculate,
            title = if (useBn) "ক্যালকুলেটর লক" else "Calculator Lock",
            subtitle = if (useBn) {
                "অ্যাপ খুললে ক্যালকুলেটর দেখা যাবে • পিন + '=' দিয়ে আনলক"
            } else {
                "Show a working calculator on open • Unlock with PIN + '='"
            },
            isActive = isActive,
            activeLabel = if (useBn) "চালু" else "ON",
            inactiveLabel = if (useBn) "বন্ধ" else "OFF",
            accentColor = MaterialTheme.colorScheme.tertiary
        )

        // Main ON/OFF Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (useBn) "ক্যালকুলেটর লক চালু রাখুন" else "Enable Calculator Lock",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = if (hasPin) {
                        if (useBn) "গোপন পিন সেট করা আছে — যেকোনো সময় চালু/বন্ধ করুন"
                        else "Passcode is saved — toggle ON or OFF anytime"
                    } else {
                        if (useBn) "চালু করতে ৪–৬ সংখ্যার একটি গোপন পিন সেট করুন"
                        else "Set a 4–6 digit passcode to activate"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = isActive,
                onCheckedChange = { wantEnable ->
                    if (wantEnable && !hasPin) {
                        enableAfterSave = true
                        showPinDialog = true
                    } else {
                        onToggleEnabled(wantEnable)
                    }
                },
                modifier = Modifier.testTag("calculator_lock_enable_switch")
            )
        }

        // Auto-lock on background toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (useBn) "ব্যাকগ্রাউন্ডে গেলে অটো লক" else "Auto-lock on background",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = if (useBn) {
                        "অ্যাপ মিনিমাইজ করে আবার খুললে ক্যালকুলেটর দেখাবে"
                    } else {
                        "Re-show calculator when reopening from background"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = settings.calculatorAutoLockOnBg,
                enabled = hasPin,
                onCheckedChange = onToggleAutoLockOnBg,
                modifier = Modifier.testTag("calculator_lock_autolock_switch")
            )
        }

        // Helper banner explaining usage
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (useBn) {
                    "ব্যবহার: ক্যালকুলেটরে সাধারণ হিসাব (+, −, ×, ÷, %) করা যাবে। অ্যাপ আনলক করতে আপনার গোপন পিন লিখে '=' বাটনে চাপ দিন।"
                } else {
                    "How it works: Use it like a real calculator (+, −, ×, ÷, %). Type your secret passcode and press '=' to unlock the app."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    enableAfterSave = !settings.calculatorLockEnabled
                    showPinDialog = true
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("calculator_lock_set_pin_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Key,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasPin) {
                        if (useBn) "পিন পরিবর্তন" else "Change PIN"
                    } else {
                        if (useBn) "পিন সেট করুন" else "Set PIN"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isActive) {
                FilledTonalButton(
                    onClick = onLockNow,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("calculator_lock_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (useBn) "এখনই লক করুন" else "Lock Now",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showPinDialog) {
        CalculatorPinSetupDialog(
            useBn = useBn,
            isChanging = hasPin,
            onDismiss = { showPinDialog = false },
            onConfirm = { pin ->
                val ok = onSavePin(pin, enableAfterSave)
                if (ok) showPinDialog = false
            }
        )
    }
}

@Composable
private fun CalculatorPinSetupDialog(
    useBn: Boolean,
    isChanging: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var confirmInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Calculate,
                contentDescription = null
            )
        },
        title = {
            Text(
                text = if (isChanging) {
                    if (useBn) "ক্যালকুলেটর পিন পরিবর্তন" else "Change Calculator Passcode"
                } else {
                    if (useBn) "ক্যালকুলেটর পিন সেট করুন" else "Set Calculator Passcode"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (useBn) {
                        "৪ থেকে ৬ সংখ্যার একটি গোপন পিন দিন। ক্যালকুলেটরে এই পিন লিখে '=' চাপলে অ্যাপ আনলক হবে।"
                    } else {
                        "Choose a 4 to 6 digit passcode. Type it in the calculator and press '=' to unlock."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { raw ->
                        pinInput = raw.filter { it.isDigit() }.take(ControllerLockSecurity.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text(if (useBn) "নতুন পিন (৪–৬ সংখ্যা)" else "New Passcode (4–6 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calculator_pin_input")
                )

                OutlinedTextField(
                    value = confirmInput,
                    onValueChange = { raw ->
                        confirmInput = raw.filter { it.isDigit() }.take(ControllerLockSecurity.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text(if (useBn) "পিন পুনরায় লিখুন" else "Confirm Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calculator_pin_confirm_input")
                )

                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("calculator_pin_cancel_button")
            ) {
                Text(if (useBn) "বাতিল" else "Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        !ControllerLockSecurity.isValidPinFormat(pinInput) -> {
                            errorText = if (useBn) "৪ থেকে ৬ সংখ্যার পিন দিন" else "Enter 4 to 6 digits"
                        }
                        pinInput != confirmInput -> {
                            errorText = if (useBn) "দুটি পিন মেলেনি" else "Passcodes do not match"
                        }
                        else -> {
                            onConfirm(pinInput)
                        }
                    }
                },
                modifier = Modifier.testTag("calculator_pin_save_button")
            ) {
                Text(if (useBn) "সেভ করুন" else "Save")
            }
        }
    )
}
