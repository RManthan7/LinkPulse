import type {
  DeviceInfo,
  EnvironmentTools,
  FileCategory,
  FileEntry,
  ModuleStatus,
  PairingPayload,
  ScrcpyDeviceStatus,
  TransferItem,
  WebcamStreamStatus,
} from '../types';

declare global {
  interface Window {
    __TAURI_INTERNALS__?: {
      invoke?: <T>(cmd: string, args?: Record<string, unknown>) => Promise<T>;
    };
  }
}

export function isTauriRuntime(): boolean {
  return typeof window !== 'undefined' && typeof window.__TAURI_INTERNALS__?.invoke === 'function';
}

async function tauriInvoke<T>(cmd: string, args?: Record<string, unknown>): Promise<T> {
  const fn = window.__TAURI_INTERNALS__?.invoke;
  if (!fn) throw new Error('Tauri desktop runtime is not active');
  return fn<T>(cmd, args);
}

interface RawDeviceInfo {
  id: string;
  name: string;
  model: string;
  platform: string;
  host: string;
  port: number;
  adb_serial?: string | null;
  mode: DeviceInfo['mode'];
  battery_pct: number | null;
  free_bytes: number | null;
  total_bytes: number | null;
  paired: boolean;
  online: boolean;
  last_seen_ms: number;
}

function mapDevice(raw: RawDeviceInfo): DeviceInfo {
  return {
    id: raw.id,
    name: raw.name,
    model: raw.model,
    platform: raw.platform,
    host: raw.host,
    port: raw.port,
    adbSerial: raw.adb_serial ?? null,
    mode: raw.mode,
    batteryPct: raw.battery_pct,
    freeBytes: raw.free_bytes,
    totalBytes: raw.total_bytes,
    paired: raw.paired,
    online: raw.online,
    lastSeenMs: raw.last_seen_ms,
  };
}

interface RawPairingPayload {
  v: number;
  name: string;
  host: string;
  port: number;
  pin: string;
  usb_port: number;
  webcam_port: number;
  remote_port?: number;
  tunnel_url?: string | null;
  token: string;
}

function mapPairing(raw: RawPairingPayload): PairingPayload {
  return {
    v: raw.v,
    name: raw.name,
    host: raw.host,
    port: raw.port,
    pin: raw.pin,
    usbPort: raw.usb_port,
    webcamPort: raw.webcam_port,
    remotePort: raw.remote_port ?? 47781,
    tunnelUrl: raw.tunnel_url ?? null,
    token: raw.token,
  };
}

export async function fetchPairedDevices(force = false): Promise<DeviceInfo[]> {
  if (!isTauriRuntime()) return [];
  const raw = await tauriInvoke<RawDeviceInfo[]>('get_devices', { force });
  return raw.map(mapDevice);
}

export async function scanAvailableDevices(force = false): Promise<DeviceInfo[]> {
  if (!isTauriRuntime()) return [];
  const raw = await tauriInvoke<RawDeviceInfo[]>('scan_available_devices', { force });
  return raw.map(mapDevice);
}

export async function connectUsbDevice(serial: string): Promise<DeviceInfo> {
  const raw = await tauriInvoke<RawDeviceInfo>('connect_usb_device', { serial });
  return mapDevice(raw);
}

export async function switchConnectionMode(deviceId: string, mode: DeviceInfo['mode']): Promise<DeviceInfo> {
  const raw = await tauriInvoke<RawDeviceInfo>('set_connection_mode', { deviceId, mode });
  return mapDevice(raw);
}

export async function removePairedDevice(deviceId: string): Promise<boolean> {
  if (!isTauriRuntime()) return true;
  return tauriInvoke<boolean>('remove_device', { deviceId });
}

export async function fetchPairingPayload(): Promise<PairingPayload | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<RawPairingPayload>('get_pairing_payload');
  return mapPairing(raw);
}

export async function regeneratePinOnHost(): Promise<PairingPayload | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<RawPairingPayload>('regenerate_pairing_pin');
  return mapPairing(raw);
}

export async function fetchEnvironmentTools(): Promise<EnvironmentTools | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{
    adb_available: boolean;
    adb_version: string | null;
    adb_path?: string | null;
    scrcpy_available: boolean;
    scrcpy_version: string | null;
    scrcpy_path?: string | null;
    receive_dir: string;
  }>('get_environment_tools');
  return {
    adbAvailable: raw.adb_available,
    adbVersion: raw.adb_version,
    adbPath: raw.adb_path ?? null,
    scrcpyAvailable: raw.scrcpy_available,
    scrcpyVersion: raw.scrcpy_version,
    scrcpyPath: raw.scrcpy_path ?? null,
    receiveDir: raw.receive_dir,
  };
}

