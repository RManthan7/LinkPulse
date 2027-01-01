package com.linkpulse.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NightlightRound
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VolumeDown
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import kotlin.math.abs

@Composable
fun RemoteScreen(
    state: LinkPulseUiState,
    onMoveDelta: (dx: Float, dy: Float) -> Unit,
    onScrollDelta: (dx: Float, dy: Float) -> Unit,
    onBinaryClick: (button: Int) -> Unit,
    onBinaryMouseDown: (button: Int) -> Unit,
    onBinaryMouseUp: (button: Int) -> Unit,
    onRemoteAction: (action: String, text: String?) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onPushClipboard: () -> Unit,
    onPullClipboard: () -> Unit,
    onGoScanQr: () -> Unit,
) {
    val paired = state.pairedPc != null
    val haptics = LocalHapticFeedback.current
    var textInput by remember { mutableStateOf("") }
    var draggingLock by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + live latency pill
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
                    text = if (paired) {
                        val ms = state.remoteLatencyMs?.let { "${it} ms" } ?: "—"
                        "${state.pairedPc?.name} • ${state.remoteTransport} • $ms"
                    } else {
                        "Pair your Windows PC to enable control"
                    },
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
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
                    text = if (paired) "60Hz Live" else "Unpaired",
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

        // Laptop-style 60Hz Multi-Touch Trackpad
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
                    text = if (draggingLock) "Trackpad (Dragging…)" else "Laptop Trackpad",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (draggingLock) LinkPulseColors.Primary else LinkPulseColors.OnSurface
                )
                Text(
                    text = "1-tap L • 2-tap R • 2-drag Scroll",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LinkPulseColors.SurfaceContainerLowest)
                    .border(
                        1.dp,
                        if (paired) {
                            if (draggingLock) LinkPulseColors.Primary else LinkPulseColors.Primary.copy(alpha = 0.35f)
                        } else LinkPulseColors.OutlineVariant,
                        RoundedCornerShape(12.dp)
                    )
                    .pointerInput(paired, state.trackpadSensitivity) {
                        if (!paired) return@pointerInput
                        val sens = state.trackpadSensitivity
                        var lastTapUpMs = 0L
                        awaitPointerEventScope {
                            while (true) {
                                // Wait for first finger down
                                val down = awaitPointerEvent()
                                val firstPressed = down.changes.any { it.pressed }
                                if (!firstPressed) continue

                                val startTime = System.currentTimeMillis()
                                val isDoubleTapHold = (startTime - lastTapUpMs) < 280L
                                var dragSent = false
                                if (isDoubleTapHold) {
                                    draggingLock = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onBinaryMouseDown(0)
                                    dragSent = true
                                }

                                var maxPointers = down.changes.count { it.pressed }
                                var totalMove = 0f
                                var movedTwo = false

                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.size > maxPointers) maxPointers = pressed.size
                                    if (pressed.isEmpty()) break

                                    if (pressed.size >= 2) {
                                        movedTwo = true
                                        val avgDx = pressed.map { it.positionChange().x }.average().toFloat()
                                        val avgDy = pressed.map { it.positionChange().y }.average().toFloat()
                                        totalMove += abs(avgDx) + abs(avgDy)
                                        if (abs(avgDx) > 0.2f || abs(avgDy) > 0.2f) {
                                            // Win32 WHEEL units (~120 per notch); smooth scaled scroll
                                            onScrollDelta(avgDx * 2.2f * sens, avgDy * 3.0f * sens)
                                        }
                                        pressed.forEach { it.consume() }
                                    } else {
                                        val ch = pressed.first()
                                        val delta = ch.positionChange()
                                        val dist = abs(delta.x) + abs(delta.y)
                                        totalMove += dist
                                        if (dist > 0.2f) {
                                            onMoveDelta(delta.x * sens * 1.4f, delta.y * sens * 1.4f)
                                        }
                                        ch.consume()
                                    }
                                }

                                val elapsed = System.currentTimeMillis() - startTime
                                if (dragSent) {
                                    onBinaryMouseUp(0)
                                    draggingLock = false
                                    if (totalMove < 12f && elapsed < 250L) {
                                        lastTapUpMs = 0L
                                    }
                                } else if (totalMove < 16f && elapsed < 260L) {
                                    if (maxPointers >= 2) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onBinaryClick(1) // 2-finger tap = Right Click
                                        lastTapUpMs = 0L
                                    } else if (!movedTwo) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onBinaryClick(0) // 1-finger tap = Left Click
                                        lastTapUpMs = System.currentTimeMillis()
                                    }
                                } else {
                                    lastTapUpMs = 0L
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.TouchApp,
                        contentDescription = null,
                        tint = if (paired) LinkPulseColors.Primary.copy(alpha = 0.42f) else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = if (paired) "Double-tap & hold to drag & drop" else "Trackpad locked until paired",
                        fontSize = 11.sp,
                        color = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.78f)
                    )
                }
            }

            // Left / Right Click row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionPill("Left Click", paired, Modifier.weight(1f)) { onBinaryClick(0) }
                ActionPill("Right Click", paired, Modifier.weight(1f)) { onBinaryClick(1) }
            }

            // Persistent Sensitivity Slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Sens", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = LinkPulseColors.OnSurfaceVariant)
                Slider(
                    value = state.trackpadSensitivity,
                    onValueChange = onSensitivityChange,
                    valueRange = 0.5f..3.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = LinkPulseColors.Primary,
                        activeTrackColor = LinkPulseColors.Primary,
                        inactiveTrackColor = LinkPulseColors.SurfaceContainerHighest
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format("%.1fx", state.trackpadSensitivity),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.Primary
                )
            }
        }

        // Compact Remote Keyboard & Quick Action Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Keyboard & Quick Actions", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LinkPulseColors.OnSurface)

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "Ctrl+C" to "key_copy",
                    "Ctrl+V" to "key_paste",
                    "Ctrl+X" to "key_cut",
                    "Ctrl+Z" to "key_undo",
                    "Ctrl+A" to "key_select_all",
                    "⌫" to "key_backspace",
                    "Enter" to "key_enter",
                    "Esc" to "key_esc",
                    "Alt+Tab" to "key_alt_tab",
                    "Win+D" to "key_win_d",
                ).forEach { (label, action) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.SurfaceContainerHigh)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                            .clickable(enabled = paired) { onRemoteAction(action, null) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = if (paired) LinkPulseColors.OnSurface else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            // Type Text + Send
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    placeholder = { Text("Type text on PC...", fontSize = 12.sp) },
                    singleLine = true,
                    enabled = paired,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (paired && textInput.isNotEmpty()) {
                                onRemoteAction("type_text", textInput)
                                textInput = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LinkPulseColors.Primary,
                        unfocusedBorderColor = LinkPulseColors.OutlineVariant,
                        focusedTextColor = LinkPulseColors.OnSurface,
                        unfocusedTextColor = LinkPulseColors.OnSurface
                    ),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (paired && textInput.isNotEmpty()) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainerHigh)
                        .clickable(enabled = paired && textInput.isNotEmpty()) {
                            onRemoteAction("type_text", textInput)
                            textInput = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Send,
                        contentDescription = "Send text",
                        tint = if (paired && textInput.isNotEmpty()) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Two-Way Clipboard Sync
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(LinkPulseColors.SurfaceContainer)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                        .clickable(enabled = paired, onClick = onPushClipboard)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.ContentPaste, null, tint = LinkPulseColors.Primary, modifier = Modifier.size(14.dp))
                        Text("Copy Phone → PC", fontSize = 11.sp, color = LinkPulseColors.OnSurface)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(LinkPulseColors.SurfaceContainer)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                        .clickable(enabled = paired, onClick = onPullClipboard)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.ContentPaste, null, tint = LinkPulseColors.Primary, modifier = Modifier.size(14.dp))
                        Text("Get PC → Phone", fontSize = 11.sp, color = LinkPulseColors.OnSurface)
                    }
                }
            }
        }

        // Media & Power Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Media & Power", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LinkPulseColors.OnSurface)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RemoteButton(Icons.Outlined.SkipPrevious, "Prev", paired, Modifier.weight(1f)) { onRemoteAction("media_prev", null) }
                RemoteButton(Icons.Outlined.PlayArrow, "Play/Pause", paired, Modifier.weight(1.3f), accent = true) { onRemoteAction("media_play_pause", null) }
                RemoteButton(Icons.Outlined.SkipNext, "Next", paired, Modifier.weight(1f)) { onRemoteAction("media_next", null) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RemoteButton(Icons.Outlined.VolumeDown, "Vol −", paired, Modifier.weight(1f)) { onRemoteAction("vol_down", null) }
                RemoteButton(Icons.Outlined.VolumeOff, "Mute", paired, Modifier.weight(1f)) { onRemoteAction("vol_mute", null) }
                RemoteButton(Icons.Outlined.VolumeUp, "Vol +", paired, Modifier.weight(1f)) { onRemoteAction("vol_up", null) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.StatusWarning.copy(alpha = 0.08f))
                        .border(1.dp, LinkPulseColors.StatusWarning.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .clickable(enabled = paired) { onRemoteAction("lock_pc", null) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Lock, "Lock", tint = LinkPulseColors.StatusWarning, modifier = Modifier.size(15.dp))
                        Text("Lock PC", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LinkPulseColors.StatusWarning)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.SurfaceContainerHigh)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                        .clickable(enabled = paired) { onRemoteAction("sleep_pc", null) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.NightlightRound, "Sleep", tint = LinkPulseColors.Primary, modifier = Modifier.size(15.dp))
                        Text("Sleep PC", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LinkPulseColors.OnSurface)
                    }
                }
            }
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
private fun ActionPill(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(LinkPulseColors.SurfaceContainerHigh)
            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) LinkPulseColors.OnSurface else LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.4f)
        )
    }
}

@Composable
private fun RemoteButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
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
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(targetValue = if (pressed && enabled) 0.94f else 1f, label = "btnScale")
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                1.dp,
                if (accent && enabled) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                RoundedCornerShape(10.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(19.dp))
        Text(text = label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}
