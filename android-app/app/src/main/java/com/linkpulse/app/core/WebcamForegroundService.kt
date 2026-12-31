package com.linkpulse.app.core

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.linkpulse.app.LinkPulseApp
import com.linkpulse.app.MainActivity
import com.linkpulse.app.data.PairedPc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Foreground Service keeping CameraX webcam & 48 kHz microphone streaming alive
 * even when the phone screen turns OFF. Holds a PARTIAL_WAKE_LOCK + WifiLock while active.
 *
 * Strictly checks runtime CAMERA / RECORD_AUDIO permissions before invoking
 * `startForeground` so Android 14/15 (API 34/35) never throws SecurityException.
 */
class WebcamForegroundService : LifecycleService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var streamer: WebcamMicStreamer
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        streamer = WebcamMicStreamer(applicationContext, serviceScope)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val app = application as LinkPulseApp

        when (intent?.action) {
            ACTION_STOP -> {
                stopStreamingAndSelf(app)
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val host = intent.getStringExtra(EXTRA_HOST) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "LinkPulse PC"
                val webcamPort = intent.getIntExtra(EXTRA_WEBCAM_PORT, 47780)
                val lens = intent.getStringExtra(EXTRA_LENS) ?: "rear"
                val resolution = intent.getStringExtra(EXTRA_RES) ?: "720p"
                val wantMic = intent.getBooleanExtra(EXTRA_MIC, true)

                val hasCamera = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                val hasMic = wantMic && ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

                if (!hasCamera && !hasMic) {
                    app.repository.updateWebcamStatus("Grant Camera / Mic permission in Hub first")
                    app.repository.onWebcamServiceStopped()
                    stopSelf()
                    return START_NOT_STICKY
                }

                val notifText = when {
                    hasCamera && hasMic -> "Streaming $resolution $lens camera + mic to $name"
                    hasCamera -> "Streaming $resolution $lens camera to $name (mic denied)"
                    else -> "Streaming 48 kHz microphone to $name"
                }
                val notif = buildNotification(notifText)

                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    var t = 0
                    if (hasCamera) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    if (hasMic) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    t
                } else 0

                val startedFg = runCatching {
                    ServiceCompat.startForeground(this, NOTIF_ID, notif, serviceType)
                }.onFailure { err ->
                    app.repository.updateWebcamStatus("Foreground error: ${err.message}")
                    app.repository.onWebcamServiceStopped()
                    stopSelf()
                }.isSuccess
                if (!startedFg) return START_NOT_STICKY

                acquireLocks()

                val pc = PairedPc(name = name, host = host, webcamPort = webcamPort, paired = true, online = true)
                streamer.start(
                    pc = pc,
                    lens = lens,
                    resolution = resolution,
                    cameraEnabled = hasCamera,
                    micEnabled = hasMic,
                    lifecycleOwner = this
                ) { msg ->
                    app.repository.updateWebcamStatus(msg)
                }
            }
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LinkPulse::WebcamWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L) // 6h safety cap
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "LinkPulse::WebcamWifiLock")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun stopStreamingAndSelf(app: LinkPulseApp) {
        streamer.stop()
        releaseLocks()
        app.repository.onWebcamServiceStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        streamer.stop()
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinkPulse Webcam & Mic",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps camera and microphone streaming alive while screen is off"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WebcamForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("LinkPulse Webcam & Mic")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "linkpulse_webcam"
        const val NOTIF_ID = 4778
        const val ACTION_START = "com.linkpulse.app.WEBCAM_START"
        const val ACTION_STOP = "com.linkpulse.app.WEBCAM_STOP"
        const val EXTRA_HOST = "host"
        const val EXTRA_NAME = "name"
        const val EXTRA_WEBCAM_PORT = "webcam_port"
        const val EXTRA_LENS = "lens"
        const val EXTRA_RES = "resolution"
        const val EXTRA_MIC = "mic"

        fun start(context: Context, pc: PairedPc, lens: String, resolution: String, micEnabled: Boolean) {
            val intent = Intent(context, WebcamForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_HOST, pc.host)
                putExtra(EXTRA_NAME, pc.name)
                putExtra(EXTRA_WEBCAM_PORT, pc.webcamPort)
                putExtra(EXTRA_LENS, lens)
                putExtra(EXTRA_RES, resolution)
                putExtra(EXTRA_MIC, micEnabled)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WebcamForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
