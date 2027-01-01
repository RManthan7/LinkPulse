use linkpulse_core::adb::{scan_usb_device_infos, send_control_action, setup_usb_tunnels};
use linkpulse_core::fs_browser::{clean_display_path, list_directory};
use linkpulse_core::protocol::{
    now_ms, DeviceInfo, DirectoryListing, EnvironmentTools, FileCategory, ModuleStatus,
    PairingPayload, ScrcpyDeviceStatus, StorageStats, TransferItem, TransferState,
    WebcamStreamStatus, TRANSFER_HTTP_PORT,
};
use linkpulse_core::remote_client::{
    download_from_phone, fetch_phone_files, fetch_phone_stats, set_phone_webcam, upload_to_phone,
};
use linkpulse_core::LinkPulseEngine;
use std::path::{Path, PathBuf};
use tauri::State;

struct AppState {
    engine: LinkPulseEngine,
}

fn parse_category(category: Option<&str>) -> Option<FileCategory> {
    category.and_then(|c| match c {
        "photos" => Some(FileCategory::Photos),
        "videos" => Some(FileCategory::Videos),
        "audio" => Some(FileCategory::Audio),
        "documents" => Some(FileCategory::Documents),
        "hidden" => Some(FileCategory::Hidden),
        "all" | "" => Some(FileCategory::All),
        _ => None,
    })
}

#[tauri::command]
async fn get_devices(force: Option<bool>, state: State<'_, AppState>) -> Result<Vec<DeviceInfo>, String> {
    Ok(state.engine.refresh_devices_with_force(force.unwrap_or(false)).await)
}

#[tauri::command]
async fn scan_available_devices(force: Option<bool>, state: State<'_, AppState>) -> Result<Vec<DeviceInfo>, String> {
    let mut found = state.engine.discovery.discovered_devices();
    let usb = linkpulse_core::adb::scan_usb_device_infos_with_force(force.unwrap_or(false)).await;
    for d in usb {
        if !found.iter().any(|x| x.id == d.id) {
            found.push(d);
        }
    }
    Ok(found)
}

#[tauri::command]
async fn connect_usb_device(serial: String, state: State<'_, AppState>) -> Result<DeviceInfo, String> {
    setup_usb_tunnels(&serial).await?;
    let usb_devs = scan_usb_device_infos().await;
    let Some(mut dev) = usb_devs
        .into_iter()
        .find(|d| d.adb_serial.as_deref() == Some(serial.as_str()))
    else {
        return Err(format!("USB device {serial} not ready"));
    };
    dev.paired = true;
    dev.online = true;
    dev.last_seen_ms = now_ms();
    state.engine.store.upsert(dev.clone());
    Ok(dev)
}

#[tauri::command]
fn remove_device(device_id: String, state: State<'_, AppState>) -> bool {
    let _ = state.engine.modules.scrcpy.stop_for_device(&device_id);
    state.engine.pairing.unpair_device(&device_id)
}

#[tauri::command]
fn get_pairing_payload(state: State<'_, AppState>) -> PairingPayload {
    state.engine.qr_payload()
}

#[tauri::command]
fn regenerate_pairing_pin(state: State<'_, AppState>) -> PairingPayload {
    state.engine.pairing.regenerate_pin()
}

#[tauri::command]
async fn get_environment_tools(state: State<'_, AppState>) -> Result<EnvironmentTools, String> {
    Ok(state.engine.inspect_environment().await)
}

#[tauri::command]
fn get_save_folder(state: State<'_, AppState>) -> String {
    clean_display_path(&state.engine.queue.receive_dir().to_string_lossy())
}

#[tauri::command]
fn set_save_folder(path: String, state: State<'_, AppState>) -> Result<String, String> {
    let clean = clean_display_path(path.trim());
    let updated = state
        .engine
        .queue
        .set_receive_dir(PathBuf::from(&clean))
        .map_err(|e| format!("Invalid save folder: {e}"))?;
    let _ = state.engine.store.save_receive_dir(&updated);
    Ok(updated)
}

