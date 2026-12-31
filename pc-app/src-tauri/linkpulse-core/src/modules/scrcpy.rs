use super::FeatureModule;
use crate::protocol::ModuleStatus;
use std::sync::atomic::{AtomicBool, Ordering};

/// Phase 2 pluggable Scrcpy mirroring & control bridge.
/// Keeps low-RAM presets (720p/1080p, 4-8 Mbps, 30-60 fps) tuned for Intel i3-2130.
pub struct ScrcpyMirrorModule {
    active: AtomicBool,
}

impl ScrcpyMirrorModule {
    pub fn new() -> Self {
        Self {
            active: AtomicBool::new(false),
        }
    }

    pub fn build_command_args(serial: &str, max_size: u16, bit_rate: &str, max_fps: u8) -> Vec<String> {
        vec![
            "-s".into(),
            serial.into(),
            format!("--max-size={max_size}"),
            format!("--video-bit-rate={bit_rate}"),
            format!("--max-fps={max_fps}"),
            "--no-audio".into(),
            "--window-title=LinkPulse Mirror".into(),
        ]
    }
}

impl FeatureModule for ScrcpyMirrorModule {
    fn id(&self) -> &'static str {
        "scrcpy_mirror"
    }

    fn name(&self) -> &'static str {
        "App Mirror & Control (Scrcpy)"
    }

    fn phase(&self) -> u8 {
        2
    }

    fn status(&self) -> ModuleStatus {
        let on = self.active.load(Ordering::Relaxed);
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 2,
            state: if on { "armed".into() } else { "standby".into() },
            summary: if on {
                "Scrcpy bridge armed (Phase 2 subprocess launcher)".into()
            } else {
                "Ready for Phase 2 Scrcpy binary integration".into()
            },
        }
    }

    fn start(&self) -> Result<ModuleStatus, String> {
        self.active.store(true, Ordering::Relaxed);
        Ok(self.status())
    }

    fn stop(&self) -> Result<ModuleStatus, String> {
        self.active.store(false, Ordering::Relaxed);
        Ok(self.status())
    }
}
