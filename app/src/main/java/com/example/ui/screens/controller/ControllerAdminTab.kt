package com.example.ui.screens.controller

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.app.KeyguardManager
import android.content.Context
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.data.remote.ControllerLockSecurity
import com.example.data.remote.RemoteControllerUiState
import com.example.service.AdminMacro
import com.example.ui.screens.ConsoleCard
import com.example.ui.screens.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerAdminTab(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onCommand: (String, Map<String, Any?>) -> Unit,
    onRunTerminalCmd: (String) -> Unit,
    onClearTerminal: () -> Unit,
    onRunMacro: (AdminMacro) -> Unit,
    onSaveMacro: (String, List<String>) -> Unit,
    onDeleteMacro: (String) -> Unit,
    onRefreshMacros: () -> Unit,
    onSaveSchedule: (AdminMacro, String, String, Int) -> Unit,
    onToggleSchedule: (String, Boolean) -> Unit,
    onDeleteSchedule: (String) -> Unit,
    onRefreshAudit: () -> Unit,
    onClearAudit: () -> Unit,
    onToggleLockEnabled: (Boolean) -> Unit = {},
    onSavePin: (String) -> Unit = {},
    onRemovePin: () -> Unit = {},
    onToggleBiometricLock: (Boolean) -> Unit = {},
    onToggleAutoLockBg: (Boolean) -> Unit = {},
    inactivityLockMinutes: Int = 5,
    onSetInactivityLockMinutes: (Int) -> Unit = {},
    onLockNow: () -> Unit = {}
) {
    val context = LocalContext.current
    val dev = state.activeDevice
    var cmdInput by remember { mutableStateOf("") }
    var macroName by remember { mutableStateOf("") }
    var macroCmds by remember { mutableStateOf("") }
    var schTime by remember { mutableStateOf("09:00") }
    var showPinDialog by remember { mutableStateOf(false) }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var pinDialogError by remember { mutableStateOf<String?>(null) }

    val deviceSecure = remember(context) {
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = {
                showPinDialog = false
                newPinInput = ""
                confirmPinInput = ""
                pinDialogError = null
            },
            title = {
                Text(
                    if (state.lockHasPin) {
                        if (useBengali) "Controller PIN পরিবর্তন" else "Change Controller PIN"
                    } else {
                        if (useBengali) "নতুন Controller PIN সেট করুন" else "Set Controller PIN"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = {
                            if (it.length <= ControllerLockSecurity.MAX_PIN_LENGTH && it.all(Char::isDigit)) {
                                newPinInput = it
                                pinDialogError = null
                            }
                        },
                        label = { Text(if (useBengali) "PIN (৪–৬ সংখ্যা)" else "PIN (4–6 digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("ctrl_set_pin_input")
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = {
                            if (it.length <= ControllerLockSecurity.MAX_PIN_LENGTH && it.all(Char::isDigit)) {
                                confirmPinInput = it
                                pinDialogError = null
                            }
                        },
                        label = { Text(if (useBengali) "আবার PIN লিখুন" else "Confirm PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("ctrl_confirm_pin_input")
                    )
                    if (!pinDialogError.isNullOrBlank()) {
                        Text(
                            text = pinDialogError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPinDialog = false
                    newPinInput = ""
                    confirmPinInput = ""
                    pinDialogError = null
                }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            !ControllerLockSecurity.isValidPinFormat(newPinInput) -> {
                                pinDialogError = if (useBengali) "৪ থেকে ৬ সংখ্যার PIN দিন" else "Enter 4 to 6 digits"
                            }
                            newPinInput != confirmPinInput -> {
                                pinDialogError = if (useBengali) "দুটি PIN মেলেনি" else "PINs do not match"
                            }
                            else -> {
                                onSavePin(newPinInput)
                                showPinDialog = false
                                newPinInput = ""
                                confirmPinInput = ""
                                pinDialogError = null
                            }
                        }
                    },
                    modifier = Modifier.testTag("ctrl_save_pin_btn")
                ) {
                    Text(if (useBengali) "সেভ" else "Save")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ConsoleCard(
                isActive = state.lockEnabled,
                accentColor = MaterialTheme.colorScheme.secondary
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.Fingerprint,
                            contentDescription = null,
                            tint = if (state.lockEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (useBengali) "কন্ট্রোলার পার্টিশন লক ও নিরাপত্তা" else "Controller Partition Lock",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StatusPill(
                        text = if (state.lockEnabled) (if (useBengali) "সুরক্ষিত" else "ON") else (if (useBengali) "বন্ধ" else "OFF"),
                        active = state.lockEnabled,
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (useBengali) "পার্টিশন লক চালু রাখুন" else "Enable partition lock",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (useBengali) "PIN বা বায়োমেট্রিক দিয়ে রিমোট কন্ট্রোলার সুরক্ষিত করুন" else "Protect Remote Controller with PIN or biometric",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.lockEnabled,
                        onCheckedChange = onToggleLockEnabled,
                        modifier = Modifier.testTag("ctrl_lock_enable_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (useBengali) "বায়োমেট্রিক / ফোনের স্ক্রিন লক" else "Biometric / device screen lock",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                !deviceSecure && useBengali -> "এই ফোনে আগে স্ক্রিন লক বা ফিঙ্গারপ্রিন্ট সেট করুন"
                                !deviceSecure -> "Set a screen lock or fingerprint in phone settings first"
                                useBengali -> "ফিঙ্গারপ্রিন্ট, ফেস বা ফোনের পিন দিয়ে আনলক করুন"
                                else -> "Unlock with fingerprint, face, or device PIN"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.lockBiometricEnabled,
                        enabled = deviceSecure || state.lockBiometricEnabled,
                        onCheckedChange = onToggleBiometricLock,
                        modifier = Modifier.testTag("ctrl_lock_biometric_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useBengali) "অ্যাপ ছাড়লে অটো-লক" else "Auto-lock when leaving app",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.lockAutoOnBackground,
                        onCheckedChange = onToggleAutoLockBg,
                        modifier = Modifier.testTag("ctrl_lock_autolock_switch")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (useBengali) "নিষ্ক্রিয় থাকলে অটো-লক" else "Auto-lock after inactivity",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0 to "Off", 1 to "1m", 5 to "5m", 15 to "15m").forEach { (mins, lbl) ->
                            androidx.compose.material3.FilterChip(
                                selected = inactivityLockMinutes == mins,
                                onClick = { onSetInactivityLockMinutes(mins) },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("ctrl_inactivity_lock_${mins}m")
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showPinDialog = true },
                        modifier = Modifier.testTag("ctrl_lock_set_pin_btn")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.lockHasPin) {
                                if (useBengali) "PIN পরিবর্তন" else "Change PIN"
                            } else {
                                if (useBengali) "PIN সেট করুন" else "Set PIN"
                            }
                        )
                    }
                    if (state.lockHasPin) {
                        OutlinedButton(
                            onClick = onRemovePin,
                            modifier = Modifier.testTag("ctrl_lock_remove_pin_btn")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (useBengali) "PIN মুছুন" else "Remove PIN")
                        }
                    }
                    if (state.lockHasPin || state.lockBiometricEnabled) {
                        Button(
                            onClick = onLockNow,
                            modifier = Modifier.testTag("ctrl_lock_now_btn")
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (useBengali) "এখনই লক" else "Lock Now")
                        }
                    }
                }
            }
        }

        item {
            ConsoleCard(isActive = dev?.deviceAdminActive == true, accentColor = MaterialTheme.colorScheme.primary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useBengali) "ডিভাইস এডমিন ও নিরাপত্তা কন্ট্রোল" else "Device Admin & Security Controls",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    StatusPill(
                        text = if (dev?.deviceOwner == true) "OWNER" else if (dev?.deviceAdminActive == true) "ADMIN" else "OFF",
                        active = dev?.deviceAdminActive == true || dev?.deviceOwner == true
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onCommand("admin_lock", emptyMap()) },
                        modifier = Modifier.testTag("ctrl_adm_lock_btn")
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "স্ক্রিন লক" else "Lock Screen")
                    }
                    FilledTonalButton(onClick = { onCommand("admin_activate_prompt", emptyMap()) }) {
                        Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "Admin চালু" else "Enable Admin")
                    }
                    FilledTonalButton(onClick = { onCommand("admin_restart_host", emptyMap()) }) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "হোস্ট রিফ্রেশ" else "Restart Host")
                    }
                    FilledTonalButton(onClick = { onCommand("admin_sync_now", emptyMap()) }) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "সিঙ্ক" else "Sync Now")
                    }
                    OutlinedButton(onClick = { onCommand("admin_stop_all", emptyMap()) }) {
                        Icon(Icons.Filled.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "সব বন্ধ" else "Stop All")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = { onCommand("admin_siren_start", mapOf("durationSec" to 120)) }) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "সাইরেন চালু" else "Start Siren")
                    }
                    OutlinedButton(onClick = { onCommand("admin_siren_stop", emptyMap()) }) {
                        Icon(Icons.Filled.NotificationsOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "সাইরেন বন্ধ" else "Stop Siren")
                    }
                    FilledTonalButton(onClick = { onCommand("shizuku_boost", emptyMap()) }) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Shizuku Boost")
                    }
                    OutlinedButton(onClick = { onCommand("shizuku_grant_all", emptyMap()) }) {
                        Text(if (useBengali) "সব পারমিশন (Shizuku)" else "Grant All")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = {
                        val next = !(dev?.uninstallBlocked ?: false)
                        onCommand("admin_uninstall_block", mapOf("blocked" to next))
                    }) {
                        Text(if (dev?.uninstallBlocked == true) "Uninstall Lock ON" else "Uninstall Lock OFF")
                    }
                    FilledTonalButton(onClick = {
                        val next = !(dev?.antiBypassLocked ?: false)
                        onCommand("admin_anti_bypass", mapOf("enabled" to next))
                    }) {
                        Text(if (dev?.antiBypassLocked == true) "Anti-Bypass ON" else "Anti-Bypass OFF")
                    }
                    FilledTonalButton(onClick = { onCommand("admin_emi_lock", emptyMap()) }) {
                        Text(if (useBengali) "EMI Kiosk লক" else "EMI Lock")
                    }
                    OutlinedButton(onClick = { onCommand("admin_emi_paid", emptyMap()) }) {
                        Text(if (useBengali) "EMI আনলক" else "EMI Paid/Unlock")
                    }
                }
            }
        }

        item {
            ConsoleCard(accentColor = MaterialTheme.colorScheme.secondary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text(
                            text = if (useBengali) "রিমোট অ্যাডমিন কমান্ড কনসোল" else "Remote Admin Terminal",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(onClick = onClearTerminal) {
                        Text(if (useBengali) "মুছুন" else "Clear")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = cmdInput,
                        onValueChange = { cmdInput = it },
                        placeholder = { Text("status / battery / network / sync / boost") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ctrl_adm_cmd_input")
                    )
                    Button(
                        onClick = {
                            if (cmdInput.isNotBlank()) {
                                onRunTerminalCmd(cmdInput)
                                cmdInput = ""
                            }
                        },
                        modifier = Modifier.testTag("ctrl_adm_cmd_run_btn")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("status", "battery", "network", "dpm", "boost", "sync").forEach { chip ->
                        FilledTonalButton(onClick = { onRunTerminalCmd(chip) }) {
                            Text(chip, fontFamily = FontFamily.Monospace)
                        }
                    }
                }

                state.terminalLines.take(8).forEach { line ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "> ${line.command}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = line.output,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        item {
            ConsoleCard(accentColor = MaterialTheme.colorScheme.tertiary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useBengali) "সিঙ্কড কমান্ড ম্যাক্রো (${state.macros.size})" else "Synced Macros (${state.macros.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onRefreshMacros) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh macros")
                    }
                }

                state.macros.forEach { m ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    m.commands.joinToString(" → "),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onRunMacro(m) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Run", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { onSaveSchedule(m, "daily", schTime, 60) }) {
                                Icon(Icons.Filled.Schedule, contentDescription = "Schedule", tint = MaterialTheme.colorScheme.secondary)
                            }
                            IconButton(onClick = { onDeleteMacro(m.id) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = macroName,
                        onValueChange = { macroName = it },
                        label = { Text(if (useBengali) "ম্যাক্রো নাম" else "Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = schTime,
                        onValueChange = { schTime = it },
                        label = { Text("HH:mm") },
                        singleLine = true,
                        modifier = Modifier.width(96.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = macroCmds,
                        onValueChange = { macroCmds = it },
                        label = { Text(if (useBengali) "কমান্ড (কমা দিয়ে)" else "Commands (comma-separated)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val cmds = macroCmds.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        onSaveMacro(macroName, cmds)
                        macroName = ""
                        macroCmds = ""
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                if (state.schedules.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (useBengali) "অটো শিডিউল (${state.schedules.size})" else "Auto Schedules (${state.schedules.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    state.schedules.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.macroName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                Text(
                                    if (s.mode == "interval") "Every ${s.intervalMinutes}m" else "Daily ${s.dailyTime}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = s.enabled, onCheckedChange = { onToggleSchedule(s.id, it) })
                            IconButton(onClick = { onDeleteSchedule(s.id) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        item {
            ConsoleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useBengali) "কমান্ড অডিট লগ (${state.auditEntries.size})" else "Audit Log (${state.auditEntries.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onRefreshAudit) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh audit")
                        }
                        IconButton(onClick = onClearAudit) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Clear audit", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (state.auditEntries.isEmpty()) {
                    Text(
                        text = if (useBengali) "কোনো অডিট লগ নেই" else "No audit entries",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(state.auditEntries.take(15), key = { it.id }) { e ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(e.type, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        if (e.summary.isNotBlank()) {
                            Text(e.summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    StatusPill(
                        text = e.status,
                        active = e.status == "queued",
                        accentColor = if (e.sensitive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