#[tauri::command]
async fn choose_save_folder(state: State<'_, AppState>) -> Result<Option<String>, String> {
    #[cfg(windows)]
    {
        let current = clean_display_path(&state.engine.queue.receive_dir().to_string_lossy());
        let script = format!(
            "Add-Type -AssemblyName System.Windows.Forms; $f = New-Object System.Windows.Forms.FolderBrowserDialog; $f.Description = 'Choose where LinkPulse saves received phone files'; $f.SelectedPath = '{}'; if ($f.ShowDialog() -eq 'OK') {{ Write-Output $f.SelectedPath }}",
            current.replace('\'', "''")
        );
        let out = linkpulse_core::adb::silent_tokio_cmd("powershell")
            .args(["-NoProfile", "-STA", "-Command", &script])
            .output()
            .await
            .map_err(|e| format!("Failed to open folder picker: {e}"))?;
        let chosen = String::from_utf8_lossy(&out.stdout).trim().to_string();
        if chosen.is_empty() {
            return Ok(None);
        }
        let saved = state
            .engine
            .queue
            .set_receive_dir(PathBuf::from(&chosen))
            .map_err(|e| e.to_string())?;
        let _ = state.engine.store.save_receive_dir(&saved);
        return Ok(Some(saved));
    }
    #[cfg(not(windows))]
    {
        let _ = state;
        Ok(None)
    }
}

#[tauri::command]
async fn pick_and_upload_files(
    device_id: String,
    state: State<'_, AppState>,
) -> Result<usize, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Pair and select a device first".to_string());
    };
    #[cfg(windows)]
    {
        let script = "Add-Type -AssemblyName System.Windows.Forms; $f = New-Object System.Windows.Forms.OpenFileDialog; $f.Multiselect = $true; $f.Title = 'Select files to send to phone'; if ($f.ShowDialog() -eq 'OK') { $f.FileNames | ForEach-Object { Write-Output $_ } }";
        let out = linkpulse_core::adb::silent_tokio_cmd("powershell")
            .args(["-NoProfile", "-STA", "-Command", script])
            .output()
            .await
            .map_err(|e| format!("Failed to open file picker: {e}"))?;
        let paths: Vec<String> = String::from_utf8_lossy(&out.stdout)
            .lines()
            .map(|l| l.trim().to_string())
            .filter(|l| !l.is_empty())
            .collect();
        let count = paths.len();
        for (idx, p) in paths.into_iter().enumerate() {
            let tid = format!("ul-{}-{idx}", now_ms());
            let q = state.engine.queue.clone();
            let d = dev.clone();
            tokio::spawn(async move {
                let _ = upload_to_phone(q, d.id, d.host, d.port, PathBuf::from(p), tid).await;
            });
        }
        return Ok(count);
    }
    #[cfg(not(windows))]
    {
        let _ = dev;
        Ok(0)
    }
}

#[tauri::command]
async fn get_phone_stats(
    device_id: String,
    show_hidden: bool,
    state: State<'_, AppState>,
) -> Result<StorageStats, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Device not paired".to_string());
    };
    fetch_phone_stats(&dev.host, dev.port, show_hidden).await
}

#[tauri::command]
async fn browse_phone_files(
    device_id: String,
    path: String,
    show_hidden: bool,
    category: Option<String>,
    state: State<'_, AppState>,
) -> Result<DirectoryListing, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Device is not paired".to_string());
    };
    fetch_phone_files(&dev.host, dev.port, &path, show_hidden, parse_category(category.as_deref())).await
}

#[tauri::command]
fn browse_files(
    path: String,
    show_hidden: bool,
    category: Option<String>,
    state: State<'_, AppState>,
) -> Result<DirectoryListing, String> {
    let target = if path.trim().is_empty() {
        state.engine.queue.receive_dir()
    } else {
        Path::new(&path).to_path_buf()
    };
    list_directory(&target, show_hidden, parse_category(category.as_deref())).map_err(|e| e.to_string())
}

