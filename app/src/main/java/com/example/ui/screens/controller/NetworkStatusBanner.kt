package com.example.ui.screens.controller

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.DeviceTelemetryHelper
import com.example.service.ServiceStateBus

@Composable
fun NetworkStatusBanner(
    useBengali: Boolean,
    dataSaverEnabled: Boolean,
    onToggleDataSaver: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val live by ServiceStateBus.state.collectAsStateWithLifecycle()
    val rawTransport = live.networkTransport
    val online = live.isOnline
    val metered = DeviceTelemetryHelper.isMeteredNetwork(context)

    val isWifi = rawTransport.contains("Wi-Fi", ignoreCase = true)
    val isCell = rawTransport.contains("Cellular", ignoreCase = true)
    val isVpn = rawTransport.contains("VPN", ignoreCase = true)
    val isEth = rawTransport.contains("Ethernet", ignoreCase = true)
    val isBt = rawTransport.contains("Bluetooth", ignoreCase = true)

    val icon = when {
        !online -> Icons.Filled.WifiOff
        isVpn && !isWifi && !isCell -> Icons.Filled.VpnKey
        isWifi -> Icons.Filled.Wifi
        isCell -> Icons.Filled.SignalCellularAlt
        isEth -> Icons.Filled.SettingsEthernet
        isBt -> Icons.Filled.BluetoothConnected
        else -> Icons.Filled.Public
    }

    val label = when {
        !online -> if (useBengali) "অফলাইন — লোকাল Wi-Fi / হটস্পট ব্যবহার করুন" else "Offline — Local Wi-Fi / Hotspot only"
        isWifi && isVpn -> if (useBengali) "Wi-Fi + VPN যুক্ত" else "Wi-Fi + VPN active"
        isWifi -> if (useBengali) "Wi-Fi নেটওয়ার্ক যুক্ত" else "Wi-Fi network active"
        isCell && isVpn -> if (useBengali) "মোবাইল ডেটা + VPN" else "Mobile Data + VPN"
        isCell -> if (useBengali) "মোবাইল ডেটা (4G/5G)" else "Mobile Data (4G/5G)"
        isEth -> if (useBengali) "ইথারনেট নেটওয়ার্ক" else "Ethernet network"
        isBt -> if (useBengali) "ব্লুটুথ টেদারিং" else "Bluetooth tethering"
        isVpn -> if (useBengali) "VPN নেটওয়ার্ক" else "VPN network"
        else -> rawTransport.ifBlank { if (useBengali) "নেটওয়ার্ক যুক্ত" else "Network active" }
    }

    val subLabel = when {
        !online -> if (useBengali) "IP: ${live.localIpAddress}" else "LAN IP: ${live.localIpAddress}"
        metered && dataSaverEnabled -> if (useBengali) "ইকো ডেটা সেভার চালু • কম MB খরচ হবে" else "Eco Data Saver ON • Low data usage"
        metered -> if (useBengali) "IP: ${live.localIpAddress} • মোবাইল ডেটায় ইকো চালু করুন" else "IP: ${live.localIpAddress} • Eco mode advised"
        else -> if (useBengali) "IP: ${live.localIpAddress} • HD স্পিড রেডি" else "IP: ${live.localIpAddress} • HD speed ready"
    }

    val containerColor = when {
        !online -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        metered -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    }
    val accent = when {
        !online -> MaterialTheme.colorScheme.error
        metered -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .testTag("network_status_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onToggleDataSaver != null && online) {
                Surface(
                    onClick = onToggleDataSaver,
                    shape = RoundedCornerShape(10.dp),
                    color = if (dataSaverEnabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("network_banner_datasaver_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DataSaverOn,
                            contentDescription = if (useBengali) "ডেটা সেভার" else "Data Saver",
                            tint = if (dataSaverEnabled) MaterialTheme.colorScheme.onPrimary else accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (dataSaverEnabled) (if (useBengali) "ইকো" else "ECO")
                            else (if (useBengali) "HD" else "HD"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (dataSaverEnabled) MaterialTheme.colorScheme.onPrimary else accent
                        )
                    }
                }
            }
        }
    }
}
