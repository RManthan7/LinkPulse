package com.linkpulse.app.data

import android.content.Context
import android.os.Environment
import androidx.lifecycle.LifecycleOwner
import com.linkpulse.app.core.DiscoveryManager
import com.linkpulse.app.core.FileBrowser
import com.linkpulse.app.core.PairingClient
import com.linkpulse.app.core.TransferEngine
import com.linkpulse.app.core.TransferServer
import com.linkpulse.app.core.WebcamMicStreamer
import com.linkpulse.app.core.modules.AppMirrorModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class LinkPulseUiState(
    val pairedPc: PairedPc? = null,
    val discoveredPc: PairedPc? = null,
    val mode: ConnectionMode = ConnectionMode.WIFI,
    val selectedCategories: Set<FileCategory> = emptySet(),
    val files: List<FileEntry> = emptyList(),
    val currentPath: String = Environment.getExternalStorageDirectory().absolutePath,
    val hasAllFilesAccess: Boolean = false,
    val showHiddenFiles: Boolean = true,
    val queue: List<TransferTask> = emptyList(),
    val allPaused: Boolean = false,
    val webcamMicEnabled: Boolean = false,
    val webcamLens: String = "rear",
    val webcamResolution: String = "720p",
    val webcamStatus: String = "Standby",
    val allowAppMirror: Boolean = true,
    val flashEnabled: Boolean = false,
    val pairingStatusMessage: String? = null,
) {
    val liveSpeedLabel: String
        get() {
            if (allPaused) return "Paused"
            val sum = queue.filter { it.state == TransferState.RUNNING }.sumOf { it.speedMbps }
            return String.format(java.util.Locale.US, "%.1f MB/s", sum)
        }
}

class LinkPulseRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("linkpulse_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transferEngine = TransferEngine()
    private val webcamStreamer = WebcamMicStreamer(context, scope)
    private val mirrorModule = AppMirrorModule()
    private var lastLifecycleOwner: LifecycleOwner? = null

    private val _uiState = MutableStateFlow(
        LinkPulseUiState(
            pairedPc = loadPersistedPc(),
            hasAllFilesAccess = FileBrowser.hasAllFilesAccess()
        )
    )
    val uiState: StateFlow<LinkPulseUiState> = _uiState.asStateFlow()

    private val discovery = DiscoveryManager(context, scope) { discovered ->
        _uiState.update { st ->
            val updatedPaired = if (st.pairedPc != null && st.pairedPc.name == discovered.name) {
                st.pairedPc.copy(host = discovered.host, httpPort = discovered.httpPort, online = true)
            } else {
                st.pairedPc
            }
            st.copy(pairedPc = updatedPaired, discoveredPc = discovered)
        }
    }

    private val server = TransferServer(context, scope) { enabled, lens, res, mic ->
        if (enabled) {
            _uiState.update { it.copy(webcamMicEnabled = true, webcamLens = lens, webcamResolution = res) }
            val pc = _uiState.value.pairedPc
            if (pc != null) {
                webcamStreamer.start(pc, lens, res, mic, lastLifecycleOwner) { msg ->
                    _uiState.update { it.copy(webcamStatus = msg) }
                }
            }
        } else {
            webcamStreamer.stop()
            _uiState.update { it.copy(webcamMicEnabled = false, webcamStatus = "Stopped") }
        }
    }

    init {
        discovery.start()
        server.start()
        refreshFiles()
    }

    fun attachLifecycleOwner(owner: LifecycleOwner) {
        lastLifecycleOwner = owner
    }

    fun refreshStoragePermissionAndFiles(category: FileCategory? = null) {
        val granted = FileBrowser.hasAllFilesAccess()
        _uiState.update { it.copy(hasAllFilesAccess = granted) }
        refreshFiles(category)
    }

    fun refreshFiles(category: FileCategory? = null) {
        scope.launch {
            val st = _uiState.value
            val entries = if (category != null) {
                FileBrowser.scanByCategory(category, st.showHiddenFiles)
            } else {
                FileBrowser.listDirectory(File(st.currentPath), st.showHiddenFiles)
            }
            _uiState.update { it.copy(files = entries, hasAllFilesAccess = FileBrowser.hasAllFilesAccess()) }
        }
    }

    fun navigateToDirectory(path: String) {
        _uiState.update { it.copy(currentPath = path) }
        refreshFiles()
    }

    fun selectMode(mode: ConnectionMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun toggleQuickSendCategory(category: FileCategory) {
        _uiState.update { st ->
            val next = st.selectedCategories.toMutableSet()
            if (!next.add(category)) next.remove(category)
            st.copy(selectedCategories = next)
        }
    }

    fun queueSelectedCategories() {
        val st = _uiState.value
        val pc = st.pairedPc ?: run {
            _uiState.update { it.copy(pairingStatusMessage = "Pair a Windows PC first") }
            return
        }
        val picks = st.selectedCategories
        if (picks.isEmpty()) return
        scope.launch {
            val filesToSend = picks.flatMap { cat -> FileBrowser.scanByCategory(cat, st.showHiddenFiles, 25) }
            filesToSend.forEach { uploadFileEntry(pc, it) }
            _uiState.update { it.copy(selectedCategories = emptySet()) }
        }
    }

    fun queueSingleFile(entry: FileEntry) {
        if (entry.isDir) {
            navigateToDirectory(entry.absolutePath)
            return
        }
        val pc = _uiState.value.pairedPc ?: run {
            _uiState.update { it.copy(pairingStatusMessage = "Pair a Windows PC first") }
            return
        }
        uploadFileEntry(pc, entry)
    }

    private fun uploadFileEntry(pc: PairedPc, entry: FileEntry) {
        val txId = "ul-${System.currentTimeMillis()}-${entry.name.hashCode()}"
        val task = TransferTask(
            id = txId,
            name = entry.name,
            sourcePath = entry.absolutePath,
            totalBytes = entry.sizeBytes,
            transferredBytes = 0L,
            speedMbps = 0.0,
            state = if (_uiState.value.allPaused) TransferState.PAUSED else TransferState.RUNNING
        )
        _uiState.update { st ->
            st.copy(
                files = st.files.map { if (it.id == entry.id) it.copy(queued = true) else it },
                queue = listOf(task) + st.queue
            )
        }
        if (_uiState.value.allPaused) return

        scope.launch {
            val res = transferEngine.uploadFile(
                pc = pc,
                file = File(entry.absolutePath),
                transferId = txId,
                onProgress = { sent, total, speed ->
                    _uiState.update { st ->
                        st.copy(
                            queue = st.queue.map { q ->
                                if (q.id == txId) q.copy(
                                    transferredBytes = sent,
                                    totalBytes = total,
                                    speedMbps = speed,
                                    state = TransferState.RUNNING
                                ) else q
                            }
                        )
                    }
                }
            )
            res.onSuccess { sent ->
                _uiState.update { st ->
                    val paused = transferEngine.isPaused()
                    st.copy(
                        queue = st.queue.map { q ->
                            if (q.id == txId) q.copy(
                                transferredBytes = sent,
                                speedMbps = 0.0,
                                state = if (paused) TransferState.PAUSED else TransferState.COMPLETED
                            ) else q
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(
                        queue = st.queue.map { q ->
                            if (q.id == txId) q.copy(
                                speedMbps = 0.0,
                                state = TransferState.FAILED,
                                error = err.message
                            ) else q
                        }
                    )
                }
            }
        }
    }

    fun setShowHiddenFiles(show: Boolean) {
        _uiState.update { it.copy(showHiddenFiles = show) }
        refreshFiles()
    }

    fun togglePauseAll() {
        _uiState.update { st ->
            val nextPaused = !st.allPaused
            transferEngine.setPaused(nextPaused)
            st.copy(
                allPaused = nextPaused,
                queue = st.queue.map { task ->
                    if (task.state == TransferState.COMPLETED || task.state == TransferState.FAILED) task
                    else if (nextPaused) task.copy(state = TransferState.PAUSED, speedMbps = 0.0)
                    else task.copy(state = TransferState.RUNNING)
                }
            )
        }
    }

    fun togglePauseTask(id: String) {
        _uiState.update { st ->
            st.copy(
                queue = st.queue.map { task ->
                    if (task.id != id || task.state == TransferState.COMPLETED) task
                    else if (task.state == TransferState.PAUSED) task.copy(state = TransferState.RUNNING)
                    else task.copy(state = TransferState.PAUSED, speedMbps = 0.0)
                }
            )
        }
    }

    fun clearCompleted() {
        _uiState.update { st ->
            st.copy(queue = st.queue.filter { it.state != TransferState.COMPLETED })
        }
    }

    fun setWebcamConfig(lens: String, resolution: String) {
        _uiState.update { it.copy(webcamLens = lens, webcamResolution = resolution) }
        if (_uiState.value.webcamMicEnabled) {
            toggleWebcamMic(true)
        }
    }

    fun toggleWebcamMic(enabled: Boolean) {
        val st = _uiState.value
        val pc = st.pairedPc
        if (enabled && pc != null) {
            _uiState.update { it.copy(webcamMicEnabled = true, webcamStatus = "Connecting to ${pc.host}:${pc.webcamPort}...") }
            webcamStreamer.start(pc, st.webcamLens, st.webcamResolution, true, lastLifecycleOwner) { msg ->
                _uiState.update { it.copy(webcamStatus = msg) }
            }
        } else {
            webcamStreamer.stop()
            _uiState.update {
                it.copy(
                    webcamMicEnabled = false,
                    webcamStatus = if (pc == null) "Pair a Windows PC first" else "Standby"
                )
            }
        }
    }

    fun toggleAppMirror(enabled: Boolean) {
        mirrorModule.setEnabled(enabled)
        _uiState.update { it.copy(allowAppMirror = enabled) }
    }

    fun toggleFlash(enabled: Boolean) {
        _uiState.update { it.copy(flashEnabled = enabled) }
    }

    fun pairWithManualPin(hostOverride: String, rawPin: String) {
        val targetHost = hostOverride.trim().ifEmpty { _uiState.value.discoveredPc?.host.orEmpty() }
        val pin = rawPin.trim()
        if (targetHost.isEmpty()) {
            _uiState.update { it.copy(pairingStatusMessage = "Enter PC IP address or scan QR code") }
            return
        }
        if (pin.replace("-", "").length != 6) {
            _uiState.update { it.copy(pairingStatusMessage = "Enter a valid 6-digit PIN") }
            return
        }
        _uiState.update { it.copy(pairingStatusMessage = "Connecting to $targetHost:47778...") }
        scope.launch {
            val res = PairingClient.pairWithPin(context, targetHost, LinkPulseProtocol.TRANSFER_HTTP_PORT, pin)
            res.onSuccess { pc ->
                persistPc(pc)
                _uiState.update { it.copy(pairedPc = pc, pairingStatusMessage = "Paired with ${pc.name}!") }
            }.onFailure { err ->
                _uiState.update { it.copy(pairingStatusMessage = "Pairing failed: ${err.message}") }
            }
        }
    }

    fun pairFromQr(rawJson: String) {
        val payload = PairingClient.parseQrPayload(rawJson) ?: return
        _uiState.update { it.copy(pairingStatusMessage = "Pairing with ${payload.name}...") }
        scope.launch {
            val res = PairingClient.pairWithPin(context, payload.host, payload.port, payload.pin)
            res.onSuccess { pc ->
                val full = pc.copy(webcamPort = payload.webcamPort, usbPort = payload.usbPort)
                persistPc(full)
                _uiState.update { it.copy(pairedPc = full, pairingStatusMessage = "Paired with ${full.name} via QR!") }
            }.onFailure { err ->
                _uiState.update { it.copy(pairingStatusMessage = "QR pairing failed: ${err.message}") }
            }
        }
    }

    fun useUsbFallback() {
        val pc = PairedPc(
            name = _uiState.value.discoveredPc?.name ?: "USB PC",
            host = "127.0.0.1",
            httpPort = LinkPulseProtocol.ADB_REVERSE_PORT,
            webcamPort = LinkPulseProtocol.WEBCAM_TCP_PORT,
            paired = true,
            online = true
        )
        persistPc(pc)
        _uiState.update {
            it.copy(
                mode = ConnectionMode.USB,
                pairedPc = pc,
                pairingStatusMessage = "USB ADB bridge active (127.0.0.1:${LinkPulseProtocol.ADB_REVERSE_PORT})"
            )
        }
    }

    fun unpairPc() {
        webcamStreamer.stop()
        prefs.edit().clear().apply()
        _uiState.update {
            it.copy(
                pairedPc = null,
                webcamMicEnabled = false,
                webcamStatus = "Standby",
                pairingStatusMessage = "Unpaired"
            )
        }
    }

    private fun persistPc(pc: PairedPc) {
        prefs.edit()
            .putString("name", pc.name)
            .putString("host", pc.host)
            .putInt("httpPort", pc.httpPort)
            .putInt("usbPort", pc.usbPort)
            .putInt("webcamPort", pc.webcamPort)
            .putString("token", pc.sessionToken)
            .apply()
    }

    private fun loadPersistedPc(): PairedPc? {
        val host = prefs.getString("host", null) ?: return null
        val name = prefs.getString("name", "LinkPulse PC") ?: "LinkPulse PC"
        return PairedPc(
            name = name,
            host = host,
            httpPort = prefs.getInt("httpPort", LinkPulseProtocol.TRANSFER_HTTP_PORT),
            usbPort = prefs.getInt("usbPort", LinkPulseProtocol.ADB_REVERSE_PORT),
            webcamPort = prefs.getInt("webcamPort", LinkPulseProtocol.WEBCAM_TCP_PORT),
            sessionToken = prefs.getString("token", null),
            paired = true,
            online = false
        )
    }

    fun shutdown() {
        webcamStreamer.stop()
        discovery.stop()
        server.stop()
    }
}
