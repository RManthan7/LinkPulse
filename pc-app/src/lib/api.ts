import type { FileCategory, FileEntry, ModuleStatus, PairingPayload, TransferItem } from '../types';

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
  if (!fn) throw new Error('Tauri runtime not available');
  return fn<T>(cmd, args);
}

export async function fetchPairingPayload(): Promise<PairingPayload | null> {
  if (!isTauriRuntime()) return null;
  try {
    const raw = await tauriInvoke<{
      v: number;
      name: string;
      host: string;
      port: number;
      pin: string;
      usb_port: number;
      token: string;
    }>('get_pairing_payload');
    return {
      v: raw.v,
      name: raw.name,
      host: raw.host,
      port: raw.port,
      pin: raw.pin,
      usbPort: raw.usb_port,
      token: raw.token,
    };
  } catch {
    return null;
  }
}

export async function regeneratePinOnHost(): Promise<PairingPayload | null> {
  if (!isTauriRuntime()) return null;
  try {
    const raw = await tauriInvoke<{
      v: number;
      name: string;
      host: string;
      port: number;
      pin: string;
      usb_port: number;
      token: string;
    }>('regenerate_pairing_pin');
    return {
      v: raw.v,
      name: raw.name,
      host: raw.host,
      port: raw.port,
      pin: raw.pin,
      usbPort: raw.usb_port,
      token: raw.token,
    };
  } catch {
    return null;
  }
}

export async function browseHostFiles(
  path: string,
  showHidden: boolean,
  category?: FileCategory,
): Promise<FileEntry[] | null> {
  if (!isTauriRuntime()) return null;
  try {
    const res = await tauriInvoke<{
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
    return res.entries.map((e) => ({
      name: e.name,
      path: e.path,
      isDir: e.is_dir,
      isHidden: e.is_hidden,
      category: e.category,
      sizeBytes: e.size_bytes,
      modifiedMs: e.modified_ms,
      mimeType: e.mime_type,
    }));
  } catch {
    return null;
  }
}

export async function setHostTransferPaused(id: string, paused: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('set_transfer_paused', { id, paused }).catch(() => {});
}

export async function setAllHostTransfersPaused(paused: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await tauriInvoke('set_all_transfers_paused', { paused }).catch(() => {});
}

export async function toggleHostModule(id: string, enabled: boolean): Promise<ModuleStatus | null> {
  if (!isTauriRuntime()) return null;
  try {
    return await tauriInvoke<ModuleStatus>('toggle_module', { id, enabled });
  } catch {
    return null;
  }
}

export async function fetchHostTransfers(): Promise<TransferItem[] | null> {
  if (!isTauriRuntime()) return null;
  try {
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
    }));
  } catch {
    return null;
  }
}
