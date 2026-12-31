use super::FeatureModule;
use crate::protocol::ModuleStatus;
use std::sync::atomic::{AtomicBool, Ordering};

/// Phase 4 placeholder (PC Remote media controls, wireless trackpad, Lock PC & Internet relay).
pub struct PcRemoteModule {
    active: AtomicBool,
}

impl Default for PcRemoteModule {
    fn default() -> Self {
        Self::new()
    }
}

impl PcRemoteModule {
    pub fn new() -> Self {
        Self {
            active: AtomicBool::new(false),
        }
    }
}

impl FeatureModule for PcRemoteModule {
    fn id(&self) -> &'static str {
        "pc_remote"
    }

    fn name(&self) -> &'static str {
        "PC Remote & Internet Relay"
    }

    fn phase(&self) -> u8 {
        4
    }

    fn status(&self) -> ModuleStatus {
        let on = self.active.load(Ordering::Relaxed);
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 4,
            state: if on { "armed".into() } else { "standby".into() },
            summary: "Reserved for Phase 4 (Media/Trackpad/Lock PC & Internet relay)".into(),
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
