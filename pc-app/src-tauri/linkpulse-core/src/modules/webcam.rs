use super::FeatureModule;
use crate::protocol::ModuleStatus;
use std::sync::atomic::{AtomicBool, Ordering};

/// Phase 2 pluggable CameraX video + PCM microphone bridge (TCP :47780).
pub struct WebcamMicModule {
    active: AtomicBool,
}

impl WebcamMicModule {
    pub fn new() -> Self {
        Self {
            active: AtomicBool::new(false),
        }
    }
}

impl FeatureModule for WebcamMicModule {
    fn id(&self) -> &'static str {
        "webcam_mic"
    }

    fn name(&self) -> &'static str {
        "Webcam & Mic Stream"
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
                "Listening on reserved port :47780 (Phase 2)".into()
            } else {
                "Ready for CameraX H.264/MJPEG + PCM audio stream".into()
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
