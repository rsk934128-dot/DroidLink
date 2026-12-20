package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.service.AdminMacro
import com.example.service.MacroSchedule
import com.example.service.MacroScheduleStore

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminMacroSchedulesCard(
    useBengali: Boolean,
    macros: List<AdminMacro>,
    schedules: List<MacroSchedule>,
    isCloudConnected: Boolean,
    onSaveSchedule: (macro: AdminMacro, mode: String, dailyTime: String, intervalMinutes: Int) -> Unit,
    onToggleSchedule: (id: String, enabled: Boolean) -> Unit,
    onDeleteSchedule: (id: String) -> Unit,
    onSyncSchedules: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedMacroId by remember(macros) { mutableStateOf(macros.firstOrNull()?.id.orEmpty()) }
    var selectedMode by remember { mutableStateOf("daily") }
    var dailyTimeInput by remember { mutableStateOf("09:00") }
    var selectedIntervalMin by remember { mutableIntStateOf(60) }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<MacroSchedule?>(null) }

    val macroMap = remember(macros) { macros.associateBy { it.id } }

    if (pendingDelete != null) {
        val target = pendingDelete!!
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(if (useBengali) "শিডিউল মুছে ফেলুন?" else "Delete Schedule?")
            },
            text = {
                Text(
                    if (useBengali) {
                        "'${target.macroName}' (${MacroScheduleStore.formatScheduleLabel(target, true)}) শিডিউলটি ফোন ও ক্লাউড থেকে মুছে ফেলা হবে।"
                    } else {
                        "Remove schedule for '${target.macroName}' (${MacroScheduleStore.formatScheduleLabel(target, false)}) from phone and cloud?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onDeleteSchedule(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("macro_schedule_confirm_delete_button")
                ) {
                    Text(if (useBengali) "মুছুন" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    if (showCreateDialog) {
        val activeMacro = macros.firstOrNull { it.id == selectedMacroId } ?: macros.firstOrNull()
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                formError = null
            },
            title = {
                Text(if (useBengali) "নতুন ম্যাক্রো শিডিউল" else "New Macro Schedule")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (useBengali) "ম্যাক্রো নির্বাচন করুন" else "Select Macro",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (macros.isEmpty()) {
                        Text(
                            text = if (useBengali) "আগে একটি অ্যাডমিন ম্যাক্রো তৈরি করুন।" else "Create an admin macro first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            macros.take(8).forEach { m ->
                                FilterChip(
                                    selected = (activeMacro?.id == m.id),
                                    onClick = {
                                        selectedMacroId = m.id
                                        formError = null
                                    },
                                    label = {
                                        Text(
                                            text = m.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }

                    if (activeMacro?.hasSensitiveCommand == true) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = if (useBengali) {
                                    "সতর্কতা: এই ম্যাক্রোতে সংবেদনশীল কমান্ড রয়েছে — নির্ধারিত সময়ে স্বয়ংক্রিয়ভাবে চলবে।"
                                } else {
                                    "Note: This macro includes sensitive commands that will run automatically."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedMode == "daily",
                            onClick = {
                                selectedMode = "daily"
                                formError = null
                            },
                            label = { Text(if (useBengali) "প্রতিদিন" else "Daily") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("macro_schedule_mode_daily")
                        )
                        FilterChip(
                            selected = selectedMode == "interval",
                            onClick = {
                                selectedMode = "interval"
                                formError = null
                            },
                            label = { Text(if (useBengali) "বিরতি পরপর" else "Interval") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("macro_schedule_mode_interval")
                        )
                    }

                    if (selectedMode == "daily") {
                        OutlinedTextField(
                            value = dailyTimeInput,
                            onValueChange = {
                                dailyTimeInput = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5)
                                formError = null
                            },
                            label = { Text(if (useBengali) "সময় (২৪-ঘন্টা HH:mm)" else "Time (24h HH:mm)") },
                            placeholder = { Text("09:00") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("macro_schedule_time_input")
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MacroScheduleStore.INTERVAL_PRESETS.forEach { mins ->
                                val label = if (mins >= 60 && mins % 60 == 0) {
                                    "${mins / 60}h"
                                } else {
                                    "${mins}m"
                                }
                                FilterChip(
                                    selected = selectedIntervalMin == mins,
                                    onClick = { selectedIntervalMin = mins },
                                    label = { Text(label) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }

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
                        if (activeMacro == null) {
                            formError = if (useBengali) "একটি ম্যাক্রো নির্বাচন করুন।" else "Please select a macro."
                            return@Button
                        }
                        if (selectedMode == "daily" && !MacroScheduleStore.isValidDailyTime(dailyTimeInput)) {
                            formError = if (useBengali) {
                                "সঠিক সময় দিন (যেমন: 09:00 বা 22:30)।"
                            } else {
                                "Enter a valid 24h time (e.g. 09:00 or 22:30)."
                            }
                            return@Button
                        }
                        onSaveSchedule(activeMacro, selectedMode, dailyTimeInput.trim(), selectedIntervalMin)
                        formError = null
                        showCreateDialog = false
                    },
                    enabled = macros.isNotEmpty(),
                    modifier = Modifier.testTag("macro_schedule_save_button")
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

    val enabledCount = schedules.count { it.enabled }

    ConsoleCard(
        isActive = enabledCount > 0 || isCloudConnected,
        accentColor = MaterialTheme.colorScheme.tertiary,
        modifier = modifier
    ) {
        CardSectionHeader(
            icon = Icons.Filled.Schedule,
            title = if (useBengali) "শিডিউলড ম্যাক্রো (অটো রান)" else "Scheduled Macros",
            subtitle = if (useBengali) {
                "নির্দিষ্ট সময় বা বিরতিতে ম্যাক্রো স্বয়ংক্রিয়ভাবে ফোনে চালান — ক্লাউডের সাথে সিঙ্কড"
            } else {
                "Auto-run saved command macros daily or on an interval, synced with cloud"
            },
            isActive = enabledCount > 0,
            activeLabel = if (useBengali) "$enabledCount চালু" else "$enabledCount ACTIVE",
            inactiveLabel = if (useBengali) "বন্ধ" else "IDLE",
            accentColor = MaterialTheme.colorScheme.tertiary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = {
                    if (selectedMacroId.isBlank()) {
                        selectedMacroId = macros.firstOrNull()?.id.orEmpty()
                    }
                    showCreateDialog = true
                },
                enabled = macros.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("macro_schedule_new_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = if (useBengali) "নতুন শিডিউল" else "New schedule",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (useBengali) "নতুন শিডিউল" else "Add Schedule")
            }

            FilledTonalButton(
                onClick = onSyncSchedules,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("macro_schedule_sync_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudSync,
                    contentDescription = if (useBengali) "সিঙ্ক" else "Sync schedules",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (useBengali) "সিঙ্ক" else "Sync")
            }
        }

        if (schedules.isEmpty()) {
            Text(
                text = if (useBengali) {
                    "এখনও কোনো অটো শিডিউল নেই। প্রতিদিন বা নির্দিষ্ট বিরতিতে ম্যাক্রো চালাতে 'নতুন শিডিউল' চাপুন।"
                } else {
                    "No schedules yet. Tap Add Schedule to run a macro daily or on an interval."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                schedules.forEach { sch ->
                    val linkedMacro = macroMap[sch.macroId]
                    val isSensitive = linkedMacro?.hasSensitiveCommand == true
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (sch.enabled) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("macro_schedule_card_${sch.id}")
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
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = linkedMacro?.name ?: sch.macroName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isSensitive) {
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
                                    if (linkedMacro == null) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Text(
                                                text = if (useBengali) "ম্যাক্রো নেই" else "MISSING",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = MacroScheduleStore.formatScheduleLabel(sch, useBengali),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Text(
                                    text = MacroScheduleStore.formatLastRunLabel(sch, useBengali),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (sch.lastRunStatus) {
                                        "ERR", "SKIP" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = sch.enabled,
                                    onCheckedChange = { onToggleSchedule(sch.id, it) },
                                    modifier = Modifier.testTag("macro_schedule_toggle_${sch.id}")
                                )
                                IconButton(
                                    onClick = { pendingDelete = sch },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("macro_schedule_delete_${sch.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = if (useBengali) "শিডিউল মুছুন" else "Delete schedule",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
