use super::FeatureModule;
use crate::protocol::ModuleStatus;
use std::sync::atomic::{AtomicBool, Ordering};

/// Phase 2 pluggable PC Remote (media controls, wireless trackpad, Lock PC) & Internet relay (:47781).
pub struct PcRemoteModule {
    active: AtomicBool,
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
                "Remote input & relay hook armed (Phase 2)".into()
            } else {
                "Ready for Media/Trackpad/Lock PC and TLS relay".into()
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
