package com.linkpulse.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.core.ThumbnailCache
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.FileEntry
import com.linkpulse.app.data.FilesSource
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.ui.components.LinkPulseSwitch
import java.io.File

private fun cleanPathDisplay(raw: String): String {
    // Keep "/" attached to the segment name via word joiner so wrapping never leaves an orphaned slash
    return raw.replace("/", "/\u2060")
}

@Composable
fun FilesScreen(
    state: LinkPulseUiState,
    onSetSource: (FilesSource) -> Unit,
    onToggleShowHidden: (Boolean) -> Unit,
    onSelectCategory: (FileCategory?) -> Unit,
    onNavigate: (String) -> Unit,
    onRefresh: () -> Unit,
    onToggleSelectFile: (String) -> Unit,
    onSendSelected: () -> Unit,
    onSendFile: (FileEntry) -> Unit,
    onGoRepair: () -> Unit = {},
) {
    val context = LocalContext.current
    val isPc = state.filesSource == FilesSource.PC
    val visibleFiles = (if (isPc) state.pcFiles else state.files).filter { file ->
        state.showHiddenFiles || !file.isHidden
    }
    val activePath = if (isPc) state.pcCurrentPath else state.currentPath
    val parentPath = if (isPc) state.pcParentPath else File(state.currentPath).parentFile?.absolutePath

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Phone Files / PC Files switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LinkPulseColors.SurfaceContainerLowest)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(FilesSource.PHONE to "Phone Files", FilesSource.PC to "PC Files").forEach { (src, label) ->
                val active = state.filesSource == src
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainerLowest)
                        .clickable { onSetSource(src) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isPc) (state.pairedPc?.name ?: "Windows PC") else "Phone Storage",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = LinkPulseColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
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
                    onCheckedChange = onToggleShowHidden,
                    compact = true
                )
            }
        }

        // All Files Access Permission Banner on Phone tab
        if (!isPc && !state.hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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

        // Category chips (Phone tab)
        if (!isPc) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterPill("Folder", state.activeCategory == null) { onSelectCategory(null) }
                FileCategory.entries
                    .filter { state.showHiddenFiles || it != FileCategory.HIDDEN }
                    .forEach { cat ->
                        FilterPill(cat.label, state.activeCategory == cat) { onSelectCategory(cat) }
                    }
            }
        }

        // Breadcrumb bar
        if (activePath.isNotEmpty() && (isPc || state.activeCategory == null)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(LinkPulseColors.SurfaceContainerLowest)
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (parentPath != null && activePath != "/") {
                    Text(
                        text = "↑ Up",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LinkPulseColors.Primary,
                        modifier = Modifier
                            .clickable { onNavigate(parentPath) }
                            .padding(end = 10.dp)
                    )
                }
                Text(
                    text = cleanPathDisplay(activePath),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isPc && state.pcFilesError != null) {
            val needsRepair = state.pcFilesError.contains("token", ignoreCase = true) ||
                state.pcFilesError.contains("re-pair", ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LinkPulseColors.StatusWarning.copy(alpha = 0.1f))
                    .border(1.dp, LinkPulseColors.StatusWarning.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.pcFilesError,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.StatusWarning,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.SurfaceContainerHigh)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClick = onRefresh)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Retry",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = LinkPulseColors.OnSurface
                        )
                    }
                    if (needsRepair) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LinkPulseColors.Primary)
                                .clickable(onClick = onGoRepair)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Re-pair Now",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = LinkPulseColors.OnPrimary
                            )
                        }
                    }
                }
            }
        }

        // Multi-select action bar
        if (state.selectedFileIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LinkPulseColors.Primary)
                    .clickable(onClick = onSendSelected)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPc) "Download ${state.selectedFileIds.size} Selected to Phone"
                    else "Send ${state.selectedFileIds.size} Selected to PC",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnPrimary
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
                        text = when {
                            isPc && state.pairedPc == null -> "Pair a Windows PC to browse & download PC files"
                            !isPc && !state.hasAllFilesAccess -> "Storage permission required to list real files"
                            else -> "No files found in this view"
                        },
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
                    val checked = file.id in state.selectedFileIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (checked) LinkPulseColors.SurfaceContainerHigh else LinkPulseColors.SurfaceContainerLow)
                            .border(
                                1.dp,
                                if (checked) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (file.isDir) onNavigate(file.absolutePath) else onToggleSelectFile(file.id)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            val showThumb = !isPc && !file.isDir &&
                                (file.category == FileCategory.PHOTOS || file.category == FileCategory.VIDEOS)
                            if (showThumb) {
                                val thumb by produceState(
                                    initialValue = ThumbnailCache.getCached(file.absolutePath),
                                    key1 = file.absolutePath
                                ) {
                                    if (value == null) {
                                        value = ThumbnailCache.load(file.absolutePath, file.category)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(LinkPulseColors.SurfaceContainerHigh)
                                        .border(
                                            1.dp,
                                            if (checked) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                                            RoundedCornerShape(8.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = thumb
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = file.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                            contentDescription = null,
                                            tint = if (checked) LinkPulseColors.Primary else LinkPulseColors.OnSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (checked && bmp != null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(2.dp)
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(LinkPulseColors.SurfaceContainerLowest),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = null,
                                                tint = LinkPulseColors.Primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Icon(
                                    imageVector = when {
                                        file.isDir -> Icons.Outlined.Folder
                                        checked -> Icons.Outlined.CheckCircle
                                        else -> Icons.Outlined.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (file.isDir || checked) LinkPulseColors.Primary else LinkPulseColors.OnSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = if (file.isHidden) FontFamily.Monospace else FontFamily.SansSerif,
                                    color = if (file.isHidden) LinkPulseColors.Primary else LinkPulseColors.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = cleanPathDisplay("${file.displayPath} • ${file.sizeLabel}"),
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = LinkPulseColors.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LinkPulseColors.SurfaceContainerHigh)
                                .clickable { onSendFile(file) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = when {
                                    file.isDir -> "Open"
                                    isPc -> "Save"
                                    file.queued -> "Queued"
                                    else -> "Send"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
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
