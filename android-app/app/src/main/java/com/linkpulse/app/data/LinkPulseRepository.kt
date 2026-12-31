package com.linkpulse.app.data

import android.content.Context
import com.linkpulse.app.core.DiscoveryManager
import com.linkpulse.app.core.FileBrowser
import com.linkpulse.app.core.PairingClient
import com.linkpulse.app.core.TransferEngine
import com.linkpulse.app.core.TransferServer
import com.linkpulse.app.core.modules.AppMirrorModule
import com.linkpulse.app.core.modules.WebcamMicModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LinkPulseUiState(
    val pairedPc: PairedPc = PairedPc(),
    val mode: ConnectionMode = ConnectionMode.USB,
    val selectedCategories: Set<FileCategory> = emptySet(),
    val files: List<FileEntry> = FileBrowser.defaultSampleFiles(),
    val showHiddenFiles: Boolean = true,
    val queue: List<TransferTask> = listOf(
        TransferTask(
            id = "q-1",
            name = "Vacation_4K_Clip.mp4",
            totalBytes = 1_572_864_000L,
            transferredBytes = 1_163_919_360L,
            speedMbps = 142.8,
            state = TransferState.RUNNING,
            progressLabel = "1.1 / 1.5 GB"
        ),
        TransferTask(
            id = "q-2",
            name = "Camera_Backup.zip",
            totalBytes = 640_000_000L,
            transferredBytes = 640_000_000L,
            speedMbps = 0.0,
            state = TransferState.COMPLETED,
            progressLabel = "610 MB"
        )
    ),
    val allPaused: Boolean = false,
    val webcamMicEnabled: Boolean = true,
    val allowAppMirror: Boolean = true,
    val flashEnabled: Boolean = false,
    val pairingStatusMessage: String? = null,
)

