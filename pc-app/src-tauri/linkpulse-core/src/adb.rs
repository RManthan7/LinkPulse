use crate::fs_browser::default_receive_dir;
use crate::protocol::{
    now_ms, ConnectionMode, DeviceInfo, ADB_REVERSE_PORT, TRANSFER_HTTP_PORT, WEBCAM_TCP_PORT,
};
use std::path::{Path, PathBuf};
use tokio::process::Command;

#[derive(Debug, Clone)]
pub struct AdbDevice {
    pub serial: String,
    pub state: String,
    pub model: String,
}

/// Searches system PATH and common Windows/winget/Android Studio/Scoop install folders for `adb` or `scrcpy`.
pub fn resolve_tool_path(tool: &str) -> String {
    let exe = if cfg!(windows) {
        format!("{tool}.exe")
    } else {
        tool.to_string()
    };

    // 1. Check PATH first
    if let Ok(path_var) = std::env::var("PATH") {
        let sep = if cfg!(windows) { ';' } else { ':' };
        for dir in path_var.split(sep) {
            let candidate = Path::new(dir).join(&exe);
            if candidate.is_file() {
                return candidate.to_string_lossy().to_string();
            }
        }
    }

    // 2. Check standard Windows / winget / local install directories
    #[cfg(windows)]
    {
        let mut candidates: Vec<PathBuf> = Vec::new();
        if let Ok(local) = std::env::var("LOCALAPPDATA") {
            let local_p = PathBuf::from(&local);
            candidates.push(local_p.join("Microsoft").join("WinGet").join("Links").join(&exe));
            candidates.push(local_p.join("Android").join("Sdk").join("platform-tools").join(&exe));
            // Scan WinGet Packages folder for Genymobile.scrcpy / Google.PlatformTools
            let pkgs = local_p.join("Microsoft").join("WinGet").join("Packages");
            if let Ok(entries) = std::fs::read_dir(&pkgs) {
                for entry in entries.flatten() {
                    let name = entry.file_name().to_string_lossy().to_lowercase();
                    if name.contains(tool) || (tool == "adb" && name.contains("platformtools")) {
                        if let Some(found) = find_file_recursive(&entry.path(), &exe, 3) {
                            candidates.push(found);
                        }
                    }
                }
            }
        }
        if let Ok(profile) = std::env::var("USERPROFILE") {
            let p = PathBuf::from(&profile);
            candidates.push(p.join("scoop").join("shims").join(&exe));
            candidates.push(p.join("Downloads").join(tool).join(&exe));
        }
        for fixed in [
            format!(r"C:\platform-tools\{exe}"),
            format!(r"C:\scrcpy\{exe}"),
            format!(r"D:\scrcpy\{exe}"),
            format!(r"C:\Program Files\scrcpy\{exe}"),
            format!(r"C:\Program Files\platform-tools\{exe}"),
        ] {
            candidates.push(PathBuf::from(fixed));
        }
        for c in candidates {
            if c.is_file() {
                return c.to_string_lossy().to_string();
            }
        }
    }

    tool.to_string()
}

#[cfg(windows)]
fn find_file_recursive(dir: &Path, filename: &str, max_depth: usize) -> Option<PathBuf> {
    if max_depth == 0 {
        return None;
    }
    let entries = std::fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_file()
            && path
                .file_name()
                .and_then(|n| n.to_str())
                .map(|n| n.eq_ignore_ascii_case(filename))
                .unwrap_or(false)
        {
            return Some(path);
        }
        if path.is_dir() {
            if let Some(found) = find_file_recursive(&path, filename, max_depth - 1) {
                return Some(found);
            }
        }
    }
    None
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

/// Parses `df -k /storage/emulated/0` output into `(free_bytes, total_bytes)`.
pub fn parse_df_storage(output: &str) -> Option<(u64, u64)> {
    for line in output.lines().skip(1) {
        let cols: Vec<&str> = line.split_whitespace().collect();
        if cols.len() >= 4 {
            let total_kb = cols[1].parse::<u64>().ok()?;
            let avail_kb = cols[3].parse::<u64>().ok()?;
            return Some((avail_kb * 1024, total_kb * 1024));
        }
    }
    None
}

pub async fn check_tool_version(tool_path: &str, args: &[&str]) -> Option<String> {
    let out = Command::new(tool_path).args(args).output().await.ok()?;
    if !out.status.success() {
        return None;
    }
    let text = String::from_utf8_lossy(&out.stdout);
    text.lines().next().map(|s| s.trim().to_string())
}

pub async fn list_adb_devices() -> Vec<AdbDevice> {
    let adb = resolve_tool_path("adb");
    let output = Command::new(&adb).args(["devices", "-l"]).output().await;
    match output {
        Ok(out) if out.status.success() => {
            let stdout = String::from_utf8_lossy(&out.stdout);
            parse_adb_devices(&stdout)
        }
        _ => Vec::new(),
    }
}

