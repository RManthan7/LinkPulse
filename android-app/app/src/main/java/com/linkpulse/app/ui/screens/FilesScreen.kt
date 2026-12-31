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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.FileEntry
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.ui.components.LinkPulseSwitch

@Composable
fun FilesScreen(
    state: LinkPulseUiState,
    onToggleShowHidden: (Boolean) -> Unit,
    onSendFile: (FileEntry) -> Unit,
) {
    var selectedCategory by remember { mutableStateOf<FileCategory?>(null) }

    val visibleFiles = state.files.filter { file ->
        val hiddenAllowed = state.showHiddenFiles || !file.isHidden
        val catAllowed = selectedCategory == null || file.category == selectedCategory
        hiddenAllowed && catAllowed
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
            Column {
                Text(
                    "Phone Files",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnSurface
                )
                Text(
                    "Browse & share to ${state.pairedPc.name}",
                    fontSize = 12.sp,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show .files", fontSize = 12.sp, color = LinkPulseColors.OnSurface)
                Spacer(modifier = Modifier.width(8.dp))
                LinkPulseSwitch(
                    checked = state.showHiddenFiles,
                    onCheckedChange = {
                        onToggleShowHidden(it)
                        if (!it && selectedCategory == FileCategory.HIDDEN) selectedCategory = null
                    },
                    compact = true
                )
            }
        }

        // Category chips
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val allActive = selectedCategory == null
            FilterPill("All", allActive) { selectedCategory = null }
            FileCategory.entries
                .filter { state.showHiddenFiles || it != FileCategory.HIDDEN }
                .forEach { cat ->
                    FilterPill(cat.label, selectedCategory == cat) { selectedCategory = cat }
                }
        }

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
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = if (file.isHidden) FontFamily.Monospace else FontFamily.SansSerif,
                            color = LinkPulseColors.OnSurface
                        )
                        Text(
                            text = "${file.displayPath} • ${file.sizeLabel}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LinkPulseColors.OnSurfaceVariant
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.SurfaceContainerHigh)
                            .clickable { onSendFile(file) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (file.queued) "Queued" else "Send",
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