export async function getSaveFolder(): Promise<string | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<string>('get_save_folder');
}

export async function chooseSaveFolder(): Promise<string | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<string | null>('choose_save_folder');
}

export async function pickAndUploadFiles(deviceId: string): Promise<number> {
  if (!isTauriRuntime()) return 0;
  return tauriInvoke<number>('pick_and_upload_files', { deviceId });
}

export async function fetchPhoneStats(
  deviceId: string,
  showHidden: boolean,
): Promise<import('../types').StorageStats | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<import('../types').StorageStats>('get_phone_stats', {
    deviceId,
    showHidden,
  });
}

export async function cancelAllHostTransfers(): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('cancel_all_transfers');
}

export async function browsePhoneFiles(
  deviceId: string,
  path: string,
  showHidden: boolean,
  category?: FileCategory,
): Promise<{ path: string; parent: string | null; entries: FileEntry[] }> {
  const res = await tauriInvoke<{
    path: string;
    parent: string | null;
    entries: Array<{
      name: string;
      path: string;
      is_dir: boolean;
      is_hidden: boolean;
      category: FileCategory;
      size_bytes: number;
      modified_ms: number;
      mime_type: string;
    }>;
  }>('browse_phone_files', { deviceId, path, showHidden, category });

  return {
    path: res.path,
    parent: res.parent,
    entries: res.entries.map((e) => ({
      name: e.name,
      path: e.path,
      isDir: e.is_dir,
      isHidden: e.is_hidden,
      category: e.category,
      sizeBytes: e.size_bytes,
      modifiedMs: e.modified_ms,
      mimeType: e.mime_type,
    })),
  };
}

export async function browseHostFiles(
  path: string,
  showHidden: boolean,
  category?: FileCategory,
): Promise<{ path: string; parent: string | null; entries: FileEntry[] } | null> {
  if (!isTauriRuntime()) return null;
  const res = await tauriInvoke<{
    path: string;
    parent: string | null;
    entries: Array<{
      name: string;
      path: string;
      is_dir: boolean;
      is_hidden: boolean;
      category: FileCategory;
      size_bytes: number;
      modified_ms: number;
      mime_type: string;
    }>;
  }>('browse_files', { path, showHidden, category });

  return {
    path: res.path,
    parent: res.parent,
    entries: res.entries.map((e) => ({
      name: e.name,
      path: e.path,
      isDir: e.is_dir,
      isHidden: e.is_hidden,
      category: e.category,
      sizeBytes: e.size_bytes,
      modifiedMs: e.modified_ms,
      mimeType: e.mime_type,
    })),
  };
}

export async function queuePhoneDownload(
  deviceId: string,
  remotePath: string,
  fileName: string,
  sizeBytes: number,
): Promise<string> {
  return tauriInvoke<string>('queue_download', { deviceId, remotePath, fileName, sizeBytes });
}

export async function queuePhoneUpload(deviceId: string, localPath: string): Promise<string> {
  return tauriInvoke<string>('queue_upload', { deviceId, localPath });
}

export async function fetchHostTransfers(): Promise<TransferItem[]> {
  if (!isTauriRuntime()) return [];
  const list = await tauriInvoke<
    Array<{
      id: string;
      name: string;
      source_path: string;
      target_path: string;
      direction: 'upload' | 'download';
      total_bytes: number;
      transferred_bytes: number;
      speed_mbps: number;
      state: TransferItem['state'];
      device_id: string;
      error?: string | null;
    }>
  >('get_transfers');
  return list.map((i) => ({
    id: i.id,
    name: i.name,
    sourcePath: i.source_path,
    targetPath: i.target_path,
    direction: i.direction,
    totalBytes: i.total_bytes,
    transferredBytes: i.transferred_bytes,
    speedMbps: i.speed_mbps,
    state: i.state,
    deviceId: i.device_id,
    error: i.error ?? null,
  }));
}

export async function setHostTransferPaused(id: string, paused: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('set_transfer_paused', { id, paused });
}

export async function setAllHostTransfersPaused(paused: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('set_all_transfers_paused', { paused });
}

export async function clearHostCompletedTransfers(): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('clear_completed_transfers');
}

export async function startScrcpySession(
  deviceId: string,
  preset: 'eco' | 'balanced' | 'sharp',
  startApp?: string,
  newDisplay?: boolean,
  turnScreenOff?: boolean,
  otgOnly?: boolean,
): Promise<ScrcpyDeviceStatus> {
  const raw = await tauriInvoke<{
    device_id: string;
    running: boolean;
    preset: string;
    message: string;
  }>('start_scrcpy', {
    deviceId,
    preset,
    startApp: startApp && startApp.trim() ? startApp.trim() : null,
    newDisplay: Boolean(newDisplay),
    turnScreenOff: Boolean(turnScreenOff),
    otgOnly: Boolean(otgOnly),
  });
  return {
    deviceId: raw.device_id,
    running: raw.running,
    preset: raw.preset,
    message: raw.message,
  };
}

