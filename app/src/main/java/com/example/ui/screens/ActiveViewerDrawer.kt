package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.webrtc.WebRtcHostManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TopBarActiveViewersButton(
    totalCount: Int,
    useBengali: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasActive = totalCount > 0
    FilledTonalIconButton(
        onClick = onClick,
        colors = if (hasActive) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        },
        modifier = modifier
            .size(48.dp)
            .testTag("topbar_active_viewers_button")
    ) {
        BadgedBox(
            badge = {
                if (hasActive) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ) {
                        Text(text = if (totalCount > 9) "9+" else totalCount.toString())
                    }
                }
            }
        ) {
            Icon(
                imageVector = Icons.Filled.Group,
                contentDescription = if (useBengali) {
                    "সক্রিয় ভিউয়ার তালিকা ($totalCount)"
                } else {
                    "Active viewers ($totalCount)"
                }
            )
        }
    }
}

/**
 * Right-side modal drawer listing every active WebRTC peer session and paired remote controller
 * with one-tap instant kick controls and a Kick All kill switch.
 */
@Composable
fun ActiveViewerDrawerContainer(
    drawerState: DrawerState,
    useBengali: Boolean,
    activePeers: List<WebRtcHostManager.ActivePeerSessionSnapshot>,
    pairedControllers: List<String>,
    onCloseDrawer: () -> Unit,
    onKickPeerSession: (String) -> Unit,
    onKickPairedController: (String) -> Unit,
    onKickAll: () -> Unit,
    content: @Composable () -> Unit
) {
    val totalActive = activePeers.size + pairedControllers.size

    BackHandler(enabled = drawerState.isOpen) {
        onCloseDrawer()
    }

    // Flip layout direction so the Material 3 ModalNavigationDrawer slides in cleanly from the right/end edge
    // under the top bar viewers icon, while keeping all text and content strictly LTR.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    ModalDrawerSheet(
                        modifier = Modifier
                            .widthIn(max = 340.dp)
                            .fillMaxHeight()
                            .testTag("active_viewer_drawer_sheet"),
                        drawerContainerColor = MaterialTheme.colorScheme.surface
                    ) {
                        ActiveViewerDrawerBody(
                            useBengali = useBengali,
                            activePeers = activePeers,
                            pairedControllers = pairedControllers,
                            totalActive = totalActive,
                            onCloseDrawer = onCloseDrawer,
                            onKickPeerSession = onKickPeerSession,
                            onKickPairedController = onKickPairedController,
                            onKickAll = onKickAll
                        )
                    }
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                content()
            }
        }
    }
}

private sealed interface PendingKickTarget {
    data class WebRtcPeer(val peer: WebRtcHostManager.ActivePeerSessionSnapshot) : PendingKickTarget
    data class PairedController(val uid: String) : PendingKickTarget
    data class All(val count: Int) : PendingKickTarget
}

