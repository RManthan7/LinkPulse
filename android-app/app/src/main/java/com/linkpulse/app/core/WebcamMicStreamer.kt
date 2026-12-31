package com.linkpulse.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.linkpulse.app.data.LinkPulseProtocol
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phase 3 real CameraX live JPEG video + 48 kHz mono PCM16 AudioRecord streamer.
 * Wire protocol matches PC `linkpulse-core/src/modules/webcam.rs`:
 *   [tag: 1 byte (0x01=JPEG, 0x02=PCM16, 0x03=JSON meta)][len: 4 bytes BE][payload]
 */
class WebcamMicStreamer(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val running = AtomicBoolean(false)
    private var streamJob: Job? = null
    private var audioJob: Job? = null
    private var socket: Socket? = null
    private var output: DataOutputStream? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var audioRecord: AudioRecord? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val FRAME_VIDEO_JPEG: Byte = 0x01
    private val FRAME_AUDIO_PCM: Byte = 0x02
    private val FRAME_META_JSON: Byte = 0x03

    fun isRunning(): Boolean = running.get()

    @SuppressLint("MissingPermission")
    fun start(
        pc: PairedPc,
        lens: String,
        resolution: String,
        micEnabled: Boolean,
        lifecycleOwner: LifecycleOwner?,
        onStatus: (String) -> Unit,
    ) {
        stop()
        running.set(true)
        streamJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val sock = Socket(pc.host, pc.webcamPort)
                sock.tcpNoDelay = true
                socket = sock
                val dos = DataOutputStream(sock.getOutputStream())
                output = dos

                val hello = JSONObject()
                    .put("device_id", "android-${Build.MODEL.lowercase().replace(' ', '-')}")
                    .put("lens", lens)
                    .put("resolution", resolution)
                    .put("sample_rate", 48_000)
                    .toString()
                    .toByteArray(Charsets.UTF_8)
                sendFrame(FRAME_META_JSON, hello)

                if (lifecycleOwner != null) {
                    launch(Dispatchers.Main) {
                        bindCameraX(lifecycleOwner, lens, resolution, onStatus)
                    }
                }
                if (micEnabled) {
                    startAudio48k()
                }
                onStatus("Streaming $resolution $lens camera to ${pc.host}:${pc.webcamPort}")
            }.onFailure { err ->
                running.set(false)
                onStatus("Webcam stream error: ${err.message}")
            }
        }
    }

    private fun bindCameraX(
        lifecycleOwner: LifecycleOwner,
        lens: String,
        resolution: String,
        onStatus: (String) -> Unit,
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                cameraProvider = provider
                val targetSize = if (resolution == "1080p") Size(1280, 720) else Size(640, 480)
                val selector = if (lens == "front") {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(targetSize)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { ia ->
                        var lastSentMs = 0L
                        ia.setAnalyzer(cameraExecutor) { proxy ->
                            val now = System.currentTimeMillis()
                            // Cap ~15 fps JPEG to keep CPU/battery cool on mid-range phones & i3-2130
                            if (running.get() && now - lastSentMs >= 66L) {
                                lastSentMs = now
                                yuvImageProxyToJpeg(proxy, if (resolution == "1080p") 72 else 60)?.let { jpg ->
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { sendFrame(FRAME_VIDEO_JPEG, jpg) }
                                    }
                                }
                            }
                            proxy.close()
                        }
                    }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, analysis)
            }.onFailure { err ->
                onStatus("CameraX bind failed: ${err.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    @SuppressLint("MissingPermission")
    private fun startAudio48k() {
        audioJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val sampleRate = 48_000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(3840)

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                audioRecord = rec
                rec.startRecording()
                val buf = ByteArray(3840) // 40 ms chunks at 48 kHz mono PCM16
                while (isActive && running.get()) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) {
                        sendFrame(FRAME_AUDIO_PCM, if (read == buf.size) buf else buf.copyOf(read))
                    }
                }
            }
        }
    }

    @Synchronized
    private fun sendFrame(tag: Byte, payload: ByteArray) {
        val dos = output ?: return
        dos.writeByte(tag.toInt())
        dos.writeInt(payload.size)
        dos.write(payload)
        dos.flush()
    }

    private fun yuvImageProxyToJpeg(proxy: ImageProxy, quality: Int): ByteArray? = runCatching {
        val yBuffer = proxy.planes[0].buffer
        val uBuffer = proxy.planes[1].buffer
        val vBuffer = proxy.planes[2].buffer
        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()
        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)
        val yuv = YuvImage(nv21, ImageFormat.NV21, proxy.width, proxy.height, null)
        val out = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, proxy.width, proxy.height), quality, out)
        out.toByteArray()
    }.getOrNull()

    fun stop() {
        running.set(false)
        audioJob?.cancel()
        audioJob = null
        streamJob?.cancel()
        streamJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        cameraProvider?.let { prov ->
            ContextCompat.getMainExecutor(context).execute {
                runCatching { prov.unbindAll() }
            }
        }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        output = null
        socket = null
    }
}
