package com.linkpulse.app.core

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

/**
 * Parses QR code JSON payloads and performs the 6-digit PIN handshake against
 * the PC Desktop Hub over Wi-Fi, Hotspot, or USB ADB reverse tunnel (`127.0.0.1:47779`).
 */
object PairingClient {

    fun parseQrPayload(raw: String): PairingQrPayload? = runCatching {
        val obj = JSONObject(raw)
        if (obj.optInt("v", 0) != 1) return null
        PairingQrPayload(
            v = 1,
            name = obj.optString("name", "WIN11-PC"),
            host = obj.getString("host"),
            port = obj.optInt("port", LinkPulseProtocol.TRANSFER_HTTP_PORT),
            pin = obj.getString("pin"),
            usbPort = obj.optInt("usb_port", LinkPulseProtocol.ADB_REVERSE_PORT),
            token = obj.optString("token", "")
        )
    }.getOrNull()

    suspend fun pairWithPin(
        host: String,
        port: Int,
        pin: String,
        deviceName: String = Build.MODEL,
    ): Result<PairedPc> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPin = pin.replace("-", "").replace(" ", "")
            require(cleanPin.length == 6 && cleanPin.all { it.isDigit() }) {
                "Enter a 6-digit PIN"
            }
            val url = URL("http://$host:$port/api/pair")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3500
                readTimeout = 3500
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject()
                .put("pin", cleanPin)
                .put("device_id", "android-${Build.MODEL.lowercase().replace(' ', '-')}")
                .put("device_name", deviceName)
                .put("platform", "android")
                .put("battery_pct", 84)
                .put("free_bytes", 72L * 1024L * 1024L * 1024L)
                .toString()

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            val res = JSONObject(text)
            if (code in 200..299 && res.optBoolean("paired", false)) {
                PairedPc(
                    name = res.optString("peer_name", "WIN11-PC"),
                    host = host,
                    httpPort = res.optInt("http_port", port),
                    sessionToken = res.optString("session_token"),
                    paired = true
                )
            } else {
                error(res.optString("message", "Pairing failed (HTTP $code)"))
            }
        }
    }
}
