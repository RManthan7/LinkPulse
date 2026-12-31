export type NavView =
  | 'devices'
  | 'files'
  | 'queue'
  | 'mirror'
  | 'webcam'
  | 'remote'
  | 'pairing';

export type ConnectionMode = 'usb' | 'wifi' | 'hotspot' | 'bluetooth' | 'internet';

export type FileCategory = 'all' | 'photos' | 'videos' | 'audio' | 'hidden' | 'other';

export interface DeviceInfo {
  id: string;
  name: string;
  model: string;
  platform: string;
  host: string;
  port: number;
  mode: ConnectionMode;
  batteryPct: number;
  freeBytes: number;
  paired: boolean;
  online: boolean;
  connectionLabel: string;
  counts: {
    photos: { count: number; sizeLabel: string };
    videos: { count: number; sizeLabel: string };
    audio: { count: number; sizeLabel: string };
    hidden: { count: number; sizeLabel: string };
  };
}

export interface FileEntry {
  name: string;
  path: string;
  isDir: boolean;
  isHidden: boolean;
  category: FileCategory;
  sizeBytes: number;
  modifiedMs: number;
  mimeType: string;
}

export type TransferState = 'queued' | 'running' | 'paused' | 'completed' | 'failed' | 'canceled';

export interface TransferItem {
  id: string;
  name: string;
  sourcePath: string;
  targetPath: string;
  direction: 'upload' | 'download';
  totalBytes: number;
  transferredBytes: number;
  speedMbps: number;
  state: TransferState;
  deviceId: string;
}

export interface PairingPayload {
  v: number;
  name: string;
  host: string;
  port: number;
  pin: string;
  usbPort: number;
  token: string;
}

export interface ModuleStatus {
  id: string;
  name: string;
  phase: number;
  state: 'standby' | 'armed' | 'active';
  summary: string;
}

export const MODE_SPEED_LABELS: Record<ConnectionMode, { label: string; speed: string }> = {
  usb: { label: 'USB', speed: '142.8 MB/s' },
  wifi: { label: 'Wi-Fi', speed: '86.4 MB/s' },
  hotspot: { label: 'Hotspot', speed: '64.2 MB/s' },
  bluetooth: { label: 'Bluetooth', speed: '2.4 MB/s' },
  internet: { label: 'Internet', speed: '18.6 MB/s' },
};