#[tauri::command]
async fn queue_download(
    device_id: String,
    remote_path: String,
    file_name: String,
    size_bytes: u64,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Device not paired".to_string());
    };
    let transfer_id = format!("dl-{}", now_ms());
    let q = state.engine.queue.clone();
    let tid = transfer_id.clone();
    tokio::spawn(async move {
        let _ = download_from_phone(
            q,
            dev.id,
            dev.host,
            dev.port,
            remote_path,
            file_name,
            size_bytes,
            tid,
        )
        .await;
    });
    Ok(transfer_id)
}

#[tauri::command]
async fn queue_upload(
    device_id: String,
    local_path: String,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Device not paired".to_string());
    };
    let transfer_id = format!("ul-{}", now_ms());
    let q = state.engine.queue.clone();
    let tid = transfer_id.clone();
    tokio::spawn(async move {
        let _ = upload_to_phone(q, dev.id, dev.host, dev.port, PathBuf::from(local_path), tid).await;
    });
    Ok(transfer_id)
}

#[tauri::command]
fn get_transfers(state: State<'_, AppState>) -> Vec<TransferItem> {
    state.engine.queue.list()
}

#[tauri::command]
fn set_transfer_paused(id: String, paused: bool, state: State<'_, AppState>) -> Option<TransferItem> {
    let next = if paused {
        TransferState::Paused
    } else {
        TransferState::Running
    };
    state.engine.queue.set_state(&id, next)
}

#[tauri::command]
fn set_all_transfers_paused(paused: bool, state: State<'_, AppState>) -> Vec<TransferItem> {
    state.engine.queue.set_all_paused(paused)
}

#[tauri::command]
fn clear_completed_transfers(state: State<'_, AppState>) -> Vec<TransferItem> {
    state.engine.queue.clear_completed()
}

#[tauri::command]
fn cancel_all_transfers(state: State<'_, AppState>) -> Vec<TransferItem> {
    state.engine.queue.cancel_and_clear_all()
}

#[tauri::command]
async fn set_connection_mode(
    device_id: String,
    mode: String,
    state: State<'_, AppState>,
) -> Result<DeviceInfo, String> {
    let Some(mut dev) = state.engine.store.get(&device_id) else {
        return Err("No paired device selected".to_string());
    };
    match mode.to_lowercase().as_str() {
        "usb" => {
            let serial = if let Some(s) = dev.adb_serial.clone() {
                s
            } else {
                let usb = linkpulse_core::adb::scan_usb_device_infos_with_force(true).await;
                usb.into_iter()
                    .find_map(|d| d.adb_serial)
                    .ok_or_else(|| "No USB ADB device detected. Plug in USB cable and enable USB Debugging.".to_string())?
            };
            setup_usb_tunnels(&serial).await?;
            dev.adb_serial = Some(serial);
            dev.host = "127.0.0.1".to_string();
            dev.port = TRANSFER_HTTP_PORT;
            dev.mode = linkpulse_core::protocol::ConnectionMode::Usb;
            dev.online = true;
        }
        "hotspot" => {
            dev.mode = linkpulse_core::protocol::ConnectionMode::Hotspot;
        }
        "internet" => {
            dev.mode = linkpulse_core::protocol::ConnectionMode::Internet;
        }
        _ => {
            dev.mode = linkpulse_core::protocol::ConnectionMode::Wifi;
        }
    }
    dev.last_seen_ms = now_ms();
    state.engine.store.upsert(dev.clone());
    Ok(dev)
}

#[tauri::command]
fn start_scrcpy(
    device_id: String,
    preset: String,
    start_app: Option<String>,
    new_display: Option<bool>,
    turn_screen_off: Option<bool>,
    otg_only: Option<bool>,
    state: State<'_, AppState>,
) -> Result<ScrcpyDeviceStatus, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Pair and select a device first".to_string());
    };
    let serial = if let Some(usb_serial) = dev.adb_serial.clone().filter(|s| !s.trim().is_empty()) {
        // USB device or connected Wi-Fi ADB serial — target directly, never force ip:5555!
        usb_serial
    } else if dev.mode == linkpulse_core::protocol::ConnectionMode::Usb {
        return Err("USB device selected but ADB serial not ready. Enable USB Debugging and click Check Paths.".to_string());
    } else {
        // Wi-Fi / Hotspot device — only use ip:5555 after adb connect <ip>:5555
        format!("{}:5555", dev.host)
    };
    state.engine.modules.scrcpy.start_for_device_ext(
        &dev.id,
        &serial,
        &dev.name,
        &preset,
        start_app.as_deref(),
        new_display.unwrap_or(false),
        turn_screen_off.unwrap_or(false),
        otg_only.unwrap_or(false),
    )
}

