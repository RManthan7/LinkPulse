package com.linkpulse.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkpulse.app.R
import com.linkpulse.app.data.PairedPc
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.ui.navigation.CompanionTab

@Composable
fun TopHeader(
    pairedPc: PairedPc?,
    modeLabel: String = "",
    activeHost: String = "",
    speedLabel: String,
    onScanQrClick: () -> Unit,
) {
    val routeSuffix = when {
        modeLabel.isBlank() -> ""
        activeHost.isNotBlank() -> " • $modeLabel ($activeHost)"
        else -> " • $modeLabel"
    }
    val statusText = when {
        pairedPc == null -> "Not paired"
        else -> "${pairedPc.name}$routeSuffix"
    }
    val statusColor = when {
        pairedPc == null -> LinkPulseColors.StatusWarning
        pairedPc.online -> LinkPulseColors.StatusConnected
        else -> LinkPulseColors.OnSurfaceVariant
    }

    Column(modifier = Modifier.fillMaxWidth().background(LinkPulseColors.Surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_linkpulse_logo),
                        contentDescription = "LinkPulse",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LinkPulse",
                        color = LinkPulseColors.OnSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        color = statusColor,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                modifier = Modifier.wrapContentWidth(unbounded = false),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .wrapContentWidth(unbounded = false)
                        .clip(CircleShape)
                        .background(LinkPulseColors.SurfaceContainerHigh)
                        .border(1.dp, LinkPulseColors.OutlineVariant, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = speedLabel,
                        color = if (speedLabel == "Paused") LinkPulseColors.StatusWarning else LinkPulseColors.Primary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        softWrap = false,
                        maxLines = 1,
                        modifier = Modifier.wrapContentWidth(unbounded = false)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(LinkPulseColors.SurfaceContainerLow)
                        .border(1.dp, LinkPulseColors.OutlineVariant, CircleShape)
                        .clickable(onClick = onScanQrClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.QrCodeScanner,
                        contentDescription = "Scan QR",
                        tint = LinkPulseColors.Primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = LinkPulseColors.OutlineVariant, thickness = 1.dp)
    }
}

@Composable
fun BottomNavBar(
    activeTab: CompanionTab,
    onSelect: (CompanionTab) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().background(LinkPulseColors.SurfaceContainerLowest)) {
        HorizontalDivider(color = LinkPulseColors.OutlineVariant, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            CompanionTab.entries.forEach { tab ->
                val active = tab == activeTab
                val tint = if (active) LinkPulseColors.Primary else LinkPulseColors.OnSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(tab) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun LinkPulseSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    compact: Boolean = false,
) {
    val width = if (compact) 36.dp else 44.dp
    val height = if (compact) 20.dp else 24.dp
    val thumb = if (compact) 14.dp else 16.dp
    val trackColor = if (checked) LinkPulseColors.Primary else LinkPulseColors.SurfaceContainerHigh
    val borderColor = if (checked) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant
    val thumbColor = if (checked) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, borderColor, CircleShape)
            .clickable { onCheckedChange(!checked) }
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(thumb)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}
