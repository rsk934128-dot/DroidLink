package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.service.AdminMacro
import com.example.service.AdminMacroStore

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminMacrosCard(
    useBengali: Boolean,
    macros: List<AdminMacro>,
    isCloudConnected: Boolean,
    isRunning: Boolean,
    onRunMacro: (AdminMacro) -> Unit,
    onSaveMacro: (name: String, commands: List<String>) -> Unit,
    onDeleteMacro: (String) -> Unit,
    onSyncMacros: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var commandsInput by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingSensitiveMacro by remember { mutableStateOf<AdminMacro?>(null) }
    var pendingDeleteMacro by remember { mutableStateOf<AdminMacro?>(null) }

    if (pendingSensitiveMacro != null) {
        val macro = pendingSensitiveMacro!!
        AlertDialog(
            onDismissRequest = { pendingSensitiveMacro = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    if (useBengali) "সংবেদনশীল ম্যাক্রো নিশ্চিত করুন" else "Confirm Sensitive Macro"
                )
            },
            text = {
                Text(
                    if (useBengali) {
                        "'${macro.name}' ম্যাক্রোটিতে সংবেদনশীল কমান্ড রয়েছে:\n${macro.commands.joinToString(" -> ")}\nএখনই রান করতে চান?"
                    } else {
                        "'${macro.name}' contains sensitive steps:\n${macro.commands.joinToString(" -> ")}\nRun this sequence now?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSensitiveMacro = null
                        onRunMacro(macro)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_macro_confirm_run_button")
                ) {
                    Text(if (useBengali) "রান করুন" else "Run Sequence")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingSensitiveMacro = null },
                    modifier = Modifier.testTag("admin_macro_cancel_run_button")
                ) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    if (pendingDeleteMacro != null) {
        val macro = pendingDeleteMacro!!
        AlertDialog(
            onDismissRequest = { pendingDeleteMacro = null },
            title = {
                Text(if (useBengali) "ম্যাক্রো মুছে ফেলুন?" else "Delete Macro?")
            },
            text = {
                Text(
                    if (useBengali) {
                        "'${macro.name}' ফোন ও ক্লাউড উভয় জায়গা থেকে মুছে ফেলা হবে।"
                    } else {
                        "Remove '${macro.name}' from both this phone and your cloud account?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteMacro = null
                        onDeleteMacro(macro.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_macro_confirm_delete_button")
                ) {
                    Text(if (useBengali) "মুছুন" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMacro = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                formError = null
            },
            title = {
                Text(if (useBengali) "নতুন কমান্ড ম্যাক্রো" else "New Command Macro")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = {
                            nameInput = it.take(AdminMacroStore.MAX_NAME_LEN)
                            formError = null
                        },
                        label = {
                            Text(if (useBengali) "ম্যাক্রোর নাম" else "Macro Name")
                        },
                        placeholder = {
                            Text(if (useBengali) "যেমন: নাইট চেক" else "e.g. Night Check")
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_macro_name_input")
                    )
                    OutlinedTextField(
                        value = commandsInput,
                        onValueChange = {
                            commandsInput = it.take(500)
                            formError = null
                        },
                        label = {
                            Text(if (useBengali) "কমান্ড (কমা বা নতুন লাইনে, সর্বোচ্চ ৬টি)" else "Commands (comma or newline, max 6)")
                        },
                        placeholder = {
                            Text("status\nbattery\nnetwork\nsync")
                        },
                        minLines = 3,
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_macro_commands_input")
                    )
                    if (formError != null) {
                        Text(
                            text = formError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedCmds = commandsInput
                            .split(Regex("[,\\n]+"))
                            .mapNotNull { AdminMacroStore.sanitizeCommand(it) }
                            .take(AdminMacroStore.MAX_COMMANDS_PER_MACRO)
                        val cleanName = nameInput.trim()
                        if (cleanName.isEmpty() || parsedCmds.isEmpty()) {
                            formError = if (useBengali) {
                                "নাম এবং কমপক্ষে ১টি বৈধ কমান্ড লিখুন।"
                            } else {
                                "Enter a macro name and at least 1 valid command."
                            }
                        } else {
                            onSaveMacro(cleanName, parsedCmds)
                            nameInput = ""
                            commandsInput = ""
                            formError = null
                            showCreateDialog = false
                        }
                    },
                    modifier = Modifier.testTag("admin_macro_save_button")
                ) {
                    Text(if (useBengali) "সেভ ও সিঙ্ক" else "Save & Sync")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreateDialog = false
                        formError = null
                    }
                ) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    ConsoleCard(
        isActive = isCloudConnected,
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = modifier
    ) {
        CardSectionHeader(
            icon = Icons.Filled.AutoAwesomeMotion,
            title = if (useBengali) "সেভ করা ম্যাক্রো (এক-ট্যাপ)" else "Saved Command Macros",
            subtitle = if (useBengali) {
                "একাধিক অ্যাডমিন কমান্ড একসাথে সেভ করুন — ফোন ও ক্লাউড ওয়েবে অটো সিঙ্ক থাকে"
            } else {
                "One-tap allowlisted command sequences synced across phone and cloud console"
            },
            isActive = isCloudConnected,
            activeLabel = if (useBengali) "সিঙ্কড" else "CLOUD SYNC",
            inactiveLabel = if (useBengali) "লোকাল" else "LOCAL",
            accentColor = MaterialTheme.colorScheme.secondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { showCreateDialog = true },
                enabled = !isRunning,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("admin_macro_new_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = if (useBengali) "নতুন ম্যাক্রো" else "New macro",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (useBengali) "নতুন ম্যাক্রো" else "New Macro")
            }

            FilledTonalButton(
                onClick = onSyncMacros,
                enabled = !isRunning,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("admin_macro_sync_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudSync,
                    contentDescription = if (useBengali) "ক্লাউড সিঙ্ক" else "Sync macros",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (useBengali) "সিঙ্ক" else "Sync")
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (useBengali) "ওয়ান-ট্যাপ টেমপ্লেট" else "One-Tap Templates",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                com.example.service.MacroTemplates.ALL.forEach { tpl ->
                    FilledTonalButton(
                        onClick = {
                            val tempMacro = AdminMacro(
                                id = tpl.id,
                                name = if (useBengali) tpl.nameBn else tpl.nameEn,
                                commands = tpl.commands
                            )
                            if (tempMacro.hasSensitiveCommand || tpl.isSensitive) {
                                pendingSensitiveMacro = tempMacro
                            } else {
                                onRunMacro(tempMacro)
                            }
                        },
                        enabled = !isRunning,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("admin_macro_tpl_${tpl.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = if (useBengali) tpl.nameBn else tpl.nameEn,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (useBengali) tpl.nameBn else tpl.nameEn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            macros.forEach { macro ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (macro.hasSensitiveCommand) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_macro_card_${macro.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = macro.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (macro.hasSensitiveCommand) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = if (useBengali) "সতর্কতা" else "SENSITIVE",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                macro.commands.forEach { cmd ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = cmd,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { pendingDeleteMacro = macro },
                                enabled = !isRunning,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("admin_macro_delete_${macro.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = if (useBengali) "ম্যাক্রো মুছুন" else "Delete macro",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Button(
                                onClick = {
                                    if (macro.hasSensitiveCommand) {
                                        pendingSensitiveMacro = macro
                                    } else {
                                        onRunMacro(macro)
                                    }
                                },
                                enabled = !isRunning,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_macro_run_${macro.id}")
                            ) {
                                if (isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = if (useBengali) "রান" else "Run",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(if (useBengali) "রান" else "Run")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
