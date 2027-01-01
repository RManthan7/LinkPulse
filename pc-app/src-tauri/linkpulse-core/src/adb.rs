use crate::fs_browser::default_receive_dir;
use crate::protocol::{
    now_ms, ConnectionMode, DeviceInfo, ADB_REVERSE_PORT, REMOTE_PORT, TRANSFER_HTTP_PORT,
    WEBCAM_TCP_PORT,
};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};

#[cfg(windows)]
pub const CREATE_NO_WINDOW: u32 = 0x0800_0000;

/// Creates a `tokio::process::Command` with `CREATE_NO_WINDOW` on Windows so no CMD window flashes.
pub fn silent_tokio_cmd(program: impl AsRef<std::ffi::OsStr>) -> tokio::process::Command {
    #[cfg_attr(not(windows), allow(unused_mut))]
    let mut cmd = tokio::process::Command::new(program);
    #[cfg(windows)]
    {
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd
}

/// Creates a `std::process::Command` with `CREATE_NO_WINDOW` on Windows so no CMD window flashes.
pub fn silent_std_cmd(program: impl AsRef<std::ffi::OsStr>) -> std::process::Command {
    #[cfg_attr(not(windows), allow(unused_mut))]
    let mut cmd = std::process::Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd
}

// Back off automatic ADB scans for 15 seconds when adb is missing or failing.
static ADB_NEXT_ALLOWED_MS: AtomicU64 = AtomicU64::new(0);
static ADB_BACKOFF_ACTIVE: AtomicBool = AtomicBool::new(false);
const ADB_BACKOFF_MS: u64 = 15_000;

pub fn reset_adb_backoff() {
    ADB_NEXT_ALLOWED_MS.store(0, Ordering::Relaxed);
    ADB_BACKOFF_ACTIVE.store(false, Ordering::Relaxed);
}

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
    let out = silent_tokio_cmd(tool_path).args(args).output().await.ok()?;
    if !out.status.success() {
        return None;
    }
    let text = String::from_utf8_lossy(&out.stdout);
    text.lines().next().map(|s| s.trim().to_string())
}

pub async fn list_adb_devices() -> Vec<AdbDevice> {
    list_adb_devices_with_force(false).await
}

pub async fn list_adb_devices_with_force(force: bool) -> Vec<AdbDevice> {
    let now = now_ms();
    if !force && ADB_BACKOFF_ACTIVE.load(Ordering::Relaxed) && now < ADB_NEXT_ALLOWED_MS.load(Ordering::Relaxed) {
        return Vec::new();
    }

    let adb = resolve_tool_path("adb");
    let output = silent_tokio_cmd(&adb).args(["devices", "-l"]).output().await;
    match output {
        Ok(out) if out.status.success() => {
            ADB_BACKOFF_ACTIVE.store(false, Ordering::Relaxed);
            ADB_NEXT_ALLOWED_MS.store(0, Ordering::Relaxed);
            let stdout = String::from_utf8_lossy(&out.stdout);
            parse_adb_devices(&stdout)
        }
        _ => {
            // Avoid hammering missing/broken adb and stealing focus
            ADB_BACKOFF_ACTIVE.store(true, Ordering::Relaxed);
            ADB_NEXT_ALLOWED_MS.store(now + ADB_BACKOFF_MS, Ordering::Relaxed);
            Vec::new()
        }
    }
}

