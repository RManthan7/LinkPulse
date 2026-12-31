package com.linkpulse.app.ui.screens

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
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Phonelink
import androidx.compose.material.icons.outlined.PhotoLibrary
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onToggleMirror: (Boolean) -> Unit,
) {
    val activeTransfer = state.queue.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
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
                        "Select categories to share with Windows",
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
                                    modifier = Modifier.size(20.dp)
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
                    }
                }
            }

            Button(
                onClick = onSendSelected,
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
                    text = if (state.selectedCategories.isEmpty()) "Send to Windows PC"
                    else "Send ${state.selectedCategories.size} Selected to PC",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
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
                        text = "Sending 1 of ${state.queue.size}",
                        fontSize = 14.sp,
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
                    text = "${activeTransfer.name} • ${activeTransfer.progressLabel}",
                    fontSize = 12.sp,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }
        }

        // Webcam & Mic + App Mirror Toggles Card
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
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                            if (state.webcamMicEnabled) "1080p Rear Lens Active" else "Standby",
                            fontSize = 12.sp,
                            color = LinkPulseColors.OnSurfaceVariant
                        )
                    }
                }
                LinkPulseSwitch(
                    checked = state.webcamMicEnabled,
                    onCheckedChange = onToggleWebcam
                )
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
                            "Control phone from Windows",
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
    }
}
