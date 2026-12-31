package com.linkpulse.app.core

import com.linkpulse.app.data.LinkPulseProtocol
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bidirectional HTTP/TCP transfer engine with:
 * - Fixed-length streaming (`Content-Length`) eliminating `Connection reset` mismatches
 * - Per-task Pause/Cancel flags
 * - Automatic resume retry (up to 2 retries on transient socket reset)
 * - Live calculated MB/s speed callbacks
 */
class TransferEngine {
    private val globalPaused = AtomicBoolean(false)
    private val taskPaused = ConcurrentHashMap<String, Boolean>()
    private val taskCanceled = ConcurrentHashMap<String, Boolean>()

    fun setGlobalPaused(paused: Boolean) {
        globalPaused.set(paused)
    }

    fun setTaskPaused(id: String, paused: Boolean) {
        taskPaused[id] = paused
    }

    fun cancelAll() {
        taskPaused.keys.forEach { taskCanceled[it] = true }
    }

    fun cancelTask(id: String) {
        taskCanceled[id] = true
    }

    private fun shouldStop(id: String): Boolean =
        globalPaused.get() || taskPaused[id] == true || taskCanceled[id] == true

    fun isTaskCanceled(id: String): Boolean = taskCanceled[id] == true
    fun isTaskPaused(id: String): Boolean = globalPaused.get() || taskPaused[id] == true

    suspend fun uploadFile(
        pc: PairedPc,
        file: File,
        transferId: String,
        resumeOffset: Long = 0L,
        onProgress: (transferred: Long, total: Long, speedMbps: Double) -> Unit,
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val totalSize = file.length()
            var offset = resumeOffset
            var lastError: Throwable? = null

            for (attempt in 0 until 3) {
                if (shouldStop(transferId)) return@runCatching offset
                try {
                    val remaining = (totalSize - offset).coerceAtLeast(0L)
                    val encodedName = URLEncoder.encode(file.name, "UTF-8")
                    val url = URL("http://${pc.host}:${pc.httpPort}/api/upload")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10_000
                        readTimeout = 60_000
                        doOutput = true
                        setRequestProperty("Connection", "close")
                        setRequestProperty("X-File-Name", encodedName)
                        setRequestProperty("X-Offset", offset.toString())
                        setRequestProperty("X-Total-Size", totalSize.toString())
                        setRequestProperty("X-Transfer-Id", transferId)
                        pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
                        if (remaining <= Int.MAX_VALUE) {
                            setFixedLengthStreamingMode(remaining.toInt())
                        } else {
                            setFixedLengthStreamingMode(remaining)
                        }
                    }

                    var sent = offset
                    var sessionBytes = 0L
                    val startedNs = System.nanoTime()

                    FileInputStream(file).use { input ->
                        if (offset > 0L) input.skip(offset)
                        conn.outputStream.use { out ->
                            val buffer = ByteArray(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                            while (!shouldStop(transferId)) {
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

                    if (!shouldStop(transferId)) {
                        runCatching {
                            conn.inputStream?.bufferedReader()?.readText()
                            conn.responseCode
                        }
                    }
                    conn.disconnect()
                    return@runCatching sent
                } catch (err: Throwable) {
                    lastError = err
                    offset = queryServerReceivedBytes(pc, transferId).coerceAtLeast(offset)
                    if (attempt < 2) kotlinx.coroutines.delay(450)
                }
            }
            throw lastError ?: IllegalStateException("Upload failed")
        }
    }

    suspend fun downloadFile(
        pc: PairedPc,
        remotePath: String,
        fileName: String,
        expectedSize: Long,
        transferId: String,
        onProgress: (transferred: Long, total: Long, speedMbps: Double) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = File(FileBrowser.receiveDirectory(), File(fileName).name)
            var lastError: Throwable? = null

            for (attempt in 0 until 3) {
                if (shouldStop(transferId)) return@runCatching dest
                try {
                    val existing = if (dest.exists() && dest.length() < expectedSize) dest.length() else 0L
                    val encPath = URLEncoder.encode(remotePath, "UTF-8")
                    val url = URL("http://${pc.host}:${pc.httpPort}/api/download?path=$encPath")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 10_000
                        readTimeout = 60_000
                        setRequestProperty("Connection", "close")
                        pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
                        if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
                    }

                    var received = existing
                    var sessionBytes = 0L
                    val startedNs = System.nanoTime()
                    val total = if (expectedSize > 0L) expectedSize else (conn.contentLengthLong + existing)

                    RandomAccessFile(dest, "rw").use { raf ->
                        if (existing == 0L) raf.setLength(0L) else raf.seek(existing)
                        conn.inputStream.use { input ->
                            val buf = ByteArray(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                            while (!shouldStop(transferId)) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                raf.write(buf, 0, read)
                                received += read
                                sessionBytes += read
                                val elapsedSec = ((System.nanoTime() - startedNs) / 1_000_000_000.0)
                                    .coerceAtLeast(0.001)
                                val speedMbps = (sessionBytes / (1024.0 * 1024.0)) / elapsedSec
                                onProgress(received, total, speedMbps)
                            }
                        }
                    }
                    conn.disconnect()
                    return@runCatching dest
                } catch (err: Throwable) {
                    lastError = err
                    if (attempt < 2) kotlinx.coroutines.delay(450)
                }
            }
            throw lastError ?: IllegalStateException("Download failed")
        }
    }

    private fun queryServerReceivedBytes(pc: PairedPc, transferId: String): Long = runCatching {
        val enc = URLEncoder.encode(transferId, "UTF-8")
        val url = URL("http://${pc.host}:${pc.httpPort}/api/upload/status?id=$enc")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            pc.sessionToken?.let { setRequestProperty("X-LinkPulse-Token", it) }
        }
        val text = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        org.json.JSONObject(text).optLong("received_bytes", 0L)
    }.getOrDefault(0L)
}
