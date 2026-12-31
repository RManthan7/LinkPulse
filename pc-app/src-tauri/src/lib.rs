use linkpulse_core::adb::{
    scan_usb_device_infos, send_control_action, setup_usb_tunnels,
};
use linkpulse_core::fs_browser::list_directory;
use linkpulse_core::protocol::{
    now_ms, DeviceInfo, DirectoryListing, EnvironmentTools, FileCategory, ModuleStatus,
    PairingPayload, ScrcpyDeviceStatus, TransferItem, TransferState, WebcamStreamStatus,
    TRANSFER_HTTP_PORT,
};
use linkpulse_core::remote_client::{
    download_from_phone, fetch_phone_files, set_phone_webcam, upload_to_phone,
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
async fn get_devices(state: State<'_, AppState>) -> Result<Vec<DeviceInfo>, String> {
    Ok(state.engine.refresh_devices().await)
}

#[tauri::command]
async fn scan_available_devices(state: State<'_, AppState>) -> Result<Vec<DeviceInfo>, String> {
    let mut found = state.engine.discovery.discovered_devices();
    let usb = scan_usb_device_infos().await;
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
        state.engine.queue.receive_dir().to_path_buf()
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
fn start_scrcpy(
    device_id: String,
    preset: String,
    state: State<'_, AppState>,
) -> Result<ScrcpyDeviceStatus, String> {
    let Some(dev) = state.engine.store.get(&device_id) else {
        return Err("Pair and select a device first".to_string());
    };
    let serial = dev
        .adb_serial
        .clone()
        .unwrap_or_else(|| format!("{}:5555", dev.host));
    state
        .engine
        .modules
        .scrcpy
        .start_for_device(&dev.id, &serial, &dev.name, &preset)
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
        Some(state.engine.queue.receive_dir().to_path_buf()),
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
        .setup(move |_app| {
            tauri::async_runtime::spawn(async move {
                let _ = bg_engine.start_background_services(TRANSFER_HTTP_PORT).await;
            });
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_devices,
            scan_available_devices,
            connect_usb_device,
            remove_device,
            get_pairing_payload,
            regenerate_pairing_pin,
            get_environment_tools,
            browse_phone_files,
            browse_files,
            queue_download,
            queue_upload,
            get_transfers,
            set_transfer_paused,
            set_all_transfers_paused,
            clear_completed_transfers,
            start_scrcpy,
            stop_scrcpy,
            get_scrcpy_status,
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
