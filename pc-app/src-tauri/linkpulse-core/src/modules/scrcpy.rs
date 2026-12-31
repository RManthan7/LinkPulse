use super::FeatureModule;
use crate::protocol::{ModuleStatus, ScrcpyDeviceStatus};
use std::collections::HashMap;
use std::process::{Child, Stdio};
use std::sync::{Arc, Mutex};

/// Phase 2 real Scrcpy mirroring & control manager supporting multiple phones simultaneously.
#[derive(Clone)]
pub struct ScrcpyMirrorModule {
    sessions: Arc<Mutex<HashMap<String, ActiveScrcpy>>>,
}

struct ActiveScrcpy {
    child: Child,
    preset: String,
    serial: String,
}

impl Default for ScrcpyMirrorModule {
    fn default() -> Self {
        Self::new()
    }
}

impl ScrcpyMirrorModule {
    pub fn new() -> Self {
        Self {
            sessions: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn build_command_args(serial: &str, preset: &str, device_name: &str) -> Vec<String> {
        Self::build_command_args_ext(serial, preset, device_name, None, false, false, false)
    }

    pub fn build_command_args_ext(
        serial: &str,
        preset: &str,
        device_name: &str,
        start_app: Option<&str>,
        new_display: bool,
        turn_screen_off: bool,
        otg_only: bool,
    ) -> Vec<String> {
        if otg_only {
            // Pure HID Mouse & Keyboard control over USB (zero video lag)
            return vec![
                "-s".to_string(),
                serial.to_string(),
                "--otg".to_string(),
                format!("--window-title=LinkPulse OTG — {device_name}"),
            ];
        }
        let (max_size, bit_rate, max_fps) = match preset {
            "eco" => (Some(720), "4M", 30),
            "sharp" => (None, "12M", 60),
            _ => (Some(1080), "8M", 60), // balanced
        };
        let mut args = vec!["-s".to_string(), serial.to_string()];
        if let Some(sz) = max_size {
            args.push(format!("--max-size={sz}"));
        }
        args.push(format!("--video-bit-rate={bit_rate}"));
        args.push(format!("--max-fps={max_fps}"));
        args.push("--no-audio".into());
        // Keep phone awake / USB session alive when screen turns off
        args.push("--stay-awake".into());
        args.push("--power-off-on-close=false".into());
        if turn_screen_off {
            args.push("--turn-screen-off".into());
        }
        if let Some(pkg) = start_app.map(str::trim).filter(|p| !p.is_empty()) {
            args.push(format!("--start-app={pkg}"));
            if new_display {
                args.push("--new-display=1080x2400".into());
            }
            args.push(format!("--window-title=LinkPulse App — {pkg}"));
        } else {
            args.push(format!("--window-title=LinkPulse — {device_name}"));
        }
        args
    }

    pub fn start_for_device(
        &self,
        device_id: &str,
        serial: &str,
        device_name: &str,
        preset: &str,
    ) -> Result<ScrcpyDeviceStatus, String> {
        self.start_for_device_ext(device_id, serial, device_name, preset, None, false, false, false)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn start_for_device_ext(
        &self,
        device_id: &str,
        serial: &str,
        device_name: &str,
        preset: &str,
        start_app: Option<&str>,
        new_display: bool,
        turn_screen_off: bool,
        otg_only: bool,
    ) -> Result<ScrcpyDeviceStatus, String> {
        // Stop existing session for this device if already running
        let _ = self.stop_for_device(device_id);

        let scrcpy_bin = crate::adb::resolve_tool_path("scrcpy");
        let args = Self::build_command_args_ext(
            serial,
            preset,
            device_name,
            start_app,
            new_display,
            turn_screen_off,
            otg_only,
        );
        let child = crate::adb::silent_std_cmd(&scrcpy_bin)
            .args(&args)
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
            .map_err(|e| {
                if e.kind() == std::io::ErrorKind::NotFound {
                    "scrcpy was not found on PATH or standard WinGet/local folders. Install via 'winget install Genymobile.scrcpy' and click Check / Auto-Setup Paths.".to_string()
                } else {
                    format!("Failed to launch scrcpy ({scrcpy_bin}): {e}")
                }
            })?;

        let mut map = self.sessions.lock().unwrap();
        let label = if otg_only { "otg" } else { preset };
        map.insert(
            device_id.to_string(),
            ActiveScrcpy {
                child,
                preset: label.to_string(),
                serial: serial.to_string(),
            },
        );
        let mode_note = if otg_only {
            ", OTG Mouse/Keyboard Only".to_string()
        } else {
            start_app
                .map(str::trim)
                .filter(|p| !p.is_empty())
                .map(|p| format!(", app={p}"))
                .unwrap_or_default()
        };
        Ok(ScrcpyDeviceStatus {
            device_id: device_id.to_string(),
            running: true,
            preset: label.to_string(),
            message: format!("scrcpy active for {device_name} ({serial}, {label}{mode_note})"),
        })
    }

    pub fn stop_for_device(&self, device_id: &str) -> Result<ScrcpyDeviceStatus, String> {
        let mut map = self.sessions.lock().unwrap();
        if let Some(mut sess) = map.remove(device_id) {
            let _ = sess.child.kill();
            let _ = sess.child.wait();
        }
        Ok(ScrcpyDeviceStatus {
            device_id: device_id.to_string(),
            running: false,
            preset: String::new(),
            message: "Mirror stopped".to_string(),
        })
    }

    pub fn status_for_device(&self, device_id: &str) -> ScrcpyDeviceStatus {
        let mut map = self.sessions.lock().unwrap();
        if let Some(sess) = map.get_mut(device_id) {
            match sess.child.try_wait() {
                Ok(None) => {
                    return ScrcpyDeviceStatus {
                        device_id: device_id.to_string(),
                        running: true,
                        preset: sess.preset.clone(),
                        message: format!("scrcpy running ({}, {})", sess.serial, sess.preset),
                    };
                }
                _ => {
                    map.remove(device_id);
                }
            }
        }
        ScrcpyDeviceStatus {
            device_id: device_id.to_string(),
            running: false,
            preset: "balanced".to_string(),
            message: "Idle".to_string(),
        }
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
        let count = self.sessions.lock().unwrap().len();
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 2,
            state: if count > 0 { "active".into() } else { "standby".into() },
            summary: if count > 0 {
                format!("{count} active scrcpy mirror session(s)")
            } else {
                "Ready — launches scrcpy for selected USB/Wi-Fi ADB device".into()
            },
        }
    }

    fn start(&self) -> Result<ModuleStatus, String> {
        Ok(self.status())
    }

    fn stop(&self) -> Result<ModuleStatus, String> {
        let mut map = self.sessions.lock().unwrap();
        for (_, mut sess) in map.drain() {
            let _ = sess.child.kill();
            let _ = sess.child.wait();
        }
        Ok(self.status())
    }
}
