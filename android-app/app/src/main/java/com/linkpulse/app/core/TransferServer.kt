package com.linkpulse.app.core

import android.os.Environment
import com.linkpulse.app.data.LinkPulseProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Lightweight embedded HTTP/1.1 server on port 47778 so the Windows PC Hub can
 * browse Phone files (including hidden `.` dotfiles) and download with HTTP `Range` resume.
 */
class TransferServer(private val scope: CoroutineScope) {
    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null

    fun start(port: Int = LinkPulseProtocol.TRANSFER_HTTP_PORT) {
        if (serverJob?.isActive == true) return
        serverJob = scope.launch(Dispatchers.IO) {
            runCatching {
                ServerSocket(port).use { ss ->
                    serverSocket = ss
                    while (isActive) {
                        val client = ss.accept()
                        launch { runCatching { handleClient(client) } }
                    }
                }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverJob?.cancel()
        serverJob = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val headerBytes = readUntilHeaderEnd(input) ?: return
            val lines = String(headerBytes, Charsets.UTF_8).split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty().split(" ")
            val method = requestLine.getOrNull(0).orEmpty()
            val rawTarget = requestLine.getOrNull(1).orEmpty()
            val path = rawTarget.substringBefore('?')
            val query = parseQuery(rawTarget.substringAfter('?', ""))
            val headers = lines.drop(1).mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                else null
            }.toMap()

            when {
                method == "GET" && path == "/api/ping" -> {
                    writeJson(out, "200 OK", JSONObject().put("ok", true).put("app", "LinkPulse"))
                }
                method == "GET" && path == "/api/files" -> {
                    val showHidden = query["show_hidden"] != "false"
                    val dirPath = query["path"]
                    val targetDir = if (!dirPath.isNullOrBlank()) File(dirPath) else Environment.getExternalStorageDirectory()
                    val entries = FileBrowser.listDirectory(targetDir, showHidden)
                    val arr = JSONArray()
                    entries.forEach { entry ->
                        arr.put(
                            JSONObject()
                                .put("name", entry.name)
                                .put("path", entry.absolutePath)
                                .put("is_dir", false)
                                .put("is_hidden", entry.isHidden)
                                .put("category", entry.category.name.lowercase())
                                .put("size_bytes", entry.sizeBytes)
                        )
                    }
                    writeJson(
                        out,
                        "200 OK",
                        JSONObject()
                            .put("path", targetDir.absolutePath)
                            .put("show_hidden", showHidden)
                            .put("entries", arr)
                    )
                }
                method == "GET" && path == "/api/download" -> {
                    val filePath = query["path"] ?: run {
                        writeJson(out, "400 Bad Request", JSONObject().put("error", "Missing path"))
                        return
                    }
                    val file = File(filePath)
                    if (!file.exists() || !file.isFile) {
                        writeJson(out, "404 Not Found", JSONObject().put("error", "File not found"))
                        return
                    }
                    val total = file.length()
                    val rangeStart = headers["range"]
                        ?.removePrefix("bytes=")
                        ?.substringBefore('-')
                        ?.toLongOrNull()
                        ?.coerceIn(0L, total) ?: 0L
                    val remaining = total - rangeStart
                    val status = if (rangeStart > 0L) "206 Partial Content" else "200 OK"
                    val hdr = buildString {
                        append("HTTP/1.1 $status\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        append("Content-Type: application/octet-stream\r\n")
                        append("Content-Length: $remaining\r\n")
                        if (rangeStart > 0L) {
                            append("Content-Range: bytes $rangeStart-${total - 1}/$total\r\n")
                        }
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(hdr.toByteArray(Charsets.UTF_8))
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(rangeStart)
                        val buf = ByteArray(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                        while (true) {
                            val n = raf.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    out.flush()
                }
                else -> writeJson(out, "404 Not Found", JSONObject().put("error", "Unknown route"))
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var matched = 0
        val target = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            if (b.toByte() == target[matched]) {
                matched++
                if (matched == 4) return out.toByteArray()
            } else {
                matched = if (b.toByte() == target[0]) 1 else 0
            }
        }
        return null
    }

    private fun parseQuery(raw: String): Map<String, String> =
        raw.split('&')
            .filter { it.contains('=') }
            .associate { pair ->
                val (k, v) = pair.split('=', limit = 2)
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }

    private fun writeJson(out: java.io.OutputStream, status: String, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }
}
