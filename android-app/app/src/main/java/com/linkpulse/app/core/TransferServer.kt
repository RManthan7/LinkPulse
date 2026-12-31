package com.linkpulse.app.core

import android.content.Context
import android.os.Build
import android.os.Environment
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.LinkPulseProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

class TransferServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onWebcamControl: (enabled: Boolean, lens: String, resolution: String, micEnabled: Boolean) -> Unit,
) {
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
                        runCatching {
                            client.tcpNoDelay = true
                            client.soTimeout = 60_000
                        }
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
            val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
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

                method == "GET" && path == "/api/info" -> {
                    val battery = FileBrowser.realBatteryPct(context)
                    val storage = FileBrowser.realStorageStats()
                    val obj = JSONObject().apply {
                        put("name", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                        put("model", Build.MODEL)
                        put("platform", "android")
                        put("has_all_files_access", FileBrowser.hasAllFilesAccess())
                        if (battery != null) put("battery_pct", battery)
                        if (storage != null) {
                            put("free_bytes", storage.first)
                            put("total_bytes", storage.second)
                        }
                    }
                    writeJson(out, "200 OK", obj)
                }

                method == "GET" && path == "/api/stats" -> {
                    val showHidden = query["show_hidden"] != "false"
                    val root = Environment.getExternalStorageDirectory()
                    val counts = mutableMapOf(
                        FileCategory.PHOTOS to (0L to 0L),
                        FileCategory.VIDEOS to (0L to 0L),
                        FileCategory.AUDIO to (0L to 0L),
                        FileCategory.DOCUMENTS to (0L to 0L),
                        FileCategory.HIDDEN to (0L to 0L),
                    )
                    val queue = ArrayDeque<Pair<File, Int>>()
                    queue.add(root to 0)
                    var scanned = 0
                    while (queue.isNotEmpty() && scanned < 6000) {
                        val (dir, depth) = queue.removeFirst()
                        if (depth > 5) continue
                        val children = dir.listFiles() ?: continue
                        for (file in children) {
                            val hidden = file.isHidden || FileBrowser.isDotfile(file.name)
                            if (hidden && !showHidden) continue
                            if (file.isDirectory) {
                                if (file.name == "proc" || file.name == "sys") continue
                                queue.add(file to depth + 1)
                            } else {
                                scanned++
                                val cat = FileBrowser.classify(file.name, hidden)
                                val (c, b) = counts[cat] ?: (0L to 0L)
                                counts[cat] = (c + 1L) to (b + file.length())
                            }
                        }
                    }
                    fun statJson(cat: FileCategory): JSONObject {
                        val (c, b) = counts[cat] ?: (0L to 0L)
                        return JSONObject().put("count", c).put("bytes", b)
                    }
                    val obj = JSONObject()
                        .put("photos", statJson(FileCategory.PHOTOS))
                        .put("videos", statJson(FileCategory.VIDEOS))
                        .put("audio", statJson(FileCategory.AUDIO))
                        .put("documents", statJson(FileCategory.DOCUMENTS))
                        .put("hidden", statJson(FileCategory.HIDDEN))
                    writeJson(out, "200 OK", obj)
                }

                method == "GET" && path == "/api/files" -> {
                    val showHidden = query["show_hidden"] != "false"
                    val dirPath = query["path"]
                    val cat = when (query["category"]?.lowercase()) {
                        "photos" -> FileCategory.PHOTOS
                        "videos" -> FileCategory.VIDEOS
                        "audio" -> FileCategory.AUDIO
                        "documents" -> FileCategory.DOCUMENTS
                        "hidden" -> FileCategory.HIDDEN
                        else -> null
                    }
                    val targetDir = if (!dirPath.isNullOrBlank()) File(dirPath) else Environment.getExternalStorageDirectory()
                    val entries = if (cat != null && dirPath.isNullOrBlank()) {
                        FileBrowser.scanByCategory(cat, showHidden)
                    } else {
                        FileBrowser.listDirectory(targetDir, showHidden, cat)
                    }
                    val arr = JSONArray()
                    entries.forEach { entry ->
                        arr.put(
                            JSONObject()
                                .put("name", entry.name)
                                .put("path", entry.absolutePath)
                                .put("is_dir", entry.isDir)
                                .put("is_hidden", entry.isHidden)
                                .put("category", entry.category.name.lowercase())
                                .put("size_bytes", entry.sizeBytes)
                                .put("modified_ms", entry.modifiedMs)
                                .put("mime_type", "application/octet-stream")
                        )
                    }
                    val parent = targetDir.parentFile?.absolutePath
                    writeJson(
                        out,
                        "200 OK",
                        JSONObject().apply {
                            put("path", targetDir.absolutePath)
                            if (parent != null) put("parent", parent) else put("parent", JSONObject.NULL)
                            put("show_hidden", showHidden)
                            put("entries", arr)
                        }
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

                method == "POST" && path == "/api/upload" -> {
                    val contentLen = headers["content-length"]?.toLongOrNull() ?: 0L
                    val offset = headers["x-offset"]?.toLongOrNull() ?: 0L
                    val rawName = headers["x-file-name"]?.let { URLDecoder.decode(it, "UTF-8") } ?: "upload.bin"
                    val safeName = File(rawName).name.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "upload.bin"
                    val destFile = File(FileBrowser.receiveDirectory(), safeName)
                    RandomAccessFile(destFile, "rw").use { raf ->
                        if (offset == 0L) raf.setLength(0L) else raf.seek(offset)
                        val buf = ByteArray(LinkPulseProtocol.CHUNK_SIZE_BYTES)
                        var remaining = contentLen
                        while (remaining > 0L) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (n <= 0) break
                            raf.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    writeJson(
                        out,
                        "200 OK",
                        JSONObject()
                            .put("name", safeName)
                            .put("received_bytes", destFile.length())
                            .put("complete", true)
                    )
                }

                method == "POST" && path == "/api/webcam/start" -> {
                    val len = headers["content-length"]?.toIntOrNull()?.coerceAtMost(8192) ?: 0
                    val body = ByteArray(len)
                    if (len > 0) input.read(body)
                    val obj = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull()
                    val lens = obj?.optString("lens", "rear") ?: "rear"
                    val res = obj?.optString("resolution", "720p") ?: "720p"
                    val mic = obj?.optBoolean("mic_enabled", false) ?: false
                    onWebcamControl(true, lens, res, mic)
                    writeJson(out, "200 OK", JSONObject().put("streaming", true).put("lens", lens).put("resolution", res))
                }

                method == "POST" && path == "/api/webcam/stop" -> {
                    onWebcamControl(false, "rear", "720p", false)
                    writeJson(out, "200 OK", JSONObject().put("streaming", false))
                }

                else -> writeJson(out, "404 Not Found", JSONObject().put("error", "Unknown route"))
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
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
