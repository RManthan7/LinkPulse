package com.linkpulse.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-latency raw binary JPEG + 48 kHz mono PCM16 streamer tuned for 20-30 fps.
 * Uses `OUTPUT_IMAGE_FORMAT_RGBA_8888` + `toBitmap()` (stride-safe on Xiaomi/Redmi)
 * with a reused ByteArrayOutputStream on a dedicated encoder thread (zero GC churn).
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
    private val encodeExecutor = Executors.newSingleThreadExecutor()
    private val jpegBuffer = ByteArrayOutputStream(96 * 1024)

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
        lifecycleOwner: LifecycleOwner,
        onStatus: (String) -> Unit,
    ) {
        stop()
        running.set(true)
        streamJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val sock = Socket()
                sock.tcpNoDelay = true
                sock.sendBufferSize = 256 * 1024
                sock.connect(InetSocketAddress(pc.host, pc.webcamPort), 5000)
                sock.soTimeout = 10_000
                socket = sock
                output = DataOutputStream(sock.getOutputStream())

                val hello = JSONObject()
                    .put("device_id", "android-${Build.MODEL.lowercase().replace(' ', '-')}")
                    .put("lens", lens)
                    .put("resolution", resolution)
                    .put("sample_rate", 48_000)
                    .toString()
                    .toByteArray(Charsets.UTF_8)
                sendFrame(FRAME_META_JSON, hello, hello.size)

                launch(Dispatchers.Main) {
                    bindCameraX(lifecycleOwner, lens, resolution, onStatus)
                }
                if (micEnabled) {
                    startAudio48k()
                }
                val resLabel = if (resolution == "1080p") "720p HD" else "640x480"
                onStatus("Live $resLabel $lens → ${pc.host}:${pc.webcamPort}")
            }.onFailure { err ->
                running.set(false)
                onStatus("Stream error: ${err.message}")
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
                // Default fast 640x480 (smooth 25-30 fps); optional 1280x720 HD
                val targetSize = if (resolution == "1080p") Size(1280, 720) else Size(640, 480)
                val selector = if (lens == "front") {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                val resSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(targetSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                    )
                    .build()

                val isFront = lens == "front"
                // JPEG quality 58 (fast 640x480) / 64 (HD) for smooth high-fps TCP streaming
                val jpegQuality = if (resolution == "1080p") 64 else 58

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { ia ->
                        var lastSentMs = 0L
                        val encoding = AtomicBoolean(false)
                        ia.setAnalyzer(cameraExecutor) { proxy ->
                            val now = System.currentTimeMillis()
                            // ~30 fps cap (30 ms spacing); immediately drop if previous frame is still encoding
                            if (!running.get() || now - lastSentMs < 30L || !encoding.compareAndSet(false, true)) {
                                proxy.close()
                                return@setAnalyzer
                            }
                            lastSentMs = now
                            val rotation = proxy.imageInfo.rotationDegrees
                            val rawBitmap = runCatching { proxy.toBitmap() }.getOrNull()
                            proxy.close()

                            if (rawBitmap == null) {
                                encoding.set(false)
                                return@setAnalyzer
                            }

                            encodeExecutor.execute {
                                var transformed: Bitmap? = null
                                try {
                                    val finalBmp = if (rotation != 0 || isFront) {
                                        val m = Matrix()
                                        if (rotation != 0) m.postRotate(rotation.toFloat())
                                        if (isFront) m.postScale(-1f, 1f)
                                        transformed = Bitmap.createBitmap(
                                            rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, m, false
                                        )
                                        transformed
                                    } else {
                                        rawBitmap
                                    }
                                    jpegBuffer.reset()
                                    finalBmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegBuffer)
                                    val data = jpegBuffer.toByteArray()
                                    if (running.get() && data.isNotEmpty()) {
                                        runCatching { sendFrame(FRAME_VIDEO_JPEG, data, data.size) }
                                    }
                                } finally {
                                    if (transformed != null && transformed !== rawBitmap) transformed.recycle()
                                    rawBitmap.recycle()
                                    encoding.set(false)
                                }
                            }
                        }
                    }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, analysis)
            }.onFailure { err ->
                onStatus("CameraX error: ${err.message}")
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
                val buf = ByteArray(3840)
                while (isActive && running.get()) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) {
                        sendFrame(FRAME_AUDIO_PCM, buf, read)
                    }
                }
            }
        }
    }

    @Synchronized
    private fun sendFrame(tag: Byte, payload: ByteArray, length: Int) {
        val dos = output ?: return
        dos.writeByte(tag.toInt())
        dos.writeInt(length)
        dos.write(payload, 0, length)
        dos.flush()
    }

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
