package com.linkpulse.app.core

import android.content.Context
import android.os.Build
import com.linkpulse.app.data.LinkPulseProtocol
import com.linkpulse.app.data.PairedPc
import com.linkpulse.app.data.PairingQrPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object PairingClient {

    fun parseQrPayload(raw: String): PairingQrPayload? = runCatching {
        val obj = JSONObject(raw)
        if (obj.optInt("v", 0) != 1) return null
        PairingQrPayload(
            v = 1,
            name = obj.optString("name", "LinkPulse PC"),
            host = obj.getString("host"),
            port = obj.optInt("port", LinkPulseProtocol.TRANSFER_HTTP_PORT),
            pin = obj.getString("pin"),
            usbPort = obj.optInt("usb_port", LinkPulseProtocol.ADB_REVERSE_PORT),
            webcamPort = obj.optInt("webcam_port", LinkPulseProtocol.WEBCAM_TCP_PORT),
            remotePort = obj.optInt("remote_port", LinkPulseProtocol.REMOTE_PORT),
            tunnelUrl = if (obj.isNull("tunnel_url")) null else obj.optString("tunnel_url").ifBlank { null },
            token = obj.optString("token", "")
        )
    }.getOrNull()

    suspend fun pairWithPin(
        context: Context,
        host: String,
        port: Int,
        pin: String,
        deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    ): Result<PairedPc> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPin = pin.replace("-", "").replace(" ", "")
            require(cleanPin.length == 6 && cleanPin.all { it.isDigit() }) {
                "Enter a valid 6-digit PIN"
            }
            val url = URL("http://$host:$port/api/pair")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            val battery = FileBrowser.realBatteryPct(context)
            val storage = FileBrowser.realStorageStats()
            val body = JSONObject().apply {
                put("pin", cleanPin)
                put("device_id", "android-${Build.MODEL.lowercase().replace(' ', '-')}")
                put("device_name", deviceName)
                put("platform", "android")
                if (battery != null) put("battery_pct", battery)
                if (storage != null) {
                    put("free_bytes", storage.first)
                    put("total_bytes", storage.second)
                }
            }.toString()

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            val res = JSONObject(text)
            if (code in 200..299 && res.optBoolean("paired", false)) {
                PairedPc(
                    name = res.optString("peer_name", "LinkPulse PC"),
                    host = host,
                    httpPort = res.optInt("http_port", port),
                    webcamPort = res.optInt("webcam_port", LinkPulseProtocol.WEBCAM_TCP_PORT),
                    remotePort = res.optInt("remote_port", LinkPulseProtocol.REMOTE_PORT),
                    tunnelUrl = if (res.isNull("tunnel_url")) null else res.optString("tunnel_url").ifBlank { null },
                    sessionToken = res.optString("session_token"),
                    paired = true,
                    online = true
                )
            } else {
                error(res.optString("message", "Pairing rejected (HTTP $code)"))
            }
        }
    }
}
