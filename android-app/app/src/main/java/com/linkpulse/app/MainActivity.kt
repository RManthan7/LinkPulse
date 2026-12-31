package com.linkpulse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.theme.LinkPulseTheme
import com.linkpulse.app.ui.components.BottomNavBar
import com.linkpulse.app.ui.components.TopHeader
import com.linkpulse.app.ui.navigation.CompanionTab
import com.linkpulse.app.ui.screens.FilesScreen
import com.linkpulse.app.ui.screens.HubScreen
import com.linkpulse.app.ui.screens.QueueScreen
import com.linkpulse.app.ui.screens.ScanQrScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as LinkPulseApp).repository

        setContent {
            LinkPulseTheme {
                val state by repo.uiState.collectAsState()
                var activeTab by remember { mutableStateOf(CompanionTab.HUB) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LinkPulseColors.Surface)
                        .safeDrawingPadding()
                ) {
                    TopHeader(
                        pcName = state.pairedPc.name,
                        speedLabel = if (state.allPaused) "Paused" else state.mode.speedLabel,
                        onScanQrClick = { activeTab = CompanionTab.QR }
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        when (activeTab) {
                            CompanionTab.HUB -> HubScreen(
                                state = state,
                                onSelectMode = repo::selectMode,
                                onToggleCategory = repo::toggleQuickSendCategory,
                                onSendSelected = {
                                    repo.queueSelectedCategories()
                                    activeTab = CompanionTab.QUEUE
                                },
                                onToggleWebcam = repo::toggleWebcamMic,
                                onToggleMirror = repo::toggleAppMirror
                            )

                            CompanionTab.FILES -> FilesScreen(
                                state = state,
                                onToggleShowHidden = repo::setShowHiddenFiles,
                                onSendFile = repo::queueSingleFile
                            )

                            CompanionTab.QUEUE -> QueueScreen(
                                state = state,
                                onTogglePauseAll = repo::togglePauseAll,
                                onTogglePauseTask = repo::togglePauseTask
                            )

                            CompanionTab.QR -> ScanQrScreen(
                                state = state,
                                onBackToHub = { activeTab = CompanionTab.HUB },
                                onToggleFlash = repo::toggleFlash,
                                onManualPair = repo::pairWithManualPin,
                                onQrDetected = { raw ->
                                    repo.pairFromQr(raw)
                                    activeTab = CompanionTab.HUB
                                },
                                onUsbFallback = repo::useUsbFallback
                            )
                        }
                    }

                    BottomNavBar(
                        activeTab = activeTab,
                        onSelect = { activeTab = it }
                    )
                }
            }
        }
    }
}
