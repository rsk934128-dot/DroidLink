package com.example.ui.screens

import android.app.AppOpsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.service.LiveSessionState
import com.example.service.RemoteControlAccessibilityService
import com.example.ui.LocalizedText
import kotlinx.coroutines.delay

@Composable
fun ConsoleCard(
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isActive) accentColor.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
        label = "cardBorder"
    )
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun CardSectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isActive: Boolean,
    activeLabel: String,
    inactiveLabel: String,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isActive) accentColor.copy(alpha = 0.18f)
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (isActive) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(
            text = if (isActive) activeLabel else inactiveLabel,
            active = isActive,
            accentColor = accentColor
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    active: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val alpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) accentColor.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (active) accentColor.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(if (active) alpha else 0.5f)
                    .clip(CircleShape)
                    .background(if (active) accentColor else MaterialTheme.colorScheme.onSurfaceVariant)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (active) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
fun rememberSampledDrawableBitmap(
    @androidx.annotation.DrawableRes resId: Int,
    inSampleSize: Int = 2
): ImageBitmap? {
    val context = LocalContext.current
    return remember(resId, inSampleSize) {
        val opts = BitmapFactory.Options().apply {
            this.inScaled = false
            this.inSampleSize = inSampleSize
            this.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        try {
            BitmapFactory.decodeResource(context.resources, resId, opts)?.asImageBitmap()
        } catch (_: OutOfMemoryError) {
            runCatching {
                opts.inSampleSize = (inSampleSize * 2).coerceAtLeast(4)
                BitmapFactory.decodeResource(context.resources, resId, opts)?.asImageBitmap()
            }.getOrNull()
        } catch (_: Throwable) {
            null
        }
    }
}

@Composable
fun LiveJpegPreviewBox(
    isActive: Boolean,
    frameProvider: () -> ByteArray?,
    emptyIcon: ImageVector,
    emptyLabel: String,
    modifier: Modifier = Modifier
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, isActive) {
        if (!isActive) {
            value = null
            return@produceState
        }
        while (true) {
            val bytes = frameProvider()
            if (bytes != null) {
                runCatching {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()?.let { value = it }
            }
            delay(130L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (isActive && current != null) {
            Image(
                bitmap = current,
                contentDescription = emptyLabel,
                modifier = Modifier.fillMaxWidth(),
                contentScale = ContentScale.Fit
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = emptyIcon,
                    contentDescription = emptyLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = emptyLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

fun openAppInfoSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
            )
        }
    }
}

fun openAppNotificationSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (opened) return
    }
    openAppInfoSettings(context)
}

fun buildAccessibilitySettingsIntent(context: Context, withHighlight: Boolean = true): Intent {
    val component = ComponentName(context, RemoteControlAccessibilityService::class.java).flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (withHighlight) {
            putExtra(":settings:fragment_args_key", component)
        }
    }
}

fun openAccessibilitySettings(context: Context) {
    val primary = buildAccessibilitySettingsIntent(context, withHighlight = true)
    runCatching { context.startActivity(primary) }.onFailure {
        runCatching {
            context.startActivity(buildAccessibilitySettingsIntent(context, withHighlight = false))
        }
    }
}

fun buildBatteryOptimizationSettingsIntent(): Intent {
    return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

fun openBatteryOptimizationSettings(context: Context) {
    runCatching {
        context.startActivity(buildBatteryOptimizationSettingsIntent())
    }.onFailure {
        openAppInfoSettings(context)
    }
}

fun openAutoRevokeSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            return
        }
    }
    openAppInfoSettings(context)
}

fun openSecuritySettings(context: Context) {
    val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
            )
        }
    }
}

fun openDeveloperOrAboutSettings(context: Context) {
    val devEnabled = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)
    val primary = Intent(
        if (devEnabled) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
        else Settings.ACTION_DEVICE_INFO_SETTINGS
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    runCatching { context.startActivity(primary) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
            )
        }
    }
}