/// Sets up bidirectional USB tunnels for zero-Wi-Fi high-speed transfers AND webcam/mic stream.
pub async fn setup_usb_tunnels(serial: &str) -> Result<(), String> {
    let adb = resolve_tool_path("adb");
    for (direction, host_port, dev_port) in [
        ("forward", TRANSFER_HTTP_PORT, TRANSFER_HTTP_PORT),
        ("reverse", ADB_REVERSE_PORT, TRANSFER_HTTP_PORT),
        ("reverse", WEBCAM_TCP_PORT, WEBCAM_TCP_PORT),
        ("reverse", REMOTE_PORT, REMOTE_PORT),
    ] {
        let out = silent_tokio_cmd(&adb)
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

/// Pairs with an Android 11+ phone using Wireless Debugging (`adb pair <ip>:<pairing_port> <code>`).
/// Strictly read-only pairing command — never modifies system partitions, bootloader, or security settings.
pub async fn pair_wireless_adb(ip_and_port: &str, code: &str) -> Result<String, String> {
    let addr = ip_and_port.trim();
    let pin = code.trim().replace([' ', '-'], "");
    if addr.is_empty() || !addr.contains(':') {
        return Err("Enter the pairing IP:PORT shown under 'Pair device with pairing code' (e.g., 192.168.1.12:37123)".into());
    }
    if pin.len() != 6 || !pin.chars().all(|c| c.is_ascii_digit()) {
        return Err("Enter the 6-digit Wi-Fi pairing code shown on your phone".into());
    }
    let adb = resolve_tool_path("adb");
    let out = silent_tokio_cmd(&adb)
        .args(["pair", addr, &pin])
        .output()
        .await
        .map_err(|e| format!("adb not found ({adb}): {e}"))?;
    let text = format!(
        "{}\n{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    )
    .trim()
    .to_string();
    let lower = text.to_lowercase();
    if lower.contains("successfully paired") {
        reset_adb_backoff();
        Ok(text)
    } else {
        Err(format!(
            "{} — Keep the 'Pair device with pairing code' dialog open on your phone and verify IP:PORT and 6-digit code.",
            if text.is_empty() { "adb pair failed".to_string() } else { text }
        ))
    }
}

/// Connects to an Android phone over Wi-Fi ADB (`<ip>:<port>`, supporting Android 11+ dynamic Wireless Debugging ports).
pub async fn connect_wifi_adb(host_or_addr: &str) -> Result<String, String> {
    let trimmed = host_or_addr.trim();
    if trimmed.is_empty() {
        return Err("Enter phone IP:PORT from Wireless Debugging (e.g., 192.168.1.12:41235) or IP for legacy port 5555".into());
    }
    let target = if trimmed.contains(':') {
        trimmed.to_string()
    } else {
        format!("{trimmed}:5555")
    };
    let adb = resolve_tool_path("adb");
    let out = silent_tokio_cmd(&adb)
        .args(["connect", &target])
        .output()
        .await
        .map_err(|e| format!("adb not found ({adb}): {e}"))?;
    let text = format!(
        "{}\n{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    )
    .trim()
    .to_string();
    let lower = text.to_lowercase();
    if lower.contains("connected to") || lower.contains("already connected") {
        reset_adb_backoff();
        Ok(text)
    } else {
        Err(format!(
            "{text} — For Android 11+, first pair with the pairing port & 6-digit code above, then connect using the main Wireless Debugging IP:PORT (not 5555)."
        ))
    }
}

/// Lists installed third-party Android package names for Scrcpy Single-App Window Mode.
pub async fn list_third_party_packages(serial: &str) -> Result<Vec<String>, String> {
    let adb = resolve_tool_path("adb");
    let out = silent_tokio_cmd(&adb)
        .args(["-s", serial, "shell", "pm", "list", "packages", "-3"])
        .output()
        .await
        .map_err(|e| format!("adb not found ({adb}): {e}"))?;
    if !out.status.success() {
        return Err(String::from_utf8_lossy(&out.stderr).trim().to_string());
    }
    let mut pkgs: Vec<String> = String::from_utf8_lossy(&out.stdout)
        .lines()
        .filter_map(|l| l.trim().strip_prefix("package:").map(|p| p.trim().to_string()))
        .filter(|p| !p.is_empty())
        .collect();
    pkgs.sort();
    Ok(pkgs)
}

/// Installs an official CLI tool (`Google.PlatformTools` or `Genymobile.scrcpy`) silently via WinGet on Windows.
pub async fn install_tool_via_winget(package_id: &str) -> Result<String, String> {
    let allowed = matches!(package_id, "Google.PlatformTools" | "Genymobile.scrcpy");
    if !allowed {
        return Err(format!("Unsupported package ID: {package_id}"));
    }
    #[cfg(windows)]
    {
        let out = silent_tokio_cmd("winget")
            .args([
                "install",
                "--id",
                package_id,
                "-e",
                "--silent",
                "--accept-package-agreements",
                "--accept-source-agreements",
            ])
            .output()
            .await
            .map_err(|e| format!("WinGet not available: {e}. Run manually: winget install {package_id}"))?;
        let text = String::from_utf8_lossy(&out.stdout).trim().to_string();
        reset_adb_backoff();
        if out.status.success() || text.to_lowercase().contains("already installed") {
            Ok(format!("{package_id} installed / verified via WinGet"))
        } else {
            let err = String::from_utf8_lossy(&out.stderr).trim().to_string();
            Err(format!(
                "WinGet returned error for {package_id}: {} {}",
                text.lines().last().unwrap_or(""),
                err
            ))
        }
    }
    #[cfg(not(windows))]
    {
        Err(format!("Run on Windows 11: winget install {package_id}"))
    }
}

pub async fn query_battery_pct(serial: &str) -> Option<u8> {
    let adb = resolve_tool_path("adb");
    let out = silent_tokio_cmd(&adb)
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
    let out = silent_tokio_cmd(&adb)
        .args(["-s", serial, "shell", "df", "-k", "/storage/emulated/0"])
        .output()
        .await
        .ok()?;
    let text = String::from_utf8_lossy(&out.stdout);
    parse_df_storage(&text)
}

pub async fn scan_usb_device_infos() -> Vec<DeviceInfo> {
    scan_usb_device_infos_with_force(false).await
}

pub async fn scan_usb_device_infos_with_force(force: bool) -> Vec<DeviceInfo> {
    let mut infos = Vec::new();
    for dev in list_adb_devices_with_force(force).await {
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
        let out = silent_tokio_cmd(&adb)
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
            let _ = silent_tokio_cmd(&adb)
                .args(["-s", serial, "shell", "settings", "put", "system", "accelerometer_rotation", "0"])
                .output()
                .await
                .map_err(|e| format!("adb not found ({adb}): {e}"))?;
            let get = silent_tokio_cmd(&adb)
                .args(["-s", serial, "shell", "settings", "get", "system", "user_rotation"])
                .output()
                .await
                .map_err(|e| format!("adb failed: {e}"))?;
            let current: u8 = String::from_utf8_lossy(&get.stdout).trim().parse().unwrap_or(0);
            let next = (current + 1) % 4;
            silent_tokio_cmd(&adb)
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
            let out = silent_tokio_cmd(&adb)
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