/// Sets up bidirectional USB tunnels for zero-Wi-Fi high-speed transfers AND webcam/mic stream.
pub async fn setup_usb_tunnels(serial: &str) -> Result<(), String> {
    let adb = resolve_tool_path("adb");
    for (direction, host_port, dev_port) in [
        ("forward", TRANSFER_HTTP_PORT, TRANSFER_HTTP_PORT),
        ("reverse", ADB_REVERSE_PORT, TRANSFER_HTTP_PORT),
        ("reverse", WEBCAM_TCP_PORT, WEBCAM_TCP_PORT),
    ] {
        let out = Command::new(&adb)
            .args([
                "-s",
                serial,
                direction,
                &format!("tcp:{host_port}"),
                &format!("tcp:{dev_port}"),
            ])
            .output()
            .await
            .map_err(|e| format!("adb not available ({adb}): {e}"))?;

        if !out.status.success() {
            let err = String::from_utf8_lossy(&out.stderr).trim().to_string();
            return Err(format!("adb {direction} failed: {err}"));
        }
    }
    Ok(())
}

pub async fn query_battery_pct(serial: &str) -> Option<u8> {
    let adb = resolve_tool_path("adb");
    let out = Command::new(&adb)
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

pub async fn query_storage_bytes(serial: &str) -> Option<(u64, u64)> {
    let adb = resolve_tool_path("adb");
    let out = Command::new(&adb)
        .args(["-s", serial, "shell", "df", "-k", "/storage/emulated/0"])
        .output()
        .await
        .ok()?;
    let text = String::from_utf8_lossy(&out.stdout);
    parse_df_storage(&text)
}

pub async fn scan_usb_device_infos() -> Vec<DeviceInfo> {
    let mut infos = Vec::new();
    for dev in list_adb_devices().await {
        if dev.state != "device" {
            continue;
        }
        let battery = query_battery_pct(&dev.serial).await;
        let storage = query_storage_bytes(&dev.serial).await;
        infos.push(DeviceInfo {
            id: format!("adb-{}", dev.serial),
            name: dev.model.clone(),
            model: dev.model,
            platform: "android".to_string(),
            host: "127.0.0.1".to_string(),
            port: TRANSFER_HTTP_PORT,
            adb_serial: Some(dev.serial),
            mode: ConnectionMode::Usb,
            battery_pct: battery,
            free_bytes: storage.map(|s| s.0),
            total_bytes: storage.map(|s| s.1),
            session_token: None,
            paired: false,
            online: true,
            last_seen_ms: now_ms(),
        });
    }
    infos
}

/// Executes real ADB remote control commands (Back, Home, VolUp, VolDown, Rotate, Screenshot).
pub async fn send_control_action(serial: &str, action: &str, receive_dir: Option<PathBuf>) -> Result<String, String> {
    let adb = resolve_tool_path("adb");
    let keycode = match action.to_lowercase().as_str() {
        "back" => Some("4"),
        "home" => Some("3"),
        "recents" => Some("187"),
        "vol_up" | "vol up" => Some("24"),
        "vol_down" | "vol down" => Some("25"),
        "power" => Some("26"),
        _ => None,
    };

    if let Some(code) = keycode {
        let out = Command::new(&adb)
            .args(["-s", serial, "shell", "input", "keyevent", code])
            .output()
            .await
            .map_err(|e| format!("adb not found ({adb}): {e}"))?;
        if !out.status.success() {
            return Err(String::from_utf8_lossy(&out.stderr).trim().to_string());
        }
        return Ok(format!("Sent {action} to {serial}"));
    }

    match action.to_lowercase().as_str() {
        "rotate" => {
            let _ = Command::new(&adb)
                .args(["-s", serial, "shell", "settings", "put", "system", "accelerometer_rotation", "0"])
                .output()
                .await
                .map_err(|e| format!("adb not found ({adb}): {e}"))?;
            let get = Command::new(&adb)
                .args(["-s", serial, "shell", "settings", "get", "system", "user_rotation"])
                .output()
                .await
                .map_err(|e| format!("adb failed: {e}"))?;
            let current: u8 = String::from_utf8_lossy(&get.stdout).trim().parse().unwrap_or(0);
            let next = (current + 1) % 4;
            Command::new(&adb)
                .args(["-s", serial, "shell", "settings", "put", "system", "user_rotation", &next.to_string()])
                .output()
                .await
                .map_err(|e| format!("adb failed: {e}"))?;
            Ok(format!("Rotated screen ({}°) on {serial}", next * 90))
        }
        "screenshot" => {
            let dir = receive_dir.unwrap_or_else(default_receive_dir);
            let _ = std::fs::create_dir_all(&dir);
            let filename = format!("LinkPulse_Screenshot_{}.png", now_ms());
            let target = dir.join(&filename);
            let out = Command::new(&adb)
                .args(["-s", serial, "exec-out", "screencap", "-p"])
                .output()
                .await
                .map_err(|e| format!("adb not found ({adb}): {e}"))?;
            if !out.status.success() || out.stdout.is_empty() {
                return Err("Screenshot capture failed via ADB".to_string());
            }
            std::fs::write(&target, &out.stdout)
                .map_err(|e| format!("Failed to save screenshot: {e}"))?;
            Ok(format!("Saved {}", crate::fs_browser::clean_display_path(&target.to_string_lossy())))
        }
        other => Err(format!("Unsupported control action: {other}")),
    }
}