fun isRestrictedSettingLocked(context: Context): Boolean? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    return runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return null
        @Suppress("DEPRECATION")
        val mode = appOps.unsafeCheckOpNoThrow(
            "android:access_restricted_settings",
            Process.myUid(),
            context.packageName
        )
        when (mode) {
            AppOpsManager.MODE_ALLOWED -> false
            AppOpsManager.MODE_ERRORED, AppOpsManager.MODE_IGNORED -> true
            else -> null
        }
    }.getOrNull()
}

@Composable
fun AccessibilityUnlockControls(
    strings: LocalizedText,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val enabledInSettingsButUnbound = remember(
        RemoteControlAccessibilityService.instance,
        strings
    ) {
        !RemoteControlAccessibilityService.isServiceBound() &&
            RemoteControlAccessibilityService.isEnabledInSystem(context)
    }
    val restrictedLocked = remember(RemoteControlAccessibilityService.instance, strings) {
        isRestrictedSettingLocked(context)
    }
    val isColorOsFamily = remember {
        val vendor = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        vendor.contains("oppo") || vendor.contains("realme") || vendor.contains("oneplus")
    }
    var showGuideDialog by remember { mutableStateOf(false) }
    var copiedCmd by remember { mutableStateOf(false) }
    val componentShort = remember(context) {
        ComponentName(context, RemoteControlAccessibilityService::class.java).flattenToShortString()
    }
    val adbUnlockCmd = remember(context, componentShort) {
        "adb shell appops set ${context.packageName} ACCESS_RESTRICTED_SETTINGS allow && " +
            "adb shell appops set ${context.packageName} PROJECT_MEDIA allow && " +
            "adb shell settings put secure enabled_accessibility_services $componentShort && " +
            "adb shell settings put secure accessibility_enabled 1"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = strings.restrictedGuideTitle,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = strings.restrictedGuideTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (restrictedLocked != null) {
                    StatusPill(
                        text = if (restrictedLocked) strings.restrictedLockedBadge else strings.restrictedUnlockedBadge,
                        active = !restrictedLocked,
                        accentColor = if (restrictedLocked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                }
                if (enabledInSettingsButUnbound) {
                    Text(
                        text = strings.accessibilityRebindHint,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = if (isColorOsFamily) strings.colorOsRestrictedGuide else strings.restrictedGuideSteps,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { openAccessibilitySettings(context) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("${tagPrefix}_accessibility_button")
            ) {
                Text(
                    text = strings.openAccessibilityStepBtn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = { openAppInfoSettings(context) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("${tagPrefix}_app_info_button")
            ) {
                Text(
                    text = strings.openAppInfoRestrictedBtn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        TextButton(
            onClick = { showGuideDialog = true },
            modifier = Modifier
                .align(Alignment.End)
                .testTag("${tagPrefix}_restricted_help_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = strings.restrictedHowToBtn,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.restrictedHowToBtn)
        }
    }

    if (showGuideDialog) {
        AlertDialog(
            onDismissRequest = { showGuideDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.AdminPanelSettings,
                    contentDescription = strings.restrictedGuideTitle
                )
            },
            title = { Text(strings.restrictedGuideTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isColorOsFamily) strings.colorOsRestrictedGuide else strings.restrictedGuideSteps,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = strings.samsungAutoBlockerNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    OutlinedButton(
                        onClick = {
                            showGuideDialog = false
                            openSecuritySettings(context)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(strings.openSecuritySettingsBtn)
                    }
                    OutlinedButton(
                        onClick = {
                            showGuideDialog = false
                            openDeveloperOrAboutSettings(context)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(strings.openDeveloperOptionsBtn)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "PC / ADB 1-Command Unlock:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = adbUnlockCmd,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("DroidLink ADB Accessibility", adbUnlockCmd))
                                    copiedCmd = true
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = strings.copyCommandBtn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (copiedCmd) "Copied" else strings.copyCommandBtn)
                            }
                        }
                    }
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showGuideDialog = false
                        openAppInfoSettings(context)
                    }
                ) {
                    Text(strings.openAppInfoRestrictedBtn)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showGuideDialog = false
                        openAccessibilitySettings(context)
                    }
                ) {
                    Text(strings.openAccessibilityStepBtn)
                }
            }
        )
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%02d:%02d", mins, secs)
}

private data class SignalVisualTier(
    val activeBars: Int,
    val label: String,
    val fgColor: Color,
    val bgColor: Color
)

private data class SignalTarget(
    val activeBars: Int,
    val label: String,
    val fgColor: Color,
    val bgColor: Color
)

@Composable
private fun rememberSignalVisualTier(
    isConnected: Boolean,
    rttMs: Long?,
    strings: LocalizedText
): SignalVisualTier {
    val target = when {
        !isConnected -> SignalTarget(
            activeBars = 0,
            label = strings.signalStandbyLabel,
            fgColor = MaterialTheme.colorScheme.onSurfaceVariant,
            bgColor = MaterialTheme.colorScheme.surfaceVariant
        )
        rttMs == null || rttMs < 0L -> SignalTarget(
            activeBars = 3,
            label = strings.signalMeasuringLabel,
            fgColor = MaterialTheme.colorScheme.secondary,
            bgColor = MaterialTheme.colorScheme.secondaryContainer
        )
        rttMs <= 80L -> SignalTarget(
            activeBars = 4,
            label = strings.signalExcellentLabel,
            fgColor = MaterialTheme.colorScheme.primary,
            bgColor = MaterialTheme.colorScheme.primaryContainer
        )
        rttMs <= 180L -> SignalTarget(
            activeBars = 3,
            label = strings.signalGoodLabel,
            fgColor = MaterialTheme.colorScheme.secondary,
            bgColor = MaterialTheme.colorScheme.secondaryContainer
        )
        rttMs <= 350L -> SignalTarget(
            activeBars = 2,
            label = strings.signalFairLabel,
            fgColor = MaterialTheme.colorScheme.tertiary,
            bgColor = MaterialTheme.colorScheme.tertiaryContainer
        )
        else -> SignalTarget(
            activeBars = 1,
            label = strings.signalPoorLabel,
            fgColor = MaterialTheme.colorScheme.error,
            bgColor = MaterialTheme.colorScheme.errorContainer
        )
    }

    val fgColor by animateColorAsState(
        targetValue = target.fgColor,
        animationSpec = tween(250),
        label = "signalFg"
    )
    val bgColor by animateColorAsState(
        targetValue = target.bgColor,
        animationSpec = tween(250),
        label = "signalBg"
    )
    return SignalVisualTier(
        activeBars = target.activeBars,
        label = target.label,
        fgColor = fgColor,
        bgColor = bgColor
    )
}

@Composable
fun WebRtcSignalIndicator(
    isConnected: Boolean,
    rttMs: Long?,
    strings: LocalizedText,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tier = rememberSignalVisualTier(isConnected = isConnected, rttMs = rttMs, strings = strings)
    val rttText = when {
        !isConnected -> "--"
        rttMs != null && rttMs >= 0L -> "${rttMs}ms"
        else -> "LIVE"
    }
    val accessibilityDesc = "${strings.signalStrengthDesc}: ${tier.label} ($rttText)"

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = tier.bgColor,
        border = BorderStroke(1.dp, tier.fgColor.copy(alpha = 0.45f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .semantics { contentDescription = accessibilityDesc }
            .testTag("topbar_signal_indicator")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val barHeights = listOf(5.dp, 8.dp, 11.dp, 14.dp)
                barHeights.forEachIndexed { index, barHeight ->
                    val isLit = (index + 1) <= tier.activeBars
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(barHeight)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(
                                if (isLit) tier.fgColor else tier.fgColor.copy(alpha = 0.24f)
                            )
                    )
                }
            }
            Text(
                text = rttText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = tier.fgColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun WebRtcSignalDialog(
    liveState: LiveSessionState,
    strings: LocalizedText,
    onDismiss: () -> Unit
) {
    val isConnected = liveState.webrtcControlConnected ||
        liveState.webrtcScreenConnected ||
        liveState.webrtcCameraConnected ||
        liveState.webrtcMicConnected
    val tier = rememberSignalVisualTier(
        isConnected = isConnected,
        rttMs = liveState.webrtcRttMs,
        strings = strings
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.signalDialogTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tier.bgColor,
                    border = BorderStroke(1.dp, tier.fgColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = tier.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = tier.fgColor
                            )
                            Text(
                                text = liveState.webrtcRttMs?.takeIf { it >= 0L }
                                    ?.let { "RTT: $it ms" } ?: "RTT: --",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = tier.fgColor
                            )
                        }
                        Text(
                            text = "${tier.activeBars}/4",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = tier.fgColor
                        )
                    }
                }
                val channels = listOf(
                    "Control" to liveState.webrtcControlConnected,
                    "Screen" to liveState.webrtcScreenConnected,
                    "Camera" to liveState.webrtcCameraConnected,
                    "Mic" to liveState.webrtcMicConnected
                )
                channels.forEach { (name, active) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        StatusPill(
                            text = if (active) strings.onlineBadge else strings.offlineBadge,
                            active = active
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("OK")
            }
        }
    )
}

@Composable
fun PermissionRestoreCard(
    plan: com.example.service.PermissionRestorePlan,
    strings: LocalizedText,
    autoRestoreActive: Boolean,
    onStartAutoRestore: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val missingItems = buildList {
        addAll(plan.missingRuntimeLabels)
        if (plan.needsBatteryUnrestricted) add(strings.permRestoreStepBattery)
        if (plan.needsAutoRevokeExempt) add(strings.permRestoreStepAutoRevoke)
        if (plan.needsAccessibility) add(strings.permRestoreStepAccessibility)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("permission_restore_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = strings.permRestoreTitle,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.permRestoreTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    text = "${plan.totalMissingCount}",
                    active = false,
                    accentColor = MaterialTheme.colorScheme.tertiary
                )
            }
            Text(
                text = strings.permRestoreSubtitle.replace("{count}", plan.totalMissingCount.toString()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = "${strings.permRestoreMissingPrefix}: ${missingItems.joinToString(", ")}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = strings.permRestoreOsNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onStartAutoRestore,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("permission_restore_start_button")
                ) {
                    Text(
                        text = strings.permRestoreStartBtn,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("permission_restore_later_button")
                ) {
                    Text(
                        text = strings.permRestoreLaterBtn,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun ShizukuControlCard(
    status: com.example.shizuku.ShizukuStatus,
    strings: LocalizedText,
    onOpenShizuku: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onAutoGrantAndBoost: () -> Unit,
    onBoostOnly: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = status.isPrivilegedActive
    val badgeText = when {
        status.isPrivilegedActive -> "${strings.shizukuActiveBadge} • ${status.modeLabel}"
        status.running && status.granted -> strings.shizukuActiveBadge
        status.running -> strings.shizukuPermNeededBadge
        status.installed -> strings.shizukuNotRunningBadge
        else -> strings.shizukuNotInstalledBadge
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
        },
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("shizuku_control_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AdminPanelSettings,
                    contentDescription = strings.shizukuTitle,
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.shizukuTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.shizukuSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = badgeText,
                    active = status.running && status.granted,
                    accentColor = if (status.running && status.granted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
                if (status.version > 0) {
                    Text(
                        text = "API v${status.version}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (status.lastBoostSummary.isNotBlank()) {
                Text(
                    text = status.lastBoostSummary,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            when {
                !status.installed -> {
                    Button(
                        onClick = onOpenShizuku,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("shizuku_install_button")
                    ) {
                        Text(
                            text = strings.shizukuInstallBtn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                !status.running -> {
                    val localCtx = androidx.compose.ui.platform.LocalContext.current
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenShizuku,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("shizuku_open_button")
                        ) {
                            Text(
                                text = strings.shizukuOpenBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { com.example.shizuku.ShizukuManager.openWirelessDebuggingSettings(localCtx) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("shizuku_wireless_debug_button")
                        ) {
                            Text(
                                text = strings.shizukuWirelessDebugBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                !status.granted -> {
                    Button(
                        onClick = onRequestShizukuPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("shizuku_grant_button")
                    ) {
                        Text(
                            text = strings.shizukuGrantBtn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAutoGrantAndBoost,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("shizuku_auto_setup_button")
                        ) {
                            Text(
                                text = strings.shizukuAutoSetupBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onBoostOnly,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("shizuku_boost_button")
                        ) {
                            Text(
                                text = strings.shizukuBoostBtn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}