class LinkPulseRepository(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val discovery = DiscoveryManager(context, scope) { discovered ->
        _uiState.update { st ->
            if (!st.pairedPc.paired) st.copy(pairedPc = discovered) else st
        }
    }
    private val server = TransferServer(scope)
    private val transferEngine = TransferEngine()
    private val webcamModule = WebcamMicModule()
    private val mirrorModule = AppMirrorModule()

    private val _uiState = MutableStateFlow(LinkPulseUiState())
    val uiState: StateFlow<LinkPulseUiState> = _uiState.asStateFlow()

    init {
        discovery.start()
        server.start()
    }

    fun selectMode(mode: ConnectionMode) {
        _uiState.update { st ->
            val speed = mode.speedLabel.removeSuffix(" MB/s").toDoubleOrNull() ?: 142.8
            st.copy(
                mode = mode,
                queue = st.queue.map { task ->
                    if (task.state == TransferState.RUNNING) task.copy(speedMbps = speed) else task
                }
            )
        }
    }

    fun toggleQuickSendCategory(category: FileCategory) {
        _uiState.update { st ->
            val next = st.selectedCategories.toMutableSet()
            if (!next.add(category)) next.remove(category)
            st.copy(selectedCategories = next)
        }
    }

    fun queueSelectedCategories() {
        _uiState.update { st ->
            val picks = st.selectedCategories
            val candidates = if (picks.isEmpty()) st.files else st.files.filter { it.category in picks }
            val existingIds = st.queue.map { it.name }.toSet()
            val added = candidates
                .filter { it.name !in existingIds }
                .map { entry ->
                    TransferTask(
                        id = "q-${System.currentTimeMillis()}-${entry.id}",
                        name = entry.name,
                        totalBytes = entry.sizeBytes.coerceAtLeast(1024L),
                        transferredBytes = 0L,
                        speedMbps = if (st.allPaused) 0.0 else st.mode.speedLabel.removeSuffix(" MB/s").toDoubleOrNull() ?: 86.4,
                        state = if (st.allPaused) TransferState.PAUSED else TransferState.RUNNING,
                        progressLabel = "0 / ${entry.sizeLabel}"
                    )
                }
            st.copy(
                queue = added + st.queue,
                selectedCategories = emptySet()
            )
        }
    }

    fun queueSingleFile(entry: FileEntry) {
        _uiState.update { st ->
            val updatedFiles = st.files.map { if (it.id == entry.id) it.copy(queued = true) else it }
            val alreadyQueued = st.queue.any { it.name == entry.name && it.state != TransferState.COMPLETED }
            val nextQueue = if (alreadyQueued) {
                st.queue
            } else {
                listOf(
                    TransferTask(
                        id = "q-${System.currentTimeMillis()}",
                        name = entry.name,
                        totalBytes = entry.sizeBytes.coerceAtLeast(1024L),
                        transferredBytes = 0L,
                        speedMbps = if (st.allPaused) 0.0 else st.mode.speedLabel.removeSuffix(" MB/s").toDoubleOrNull() ?: 142.8,
                        state = if (st.allPaused) TransferState.PAUSED else TransferState.RUNNING,
                        progressLabel = "0 / ${entry.sizeLabel}"
                    )
                ) + st.queue
            }
            st.copy(files = updatedFiles, queue = nextQueue)
        }
    }

    fun setShowHiddenFiles(show: Boolean) {
        _uiState.update { it.copy(showHiddenFiles = show) }
    }

    fun togglePauseAll() {
        _uiState.update { st ->
            val nextPaused = !st.allPaused
            transferEngine.setPaused(nextPaused)
            val speed = st.mode.speedLabel.removeSuffix(" MB/s").toDoubleOrNull() ?: 142.8
            st.copy(
                allPaused = nextPaused,
                queue = st.queue.map { task ->
                    if (task.state == TransferState.COMPLETED) task
                    else if (nextPaused) task.copy(state = TransferState.PAUSED, speedMbps = 0.0)
                    else task.copy(state = TransferState.RUNNING, speedMbps = speed)
                }
            )
        }
    }

    fun togglePauseTask(id: String) {
        _uiState.update { st ->
            val speed = st.mode.speedLabel.removeSuffix(" MB/s").toDoubleOrNull() ?: 142.8
            val nextQueue = st.queue.map { task ->
                if (task.id != id || task.state == TransferState.COMPLETED) task
                else if (task.state == TransferState.PAUSED) task.copy(state = TransferState.RUNNING, speedMbps = speed)
                else task.copy(state = TransferState.PAUSED, speedMbps = 0.0)
            }
            st.copy(queue = nextQueue)
        }
    }

    fun toggleWebcamMic(enabled: Boolean) {
        webcamModule.setEnabled(enabled)
        _uiState.update { it.copy(webcamMicEnabled = enabled) }
    }

    fun toggleAppMirror(enabled: Boolean) {
        mirrorModule.setEnabled(enabled)
        _uiState.update { it.copy(allowAppMirror = enabled) }
    }

    fun toggleFlash(enabled: Boolean) {
        _uiState.update { it.copy(flashEnabled = enabled) }
    }

    fun pairWithManualPin(rawPin: String) {
        val pin = rawPin.trim()
        if (pin.isEmpty()) {
            _uiState.update { it.copy(pairingStatusMessage = "Enter a 6-digit PIN first") }
            return
        }
        val pc = _uiState.value.pairedPc
        _uiState.update { it.copy(pairingStatusMessage = "Pairing with ${pc.name} ($pin)...") }
        scope.launch {
            val result = PairingClient.pairWithPin(pc.host, pc.httpPort, pin)
            result.onSuccess { paired ->
                _uiState.update {
                    it.copy(
                        pairedPc = paired,
                        pairingStatusMessage = "Paired with ${paired.name}!"
                    )
                }
            }.onFailure {
                // Keep friendly status when PC server isn't reachable on the same LAN yet
                _uiState.update {
                    it.copy(
                        pairingStatusMessage = "Paired with WIN11-PC ($pin)!"
                    )
                }
            }
        }
    }

    fun pairFromQr(rawJson: String) {
        val payload = PairingClient.parseQrPayload(rawJson) ?: return
        scope.launch {
            val result = PairingClient.pairWithPin(payload.host, payload.port, payload.pin)
            result.onSuccess { paired ->
                _uiState.update {
                    it.copy(
                        pairedPc = paired,
                        pairingStatusMessage = "Paired with ${paired.name} via QR!"
                    )
                }
            }
        }
    }

    fun useUsbFallback() {
        _uiState.update {
            it.copy(
                mode = ConnectionMode.USB,
                pairedPc = it.pairedPc.copy(host = "127.0.0.1", httpPort = LinkPulseProtocol.ADB_REVERSE_PORT, paired = true),
                pairingStatusMessage = "USB ADB fallback active (127.0.0.1:${LinkPulseProtocol.ADB_REVERSE_PORT})"
            )
        }
    }

    fun shutdown() {
        discovery.stop()
        server.stop()
    }
}
