pub mod remote;
pub mod scrcpy;
pub mod webcam;

use crate::protocol::ModuleStatus;
use std::sync::Arc;

/// Modular plugin interface for Phase 2 (Scrcpy), Phase 3 (Webcam & Mic), and Phase 4 (PC Remote).
pub trait FeatureModule: Send + Sync {
    fn id(&self) -> &'static str;
    fn name(&self) -> &'static str;
    fn phase(&self) -> u8;
    fn status(&self) -> ModuleStatus;
    fn start(&self) -> Result<ModuleStatus, String>;
    fn stop(&self) -> Result<ModuleStatus, String>;
}

#[derive(Clone)]
pub struct ModuleRegistry {
    pub scrcpy: Arc<scrcpy::ScrcpyMirrorModule>,
    pub webcam: Arc<webcam::WebcamMicModule>,
    pub remote: Arc<remote::PcRemoteModule>,
}

impl Default for ModuleRegistry {
    fn default() -> Self {
        Self::new()
    }
}

impl ModuleRegistry {
    pub fn new() -> Self {
        Self {
            scrcpy: Arc::new(scrcpy::ScrcpyMirrorModule::new()),
            webcam: Arc::new(webcam::WebcamMicModule::new()),
            remote: Arc::new(remote::PcRemoteModule::new()),
        }
    }

    pub fn with_phase2_stubs() -> Self {
        Self::new()
    }

    pub fn list_statuses(&self) -> Vec<ModuleStatus> {
        vec![self.scrcpy.status(), self.webcam.status(), self.remote.status()]
    }

    pub fn set_enabled(&self, id: &str, enabled: bool) -> Result<ModuleStatus, String> {
        let module: Arc<dyn FeatureModule> = match id {
            "scrcpy_mirror" => self.scrcpy.clone(),
            "webcam_mic" => self.webcam.clone(),
            "pc_remote" => self.remote.clone(),
            _ => return Err(format!("Unknown module: {id}")),
        };
        if enabled {
            module.start()
        } else {
            module.stop()
        }
    }
}
