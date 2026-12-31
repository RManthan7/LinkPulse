package com.linkpulse.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapHoriz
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
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.data.TransferState
import com.linkpulse.app.theme.LinkPulseColors
import java.util.Locale

@Composable
fun QueueScreen(
    state: LinkPulseUiState,
    onTogglePauseAll: () -> Unit,
    onTogglePauseTask: (String) -> Unit,
    onClearCompleted: () -> Unit,
) {
    val hasCompleted = state.queue.any { it.state == TransferState.COMPLETED }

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
                    "Transfer Queue",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LinkPulseColors.OnSurface
                )
                Text(
                    "Live chunked HTTP/TCP transfers",
                    fontSize = 12.sp,
                    color = LinkPulseColors.OnSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasCompleted) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.SurfaceContainerLow)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClick = onClearCompleted)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Clear", fontSize = 12.sp, color = LinkPulseColors.OnSurfaceVariant)
                    }
                }
                if (state.queue.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.SurfaceContainerHigh)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClick = onTogglePauseAll)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (state.allPaused) "Resume All" else "Pause All",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = LinkPulseColors.OnSurface
                        )
                    }
                }
            }
        }

        if (state.queue.isEmpty()) {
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
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = null,
                        tint = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        "Transfer queue is empty",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = LinkPulseColors.OnSurface
                    )
                    Text(
                        "Send real files from Hub or Files tab to view live MB/s progress",
                        fontSize = 12.sp,
                        color = LinkPulseColors.OnSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.queue, key = { it.id }) { task ->
                    val isDone = task.state == TransferState.COMPLETED
                    val isPaused = task.state == TransferState.PAUSED
                    val isFailed = task.state == TransferState.FAILED
                    val statusColor = when {
                        isDone -> LinkPulseColors.StatusConnected
                        isPaused || isFailed -> LinkPulseColors.StatusWarning
                        else -> LinkPulseColors.Primary
                    }
                    val statusText = when {
                        isDone -> "Done"
                        isFailed -> "Failed"
                        isPaused -> "Paused • ${task.percent}%"
                        else -> "${task.percent}% • ${String.format(Locale.US, "%.1f", task.speedMbps)} MB/s"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LinkPulseColors.SurfaceContainerLow)
                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = task.name,
                                fontSize = 13.sp,
                                color = LinkPulseColors.OnSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = statusText,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = statusColor
                                )
                                if (!isDone) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(LinkPulseColors.SurfaceContainerHigh)
                                            .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(6.dp))
                                            .clickable { onTogglePauseTask(task.id) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                            contentDescription = if (isPaused) "Resume" else "Pause",
                                            tint = LinkPulseColors.OnSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (!isDone) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(LinkPulseColors.SurfaceContainerHighest)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(task.progressFraction)
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                            }
                        }
                        task.error?.let { err ->
                            Text(
                                text = err,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = LinkPulseColors.StatusWarning
                            )
                        }
                    }
                }
            }
        }
    }
}
