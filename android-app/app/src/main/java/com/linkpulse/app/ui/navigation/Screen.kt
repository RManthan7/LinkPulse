package com.linkpulse.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.ui.graphics.vector.ImageVector

enum class CompanionTab(val label: String, val icon: ImageVector) {
    HUB("Hub", Icons.Outlined.Hub),
    FILES("Files", Icons.Outlined.FolderOpen),
    QUEUE("Queue", Icons.Outlined.Bolt),
    REMOTE("Remote", Icons.Outlined.SettingsRemote),
    QR("QR", Icons.Outlined.QrCodeScanner),
}