@Composable
private fun ActiveViewerDrawerBody(
    useBengali: Boolean,
    activePeers: List<WebRtcHostManager.ActivePeerSessionSnapshot>,
    pairedControllers: List<String>,
    totalActive: Int,
    onCloseDrawer: () -> Unit,
    onKickPeerSession: (String) -> Unit,
    onKickPairedController: (String) -> Unit,
    onKickAll: () -> Unit
) {
    var pendingKick by remember { mutableStateOf<PendingKickTarget?>(null) }

    val target = pendingKick
    if (target != null) {
        val titleText = when (target) {
            is PendingKickTarget.WebRtcPeer ->
                if (useBengali) "পিয়ার সেশন কিক করবেন?" else "Kick Peer Session?"
            is PendingKickTarget.PairedController ->
                if (useBengali) "পেয়ার্ড কন্ট্রোলার কিক করবেন?" else "Kick Paired Controller?"
            is PendingKickTarget.All ->
                if (useBengali) "সব সেশন ডিসকানেক্ট করবেন?" else "Disconnect All Sessions?"
        }
        val bodyText = when (target) {
            is PendingKickTarget.WebRtcPeer -> {
                val ch = target.peer.channel.replaceFirstChar { it.uppercase() }
                val sid = target.peer.sessionId.take(8)
                if (useBengali) {
                    "$ch স্ট্রিম (ID $sid • ${target.peer.icePath}) এখনই ডিসকানেক্ট হয়ে যাবে।"
                } else {
                    "This will immediately disconnect the $ch peer (ID $sid • ${target.peer.icePath})."
                }
            }
            is PendingKickTarget.PairedController -> {
                val shortUid = target.uid.take(10)
                if (useBengali) {
                    "কন্ট্রোলার $shortUid পেয়ারিং থেকে বাতিল হয়ে যাবে এবং আর কমান্ড পাঠাতে পারবে না।"
                } else {
                    "Controller $shortUid will be removed from pairing and immediately blocked from sending commands."
                }
            }
            is PendingKickTarget.All -> {
                if (useBengali) {
                    "মোট ${target.count}টি সক্রিয় WebRTC পিয়ার ও পেয়ার্ড কন্ট্রোলার এখনই ডিসকানেক্ট হয়ে যাবে।"
                } else {
                    "All ${target.count} active WebRTC peers and paired controllers will be disconnected immediately."
                }
            }
        }
        AlertDialog(
            onDismissRequest = { pendingKick = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.PersonRemove,
                    contentDescription = "Confirm disconnect",
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (target) {
                            is PendingKickTarget.WebRtcPeer -> onKickPeerSession(target.peer.sessionId)
                            is PendingKickTarget.PairedController -> onKickPairedController(target.uid)
                            is PendingKickTarget.All -> onKickAll()
                        }
                        pendingKick = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("viewer_kick_confirm_button")
                ) {
                    Text(
                        text = if (target is PendingKickTarget.All) {
                            if (useBengali) "সব কিক করুন" else "Disconnect All"
                        } else {
                            if (useBengali) "কিক করুন" else "Kick"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingKick = null },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("viewer_kick_cancel_button")
                ) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            modifier = Modifier.testTag("viewer_kick_confirm_dialog")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (totalActive > 0) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (totalActive > 0) Icons.Filled.Security else Icons.Filled.Shield,
                            contentDescription = "Active viewers header",
                            tint = if (totalActive > 0) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = if (useBengali) "সক্রিয় ভিউয়ার ($totalActive)" else "Active Viewers ($totalActive)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (useBengali) {
                            "অজানা সেশন সাথে সাথে কিক করুন"
                        } else {
                            "One-tap kick for unauthorized peers"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onCloseDrawer,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("viewer_drawer_close_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = if (useBengali) "বন্ধ করুন" else "Close drawer"
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (totalActive == 0) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .testTag("viewer_drawer_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "No active remote viewers",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (useBengali) "কোনো রিমোট ভিউয়ার যুক্ত নেই" else "No active remote peers",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (useBengali) {
                                "কোনো WebRTC স্ট্রিম বা পেয়ার্ড কন্ট্রোলার যুক্ত হলে এখানে দেখাবে এবং এক ট্যাপেই ডিসকানেক্ট করতে পারবেন।"
                            } else {
                                "Any WebRTC peer or paired controller connected to this phone will appear here for instant disconnect."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (activePeers.isNotEmpty()) {
                Text(
                    text = if (useBengali) {
                        "লাইভ WebRTC পিয়ার (${activePeers.size})"
                    } else {
                        "Live WebRTC Peers (${activePeers.size})"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                activePeers.forEach { peer ->
                    WebRtcPeerViewerRow(
                        peer = peer,
                        useBengali = useBengali,
                        onKick = { pendingKick = PendingKickTarget.WebRtcPeer(peer) }
                    )
                }
            }

            if (pairedControllers.isNotEmpty()) {
                if (activePeers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = if (useBengali) {
                        "পেয়ার্ড রিমোট কন্ট্রোলার (${pairedControllers.size})"
                    } else {
                        "Paired Remote Controllers (${pairedControllers.size})"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
                pairedControllers.forEach { uid ->
                    PairedControllerViewerRow(
                        uid = uid,
                        useBengali = useBengali,
                        onKick = { pendingKick = PendingKickTarget.PairedController(uid) }
                    )
                }
            }
        }

        if (totalActive > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Button(
                onClick = { pendingKick = PendingKickTarget.All(totalActive) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("viewer_drawer_kick_all_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Block,
                    contentDescription = "Kick all sessions",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (useBengali) "সব সেশন ডিসকানেক্ট ($totalActive)" else "Disconnect All ($totalActive)",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun WebRtcPeerViewerRow(
    peer: WebRtcHostManager.ActivePeerSessionSnapshot,
    useBengali: Boolean,
    onKick: () -> Unit
) {
    val icon: ImageVector = when (peer.channel.lowercase(Locale.US)) {
        "screen" -> Icons.Filled.ScreenShare
        "camera" -> Icons.Filled.Videocam
        "mic" -> Icons.Filled.Mic
        else -> Icons.Filled.SettingsRemote
    }
    val channelLabel = when (peer.channel.lowercase(Locale.US)) {
        "screen" -> if (useBengali) "স্ক্রিন স্ট্রিম" else "Screen Stream"
        "camera" -> if (useBengali) "ক্যামেরা স্ট্রিম" else "Camera Stream"
        "mic" -> if (useBengali) "মাইক স্ট্রিম" else "Mic Audio"
        "control" -> if (useBengali) "রিমোট কন্ট্রোল" else "Remote Control"
        else -> peer.channel.replaceFirstChar { it.uppercase() }
    }
    val startedAt = remember(peer.createdAtMs) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(peer.createdAtMs))
    }
    val isConnected = peer.state.equals("CONNECTED", ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (isConnected) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = channelLabel,
                tint = if (isConnected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channelLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${peer.state} • ${peer.icePath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "ID ${peer.sessionId.take(8)} • $startedAt",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onKick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("drawer_kick_peer_${peer.sessionId.take(8)}")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonRemove,
                    contentDescription = "Kick peer session",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (useBengali) "কিক" else "Kick")
            }
        }
    }
}

@Composable
private fun PairedControllerViewerRow(
    uid: String,
    useBengali: Boolean,
    onKick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.DevicesOther,
                contentDescription = "Paired controller",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Peer ${uid.take(10)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (useBengali) "পেয়ার্ড কন্ট্রোলার সেশন" else "Paired controller session",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onKick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("drawer_kick_controller_${uid.take(8)}")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonRemove,
                    contentDescription = "Kick paired controller",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (useBengali) "কিক" else "Kick")
            }
        }
    }
}
