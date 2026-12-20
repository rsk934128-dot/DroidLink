package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.AdminCommandResult
import com.example.service.AdminCommandRunner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminCommandConsoleCard(
    useBengali: Boolean,
    shizukuActive: Boolean,
    lastResult: AdminCommandResult?,
    history: List<AdminCommandResult>,
    isRunning: Boolean,
    onRunCommand: (String) -> Unit,
    onClearHistory: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var commandInput by remember { mutableStateOf("") }
    var pendingSensitiveCmd by remember { mutableStateOf<String?>(null) }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    fun submitCommand(raw: String) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || isRunning) return
        focusManager.clearFocus()
        commandInput = cleaned
        if (AdminCommandRunner.isSensitive(cleaned)) {
            pendingSensitiveCmd = cleaned
        } else {
            onRunCommand(cleaned)
        }
    }

    if (pendingSensitiveCmd != null) {
        val cmdToRun = pendingSensitiveCmd.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingSensitiveCmd = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = if (useBengali) "সংবেদনশীল কমান্ড নিশ্চিত করুন" else "Confirm Admin Command"
                )
            },
            text = {
                Text(
                    text = if (useBengali) {
                        "আপনি কি এখনই '$cmdToRun' কমান্ডটি ফোনে চালাতে চান?"
                    } else {
                        "Run '$cmdToRun' on this device now?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSensitiveCmd = null
                        onRunCommand(cmdToRun)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_cmd_confirm_button")
                ) {
                    Text(if (useBengali) "রান করুন" else "Run")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingSensitiveCmd = null },
                    modifier = Modifier.testTag("admin_cmd_cancel_button")
                ) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    ConsoleCard(
        isActive = shizukuActive || lastResult != null,
        accentColor = MaterialTheme.colorScheme.primary,
        modifier = modifier
    ) {
        CardSectionHeader(
            icon = Icons.Filled.Terminal,
            title = if (useBengali) "অ্যাডমিন কমান্ড কনসোল" else "Admin Command Console",
            subtitle = if (useBengali) {
                "নিরাপদ allowlisted কমান্ড রান করুন ও সাথে সাথে আউটপুট দেখুন (Shizuku থাকলে অতিরিক্ত ডায়াগনস্টিক চালু হয়)"
            } else {
                "Run safe allowlisted admin & diagnostic commands with live output (enhanced when Shizuku is active)"
            },
            isActive = shizukuActive,
            activeLabel = if (useBengali) "SHIZUKU ON" else "SHIZUKU ON",
            inactiveLabel = if (useBengali) "STANDARD" else "STANDARD",
            accentColor = MaterialTheme.colorScheme.primary
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AdminCommandRunner.PRESETS.forEach { preset ->
                AssistChip(
                    onClick = { submitCommand(preset.command) },
                    enabled = !isRunning,
                    label = {
                        Text(
                            text = if (useBengali) preset.labelBn else preset.labelEn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (preset.sensitive) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    colors = if (preset.sensitive) {
                        AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            labelColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        AssistChipDefaults.assistChipColors()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_cmd_chip_${preset.id}")
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it.take(240) },
                label = {
                    Text(if (useBengali) "কমান্ড লিখুন (যেমন: status, brightness 60)" else "Enter command (e.g. status, brightness 60)")
                },
                prefix = {
                    Text(
                        text = "$ ",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                trailingIcon = {
                    if (commandInput.isNotEmpty()) {
                        IconButton(
                            onClick = { commandInput = "" },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = if (useBengali) "মুছুন" else "Clear input",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submitCommand(commandInput) }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("admin_cmd_input")
            )

            Button(
                onClick = { submitCommand(commandInput) },
                enabled = !isRunning && commandInput.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("admin_cmd_run_button")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = if (useBengali) "রান" else "Run",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (useBengali) "রান" else "Run")
                }
            }
        }

        // Terminal output viewport
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(
                width = 1.dp,
                color = when {
                    lastResult == null -> MaterialTheme.colorScheme.outlineVariant
                    lastResult.ok -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val badgeText = when {
                            lastResult == null -> if (useBengali) "প্রস্তুত" else "READY"
                            lastResult.ok -> "OK • ${lastResult.source}"
                            else -> "ERR • ${lastResult.source}"
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                lastResult == null -> MaterialTheme.colorScheme.surfaceVariant
                                lastResult.ok -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    lastResult == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                    lastResult.ok -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (lastResult != null) {
                            Text(
                                text = timeFmt.format(Date(lastResult.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (lastResult != null) {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val text = "$ ${lastResult.command}\n${lastResult.output}"
                                    cm?.setPrimaryClip(ClipData.newPlainText("DroidLink Command Output", text))
                                    onCopiedMessage(if (useBengali) "আউটপুট কপি হয়েছে" else "Output copied")
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("admin_cmd_copy_output_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = if (useBengali) "আউটপুট কপি" else "Copy output",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (history.isNotEmpty()) {
                            IconButton(
                                onClick = onClearHistory,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("admin_cmd_clear_history_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = if (useBengali) "হিস্ট্রি মুছুন" else "Clear history",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (lastResult == null) {
                            Text(
                                text = if (useBengali) {
                                    "$ help\nউপরের যেকোনো বাটনে ট্যাপ করুন অথবা কমান্ড লিখে 'রান' চাপুন।"
                                } else {
                                    "$ help\nTap any preset chip above or type a command and press Run."
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 18.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "$ ${lastResult.command}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = lastResult.output,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 18.sp
                                ),
                                color = if (lastResult.ok) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    }
                }
            }
        }

        if (history.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (useBengali) "সাম্প্রতিক কমান্ড" else "Recent Commands",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                history.take(5).forEach { entry ->
                    Surface(
                        onClick = { commandInput = entry.command },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$ ${entry.command}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (entry.ok) "OK" else "ERR",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (entry.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
