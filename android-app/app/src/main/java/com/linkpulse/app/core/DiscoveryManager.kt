package com.linkpulse.app.core

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.linkpulse.app.data.LinkPulseProtocol
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Phase 1 local discovery combining Android NSD (mDNS `_linkpulse._tcp.`) and
 * lightweight UDP broadcast beacons on port 47777 over Wi-Fi & Hotspot.
 */
class DiscoveryManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPcDiscovered: (PairedPc) -> Unit,
) {
    private var udpJob: Job? = null
    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun start() {
        startUdpDiscovery()
        startNsdDiscovery()
    }

    fun stop() {
        udpJob?.cancel()
        udpJob = null
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
    }

    private fun startUdpDiscovery() {
        if (udpJob?.isActive == true) return
        udpJob = scope.launch(Dispatchers.IO) {
            runCatching {
                DatagramSocket(LinkPulseProtocol.DISCOVERY_UDP_PORT).use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 1500

                    // Periodic lightweight beacon announcing Android companion
                    val txJob = launch {
                        while (isActive) {
                            runCatching {
                                val json = JSONObject()
                                    .put("magic", LinkPulseProtocol.MAGIC)
                                    .put("device_id", "android-${Build.MODEL.lowercase().replace(' ', '-')}")
                                    .put("device_name", Build.MODEL)
                                    .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
                                    .put("device_type", "android")
                                    .put("http_port", LinkPulseProtocol.TRANSFER_HTTP_PORT)
                                    .put("version", "1.0.0")
                                    .put("capabilities", JSONArray(listOf("files", "hidden_files", "chunked_transfer")))
                                    .put("modes", JSONArray(listOf("usb", "wifi", "hotspot")))
                                val bytes = json.toString().toByteArray(Charsets.UTF_8)
                                val packet = DatagramPacket(
                                    bytes,
                                    bytes.size,
                                    InetAddress.getByName("255.255.255.255"),
                                    LinkPulseProtocol.DISCOVERY_UDP_PORT
                                )
                                socket.send(packet)
                            }
                            delay(3_000)
                        }
                    }

                    val buf = ByteArray(4096)
                    val rxPacket = DatagramPacket(buf, buf.size)
                    while (isActive) {
                        runCatching {
                            socket.receive(rxPacket)
                            val payload = String(rxPacket.data, 0, rxPacket.length, Charsets.UTF_8)
                            val obj = JSONObject(payload)
                            if (obj.optString("magic") == LinkPulseProtocol.MAGIC &&
                                obj.optString("device_type") == "windows"
                            ) {
                                onPcDiscovered(
                                    PairedPc(
                                        name = obj.optString("device_name", "WIN11-PC"),
                                        host = rxPacket.address.hostAddress ?: "127.0.0.1",
                                        httpPort = obj.optInt("http_port", LinkPulseProtocol.TRANSFER_HTTP_PORT),
                                        paired = false
                                    )
                                )
                            }
                        }
                    }
                    txJob.cancel()
                }
            }
        }
    }

    private fun startNsdDiscovery() {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = manager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("linkpulse")) {
                    manager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            onPcDiscovered(
                                PairedPc(
                                    name = info.serviceName,
                                    host = host,
                                    httpPort = info.port.takeIf { it > 0 }
                                        ?: LinkPulseProtocol.TRANSFER_HTTP_PORT,
                                    paired = false
                                )
                            )
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(
                LinkPulseProtocol.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        }
    }
}
