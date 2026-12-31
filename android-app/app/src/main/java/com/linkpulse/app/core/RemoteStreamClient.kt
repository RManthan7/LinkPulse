package com.linkpulse.app.core

import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * Zero-lag 60Hz (16ms batched) binary remote trackpad client.
 * - Uses direct token-authenticated UDP (`:47781`) over Wi-Fi/Hotspot (zero head-of-line blocking).
 * - Uses persistent TCP (`tcpNoDelay = true`) over USB ADB (`127.0.0.1:47781`).
 * - Measures real RTT (ms) via lightweight OP_PING echo every 1.5s for LinkPulse AI Optimizer.
 */
class RemoteStreamClient(
    private val scope: CoroutineScope,
    private val onLatency: (latencyMs: Long?, transport: String) -> Unit,
) {
    private val targetPc = AtomicReference<PairedPc?>(null)
    private var flushJob: Job? = null
    private var pingJob: Job? = null
    private var recvJob: Job? = null

    private var udpSocket: DatagramSocket? = null
    private var tcpSocket: Socket? = null
    private var tcpOut: DataOutputStream? = null
    private var tcpIn: DataInputStream? = null

    private val lock = Any()
    private var moveDx = 0f
    private var moveDy = 0f
    private var scrollDx = 0f
    private var scrollDy = 0f

    private val currentMode = AtomicReference("Wi-Fi")

    fun updateTarget(pc: PairedPc?, modeLabel: String = "Wi-Fi") {
        val prev = targetPc.getAndSet(pc)
        val prevMode = currentMode.getAndSet(modeLabel)
        if (prev?.host == pc?.host &&
            prev?.remotePort == pc?.remotePort &&
            prev?.sessionToken == pc?.sessionToken &&
            prevMode == modeLabel
        ) {
            return
        }
        stop()
        if (pc != null) start(pc, modeLabel)
    }

    private fun start(pc: PairedPc, modeLabel: String) {
        val useTcp = pc.host == "127.0.0.1"
        val transportLabel = if (useTcp) "TCP USB" else "UDP $modeLabel"
        onLatency(null, transportLabel)

        flushJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                var dx: Float
                var dy: Float
                var sdx: Float
                var sdy: Float
                synchronized(lock) {
                    dx = moveDx; dy = moveDy; moveDx = 0f; moveDy = 0f
                    sdx = scrollDx; sdy = scrollDy; scrollDx = 0f; scrollDy = 0f
                }
                if (dx != 0f || dy != 0f) {
                    sendFrame(pc, useTcp, buildFloatPair(OP_MOVE, pc, dx, dy))
                }
                if (sdx != 0f || sdy != 0f) {
                    sendFrame(pc, useTcp, buildFloatPair(OP_SCROLL, pc, sdx, sdy))
                }
                delay(16L) // ~60 Hz batching
            }
        }

        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val now = System.currentTimeMillis()
                sendFrame(pc, useTcp, buildPing(pc, now))
                delay(1500L)
            }
        }

        recvJob = scope.launch(Dispatchers.IO) {
            if (useTcp) {
                while (isActive) {
                    runCatching {
                        val s = Socket(pc.host, pc.remotePort).apply {
                            tcpNoDelay = true
                            soTimeout = 4000
                        }
                        synchronized(lock) {
                            tcpSocket = s
                            tcpOut = DataOutputStream(s.getOutputStream())
                            tcpIn = DataInputStream(s.getInputStream())
                        }
                        val input = tcpIn!!
                        while (isActive) {
                            val len = input.readUnsignedShort()
                            if (len <= 0 || len > 512) break
                            val buf = ByteArray(len)
                            input.readFully(buf)
                            handleReply(buf, transportLabel)
                        }
                    }.onFailure {
                        onLatency(null, transportLabel)
                        closeSockets()
                        delay(1000L)
                    }
                }
            } else {
                runCatching {
                    val sock = DatagramSocket().apply { soTimeout = 4000 }
                    synchronized(lock) { udpSocket = sock }
                    val buf = ByteArray(128)
                    val pkt = DatagramPacket(buf, buf.size)
                    while (isActive) {
                        runCatching {
                            sock.receive(pkt)
                            handleReply(buf.copyOf(pkt.length), transportLabel)
                        }
                    }
                }.onFailure {
                    onLatency(null, transportLabel)
                }
            }
        }
    }

    private fun handleReply(buf: ByteArray, transport: String) {
        if (buf.size >= 9 && buf[0] == OP_PING) {
            val sentMs = ByteBuffer.wrap(buf, 1, 8).order(ByteOrder.LITTLE_ENDIAN).long
            val rtt = (System.currentTimeMillis() - sentMs).coerceAtLeast(0L)
            onLatency(rtt, transport)
        }
    }

    fun addMove(dx: Float, dy: Float) {
        synchronized(lock) {
            moveDx += dx
            moveDy += dy
        }
    }

    fun addScroll(dx: Float, dy: Float) {
        synchronized(lock) {
            scrollDx += dx
            scrollDy += dy
        }
    }

    fun sendClick(button: Int) {
        val pc = targetPc.get() ?: return
        val useTcp = pc.host == "127.0.0.1"
        scope.launch(Dispatchers.IO) {
            sendFrame(pc, useTcp, buildByte(OP_CLICK, pc, button.toByte()))
        }
    }

    fun sendMouseDown(button: Int) {
        val pc = targetPc.get() ?: return
        val useTcp = pc.host == "127.0.0.1"
        scope.launch(Dispatchers.IO) {
            sendFrame(pc, useTcp, buildByte(OP_MOUSE_DOWN, pc, button.toByte()))
        }
    }

    fun sendMouseUp(button: Int) {
        val pc = targetPc.get() ?: return
        val useTcp = pc.host == "127.0.0.1"
        scope.launch(Dispatchers.IO) {
            sendFrame(pc, useTcp, buildByte(OP_MOUSE_UP, pc, button.toByte()))
        }
    }

    private fun sendFrame(pc: PairedPc, useTcp: Boolean, frame: ByteArray) {
        runCatching {
            if (useTcp) {
                synchronized(lock) {
                    val out = tcpOut ?: return
                    out.writeShort(frame.size)
                    out.write(frame)
                    out.flush()
                }
            } else {
                val sock = udpSocket ?: return
                val addr = InetAddress.getByName(pc.host)
                sock.send(DatagramPacket(frame, frame.size, addr, pc.remotePort))
            }
        }
    }

    private fun tokenBytes(pc: PairedPc): ByteArray =
        (pc.sessionToken ?: "").toByteArray(Charsets.UTF_8)

    private fun buildFloatPair(op: Byte, pc: PairedPc, a: Float, b: Float): ByteArray {
        val tok = tokenBytes(pc)
        return ByteBuffer.allocate(1 + tok.size + 1 + 8).order(ByteOrder.LITTLE_ENDIAN)
            .put(tok.size.toByte())
            .put(tok)
            .put(op)
            .putFloat(a)
            .putFloat(b)
            .array()
    }

    private fun buildByte(op: Byte, pc: PairedPc, value: Byte): ByteArray {
        val tok = tokenBytes(pc)
        return ByteBuffer.allocate(1 + tok.size + 1 + 1).order(ByteOrder.LITTLE_ENDIAN)
            .put(tok.size.toByte())
            .put(tok)
            .put(op)
            .put(value)
            .array()
    }

    private fun buildPing(pc: PairedPc, tsMs: Long): ByteArray {
        val tok = tokenBytes(pc)
        return ByteBuffer.allocate(1 + tok.size + 1 + 8).order(ByteOrder.LITTLE_ENDIAN)
            .put(tok.size.toByte())
            .put(tok)
            .put(OP_PING)
            .putLong(tsMs)
            .array()
    }

    private fun closeSockets() {
        synchronized(lock) {
            runCatching { udpSocket?.close() }
            runCatching { tcpOut?.close() }
            runCatching { tcpIn?.close() }
            runCatching { tcpSocket?.close() }
            udpSocket = null
            tcpOut = null
            tcpIn = null
            tcpSocket = null
        }
    }

    fun stop() {
        flushJob?.cancel(); flushJob = null
        pingJob?.cancel(); pingJob = null
        recvJob?.cancel(); recvJob = null
        closeSockets()
    }

    companion object {
        const val OP_MOVE: Byte = 0x01
        const val OP_SCROLL: Byte = 0x02
        const val OP_CLICK: Byte = 0x03
        const val OP_MOUSE_DOWN: Byte = 0x04
        const val OP_MOUSE_UP: Byte = 0x05
        const val OP_PING: Byte = 0x06
    }
}
