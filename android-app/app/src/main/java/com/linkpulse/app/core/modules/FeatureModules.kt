package com.linkpulse.app.core.modules

/**
 * Modular Phase 2 plugin interfaces so Scrcpy mirroring, CameraX webcam/mic streaming,
 * and Internet remote control plug in cleanly without changing Phase 1 core.
 */
interface FeatureModule {
    val id: String
    val name: String
    val enabled: Boolean
    fun setEnabled(enable: Boolean)
}

class WebcamMicModule : FeatureModule {
    override val id = "webcam_mic"
    override val name = "Webcam & Mic"
    override var enabled: Boolean = true
        private set

    override fun setEnabled(enable: Boolean) {
        enabled = enable
        // Phase 2 hook: bind CameraX ImageAnalysis / VideoCapture + AudioRecord to TCP :47780
    }
}

class AppMirrorModule : FeatureModule {
    override val id = "app_mirror"
    override val name = "Allow App Mirror"
    override var enabled: Boolean = true
        private set

    override fun setEnabled(enable: Boolean) {
        enabled = enable
        // Phase 2 hook: permit Scrcpy ADB control session from paired WIN11-PC
    }
}

class RemoteAccessModule : FeatureModule {
    override val id = "remote_access"
    override val name = "Internet Remote"
    override var enabled: Boolean = false
        private set

    override fun setEnabled(enable: Boolean) {
        enabled = enable
        // Phase 2 hook: open TLS WebSocket relay to port :47781
    }
}
