package com.linkpulse.app.data

enum class ConnectionMode(val label: String) {
    USB("USB"),
    WIFI("Wi-Fi"),
    HOTSPOT("Hotspot"),
    BLUETOOTH("Bluetooth"),
    REMOTE("Remote"),
}

enum class FileCategory(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    HIDDEN("Hidden .files"),
}

data class FileEntry(
    val id: String,
    val name: String,
    val displayPath: String,
    val absolutePath: String,
    val isDir: Boolean = false,
    val sizeBytes: Long,
    val sizeLabel: String,
    val modifiedMs: Long = 0L,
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
    val sourcePath: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val speedMbps: Double,
    val state: TransferState,
    val error: String? = null,
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) 0f else (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

    val percent: Int
        get() = (progressFraction * 100f).toInt()
}

data class PairedPc(
    val name: String,
    val host: String,
    val lanHost: String? = null,
    val httpPort: Int = LinkPulseProtocol.TRANSFER_HTTP_PORT,
    val usbPort: Int = LinkPulseProtocol.ADB_REVERSE_PORT,
    val webcamPort: Int = LinkPulseProtocol.WEBCAM_TCP_PORT,
    val remotePort: Int = LinkPulseProtocol.REMOTE_PORT,
    val tunnelUrl: String? = null,
    val sessionToken: String? = null,
    val paired: Boolean = false,
    val online: Boolean = false,
)

data class PairingQrPayload(
    val v: Int,
    val name: String,
    val host: String,
    val port: Int,
    val pin: String,
    val usbPort: Int,
    val webcamPort: Int,
    val remotePort: Int,
    val tunnelUrl: String?,
    val token: String,
)

object LinkPulseProtocol {
    const val MAGIC = "LINKPULSE_V1"
    const val NSD_SERVICE_TYPE = "_linkpulse._tcp."
    const val DISCOVERY_UDP_PORT = 47777
    const val TRANSFER_HTTP_PORT = 47778
    const val ADB_REVERSE_PORT = 47779
    const val WEBCAM_TCP_PORT = 47780
    const val REMOTE_PORT = 47781
    const val CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MB chunked streaming
}
