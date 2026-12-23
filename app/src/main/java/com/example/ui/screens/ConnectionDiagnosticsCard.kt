package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.service.DeviceTelemetryHelper
import com.example.service.LiveSessionState

@Composable
fun ConnectionDiagnosticsCard(
    liveState: LiveSessionState,
    settings: AppSettings,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val useBn = settings.useBengaliUi
    var refreshTick by remember { mutableIntStateOf(0) }
    var guideExpanded by remember { mutableStateOf(false) }

    val diagnostics = remember(refreshTick, liveState.localIpAddress, liveState.isPortalRunning) {
        DeviceTelemetryHelper.inspectNetworkDiagnostics()
    }
    val batterySnap = remember(refreshTick, liveState.isPortalRunning) {
        DeviceTelemetryHelper.readBatteryOptimizationSnapshot(context)
    }

    val lanUrl = diagnostics.lanIp?.let { "http://$it:${settings.portalPort}" }
    val tailscaleUrl = diagnostics.tailscaleIp?.let { "http://$it:${settings.portalPort}" }
    val anyFastPathReady = diagnostics.lanIp != null || diagnostics.tailscaleIp != null

    ConsoleCard(
        isActive = anyFastPathReady && liveState.isPortalRunning,
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = modifier.testTag("connection_diagnostics_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Filled.NetworkCheck,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = if (useBn) "কানেকশন ডায়াগনস্টিক ও ফ্রি গাইড" else "Connection Diagnostics & Guide",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (useBn) "অটো LAN আইপি ও Tailscale স্ট্যাটাস" else "Auto LAN IP & Tailscale mesh check",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = { refreshTick++ },
                modifier = Modifier.testTag("diagnostics_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = if (useBn) "রিফ্রেশ করুন" else "Refresh diagnostics",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // LAN row
        DiagnosticStatusRow(
            icon = Icons.Filled.Lan,
            title = if (useBn) "লোকাল LAN IP (Wi-Fi / হটস্পট)" else "Local LAN IP (Wi-Fi / Hotspot)",
            value = lanUrl ?: if (useBn) "Wi-Fi বা হটস্পটে যুক্ত নন" else "Not on Wi-Fi / Hotspot",
            statusLabel = if (diagnostics.lanIp != null) "READY" else "OFFLINE",
            isOk = diagnostics.lanIp != null,
            copyUrl = lanUrl,
            copyTag = "diagnostics_copy_lan_button",
            onCopy = { url ->
                copyUrlToClipboard(context, "DroidLink LAN URL", url)
                onCopiedMessage(if (useBn) "LAN লিংক কপি হয়েছে: $url" else "Copied LAN URL: $url")
            }
        )

        // Tailscale row
        DiagnosticStatusRow(
            icon = Icons.Filled.VpnLock,
            title = if (useBn) "Tailscale Mesh VPN (দূর থেকে ফ্রি)" else "Tailscale Mesh VPN (Free Remote)",
            value = tailscaleUrl ?: when {
                diagnostics.hasActiveVpn -> if (useBn) "VPN চালু, কিন্তু Tailscale (100.64.x.x) পাওয়া যায়নি" else "VPN active, no Tailscale 100.64.x.x IP"
                else -> if (useBn) "সনাক্ত হয়নি (Tailscale অ্যাপ চালু করুন)" else "Not detected (enable Tailscale app)"
            },
            statusLabel = if (diagnostics.tailscaleIp != null) "MESH ON" else "OPTIONAL",
            isOk = diagnostics.tailscaleIp != null,
            copyUrl = tailscaleUrl,
            copyTag = "diagnostics_copy_tailscale_button",
            onCopy = { url ->
                copyUrlToClipboard(context, "DroidLink Tailscale URL", url)
                onCopiedMessage(if (useBn) "Tailscale লিংক কপি হয়েছে: $url" else "Copied Tailscale URL: $url")
            }
        )

        // Accessibility + Battery compact health row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactHealthChip(
                icon = Icons.Filled.Security,
                title = if (useBn) "Accessibility" else "Accessibility",
                status = if (liveState.isAccessibilityEnabled) {
                    if (useBn) "সক্রিয়" else "ON"
                } else {
                    if (useBn) "বন্ধ" else "OFF"
                },
                isOk = liveState.isAccessibilityEnabled,
                onClick = { openAccessibilitySettings(context) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("diagnostics_accessibility_chip")
            )
            CompactHealthChip(
                icon = Icons.Filled.BatteryChargingFull,
                title = if (useBn) "ব্যাটারি" else "Battery",
                status = if (batterySnap.batteryUnrestricted) {
                    if (useBn) "আনরেস্ট্রিক্টেড" else "OK"
                } else {
                    if (useBn) "সীমিত" else "LIMITED"
                },
                isOk = batterySnap.batteryUnrestricted,
                onClick = { openBatteryOptimizationSettings(context) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("diagnostics_battery_chip")
            )
        }

        // Expandable setup guide
        TextButton(
            onClick = { guideExpanded = !guideExpanded },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("diagnostics_toggle_guide_button")
        ) {
            Text(
                text = if (useBn) "ফ্রি আনলিমিটেড সেটআপ গাইড" else "Free Unlimited Setup Guide",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = if (guideExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(
            visible = guideExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GuideStepItem(
                        number = "1",
                        title = if (useBn) "একই Wi-Fi / হটস্পটে Direct Mode" else "Direct Mode on Same Wi-Fi / Hotspot",
                        body = if (useBn) {
                            "দুটি ফোনে একই Google অ্যাকাউন্ট দিয়ে লগইন করুন। LAN FAST চালু থাকলে কোনো ক্লাউড কোটা বা খরচ লাগে না।"
                        } else {
                            "Sign in with the same Google account on both phones. LAN FAST streams directly with zero cloud quota."
                        }
                    )
                    GuideStepItem(
                        number = "2",
                        title = if (useBn) "দূর থেকে ব্যবহারে Tailscale (ফ্রি)" else "Remote Anywhere with Tailscale (Free)",
                        body = if (useBn) {
                            "দুটি ফোনেই Tailscale ইনস্টল করে একই অ্যাকাউন্টে লগইন করুন। উপরের 100.x.x.x লিংক কপি করে ব্রাউজার/কন্ট্রোলারে ব্যবহার করুন।"
                        } else {
                            "Install Tailscale on both devices with the same account, then open the 100.x.x.x URL above over mobile data or any Wi-Fi."
                        }
                    )
                    GuideStepItem(
                        number = "3",
                        title = if (useBn) "ক্লাউড লিমিট বাঁচান" else "Protect Cloud Free Quota",
                        body = if (useBn) {
                            "Vercel-এ Prisma-এর বদলে Upstash Redis / Neon Postgres ব্যবহার করুন এবং ক্লাউড ফলব্যাকে ECO মোড চালু রাখুন।"
                        } else {
                            "If using Vercel Relay, switch Prisma to Upstash Redis / Neon Postgres and enable ECO mode during Cloud fallback."
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticStatusRow(
    icon: ImageVector,
    title: String,
    value: String,
    statusLabel: String,
    isOk: Boolean,
    copyUrl: String?,
    copyTag: String,
    onCopy: (String) -> Unit
) {
    val badgeBg = if (isOk) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = if (isOk) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = if (copyUrl != null) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeBg
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOk) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (copyUrl != null) {
                IconButton(
                    onClick = { onCopy(copyUrl) },
                    modifier = Modifier.testTag(copyTag)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy $copyUrl",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactHealthChip(
    icon: ImageVector,
    title: String,
    status: String,
    isOk: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg: Color = if (isOk) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
    }
    val fg: Color = if (isOk) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GuideStepItem(
    number: String,
    title: String,
    body: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun copyUrlToClipboard(context: Context, label: String, url: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, url))
}
