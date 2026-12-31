pub mod remote;
pub mod scrcpy;
pub mod webcam;

use crate::protocol::ModuleStatus;
use std::sync::Arc;

/// Modular plugin interface so Phase 2 features plug in cleanly without touching Phase 1 core.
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
    modules: Vec<Arc<dyn FeatureModule>>,
}

impl Default for ModuleRegistry {
    fn default() -> Self {
        Self::with_phase2_stubs()
    }
}

impl ModuleRegistry {
    pub fn with_phase2_stubs() -> Self {
        Self {
            modules: vec![
                Arc::new(scrcpy::ScrcpyMirrorModule::new()),
                Arc::new(webcam::WebcamMicModule::new()),
                Arc::new(remote::PcRemoteModule::new()),
            ],
        }
    }

    pub fn list_statuses(&self) -> Vec<ModuleStatus> {
        self.modules.iter().map(|m| m.status()).collect()
    }

    pub fn set_enabled(&self, id: &str, enabled: bool) -> Result<ModuleStatus, String> {
        let Some(module) = self.modules.iter().find(|m| m.id() == id) else {
            return Err(format!("Unknown module: {id}"));
        };
        if enabled {
            module.start()
        } else {
            module.stop()
        }
    }
}
