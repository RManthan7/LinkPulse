use crate::protocol::DeviceInfo;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

/// Persistent JSON store for real paired devices (never seeded with mock devices).
#[derive(Debug, Clone)]
pub struct DeviceStore {
    file_path: PathBuf,
    settings_path: PathBuf,
    devices: Arc<Mutex<HashMap<String, DeviceInfo>>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct AppSettings {
    pub receive_dir: Option<String>,
    #[serde(default)]
    pub tunnel_url: Option<String>,
    #[serde(default)]
    pub tunnel_enabled: bool,
    #[serde(default)]
    pub qr_nonce: Option<String>,
    #[serde(default)]
    pub saved_tokens: HashMap<String, String>,
}

impl DeviceStore {
    pub fn new(file_path: PathBuf) -> Self {
        let settings_path = file_path
            .parent()
            .map(|p| p.join("settings.json"))
            .unwrap_or_else(|| PathBuf::from("settings.json"));
        if let Some(parent) = file_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let loaded = load_from_disk(&file_path);
        Self {
            file_path,
            settings_path,
            devices: Arc::new(Mutex::new(loaded)),
        }
    }

    pub fn default_path() -> PathBuf {
        #[cfg(windows)]
        {
            if let Ok(appdata) = std::env::var("APPDATA") {
                return PathBuf::from(appdata).join("LinkPulse").join("paired_devices.json");
            }
        }
        if let Ok(home) = std::env::var("HOME") {
            return PathBuf::from(home).join(".config").join("linkpulse").join("paired_devices.json");
        }
        PathBuf::from("paired_devices.json")
    }

    pub fn load_settings(&self) -> AppSettings {
        fs::read_to_string(&self.settings_path)
            .ok()
            .and_then(|s| serde_json::from_str::<AppSettings>(&s).ok())
            .unwrap_or_default()
    }

    fn write_settings(&self, settings: &AppSettings) -> std::io::Result<()> {
        if let Some(parent) = self.settings_path.parent() {
            fs::create_dir_all(parent)?;
        }
        let json = serde_json::to_string_pretty(settings)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
        fs::write(&self.settings_path, json)
    }

    pub fn save_receive_dir(&self, dir: &str) -> std::io::Result<()> {
        let mut settings = self.load_settings();
        settings.receive_dir = Some(dir.to_string());
        self.write_settings(&settings)
    }

    pub fn save_remote_config(&self, tunnel_url: Option<String>, tunnel_enabled: bool) -> std::io::Result<AppSettings> {
        let mut settings = self.load_settings();
        settings.tunnel_url = tunnel_url
            .map(|u| u.trim().trim_end_matches('/').to_string())
            .filter(|u| !u.is_empty());
        settings.tunnel_enabled = tunnel_enabled;
        self.write_settings(&settings)?;
        Ok(settings)
    }

    pub fn save_pairing_tokens(&self, qr_nonce: &str, tokens: &HashMap<String, String>) -> std::io::Result<()> {
        let mut settings = self.load_settings();
        settings.qr_nonce = Some(qr_nonce.to_string());
        settings.saved_tokens = tokens.clone();
        self.write_settings(&settings)
    }

    pub fn list(&self) -> Vec<DeviceInfo> {
        let mut v: Vec<_> = self.devices.lock().unwrap().values().cloned().collect();
        v.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
        v
    }

    pub fn get(&self, id: &str) -> Option<DeviceInfo> {
        self.devices.lock().unwrap().get(id).cloned()
    }

    pub fn upsert(&self, dev: DeviceInfo) {
        let mut map = self.devices.lock().unwrap();
        map.insert(dev.id.clone(), dev);
        let snapshot: Vec<_> = map.values().cloned().collect();
        drop(map);
        let _ = save_to_disk(&self.file_path, &snapshot);
    }

    pub fn remove(&self, id: &str) -> bool {
        let mut map = self.devices.lock().unwrap();
        let removed = map.remove(id).is_some();
        if removed {
            let snapshot: Vec<_> = map.values().cloned().collect();
            drop(map);
            let _ = save_to_disk(&self.file_path, &snapshot);
        }
        removed
    }

    pub fn mark_all_offline_older_than(&self, cutoff_ms: u64) {
        let mut map = self.devices.lock().unwrap();
        for dev in map.values_mut() {
            if dev.last_seen_ms < cutoff_ms {
                dev.online = false;
            }
        }
    }
}

fn load_from_disk(path: &PathBuf) -> HashMap<String, DeviceInfo> {
    let Ok(raw) = fs::read_to_string(path) else {
        return HashMap::new();
    };
    let Ok(items) = serde_json::from_str::<Vec<DeviceInfo>>(&raw) else {
        return HashMap::new();
    };
    items
        .into_iter()
        .map(|mut d| {
            d.online = false;
            (d.id.clone(), d)
        })
        .collect()
}

fn save_to_disk(path: &PathBuf, devices: &[DeviceInfo]) -> std::io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let json = serde_json::to_string_pretty(devices)
        .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
    fs::write(path, json)
}