#[tauri::command]
async fn pair_wifi_adb(
    addr: String,
    code: String,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let msg = linkpulse_core::adb::pair_wireless_adb(&addr, &code).await?;
    let _ = state.engine.refresh_devices_with_force(true).await;
    Ok(msg)
}

#[tauri::command]
async fn connect_wifi_adb(
    host: String,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let msg = linkpulse_core::adb::connect_wifi_adb(&host).await?;
    let _ = state.engine.refresh_devices_with_force(true).await;
    Ok(msg)
}

#[tauri::command]
async fn list_phone_apps(
    device_id: String,
    state: State<'_, AppState>,
) -> Result<Vec<String>, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Pair and select a device first".to_string());
    };
    let serial = dev
        .adb_serial
        .unwrap_or_else(|| format!("{}:5555", dev.host));
    linkpulse_core::adb::list_third_party_packages(&serial).await
}

#[tauri::command]
async fn install_cli_tools(
    install_adb: bool,
    install_scrcpy: bool,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let mut notes = Vec::new();
    if install_adb {
        notes.push(linkpulse_core::adb::install_tool_via_winget("Google.PlatformTools").await?);
    }
    if install_scrcpy {
        notes.push(linkpulse_core::adb::install_tool_via_winget("Genymobile.scrcpy").await?);
    }
    let _ = state.engine.inspect_environment().await;
    Ok(notes.join(" • "))
}

#[tauri::command]
fn get_remote_config(state: State<'_, AppState>) -> linkpulse_core::store::AppSettings {
    state.engine.store.load_settings()
}

#[tauri::command]
fn save_remote_config(
    tunnel_url: Option<String>,
    tunnel_enabled: bool,
    state: State<'_, AppState>,
) -> Result<linkpulse_core::store::AppSettings, String> {
    state
        .engine
        .store
        .save_remote_config(tunnel_url, tunnel_enabled)
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn ping_device_latency(
    device_id: String,
    state: State<'_, AppState>,
) -> Result<u64, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("No paired device".to_string());
    };
    let started = std::time::Instant::now();
    let addr = format!("{}:{}", dev.host, dev.port);
    tokio::time::timeout(
        std::time::Duration::from_secs(2),
        tokio::net::TcpStream::connect(&addr),
    )
    .await
    .map_err(|_| "Ping timed out".to_string())?
    .map_err(|e| format!("Unreachable: {e}"))?;
    Ok(started.elapsed().as_millis() as u64)
}

#[tauri::command]
fn get_remote_stats(state: State<'_, AppState>) -> serde_json::Value {
    let (pkts, last_ms) = state.engine.modules.remote.stats();
    serde_json::json!({ "packets_received": pkts, "last_event_ms": last_ms })
}

#[tauri::command]
fn stop_scrcpy(device_id: String, state: State<'_, AppState>) -> Result<ScrcpyDeviceStatus, String> {
    state.engine.modules.scrcpy.stop_for_device(&device_id)
}

#[tauri::command]
fn get_scrcpy_status(device_id: String, state: State<'_, AppState>) -> ScrcpyDeviceStatus {
    state.engine.modules.scrcpy.status_for_device(&device_id)
}

#[tauri::command]
async fn send_device_control(
    device_id: String,
    action: String,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("No paired device selected".to_string());
    };
    let serial = dev
        .adb_serial
        .unwrap_or_else(|| format!("{}:5555", dev.host));
    send_control_action(
        &serial,
        &action,
        Some(state.engine.queue.receive_dir()),
    )
    .await
}

