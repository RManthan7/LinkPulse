package com.linkpulse.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.FileEntry
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.ui.components.LinkPulseSwitch
import java.io.File

@Composable
fun FilesScreen(
    state: LinkPulseUiState,
    onToggleShowHidden: (Boolean) -> Unit,
    onSelectCategory: (FileCategory?) -> Unit,
    onNavigate: (String) -> Unit,
    onRefresh: () -> Unit,
    onSendFile: (FileEntry) -> Unit,
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf<FileCategory?>(null) }

    val visibleFiles = state.files.filter { file ->
        state.showHiddenFiles || !file.isHidden
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Phone Files",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnSurface
                )
                Text(
                    if (state.pairedPc != null) "Real storage • Send to ${state.pairedPc.name}"
                    else "Real storage • Pair PC to send files",
                    fontSize = 12.sp,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(LinkPulseColors.SurfaceContainerLow)
                        .border(1.dp, LinkPulseColors.OutlineVariant, CircleShape)
                        .clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh",
                        tint = LinkPulseColors.Primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Show .files", fontSize = 11.sp, color = LinkPulseColors.OnSurface)
                Spacer(modifier = Modifier.width(6.dp))
                LinkPulseSwitch(
                    checked = state.showHiddenFiles,
                    onCheckedChange = {
                        onToggleShowHidden(it)
                        if (!it && selectedCategory == FileCategory.HIDDEN) {
                            selectedCategory = null
                            onSelectCategory(null)
                        }
                    },
                    compact = true
                )
            }
        }

        // All Files Access Permission Banner (Android 11+)
        if (!state.hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LinkPulseColors.StatusWarning.copy(alpha = 0.12f))
                    .border(1.dp, LinkPulseColors.StatusWarning.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable {
                        runCatching {
                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Grant All Files Access to browse Photos, Videos, Docs & hidden .files",
                    fontSize = 11.sp,
                    color = LinkPulseColors.StatusWarning,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Grant",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.Primary
                )
            }
        }

        // Category chips
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterPill("Folder", selectedCategory == null) {
                selectedCategory = null
                onSelectCategory(null)
            }
            FileCategory.entries
                .filter { state.showHiddenFiles || it != FileCategory.HIDDEN }
                .forEach { cat ->
                    FilterPill(cat.label, selectedCategory == cat) {
                        selectedCategory = cat
                        onSelectCategory(cat)
                    }
                }
        }

        // Directory breadcrumb with Up button when browsing folders
        if (selectedCategory == null) {
            val parent = File(state.currentPath).parentFile?.absolutePath
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(LinkPulseColors.SurfaceContainerLowest)
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (parent != null && state.currentPath != "/") {
                    Text(
                        text = "↑ Up",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.Primary,
                        modifier = Modifier
                            .clickable { onNavigate(parent) }
                            .padding(end = 10.dp)
                    )
                }
                Text(
                    text = state.currentPath,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.OnSurfaceVariant,
                    maxLines = 1
                )
            }
        }

        if (visibleFiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LinkPulseColors.SurfaceContainerLow)
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOff,
                        contentDescription = null,
                        tint = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = if (!state.hasAllFilesAccess) "Storage permission required to list real files"
                        else "No files found in this view",
                        fontSize = 13.sp,
                        color = LinkPulseColors.OnSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleFiles, key = { it.id }) { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LinkPulseColors.SurfaceContainerLow)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                            .clickable { if (file.isDir) onNavigate(file.absolutePath) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (file.isDir) {
                                Icon(
                                    imageVector = Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = LinkPulseColors.Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Column {
                                Text(
                                    text = file.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = if (file.isHidden) FontFamily.Monospace else FontFamily.SansSerif,
                                    color = if (file.isHidden) LinkPulseColors.Primary else LinkPulseColors.OnSurface
                                )
                                Text(
                                    text = "${file.displayPath} • ${file.sizeLabel}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = LinkPulseColors.OnSurfaceVariant
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LinkPulseColors.SurfaceContainerHigh)
                                .clickable { onSendFile(file) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = when {
                                    file.isDir -> "Open"
                                    file.queued -> "Queued"
                                    else -> "Send"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (file.queued) LinkPulseColors.StatusConnected else LinkPulseColors.Primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainerLow)
            .border(
                1.dp,
                if (active) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (active) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant
        )
    }
}
