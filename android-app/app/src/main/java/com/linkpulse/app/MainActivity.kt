package com.linkpulse.app

import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.linkpulse.app.data.FilesSource
import com.linkpulse.app.theme.LinkPulseColors
import com.linkpulse.app.theme.LinkPulseTheme
import com.linkpulse.app.ui.components.BottomNavBar
import com.linkpulse.app.ui.components.TopHeader
import com.linkpulse.app.ui.navigation.CompanionTab
import com.linkpulse.app.ui.screens.FilesScreen
import com.linkpulse.app.ui.screens.HubScreen
import com.linkpulse.app.ui.screens.QueueScreen
import com.linkpulse.app.ui.screens.RemoteScreen
import com.linkpulse.app.ui.screens.ScanQrScreen
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as LinkPulseApp).repository
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath

        setContent {
            LinkPulseTheme {
                val state by repo.uiState.collectAsState()
                var activeTab by remember { mutableStateOf(CompanionTab.HUB) }
                var lastBackPressMs by remember { mutableLongStateOf(0L) }

                BackHandler {
                    when {
                        activeTab == CompanionTab.FILES && state.filesSource == FilesSource.PC && !state.pcParentPath.isNullOrBlank() -> {
                            repo.navigateToDirectory(state.pcParentPath!!)
                        }
                        activeTab == CompanionTab.FILES && state.filesSource == FilesSource.PHONE && state.activeCategory != null -> {
                            repo.refreshFiles(null)
                        }
                        activeTab == CompanionTab.FILES && state.filesSource == FilesSource.PHONE && state.currentPath != storageRoot -> {
                            val parent = File(state.currentPath).parentFile?.absolutePath
                            if (parent != null && parent.length >= storageRoot.length) {
                                repo.navigateToDirectory(parent)
                            } else {
                                activeTab = CompanionTab.HUB
                            }
                        }
                        activeTab != CompanionTab.HUB -> {
                            activeTab = CompanionTab.HUB
                        }
                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBackPressMs < 2000L) {
                                finish()
                            } else {
                                lastBackPressMs = now
                                Toast.makeText(this@MainActivity, "Press back again to exit", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LinkPulseColors.Surface)
                        .safeDrawingPadding()
                        .imePadding()
                ) {
                    TopHeader(
                        pairedPc = state.pairedPc,
                        modeLabel = state.mode.label,
                        activeHost = state.activePcHost,
                        speedLabel = state.liveSpeedLabel,
                        onScanQrClick = { activeTab = CompanionTab.QR }
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                (fadeIn(tween(160)) + slideInHorizontally(tween(160)) { it / 24 }) togetherWith
                                    (fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { -it / 24 })
                            },
                            label = "tabTransition"
                        ) { tab ->
                            when (tab) {
                                CompanionTab.HUB -> HubScreen(
                                    state = state,
                                    onSelectMode = repo::selectMode,
                                    onOpenCategory = { cat ->
                                        repo.openCategoryInFiles(cat)
                                        activeTab = CompanionTab.FILES
                                    },
                                    onToggleWebcam = repo::toggleWebcamMic,
                                    onSetWebcamConfig = repo::setWebcamConfig,
                                    onToggleMirror = repo::toggleAppMirror,
                                    onGoScanQr = { activeTab = CompanionTab.QR },
                                    onUnpairPc = repo::unpairPc,
                                    onSaveAiSettings = repo::saveAiSettings,
                                    onAskAi = repo::askLinkPulseAi
                                )

                                CompanionTab.FILES -> FilesScreen(
                                    state = state,
                                    onSetSource = repo::setFilesSource,
                                    onToggleShowHidden = repo::setShowHiddenFiles,
                                    onSelectCategory = repo::refreshFiles,
                                    onNavigate = repo::navigateToDirectory,
                                    onRefresh = { repo.refreshStoragePermissionAndFiles() },
                                    onToggleSelectFile = repo::toggleSelectFile,
                                    onSendSelected = {
                                        repo.sendSelectedFiles()
                                        activeTab = CompanionTab.QUEUE
                                    },
                                    onSendFile = { entry ->
                                        if (state.filesSource == FilesSource.PC) repo.downloadPcFile(entry)
                                        else repo.queueSingleFile(entry)
                                    },
                                    onGoRepair = { activeTab = CompanionTab.QR }
                                )

                                CompanionTab.QUEUE -> QueueScreen(
                                    state = state,
                                    onTogglePauseAll = repo::togglePauseAll,
                                    onTogglePauseTask = repo::togglePauseTask,
                                    onClearCompleted = repo::clearCompleted,
                                    onCancelAll = repo::cancelAllAndClear
                                )

                                CompanionTab.REMOTE -> RemoteScreen(
                                    state = state,
                                    onMoveDelta = { dx, dy -> repo.remoteClient.addMove(dx, dy) },
                                    onScrollDelta = { dx, dy -> repo.remoteClient.addScroll(dx, dy) },
                                    onBinaryClick = { btn -> repo.remoteClient.sendClick(btn) },
                                    onBinaryMouseDown = { btn -> repo.remoteClient.sendMouseDown(btn) },
                                    onBinaryMouseUp = { btn -> repo.remoteClient.sendMouseUp(btn) },
                                    onRemoteAction = repo::sendRemoteCommand,
                                    onSensitivityChange = repo::setTrackpadSensitivity,
                                    onPushClipboard = repo::pushClipboardToPc,
                                    onPullClipboard = repo::pullClipboardFromPc,
                                    onGoScanQr = { activeTab = CompanionTab.QR }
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
                    }

                    BottomNavBar(
                        activeTab = activeTab,
                        onSelect = { activeTab = it }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as LinkPulseApp).repository.refreshStoragePermissionAndFiles()
    }
}