#[tauri::command]
fn get_webcam_status(device_id: String, state: State<'_, AppState>) -> WebcamStreamStatus {
    state.engine.modules.webcam.get_status(&device_id)
}

#[tauri::command]
fn get_webcam_frame(device_id: String, state: State<'_, AppState>) -> Option<String> {
    state.engine.modules.webcam.get_frame_data_url(&device_id)
}

#[tauri::command]
async fn set_webcam_enabled(
    device_id: String,
    enabled: bool,
    lens: String,
    resolution: String,
    mic_enabled: bool,
    state: State<'_, AppState>,
) -> Result<String, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Pair and select a device first".to_string());
    };
    set_phone_webcam(&dev.host, dev.port, enabled, &lens, &resolution, mic_enabled).await
}

#[tauri::command]
fn get_modules(state: State<'_, AppState>) -> Vec<ModuleStatus> {
    state.engine.modules.list_statuses()
}

#[tauri::command]
fn toggle_module(id: String, enabled: bool, state: State<'_, AppState>) -> Result<ModuleStatus, String> {
    state.engine.modules.set_enabled(&id, enabled)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let pc_name = std::env::var("COMPUTERNAME")
        .or_else(|_| std::env::var("HOSTNAME"))
        .unwrap_or_else(|_| "WIN11-PC".to_string());
    let engine = LinkPulseEngine::new(pc_name, None);
    let bg_engine = engine.clone();

    tauri::Builder::default()
        .manage(AppState { engine })
        .setup(move |app| {
            use tauri::menu::{Menu, MenuItem};
            use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
            use tauri::Manager;

            tauri::async_runtime::spawn(async move {
                let _ = bg_engine.start_background_services(TRANSFER_HTTP_PORT).await;
            });

            // Build Windows System Tray menu (keeps webcam/mic & file server alive in background)
            let open_item = MenuItem::with_id(app, "open", "Open LinkPulse", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(app, "quit", "Quit LinkPulse", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&open_item, &quit_item])?;

            let mut tray_builder = TrayIconBuilder::new()
                .menu(&menu)
                .tooltip("LinkPulse — Running in background")
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "open" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let _ = win.show();
                            let _ = win.set_focus();
                        }
                    }
                    "quit" => {
                        app.exit(0);
                    }
                    _ => {}
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        if let Some(win) = tray.app_handle().get_webview_window("main") {
                            let _ = win.show();
                            let _ = win.set_focus();
                        }
                    }
                });

            if let Some(icon) = app.default_window_icon().cloned() {
                tray_builder = tray_builder.icon(icon);
            }
            let _ = tray_builder.build(app)?;

            Ok(())
        })
        .on_window_event(|window, event| {
            if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                // Minimize to System Tray instead of quitting so webcam/file server stay active
                api.prevent_close();
                let _ = window.hide();
            }
        })
        .invoke_handler(tauri::generate_handler![
            get_devices,
            scan_available_devices,
            connect_usb_device,
            remove_device,
            get_pairing_payload,
            regenerate_pairing_pin,
            get_environment_tools,
            get_save_folder,
            set_save_folder,
            choose_save_folder,
            pick_and_upload_files,
            get_phone_stats,
            browse_phone_files,
            browse_files,
            queue_download,
            queue_upload,
            get_transfers,
            set_transfer_paused,
            set_all_transfers_paused,
            clear_completed_transfers,
            cancel_all_transfers,
            start_scrcpy,
            stop_scrcpy,
            get_scrcpy_status,
            set_connection_mode,
            pair_wifi_adb,
            connect_wifi_adb,
            list_phone_apps,
            install_cli_tools,
            get_remote_config,
            save_remote_config,
            ping_device_latency,
            get_remote_stats,
            send_device_control,
            get_webcam_status,
            get_webcam_frame,
            set_webcam_enabled,
            get_modules,
            toggle_module,
        ])
        .run(tauri::generate_context!())
        .expect("error while running LinkPulse desktop app");
}