export async function pairWifiAdb(addr: string, code: string): Promise<string> {
  return tauriInvoke<string>('pair_wifi_adb', { addr, code });
}

export async function connectWifiAdb(host: string): Promise<string> {
  return tauriInvoke<string>('connect_wifi_adb', { host });
}

export async function listPhoneApps(deviceId: string): Promise<string[]> {
  if (!isTauriRuntime()) return [];
  return tauriInvoke<string[]>('list_phone_apps', { deviceId });
}

export async function installCliTools(installAdb: boolean, installScrcpy: boolean): Promise<string> {
  return tauriInvoke<string>('install_cli_tools', { installAdb, installScrcpy });
}

export async function fetchRemoteConfig(): Promise<import('../types').RemoteConfig | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{
    receive_dir: string | null;
    tunnel_url: string | null;
    tunnel_enabled: boolean;
  }>('get_remote_config');
  return {
    receiveDir: raw.receive_dir,
    tunnelUrl: raw.tunnel_url,
    tunnelEnabled: raw.tunnel_enabled,
  };
}

export async function saveRemoteConfig(
  tunnelUrl: string | null,
  tunnelEnabled: boolean,
): Promise<import('../types').RemoteConfig | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{
    receive_dir: string | null;
    tunnel_url: string | null;
    tunnel_enabled: boolean;
  }>('save_remote_config', { tunnelUrl, tunnelEnabled });
  return {
    receiveDir: raw.receive_dir,
    tunnelUrl: raw.tunnel_url,
    tunnelEnabled: raw.tunnel_enabled,
  };
}

export async function pingDeviceLatency(deviceId: string): Promise<number | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<number>('ping_device_latency', { deviceId });
}

export async function fetchRemoteStats(): Promise<{ packetsReceived: number; lastEventMs: number } | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{ packets_received: number; last_event_ms: number }>('get_remote_stats');
  return { packetsReceived: raw.packets_received, lastEventMs: raw.last_event_ms };
}

export async function stopScrcpySession(deviceId: string): Promise<ScrcpyDeviceStatus> {
  const raw = await tauriInvoke<{
    device_id: string;
    running: boolean;
    preset: string;
    message: string;
  }>('stop_scrcpy', { deviceId });
  return {
    deviceId: raw.device_id,
    running: raw.running,
    preset: raw.preset,
    message: raw.message,
  };
}

export async function fetchScrcpyStatus(deviceId: string): Promise<ScrcpyDeviceStatus | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{
    device_id: string;
    running: boolean;
    preset: string;
    message: string;
  }>('get_scrcpy_status', { deviceId });
  return {
    deviceId: raw.device_id,
    running: raw.running,
    preset: raw.preset,
    message: raw.message,
  };
}

export async function sendDeviceControl(deviceId: string, action: string): Promise<string> {
  return tauriInvoke<string>('send_device_control', { deviceId, action });
}

export async function fetchWebcamStatus(deviceId: string): Promise<WebcamStreamStatus | null> {
  if (!isTauriRuntime()) return null;
  const raw = await tauriInvoke<{
    device_id: string;
    active: boolean;
    lens: string;
    resolution: string;
    fps: number;
    bitrate_mbps: number;
    audio_active: boolean;
    audio_sample_rate: number;
    audio_level_pct: number;
    last_frame_ms: number;
  }>('get_webcam_status', { deviceId });
  return {
    deviceId: raw.device_id,
    active: raw.active,
    lens: raw.lens,
    resolution: raw.resolution,
    fps: raw.fps,
    bitrateMbps: raw.bitrate_mbps,
    audioActive: raw.audio_active,
    audioSampleRate: raw.audio_sample_rate,
    audioLevelPct: raw.audio_level_pct,
    lastFrameMs: raw.last_frame_ms,
  };
}

export async function fetchWebcamFrame(deviceId: string): Promise<string | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<string | null>('get_webcam_frame', { deviceId });
}

export async function setPhoneWebcamEnabled(
  deviceId: string,
  enabled: boolean,
  lens: 'rear' | 'front',
  resolution: '720p' | '1080p',
  micEnabled: boolean,
): Promise<string> {
  return tauriInvoke<string>('set_webcam_enabled', {
    deviceId,
    enabled,
    lens,
    resolution,
    micEnabled,
  });
}

export async function toggleHostModule(id: string, enabled: boolean): Promise<ModuleStatus | null> {
  if (!isTauriRuntime()) return null;
  return tauriInvoke<ModuleStatus>('toggle_module', { id, enabled });
}
