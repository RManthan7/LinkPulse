use crate::protocol::{now_ms, ConnectionMode, DeviceInfo, ADB_REVERSE_PORT, TRANSFER_HTTP_PORT};
use tokio::process::Command;

#[derive(Debug, Clone)]
pub struct AdbDevice {
    pub serial: String,
    pub state: String,
    pub model: String,
}

/// Parses `adb devices -l` output into structured USB/wireless ADB devices.
pub fn parse_adb_devices(output: &str) -> Vec<AdbDevice> {
    let mut devices = Vec::new();
    for line in output.lines().skip(1) {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let mut parts = trimmed.split_whitespace();
        let Some(serial) = parts.next() else {
            continue;
        };
        let Some(state) = parts.next() else {
            continue;
        };
        let mut model = serial.to_string();
        for token in parts {
            if let Some(m) = token.strip_prefix("model:") {
                model = m.replace('_', " ");
                break;
            }
        }
        devices.push(AdbDevice {
            serial: serial.to_string(),
            state: state.to_string(),
            model,
        });
    }
    devices
}

/// Detects connected Android devices via ADB (returns empty list if `adb` is not installed).
pub async fn list_adb_devices() -> Vec<AdbDevice> {
    let output = Command::new("adb").args(["devices", "-l"]).output().await;
    match output {
        Ok(out) if out.status.success() => {
            let stdout = String::from_utf8_lossy(&out.stdout);
            parse_adb_devices(&stdout)
        }
        _ => Vec::new(),
    }
}

/// Sets up bidirectional USB tunnels for zero-Wi-Fi high-speed transfers.
/// - `adb forward tcp:47778 tcp:47778` (PC -> Phone HTTP transfer API)
/// - `adb reverse tcp:47779 tcp:47779` (Phone -> PC HTTP transfer API)
pub async fn setup_usb_tunnels(serial: &str) -> Result<(), String> {
    let fwd = Command::new("adb")
        .args([
            "-s",
            serial,
            "forward",
            &format!("tcp:{TRANSFER_HTTP_PORT}"),
            &format!("tcp:{TRANSFER_HTTP_PORT}"),
        ])
        .output()
        .await
        .map_err(|e| format!("Failed to invoke adb: {e}"))?;

    if !fwd.status.success() {
        return Err(String::from_utf8_lossy(&fwd.stderr).trim().to_string());
    }

    let rev = Command::new("adb")
        .args([
            "-s",
            serial,
            "reverse",
            &format!("tcp:{ADB_REVERSE_PORT}"),
            &format!("tcp:{TRANSFER_HTTP_PORT}"),
        ])
        .output()
        .await
        .map_err(|e| format!("Failed to invoke adb reverse: {e}"))?;

    if !rev.status.success() {
        return Err(String::from_utf8_lossy(&rev.stderr).trim().to_string());
    }
    Ok(())
}

/// Queries battery level via `adb shell dumpsys battery` when connected over USB.
pub async fn query_battery_pct(serial: &str) -> Option<u8> {
    let out = Command::new("adb")
        .args(["-s", serial, "shell", "dumpsys", "battery"])
        .output()
        .await
        .ok()?;
    let text = String::from_utf8_lossy(&out.stdout);
    for line in text.lines() {
        if let Some(val) = line.trim().strip_prefix("level:") {
            return val.trim().parse::<u8>().ok();
        }
    }
    None
}

pub async fn scan_usb_device_infos() -> Vec<DeviceInfo> {
    let mut infos = Vec::new();
    for dev in list_adb_devices().await {
        if dev.state != "device" {
            continue;
        }
        let battery = query_battery_pct(&dev.serial).await.unwrap_or(100);
        infos.push(DeviceInfo {
            id: format!("adb-{}", dev.serial),
            name: dev.model.clone(),
            model: dev.model,
            platform: "android".to_string(),
            host: "127.0.0.1".to_string(),
            port: TRANSFER_HTTP_PORT,
            mode: ConnectionMode::Usb,
            battery_pct: battery,
            free_bytes: 0,
            paired: true,
            online: true,
            last_seen_ms: now_ms(),
        });
    }
    infos
}
