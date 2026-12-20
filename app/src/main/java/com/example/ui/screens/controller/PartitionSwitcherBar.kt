package com.example.ui.screens.controller

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun PartitionSwitcherBar(
    isControllerActive: Boolean,
    useBengali: Boolean,
    onSelectHost: () -> Unit,
    onSelectController: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PartitionTabButton(
                label = if (useBengali) "হোস্ট ফোন" else "Host Phone",
                icon = Icons.Filled.PhoneAndroid,
                selected = !isControllerActive,
                isSecondaryAccent = false,
                onClick = onSelectHost,
                testTag = "partition_tab_host",
                modifier = Modifier.weight(1f)
            )
            PartitionTabButton(
                label = if (useBengali) "রিমোট কন্ট্রোলার" else "Remote Controller",
                icon = Icons.Filled.DevicesOther,
                selected = isControllerActive,
                isSecondaryAccent = true,
                onClick = onSelectController,
                testTag = "partition_tab_controller",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PartitionTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    isSecondaryAccent: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val activeBg = if (isSecondaryAccent) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.primaryContainer
    val activeContent = if (isSecondaryAccent) MaterialTheme.colorScheme.secondary
    else MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(
        targetValue = if (selected) activeBg else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        animationSpec = tween(180),
        label = "partitionBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "partitionFg"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = if (selected) BorderStroke(1.dp, activeContent.copy(alpha = 0.5f)) else null,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
