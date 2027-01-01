package com.linkpulse.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Environment
import com.linkpulse.app.core.DiscoveryManager
import com.linkpulse.app.core.FileBrowser
import com.linkpulse.app.core.PairingClient
import com.linkpulse.app.core.RemoteStreamClient
import com.linkpulse.app.core.TransferEngine
import com.linkpulse.app.core.TransferServer
import com.linkpulse.app.core.WebcamForegroundService
import com.linkpulse.app.core.modules.AppMirrorModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

enum class FilesSource {
    PHONE,
    PC,
}

data class LinkPulseUiState(
    val pairedPc: PairedPc? = null,
    val discoveredPc: PairedPc? = null,
    val mode: ConnectionMode = ConnectionMode.WIFI,
    val activePcHost: String = "",
    val filesSource: FilesSource = FilesSource.PHONE,
    val activeCategory: FileCategory? = null,
    val files: List<FileEntry> = emptyList(),
    val pcFiles: List<FileEntry> = emptyList(),
    val currentPath: String = Environment.getExternalStorageDirectory().absolutePath,
    val pcCurrentPath: String = "",
    val pcParentPath: String? = null,
    val pcFilesError: String? = null,
    val selectedFileIds: Set<String> = emptySet(),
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
    val remoteStatus: String = "Ready",
    val remoteLatencyMs: Long? = null,
    val remoteTransport: String = "UDP Wi-Fi",
    val trackpadSensitivity: Float = 1.4f,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    val aiLang: String = "en",
    val aiReply: String? = null,
    val aiLoading: Boolean = false,
    val diagnosticLogs: List<String> = emptyList(),
) {
    val liveSpeedLabel: String
        get() {
            if (allPaused) return "Paused"
            val sum = queue.filter { it.state == TransferState.RUNNING }.sumOf { it.speedMbps }
            return String.format(Locale.US, "%.1f MB/s", sum)
        }
}

class LinkPulseRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("linkpulse_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transferEngine = TransferEngine()
    private val mirrorModule = AppMirrorModule()

    private val initialPc = loadPersistedPc()
    private val initialMode = if (initialPc != null && initialPc.host == "127.0.0.1" && initialPc.lanHost.isNullOrBlank()) {
        ConnectionMode.USB
    } else {
        ConnectionMode.WIFI
    }

    private val _uiState = MutableStateFlow(
        LinkPulseUiState(
            pairedPc = initialPc,
            mode = initialMode,
            activePcHost = initialPc?.let { resolveActiveHost(it, initialMode, null) }.orEmpty(),
            hasAllFilesAccess = FileBrowser.hasAllFilesAccess(),
            trackpadSensitivity = prefs.getFloat("trackpad_sens", 1.4f).coerceIn(0.5f, 3.0f),
            geminiApiKey = prefs.getString("gemini_key", "").orEmpty(),
            geminiModel = prefs.getString("gemini_model", "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            aiLang = prefs.getString("ai_lang", "en") ?: "en",
        )
    )
    val uiState: StateFlow<LinkPulseUiState> = _uiState.asStateFlow()

    val remoteClient = RemoteStreamClient(scope) { latencyMs, transport ->
        _uiState.update { it.copy(remoteLatencyMs = latencyMs, remoteTransport = transport) }
    }

    private fun logError(msg: String) {
        _uiState.update { it.copy(diagnosticLogs = (listOf(msg) + it.diagnosticLogs).take(20)) }
    }

    private fun isLoopback(host: String?): Boolean =
        host.isNullOrBlank() || host == "127.0.0.1" || host == "localhost" || host == "::1"

    private fun detectBluetoothPanHost(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
        for (iface in ifaces) {
            val n = iface.name.lowercase(Locale.US)
            if (!iface.isUp || iface.isLoopback) continue
            if (n.contains("bt") || n.contains("bnep") || n.contains("pan")) {
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val prefix = ip.substringBeforeLast('.')
                        return@runCatching "$prefix.1"
                    }
                }
            }
        }
        null
    }.getOrNull()

    private fun bestLanHost(pc: PairedPc, discovered: PairedPc?): String? {
        pc.lanHost?.takeUnless { isLoopback(it) }?.let { return it }
        discovered?.host?.takeUnless { isLoopback(it) }?.let { return it }
        pc.host.takeUnless { isLoopback(it) }?.let { return it }
        return null
    }

    private fun resolveActiveHost(pc: PairedPc, mode: ConnectionMode, discovered: PairedPc?): String =
        when (mode) {
            ConnectionMode.USB -> "127.0.0.1"
            ConnectionMode.BLUETOOTH -> detectBluetoothPanHost() ?: bestLanHost(pc, discovered) ?: pc.host
            ConnectionMode.REMOTE -> pc.tunnelUrl?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: bestLanHost(pc, discovered) ?: pc.host
            ConnectionMode.WIFI, ConnectionMode.HOTSPOT -> bestLanHost(pc, discovered) ?: pc.host
        }

    private fun effectiveBaseUrl(pc: PairedPc, modeOverride: ConnectionMode? = null): String {
        val st = _uiState.value
        val mode = modeOverride ?: st.mode
        return when (mode) {
            ConnectionMode.USB -> "http://127.0.0.1:${pc.usbPort}"
            ConnectionMode.REMOTE -> {
                val tunnel = pc.tunnelUrl?.trim()?.trimEnd('/')
                if (!tunnel.isNullOrBlank()) tunnel
                else "http://${bestLanHost(pc, st.discoveredPc) ?: pc.host}:${pc.httpPort}"
            }
            ConnectionMode.BLUETOOTH -> {
                val host = detectBluetoothPanHost() ?: bestLanHost(pc, st.discoveredPc) ?: pc.host
                "http://$host:${pc.httpPort}"
            }
            ConnectionMode.WIFI, ConnectionMode.HOTSPOT -> {
                val lan = bestLanHost(pc, st.discoveredPc) ?: pc.host
                "http://$lan:${pc.httpPort}"
            }
        }
    }

    private val discovery = DiscoveryManager(context, scope) { discovered ->
        _uiState.update { st ->
            val lan = discovered.host.takeUnless { isLoopback(it) }
            val updatedPaired = if (st.pairedPc != null && st.pairedPc.name == discovered.name) {
                st.pairedPc.copy(
                    host = if (st.mode == ConnectionMode.USB) "127.0.0.1" else (lan ?: st.pairedPc.host),
                    lanHost = lan ?: st.pairedPc.lanHost,
                    httpPort = discovered.httpPort,
                    online = true
                )
            } else {
                st.pairedPc
            }
            if (updatedPaired != null) {
                if (lan != null) persistPc(updatedPaired)
                val target = targetPcForMode(updatedPaired, st.mode, discovered)
                remoteClient.updateTarget(target, st.mode.label)
                st.copy(
                    pairedPc = updatedPaired,
                    discoveredPc = discovered,
                    activePcHost = resolveActiveHost(updatedPaired, st.mode, discovered)
                )
            } else {
                st.copy(discoveredPc = discovered)
            }
        }
    }

    private val server = TransferServer(context, scope) { enabled, lens, res, mic ->
        if (enabled) {
            val st = _uiState.value
            val pc = st.pairedPc
            _uiState.update { it.copy(webcamMicEnabled = true, webcamLens = lens, webcamResolution = res) }
            if (pc != null) {
                WebcamForegroundService.start(context, targetPcForMode(pc, st.mode, st.discoveredPc), lens, res, mic)
            }
        } else {
            WebcamForegroundService.stop(context)
            _uiState.update { it.copy(webcamMicEnabled = false, webcamStatus = "Standby") }
        }
    }

    init {
        discovery.start()
        server.start()
        initialPc?.let {
            remoteClient.updateTarget(targetPcForMode(it, initialMode, null), initialMode.label)
        }
        refreshFiles()
    }

    fun updateWebcamStatus(msg: String) {
        _uiState.update { it.copy(webcamStatus = msg) }
    }

    fun onWebcamServiceStopped() {
        _uiState.update { it.copy(webcamMicEnabled = false, webcamStatus = "Standby") }
    }

    fun setFilesSource(source: FilesSource) {
        _uiState.update { it.copy(filesSource = source, selectedFileIds = emptySet()) }
        if (source == FilesSource.PC) refreshPcFiles("") else refreshFiles(_uiState.value.activeCategory)
    }

    fun openCategoryInFiles(category: FileCategory) {
        _uiState.update {
            it.copy(
                filesSource = FilesSource.PHONE,
                activeCategory = category,
                selectedFileIds = emptySet()
            )
        }
        refreshFiles(category)
    }

    fun refreshStoragePermissionAndFiles(category: FileCategory? = _uiState.value.activeCategory) {
        val granted = FileBrowser.hasAllFilesAccess()
        _uiState.update { it.copy(hasAllFilesAccess = granted) }
        if (_uiState.value.filesSource == FilesSource.PC) {
            refreshPcFiles(_uiState.value.pcCurrentPath)
        } else {
            refreshFiles(category)
        }
    }

    fun refreshFiles(category: FileCategory? = null) {
        _uiState.update { it.copy(activeCategory = category) }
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

    private fun targetPcForMode(
        pc: PairedPc,
        mode: ConnectionMode,
        discovered: PairedPc? = _uiState.value.discoveredPc,
    ): PairedPc =
        when (mode) {
            ConnectionMode.USB -> pc.copy(host = "127.0.0.1", httpPort = pc.usbPort)
            ConnectionMode.BLUETOOTH -> pc.copy(
                host = detectBluetoothPanHost() ?: bestLanHost(pc, discovered) ?: pc.host,
                httpPort = LinkPulseProtocol.TRANSFER_HTTP_PORT
            )
            ConnectionMode.WIFI, ConnectionMode.HOTSPOT, ConnectionMode.REMOTE -> pc.copy(
                host = bestLanHost(pc, discovered) ?: pc.host,
                httpPort = LinkPulseProtocol.TRANSFER_HTTP_PORT
            )
        }

    private fun fetchPcFilesAt(baseUrl: String, path: String, token: String?, showHidden: Boolean): Pair<Int, String> {
        val enc = URLEncoder.encode(path, "UTF-8")
        val url = URL("$baseUrl/api/files?path=$enc&show_hidden=$showHidden")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 4500
            readTimeout = 10000
            token?.let { setRequestProperty("X-LinkPulse-Token", it) }
        }
        val code = conn.responseCode
        val text = if (code in 200..299) conn.inputStream.bufferedReader().readText() else ""
        conn.disconnect()
        return code to text
    }

    fun refreshPcFiles(path: String = "") {
        val st = _uiState.value
        val pc = st.pairedPc ?: run {
            _uiState.update { it.copy(pcFiles = emptyList(), pcFilesError = "Pair a Windows PC to browse PC files") }
            return
        }
        scope.launch {
            val primaryUrl = effectiveBaseUrl(pc, st.mode)
            var usedFallback = false
            val attempt = runCatching {
                fetchPcFilesAt(primaryUrl, path, pc.sessionToken, st.showHiddenFiles)
            }.recoverCatching { err ->
                // Auto-fallback from USB 127.0.0.1:47779 to saved LAN/Hotspot IP if tunnel dropped
                val lan = bestLanHost(pc, st.discoveredPc)
                if (st.mode == ConnectionMode.USB && lan != null) {
                    usedFallback = true
                    fetchPcFilesAt("http://$lan:${LinkPulseProtocol.TRANSFER_HTTP_PORT}", path, pc.sessionToken, st.showHiddenFiles)
                } else {
                    throw err
                }
            }

            attempt.onSuccess { (code, text) ->
                if (code == 401) {
                    _uiState.update { it.copy(pcFiles = emptyList(), pcFilesError = "Re-pair to access PC files (token rejected)") }
                    return@onSuccess
                }
                val obj = JSONObject(text)
                val arr = obj.getJSONArray("entries")
                val list = mutableListOf<FileEntry>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val isDir = item.optBoolean("is_dir", false)
                    val size = item.optLong("size_bytes", 0L)
                    val hidden = item.optBoolean("is_hidden", false)
                    val name = item.optString("name", "")
                    val abs = item.optString("path", "")
                    list.add(
                        FileEntry(
                            id = "pc-$abs",
                            name = name,
                            displayPath = abs,
                            absolutePath = abs,
                            isDir = isDir,
                            sizeBytes = size,
                            sizeLabel = if (isDir) "Folder" else FileBrowser.formatBytes(size),
                            modifiedMs = item.optLong("modified_ms", 0L),
                            isHidden = hidden,
                            category = FileBrowser.classify(name, hidden)
                        )
                    )
                }
                val parent = if (obj.isNull("parent")) null else obj.optString("parent")
                _uiState.update {
                    val nextMode = if (usedFallback) ConnectionMode.WIFI else it.mode
                    it.copy(
                        mode = nextMode,
                        activePcHost = resolveActiveHost(pc, nextMode, it.discoveredPc),
                        pcFiles = list,
                        pcCurrentPath = obj.optString("path", path),
                        pcParentPath = parent,
                        pcFilesError = null
                    )
                }
            }.onFailure { err ->
                val hint = if (st.mode == ConnectionMode.USB) {
                    "USB tunnel offline ($primaryUrl) — plug in USB Debugging or switch to Wi-Fi/Hotspot"
                } else {
                    "Cannot reach PC ($primaryUrl): ${err.message}"
                }
                _uiState.update { it.copy(pcFilesError = hint) }
            }
        }
    }

    fun navigateToDirectory(path: String) {
        if (_uiState.value.filesSource == FilesSource.PC) {
            refreshPcFiles(path)
        } else {
            _uiState.update { it.copy(currentPath = path, activeCategory = null) }
            refreshFiles(null)
        }
    }

    fun toggleSelectFile(id: String) {
        _uiState.update { st ->
            val next = st.selectedFileIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            st.copy(selectedFileIds = next)
        }
    }

    fun sendSelectedFiles() {
        val st = _uiState.value
        val selected = if (st.filesSource == FilesSource.PC) {
            st.pcFiles.filter { it.id in st.selectedFileIds && !it.isDir }
        } else {
            st.files.filter { it.id in st.selectedFileIds && !it.isDir }
        }
        selected.forEach { entry ->
            if (st.filesSource == FilesSource.PC) downloadPcFile(entry) else queueSingleFile(entry)
        }
        _uiState.update { it.copy(selectedFileIds = emptySet()) }
    }

    fun selectMode(mode: ConnectionMode) {
        _uiState.update { st ->
            val pc = st.pairedPc
            val resolvedHost = pc?.let { resolveActiveHost(it, mode, st.discoveredPc) }.orEmpty()
            if (pc != null) {
                val target = targetPcForMode(pc, mode, st.discoveredPc)
                remoteClient.updateTarget(target, mode.label)
                if (st.webcamMicEnabled) {
                    WebcamForegroundService.start(context, target, st.webcamLens, st.webcamResolution, true)
                }
            }
            val transport = when (mode) {
                ConnectionMode.USB -> "TCP USB"
                ConnectionMode.BLUETOOTH -> "UDP Bluetooth"
                ConnectionMode.REMOTE -> "HTTPS Tunnel"
                ConnectionMode.HOTSPOT -> "UDP Hotspot"
                ConnectionMode.WIFI -> "UDP Wi-Fi"
            }
            st.copy(
                mode = mode,
                activePcHost = resolvedHost,
                remoteLatencyMs = null,
                remoteTransport = transport,
                webcamStatus = if (st.webcamMicEnabled && pc != null) {
                    "Reconnecting → $resolvedHost:${pc.webcamPort}"
                } else st.webcamStatus,
                remoteStatus = if (mode == ConnectionMode.BLUETOOTH && detectBluetoothPanHost() == null) {
                    "Enable Bluetooth tethering (PAN) or switch to Wi-Fi/Hotspot"
                } else if ((mode == ConnectionMode.WIFI || mode == ConnectionMode.HOTSPOT) && isLoopback(resolvedHost)) {
                    "No PC LAN/Hotspot IP saved — scan QR on ${mode.label}"
                } else {
                    "Route: ${mode.label} ($resolvedHost)"
                }
            )
        }
        if (_uiState.value.filesSource == FilesSource.PC) {
            refreshPcFiles(_uiState.value.pcCurrentPath)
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

    fun downloadPcFile(entry: FileEntry) {
        if (entry.isDir) {
            refreshPcFiles(entry.absolutePath)
            return
        }
        val pc = _uiState.value.pairedPc ?: return
        val txId = "dl-${System.currentTimeMillis()}"
        val task = TransferTask(
            id = txId,
            name = entry.name,
            sourcePath = entry.absolutePath,
            totalBytes = entry.sizeBytes,
            transferredBytes = 0L,
            speedMbps = 0.0,
            state = TransferState.RUNNING
        )
        _uiState.update { it.copy(queue = listOf(task) + it.queue) }
        val routePc = targetPcForMode(pc, _uiState.value.mode)
        scope.launch {
            val res = transferEngine.downloadFile(routePc, entry.absolutePath, entry.name, entry.sizeBytes, txId) { got, total, speed ->
                _uiState.update { st ->
                    st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(transferredBytes = got, totalBytes = total, speedMbps = speed, state = TransferState.RUNNING) else q
                    })
                }
            }
            res.onSuccess {
                _uiState.update { st ->
                    st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(speedMbps = 0.0, state = TransferState.COMPLETED) else q
                    })
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(speedMbps = 0.0, state = TransferState.FAILED, error = err.message) else q
                    })
                }
            }
        }
    }

    private fun uploadFileEntry(pc: PairedPc, entry: FileEntry) {
        val txId = "ul-${System.currentTimeMillis()}-${entry.name.hashCode().and(0xffff)}"
        val task = TransferTask(
            id = txId,
            name = entry.name,
            sourcePath = entry.absolutePath,
            totalBytes = entry.sizeBytes,
            transferredBytes = 0L,
            speedMbps = 0.0,
            state = TransferState.RUNNING
        )
        _uiState.update { st ->
            st.copy(
                files = st.files.map { if (it.id == entry.id) it.copy(queued = true) else it },
                queue = listOf(task) + st.queue
            )
        }
        val routePc = targetPcForMode(pc, _uiState.value.mode)
        scope.launch {
            val res = transferEngine.uploadFile(routePc, File(entry.absolutePath), txId) { sent, total, speed ->
                _uiState.update { st ->
                    st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(transferredBytes = sent, totalBytes = total, speedMbps = speed, state = TransferState.RUNNING) else q
                    })
                }
            }
            res.onSuccess { sent ->
                _uiState.update { st ->
                    val paused = transferEngine.isTaskPaused(txId)
                    val canceled = transferEngine.isTaskCanceled(txId)
                    if (canceled) st
                    else st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(
                            transferredBytes = sent,
                            speedMbps = 0.0,
                            state = if (paused) TransferState.PAUSED else TransferState.COMPLETED
                        ) else q
                    })
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(queue = st.queue.map { q ->
                        if (q.id == txId) q.copy(speedMbps = 0.0, state = TransferState.FAILED, error = err.message) else q
                    })
                }
            }
        }
    }

    fun setShowHiddenFiles(show: Boolean) {
        _uiState.update { it.copy(showHiddenFiles = show) }
        if (_uiState.value.filesSource == FilesSource.PC) refreshPcFiles(_uiState.value.pcCurrentPath)
        else refreshFiles(_uiState.value.activeCategory)
    }

    fun togglePauseAll() {
        _uiState.update { st ->
            val nextPaused = !st.allPaused
            transferEngine.setGlobalPaused(nextPaused)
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
            var nowPaused = false
            val next = st.queue.map { task ->
                if (task.id != id || task.state == TransferState.COMPLETED) task
                else if (task.state == TransferState.PAUSED) {
                    nowPaused = false
                    task.copy(state = TransferState.RUNNING)
                } else {
                    nowPaused = true
                    task.copy(state = TransferState.PAUSED, speedMbps = 0.0)
                }
            }
            transferEngine.setTaskPaused(id, nowPaused)
            st.copy(queue = next)
        }
    }

    fun clearCompleted() {
        _uiState.update { st ->
            st.copy(queue = st.queue.filter { it.state != TransferState.COMPLETED && it.state != TransferState.FAILED })
        }
    }

    fun cancelAllAndClear() {
        transferEngine.cancelAll()
        _uiState.update { it.copy(queue = emptyList(), allPaused = false) }
    }

    fun setWebcamConfig(lens: String, resolution: String) {
        _uiState.update { it.copy(webcamLens = lens, webcamResolution = resolution) }
        if (_uiState.value.webcamMicEnabled) toggleWebcamMic(true)
    }

    fun toggleWebcamMic(enabled: Boolean) {
        val st = _uiState.value
        val pc = st.pairedPc
        if (enabled && pc != null) {
            val target = targetPcForMode(pc, st.mode)
            _uiState.update { it.copy(webcamMicEnabled = true, webcamStatus = "Starting Foreground Service (${target.host}:${target.webcamPort})...") }
            WebcamForegroundService.start(context, target, st.webcamLens, st.webcamResolution, true)
        } else {
            WebcamForegroundService.stop(context)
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

    fun setTrackpadSensitivity(value: Float) {
        val clamped = value.coerceIn(0.5f, 3.0f)
        prefs.edit().putFloat("trackpad_sens", clamped).apply()
        _uiState.update { it.copy(trackpadSensitivity = clamped) }
    }

    fun sendRemoteCommand(action: String, text: String? = null) {
        val pc = _uiState.value.pairedPc ?: run {
            _uiState.update { it.copy(remoteStatus = "Pair a Windows PC first") }
            return
        }
        scope.launch {
            runCatching {
                val json = JSONObject().put("action", action)
                if (!text.isNullOrEmpty()) json.put("text", text)
                val payload = json.toString().toByteArray(Charsets.UTF_8)
                val url = URL("${effectiveBaseUrl(pc)}/api/remote")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 2500
                    readTimeout = 2500
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Connection", "close")
                    pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload); it.flush() }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                conn.disconnect()
                if (code == 401) {
                    _uiState.update { it.copy(remoteStatus = "Re-pair required (token rejected)") }
                    logError("HTTP 401 on /api/remote — re-pair required")
                } else if (code in 200..299) {
                    val msg = runCatching { JSONObject(body).optString("message", action) }.getOrDefault(action)
                    _uiState.update { it.copy(remoteStatus = msg) }
                } else {
                    val errDetail = runCatching { JSONObject(body).optString("error", "") }.getOrDefault("")
                    _uiState.update {
                        it.copy(
                            remoteStatus = if (errDetail.isNotBlank()) "Remote failed: $errDetail"
                            else "Remote failed (HTTP $code)"
                        )
                    }
                    logError("Remote failed (HTTP $code): $errDetail")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(remoteStatus = "Unreachable: ${err.message}") }
                logError("Remote unreachable: ${err.message}")
            }
        }
    }

    fun pushClipboardToPc() {
        val pc = _uiState.value.pairedPc ?: run {
            _uiState.update { it.copy(remoteStatus = "Pair a Windows PC first") }
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: run {
            _uiState.update { it.copy(remoteStatus = "Clipboard service unavailable") }
            return
        }
        val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (clipText.isEmpty()) {
            _uiState.update { it.copy(remoteStatus = "Phone clipboard is empty") }
            return
        }
        scope.launch {
            runCatching {
                val payload = JSONObject().put("text", clipText).toString().toByteArray(Charsets.UTF_8)
                val url = URL("${effectiveBaseUrl(pc)}/api/clipboard")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3000
                    readTimeout = 3000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Connection", "close")
                    pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload); it.flush() }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                conn.disconnect()
                when {
                    code == 401 -> {
                        _uiState.update { it.copy(remoteStatus = "Re-pair required (clipboard token rejected)") }
                        logError("HTTP 401 on POST /api/clipboard")
                    }
                    code in 200..299 -> {
                        _uiState.update { it.copy(remoteStatus = "Copied ${clipText.length} chars to PC clipboard") }
                    }
                    else -> {
                        val errDetail = runCatching { JSONObject(body).optString("error", "") }.getOrDefault("")
                        _uiState.update {
                            it.copy(
                                remoteStatus = if (errDetail.isNotBlank()) "Clipboard push failed: $errDetail"
                                else "Clipboard push failed (HTTP $code)"
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(remoteStatus = "Clipboard push error: ${err.message}") }
            }
        }
    }

    fun pullClipboardFromPc() {
        val pc = _uiState.value.pairedPc ?: run {
            _uiState.update { it.copy(remoteStatus = "Pair a Windows PC first") }
            return
        }
        scope.launch {
            runCatching {
                val url = URL("${effectiveBaseUrl(pc)}/api/clipboard")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    setRequestProperty("Connection", "close")
                    pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                conn.disconnect()
                when {
                    code == 401 -> {
                        _uiState.update { it.copy(remoteStatus = "Re-pair required (clipboard token rejected)") }
                        logError("HTTP 401 on GET /api/clipboard")
                    }
                    code in 200..299 -> {
                        val pcText = JSONObject(text).optString("text", "")
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (pcText.isEmpty()) {
                            _uiState.update { it.copy(remoteStatus = "PC clipboard is empty") }
                        } else {
                            cm?.setPrimaryClip(ClipData.newPlainText("LinkPulse PC", pcText))
                            _uiState.update { it.copy(remoteStatus = "Copied ${pcText.length} chars from PC clipboard") }
                        }
                    }
                    else -> {
                        val errDetail = runCatching { JSONObject(text).optString("error", "") }.getOrDefault("")
                        _uiState.update {
                            it.copy(
                                remoteStatus = if (errDetail.isNotBlank()) "Clipboard pull failed: $errDetail"
                                else "Clipboard pull failed (HTTP $code)"
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(remoteStatus = "Clipboard pull error: ${err.message}") }
            }
        }
    }

    fun saveAiSettings(apiKey: String, model: String, lang: String) {
        prefs.edit()
            .putString("gemini_key", apiKey.trim())
            .putString("gemini_model", model)
            .putString("ai_lang", lang)
            .apply()
        _uiState.update { it.copy(geminiApiKey = apiKey.trim(), geminiModel = model, aiLang = lang) }
    }

    fun askLinkPulseAi(task: String) {
        val st = _uiState.value
        val isHinglish = st.aiLang == "hinglish"
        if (st.geminiApiKey.isBlank()) {
            val rtt = st.remoteLatencyMs
            val advice = when {
                rtt != null && rtt > 90 -> if (isHinglish)
                    "Optimizer: High latency ($rtt ms). USB cable use karo ya Scrcpy 720p 30fps rakho."
                else
                    "Optimizer: High latency ($rtt ms). Switch to USB or set Scrcpy to 720p 30fps."
                st.diagnosticLogs.isNotEmpty() -> if (isHinglish)
                    "Last error: ${st.diagnosticLogs.first()} — Same Wi-Fi/hotspot check karo ya USB tunnel use karo."
                else
                    "Last error: ${st.diagnosticLogs.first()} — Check Wi-Fi/hotspot match or switch to USB."
                else -> if (isHinglish)
                    "Link healthy! RTT: ${rtt ?: "N/A"} ms (${st.remoteTransport}). Gemini key add karke deep AI help lo."
                else
                    "Link healthy! RTT: ${rtt ?: "N/A"} ms (${st.remoteTransport}). Add a Gemini key for deep AI fixes."
            }
            _uiState.update { it.copy(aiReply = advice) }
            return
        }

        _uiState.update { it.copy(aiLoading = true, aiReply = null) }
        scope.launch {
            runCatching {
                val langInstruction = if (isHinglish) "Reply clearly in simple Hinglish." else "Reply concisely in plain English."
                val prompt = "$langInstruction You are LinkPulse AI helper.\nMode: ${st.mode.label}\nRTT: ${st.remoteLatencyMs} ms (${st.remoteTransport})\nLogs: ${st.diagnosticLogs.take(6)}\nQuestion: $task"
                val reqBody = JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    )
                ).toString().toByteArray(Charsets.UTF_8)
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${st.geminiModel}:generateContent?key=${st.geminiApiKey}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setFixedLengthStreamingMode(reqBody.size)
                }
                conn.outputStream.use { it.write(reqBody); it.flush() }
                val code = conn.responseCode
                val respText = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code in 200..299) {
                    val answer = JSONObject(respText)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .optString("text", "No response")
                    _uiState.update { it.copy(aiLoading = false, aiReply = answer) }
                } else {
                    _uiState.update { it.copy(aiLoading = false, aiReply = "Gemini error HTTP $code") }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(aiLoading = false, aiReply = "AI request failed: ${err.message}") }
            }
        }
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
                val lan = targetHost.takeUnless { isLoopback(it) }
                val nextMode = if (lan != null) ConnectionMode.WIFI else ConnectionMode.USB
                val enriched = pc.copy(lanHost = lan ?: _uiState.value.pairedPc?.lanHost)
                persistPc(enriched)
                remoteClient.updateTarget(targetPcForMode(enriched, nextMode), nextMode.label)
                _uiState.update {
                    it.copy(
                        pairedPc = enriched,
                        mode = nextMode,
                        activePcHost = resolveActiveHost(enriched, nextMode, it.discoveredPc),
                        pairingStatusMessage = "Paired with ${enriched.name}!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(pairingStatusMessage = "Pairing failed: ${err.message}") }
                logError("Pairing failed: ${err.message}")
            }
        }
    }

    fun pairFromQr(rawJson: String) {
        val payload = PairingClient.parseQrPayload(rawJson) ?: return
        _uiState.update { it.copy(pairingStatusMessage = "Pairing with ${payload.name}...") }
        scope.launch {
            val res = PairingClient.pairWithPin(context, payload.host, payload.port, payload.pin)
            res.onSuccess { pc ->
                val lan = payload.host.takeUnless { isLoopback(it) }
                val nextMode = if (lan != null) ConnectionMode.WIFI else ConnectionMode.USB
                val full = pc.copy(
                    lanHost = lan ?: _uiState.value.pairedPc?.lanHost,
                    webcamPort = payload.webcamPort,
                    usbPort = payload.usbPort,
                    remotePort = payload.remotePort,
                    tunnelUrl = payload.tunnelUrl ?: pc.tunnelUrl
                )
                persistPc(full)
                remoteClient.updateTarget(targetPcForMode(full, nextMode), nextMode.label)
                _uiState.update {
                    it.copy(
                        pairedPc = full,
                        mode = nextMode,
                        activePcHost = resolveActiveHost(full, nextMode, it.discoveredPc),
                        pairingStatusMessage = "Paired with ${full.name} via QR!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(pairingStatusMessage = "QR pairing failed: ${err.message}") }
                logError("QR pairing failed: ${err.message}")
            }
        }
    }

    fun useUsbFallback() {
        val prev = _uiState.value.pairedPc
        val savedLan = prev?.lanHost?.takeUnless { isLoopback(it) }
            ?: _uiState.value.discoveredPc?.host?.takeUnless { isLoopback(it) }
            ?: prev?.host?.takeUnless { isLoopback(it) }
        val pc = PairedPc(
            name = prev?.name ?: _uiState.value.discoveredPc?.name ?: "USB PC",
            host = "127.0.0.1",
            lanHost = savedLan,
            httpPort = LinkPulseProtocol.TRANSFER_HTTP_PORT,
            usbPort = LinkPulseProtocol.ADB_REVERSE_PORT,
            webcamPort = LinkPulseProtocol.WEBCAM_TCP_PORT,
            remotePort = LinkPulseProtocol.REMOTE_PORT,
            tunnelUrl = prev?.tunnelUrl,
            sessionToken = prev?.sessionToken,
            paired = true,
            online = true
        )
        persistPc(pc)
        remoteClient.updateTarget(targetPcForMode(pc, ConnectionMode.USB), ConnectionMode.USB.label)
        _uiState.update {
            it.copy(
                mode = ConnectionMode.USB,
                pairedPc = pc,
                activePcHost = "127.0.0.1",
                pairingStatusMessage = "USB ADB bridge active (127.0.0.1:${LinkPulseProtocol.ADB_REVERSE_PORT})"
            )
        }
    }

    fun unpairPc() {
        WebcamForegroundService.stop(context)
        remoteClient.updateTarget(null)
        prefs.edit().remove("host").remove("lanHost").remove("name").remove("token").remove("tunnelUrl").apply()
        _uiState.update {
            it.copy(
                pairedPc = null,
                activePcHost = "",
                pcFiles = emptyList(),
                webcamMicEnabled = false,
                webcamStatus = "Standby",
                remoteLatencyMs = null,
                pairingStatusMessage = "Unpaired"
            )
        }
    }

    private fun persistPc(pc: PairedPc) {
        prefs.edit()
            .putString("name", pc.name)
            .putString("host", pc.host)
            .putString("lanHost", pc.lanHost)
            .putInt("httpPort", pc.httpPort)
            .putInt("usbPort", pc.usbPort)
            .putInt("webcamPort", pc.webcamPort)
            .putInt("remotePort", pc.remotePort)
            .putString("tunnelUrl", pc.tunnelUrl)
            .putString("token", pc.sessionToken)
            .apply()
    }

    private fun loadPersistedPc(): PairedPc? {
        val host = prefs.getString("host", null) ?: return null
        val lanHost = prefs.getString("lanHost", null)?.takeUnless { isLoopback(it) }
            ?: host.takeUnless { isLoopback(it) }
        val name = prefs.getString("name", "LinkPulse PC") ?: "LinkPulse PC"
        return PairedPc(
            name = name,
            host = host,
            lanHost = lanHost,
            httpPort = prefs.getInt("httpPort", LinkPulseProtocol.TRANSFER_HTTP_PORT),
            usbPort = prefs.getInt("usbPort", LinkPulseProtocol.ADB_REVERSE_PORT),
            webcamPort = prefs.getInt("webcamPort", LinkPulseProtocol.WEBCAM_TCP_PORT),
            remotePort = prefs.getInt("remotePort", LinkPulseProtocol.REMOTE_PORT),
            tunnelUrl = prefs.getString("tunnelUrl", null),
            sessionToken = prefs.getString("token", null),
            paired = true,
            online = false
        )
    }

    fun shutdown() {
        WebcamForegroundService.stop(context)
        remoteClient.stop()
        discovery.stop()
        server.stop()
    }
}
