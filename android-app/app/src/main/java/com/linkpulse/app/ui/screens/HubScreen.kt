package com.linkpulse.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Phonelink
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    onToggleCategory: (FileCategory) -> Unit,
    onSendSelected: () -> Unit,
    onToggleWebcam: (Boolean) -> Unit,
    onSetWebcamConfig: (lens: String, resolution: String) -> Unit,
    onToggleMirror: (Boolean) -> Unit,
    onGoScanQr: () -> Unit,
    onUnpairPc: () -> Unit,
) {
    val context = LocalContext.current
    val camMicLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[Manifest.permission.CAMERA] == true) {
            onToggleWebcam(true)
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
        // Unpaired PC Banner
        if (state.pairedPc == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LinkPulseColors.SurfaceContainerLow)
                    .border(1.dp, LinkPulseColors.Primary.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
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

        // Quick Send Card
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
                        "Select real storage categories to send",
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
                            val picked = cat in state.selectedCategories
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (picked) LinkPulseColors.SurfaceContainerHigh
                                        else LinkPulseColors.SurfaceContainer
                                    )
                                    .border(
                                        1.dp,
                                        if (picked) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onToggleCategory(cat) }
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
                                    color = LinkPulseColors.OnSurface
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Button(
                onClick = if (state.pairedPc == null) onGoScanQr else onSendSelected,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LinkPulseColors.Primary,
                    contentColor = LinkPulseColors.OnPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        state.pairedPc == null -> "Pair Windows PC"
                        state.selectedCategories.isEmpty() -> "Select categories above"
                        else -> "Send ${state.selectedCategories.size} Selected to PC"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Active Transfer Card (only when a real transfer exists)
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
                        color = LinkPulseColors.OnSurface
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

        // Phase 3 Webcam & Mic + Phase 2 App Mirror Toggles Card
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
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
                            color = LinkPulseColors.OnSurfaceVariant
                        )
                    }
                }
                LinkPulseSwitch(
                    checked = state.webcamMicEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasCam && hasMic) {
                                onToggleWebcam(true)
                            } else {
                                camMicLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                            }
                        } else {
                            onToggleWebcam(false)
                        }
                    }
                )
            }

            // Lens & Resolution selectors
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
                Row(verticalAlignment = Alignment.CenterVertically) {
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
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant
        )
    }
}
