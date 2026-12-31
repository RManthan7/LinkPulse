package com.linkpulse.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Phonelink
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.linkpulse.app.core.FileBrowser
import com.linkpulse.app.data.ConnectionMode
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.ui.components.LinkPulseSwitch

@Composable
fun HubScreen(
    state: LinkPulseUiState,
    onSelectMode: (ConnectionMode) -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onToggleWebcam: (Boolean) -> Unit,
    onSetWebcamConfig: (lens: String, resolution: String) -> Unit,
    onToggleMirror: (Boolean) -> Unit,
    onGoScanQr: () -> Unit,
    onUnpairPc: () -> Unit,
    onSaveAiSettings: (apiKey: String, model: String, lang: String) -> Unit,
    onAskAi: (String) -> Unit,
) {
    val context = LocalContext.current
    val camMicLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val camOk = perms[Manifest.permission.CAMERA] == true
        val micOk = perms[Manifest.permission.RECORD_AUDIO] == true
        if (camOk || micOk) {
            onToggleWebcam(true)
        } else {
            android.widget.Toast.makeText(
                context,
                "Allow Camera or Mic permission to stream webcam",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }
    val activeTransfer = state.queue.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (state.pairedPc == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LinkPulseColors.SurfaceContainerLow)
                    .border(1.dp, LinkPulseColors.Primary.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .clickable(onClick = onGoScanQr)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "No PC paired yet",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.OnSurface
                    )
                    Text(
                        "Scan QR code, enter PIN, or plug in USB to pair",
                        fontSize = 12.sp,
                        color = LinkPulseColors.OnSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = "Pair PC",
                    tint = LinkPulseColors.Primary
                )
            }
        }

        // Connection Mode pills
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Connection Mode", fontSize = 12.sp, color = LinkPulseColors.OnSurfaceVariant)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConnectionMode.entries.forEach { mode ->
                    val selected = mode == state.mode
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainerLow)
                            .border(
                                1.dp,
                                if (selected) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                                CircleShape
                            )
                            .clickable { onSelectMode(mode) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = mode.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Send Card — taps open that category in Files for browsing / multi-select!
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Quick Send",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.OnSurface
                    )
                    Text(
                        "Tap a category to browse & select files",
                        fontSize = 12.sp,
                        color = LinkPulseColors.OnSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.Bolt,
                    contentDescription = null,
                    tint = LinkPulseColors.Primary
                )
            }

            val categories = listOf(
                FileCategory.PHOTOS to Icons.Outlined.PhotoLibrary,
                FileCategory.VIDEOS to Icons.Outlined.Movie,
                FileCategory.AUDIO to Icons.Outlined.MusicNote,
                FileCategory.DOCUMENTS to Icons.Outlined.Description,
                FileCategory.HIDDEN to Icons.Outlined.VisibilityOff,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { (cat, icon) ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LinkPulseColors.SurfaceContainer)
                                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                                    .clickable { onOpenCategory(cat) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = cat.label,
                                    tint = LinkPulseColors.Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = cat.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = LinkPulseColors.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Active Transfer Card
        if (activeTransfer != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LinkPulseColors.SurfaceContainerLow)
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = activeTransfer.name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = "${activeTransfer.percent}%",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = LinkPulseColors.Primary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(LinkPulseColors.SurfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeTransfer.progressFraction)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(LinkPulseColors.Primary)
                    )
                }
                Text(
                    text = "${FileBrowser.formatBytes(activeTransfer.transferredBytes)} / ${FileBrowser.formatBytes(activeTransfer.totalBytes)}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }
        }

        // Phase 3 Webcam & Mic (Foreground Service, survives screen OFF)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .clip(RoundedCornerShape(16.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Videocam,
                        contentDescription = null,
                        tint = LinkPulseColors.Primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            "Webcam & Mic",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = LinkPulseColors.OnSurface
                        )
                        Text(
                            state.webcamStatus,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LinkPulseColors.OnSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                LinkPulseSwitch(
                    checked = state.webcamMicEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val needed = mutableListOf<String>()
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                needed.add(Manifest.permission.CAMERA)
                            }
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                needed.add(Manifest.permission.RECORD_AUDIO)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                needed.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            if (needed.isEmpty()) onToggleWebcam(true) else camMicLauncher.launch(needed.toTypedArray())
                        } else {
                            onToggleWebcam(false)
                        }
                    }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallChip("Rear", state.webcamLens == "rear") { onSetWebcamConfig("rear", state.webcamResolution) }
                SmallChip("Front", state.webcamLens == "front") { onSetWebcamConfig("front", state.webcamResolution) }
                SmallChip("720p", state.webcamResolution == "720p") { onSetWebcamConfig(state.webcamLens, "720p") }
                SmallChip("1080p", state.webcamResolution == "1080p") { onSetWebcamConfig(state.webcamLens, "1080p") }
            }

            HorizontalDivider(color = LinkPulseColors.OutlineVariant, thickness = 1.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Phonelink,
                        contentDescription = null,
                        tint = LinkPulseColors.Primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            "Allow App Mirror",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = LinkPulseColors.OnSurface
                        )
                        Text(
                            "Permit Scrcpy control from PC",
                            fontSize = 12.sp,
                            color = LinkPulseColors.OnSurfaceVariant
                        )
                    }
                }
                LinkPulseSwitch(
                    checked = state.allowAppMirror,
                    onCheckedChange = onToggleMirror
                )
            }
        }

        // LinkPulse AI — Zero-RAM Latency Optimizer + optional BYOK Gemini Helper
        var aiExpanded by remember { mutableStateOf(false) }
        var keyDraft by remember(state.geminiApiKey) { mutableStateOf(state.geminiApiKey) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .imePadding()
                .clip(RoundedCornerShape(16.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { aiExpanded = !aiExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.AutoAwesome, "LinkPulse AI", tint = LinkPulseColors.Primary, modifier = Modifier.size(18.dp))
                    Column {
                        Text("LinkPulse AI", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LinkPulseColors.OnSurface)
                        Text(
                            text = "RTT: ${state.remoteLatencyMs?.let { "${it} ms" } ?: "—"} • ${state.remoteTransport}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LinkPulseColors.OnSurfaceVariant
                        )
                    }
                }
                Text(
                    text = if (aiExpanded) "Hide" else "Open",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.Primary
                )
            }

            if (aiExpanded) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallChip("English", state.aiLang != "hinglish") {
                        onSaveAiSettings(keyDraft, state.geminiModel, "en")
                    }
                    SmallChip("Hinglish", state.aiLang == "hinglish") {
                        onSaveAiSettings(keyDraft, state.geminiModel, "hinglish")
                    }
                }
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    placeholder = { Text("Gemini API key (optional)", fontSize = 11.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LinkPulseColors.Primary,
                        unfocusedBorderColor = LinkPulseColors.OutlineVariant,
                        focusedTextColor = LinkPulseColors.OnSurface,
                        unfocusedTextColor = LinkPulseColors.OnSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SmallChip("Save Key", false) {
                        onSaveAiSettings(keyDraft, state.geminiModel, state.aiLang)
                    }
                    SmallChip(if (state.aiLoading) "Thinking..." else "Troubleshoot Link", true) {
                        onAskAi("Diagnose my current connection latency and recent errors.")
                    }
                }
                state.aiReply?.let { ans ->
                    Text(
                        text = ans,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = LinkPulseColors.OnSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LinkPulseColors.SurfaceContainerLowest)
                            .border(1.dp, LinkPulseColors.Primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    )
                }
            }
        }

        if (state.pairedPc != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                    .clickable(onClick = onUnpairPc)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Remove / Unpair ${state.pairedPc.name}",
                    fontSize = 12.sp,
                    color = LinkPulseColors.StatusWarning,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun SmallChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainer)
            .border(
                1.dp,
                if (selected) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant
        )
    }
}
