package com.linkpulse.app.core

import com.linkpulse.app.data.LinkPulseProtocol
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bidirectional 1 MB chunked HTTP/TCP uploader with live Pause/Resume and MB/s speed callbacks.
 */
class TransferEngine {
    private val pausedFlag = AtomicBoolean(false)

    fun setPaused(paused: Boolean) {
        pausedFlag.set(paused)
    }

    fun isPaused(): Boolean = pausedFlag.get()

    suspend fun uploadFile(
        pc: PairedPc,
        file: File,
        transferId: String,
        resumeOffset: Long = 0L,
        onProgress: (transferred: Long, total: Long, speedMbps: Double) -> Unit,
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val totalSize = file.length()
            val encodedName = URLEncoder.encode(file.name, "UTF-8")
            val url = URL("http://${pc.host}:${pc.httpPort}/api/upload")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 15000
                doOutput = true
                setChunkedStreamingMode(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                setRequestProperty("X-File-Name", encodedName)
                setRequestProperty("X-Offset", resumeOffset.toString())
                setRequestProperty("X-Total-Size", totalSize.toString())
                setRequestProperty("X-Transfer-Id", transferId)
                pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
            }

            var sent = resumeOffset
            var sessionBytes = 0L
            val startedNs = System.nanoTime()

            FileInputStream(file).use { input ->
                if (resumeOffset > 0L) {
                    input.skip(resumeOffset)
                }
                conn.outputStream.use { out ->
                    val buffer = ByteArray(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                    while (!pausedFlag.get()) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        sent += read
                        sessionBytes += read
                        val elapsedSec = ((System.nanoTime() - startedNs) / 1_000_000_000.0)
                            .coerceAtLeast(0.001)
                        val speedMbps = (sessionBytes / (1024.0 * 1024.0)) / elapsedSec
                        onProgress(sent, totalSize, speedMbps)
                    }
                    out.flush()
                }
            }

            // Read response to finalize server-side write offset
            runCatching { conn.responseCode }
            sent
        }
    }
}
