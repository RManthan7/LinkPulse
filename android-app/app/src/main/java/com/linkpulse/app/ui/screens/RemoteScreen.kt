package com.linkpulse.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VolumeDown
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors

@Composable
fun RemoteScreen(
    state: LinkPulseUiState,
    onRemoteAction: (action: String, dx: Float, dy: Float, button: String) -> Unit,
    onGoScanQr: () -> Unit,
) {
    val paired = state.pairedPc != null
    var lastSendMs by remember { mutableLongStateOf(0L) }
    var pendingDx by remember { mutableStateOf(0f) }
    var pendingDy by remember { mutableStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "PC Remote",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnSurface
                )
                Text(
                    text = if (paired) "Token-protected control for ${state.pairedPc?.name}" else "Pair your Windows PC to enable control",
                    fontSize = 11.sp,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (paired) LinkPulseColors.StatusConnected.copy(alpha = 0.14f)
                        else LinkPulseColors.StatusWarning.copy(alpha = 0.14f)
                    )
                    .border(
                        1.dp,
                        if (paired) LinkPulseColors.StatusConnected.copy(alpha = 0.4f)
                        else LinkPulseColors.StatusWarning.copy(alpha = 0.4f),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (paired) "Paired" else "Unpaired",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if (paired) LinkPulseColors.StatusConnected else LinkPulseColors.StatusWarning
                )
            }
        }

        if (!paired) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LinkPulseColors.StatusWarning.copy(alpha = 0.1f))
                    .border(1.dp, LinkPulseColors.StatusWarning.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "No PC paired yet. Scan QR or pair with PIN first.",
                    fontSize = 12.sp,
                    color = LinkPulseColors.StatusWarning,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LinkPulseColors.Primary)
                        .clickable(onClick = onGoScanQr)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Pair PC",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.OnPrimary
                    )
                }
            }
        }

        // Media Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Media & Volume",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = LinkPulseColors.OnSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemoteButton(
                    icon = Icons.Outlined.SkipPrevious,
                    label = "Prev",
                    enabled = paired,
                    modifier = Modifier.weight(1f)
                ) { onRemoteAction("media_prev", 0f, 0f, "left") }

                RemoteButton(
                    icon = Icons.Outlined.PlayArrow,
                    label = "Play / Pause",
                    enabled = paired,
                    accent = true,
                    modifier = Modifier.weight(1.3f)
                ) { onRemoteAction("media_play_pause", 0f, 0f, "left") }

                RemoteButton(
                    icon = Icons.Outlined.SkipNext,
                    label = "Next",
                    enabled = paired,
                    modifier = Modifier.weight(1f)
                ) { onRemoteAction("media_next", 0f, 0f, "left") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemoteButton(
                    icon = Icons.Outlined.VolumeDown,
                    label = "Vol −",
                    enabled = paired,
                    modifier = Modifier.weight(1f)
                ) { onRemoteAction("vol_down", 0f, 0f, "left") }

                RemoteButton(
                    icon = Icons.Outlined.VolumeOff,
                    label = "Mute",
                    enabled = paired,
                    modifier = Modifier.weight(1f)
                ) { onRemoteAction("vol_mute", 0f, 0f, "left") }

                RemoteButton(
                    icon = Icons.Outlined.VolumeUp,
                    label = "Vol +",
                    enabled = paired,
                    modifier = Modifier.weight(1f)
                ) { onRemoteAction("vol_up", 0f, 0f, "left") }
            }
        }

        // Wireless Trackpad
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Wireless Trackpad",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnSurface
                )
                Text(
                    text = "Drag • Tap to click",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LinkPulseColors.SurfaceContainerLowest)
                    .border(
                        1.dp,
                        if (paired) LinkPulseColors.Primary.copy(alpha = 0.35f) else LinkPulseColors.OutlineVariant,
                        RoundedCornerShape(12.dp)
                    )
                    .pointerInput(paired) {
                        if (!paired) return@pointerInput
                        detectTapGestures {
                            onRemoteAction("mouse_click", 0f, 0f, "left")
                        }
                    }
                    .pointerInput(paired) {
                        if (!paired) return@pointerInput
                        detectDragGestures(
                            onDragEnd = {
                                if (pendingDx != 0f || pendingDy != 0f) {
                                    onRemoteAction("mouse_move", pendingDx, pendingDy, "left")
                                    pendingDx = 0f
                                    pendingDy = 0f
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                pendingDx += dragAmount.x * 1.4f
                                pendingDy += dragAmount.y * 1.4f
                                val now = System.currentTimeMillis()
                                if (now - lastSendMs >= 28L) {
                                    onRemoteAction("mouse_move", pendingDx, pendingDy, "left")
                                    pendingDx = 0f
                                    pendingDy = 0f
                                    lastSendMs = now
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.TouchApp,
                        contentDescription = null,
                        tint = if (paired) LinkPulseColors.Primary.copy(alpha = 0.45f) else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = if (paired) "Slide finger to move PC cursor" else "Trackpad locked until paired",
                        fontSize = 11.sp,
                        color = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.SurfaceContainerHigh)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                        .clickable(enabled = paired) { onRemoteAction("mouse_click", 0f, 0f, "left") }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Left Click",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (paired) LinkPulseColors.OnSurface else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.SurfaceContainerHigh)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                        .clickable(enabled = paired) { onRemoteAction("mouse_click", 0f, 0f, "right") }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Right Click",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (paired) LinkPulseColors.OnSurface else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }

        // System action: Lock PC
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LinkPulseColors.StatusWarning.copy(alpha = 0.08f))
                .border(1.dp, LinkPulseColors.StatusWarning.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .clickable(enabled = paired) { onRemoteAction("lock_pc", 0f, 0f, "left") }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Lock PC",
                tint = if (paired) LinkPulseColors.StatusWarning else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Lock Windows PC",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (paired) LinkPulseColors.StatusWarning else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
            )
        }

        Text(
            text = "Status: ${state.remoteStatus}",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = LinkPulseColors.OnSurfaceVariant
        )
    }
}

@Composable
private fun RemoteButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> LinkPulseColors.SurfaceContainerLowest
        accent -> LinkPulseColors.Primary
        else -> LinkPulseColors.SurfaceContainerHigh
    }
    val fg = when {
        !enabled -> LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
        accent -> LinkPulseColors.OnPrimary
        else -> LinkPulseColors.OnSurface
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                1.dp,
                if (accent && enabled) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(20.dp))
        Text(text = label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}
