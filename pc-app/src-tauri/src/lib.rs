use linkpulse_core::adb::{scan_usb_device_infos, setup_usb_tunnels};
use linkpulse_core::fs_browser::list_directory;
use linkpulse_core::protocol::{
    DeviceInfo, DirectoryListing, FileCategory, ModuleStatus, PairingPayload, TransferItem,
    TransferState, TRANSFER_HTTP_PORT,
};
use linkpulse_core::LinkPulseEngine;
use std::path::Path;
use tauri::State;

struct AppState {
    engine: LinkPulseEngine,
}

#[tauri::command]
async fn get_devices(state: State<'_, AppState>) -> Result<Vec<DeviceInfo>, String> {
    let mut devices = state.engine.pairing.paired_devices();
    let discovered = state.engine.discovery.discovered_devices();
    let usb = scan_usb_device_infos().await;

    for d in discovered.into_iter().chain(usb.into_iter()) {
        if !devices.iter().any(|existing| existing.id == d.id) {
            devices.push(d);
        }
    }
    Ok(devices)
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
async fn setup_usb_connection(serial: String) -> Result<String, String> {
    setup_usb_tunnels(&serial).await?;
    Ok(format!("USB ADB tunnels ready on :{TRANSFER_HTTP_PORT}"))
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
    let cat = category.as_deref().and_then(|c| match c {
        "photos" => Some(FileCategory::Photos),
        "videos" => Some(FileCategory::Videos),
        "audio" => Some(FileCategory::Audio),
        "hidden" => Some(FileCategory::Hidden),
        "all" | "" => Some(FileCategory::All),
        _ => None,
    });
    list_directory(&target, show_hidden, cat).map_err(|e| e.to_string())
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
            get_pairing_payload,
            regenerate_pairing_pin,
            setup_usb_connection,
            browse_files,
            get_transfers,
            set_transfer_paused,
            set_all_transfers_paused,
            get_modules,
            toggle_module,
        ])
        .run(tauri::generate_context!())
        .expect("error while running LinkPulse desktop app");
}
