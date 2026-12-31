package com.linkpulse.app.data

enum class ConnectionMode(val label: String, val speedLabel: String) {
    USB("USB", "142.8 MB/s"),
    WIFI("Wi-Fi", "86.4 MB/s"),
    HOTSPOT("Hotspot", "64.2 MB/s"),
    BLUETOOTH("Bluetooth", "2.4 MB/s"),
    REMOTE("Remote", "18.6 MB/s"),
}

enum class FileCategory(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    HIDDEN("Hidden .files"),
}

data class FileEntry(
    val id: String,
    val name: String,
    val displayPath: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val isHidden: Boolean,
    val category: FileCategory,
    val queued: Boolean = false,
)

enum class TransferState {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
}

data class TransferTask(
    val id: String,
    val name: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val speedMbps: Double,
    val state: TransferState,
    val progressLabel: String,
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) 0f else (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

    val percent: Int
        get() = (progressFraction * 100f).toInt()
}

data class PairedPc(
    val name: String = "WIN11-PC",
    val host: String = "127.0.0.1",
    val httpPort: Int = 47778,
    val usbPort: Int = 47779,
    val sessionToken: String? = null,
    val paired: Boolean = true,
)

data class PairingQrPayload(
    val v: Int,
    val name: String,
    val host: String,
    val port: Int,
    val pin: String,
    val usbPort: Int,
    val token: String,
)

object LinkPulseProtocol {
    const val MAGIC = "LINKPULSE_V1"
    const val NSD_SERVICE_TYPE = "_linkpulse._tcp."
    const val DISCOVERY_UDP_PORT = 47777
    const val TRANSFER_HTTP_PORT = 47778
    const val ADB_REVERSE_PORT = 47779
    const val CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MB chunked streaming
}
