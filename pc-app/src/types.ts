export type NavView =
  | 'devices'
  | 'files'
  | 'queue'
  | 'mirror'
  | 'webcam'
  | 'remote'
  | 'ai'
  | 'pairing';

export type ConnectionMode = 'usb' | 'wifi' | 'hotspot' | 'bluetooth' | 'internet';

export type FileCategory = 'all' | 'photos' | 'videos' | 'audio' | 'documents' | 'hidden' | 'other';

export interface DeviceInfo {
  id: string;
  name: string;
  model: string;
  platform: string;
  host: string;
  port: number;
  adbSerial?: string | null;
  mode: ConnectionMode;
  batteryPct: number | null;
  freeBytes: number | null;
  totalBytes: number | null;
  paired: boolean;
  online: boolean;
  lastSeenMs: number;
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
  error?: string | null;
}

export interface PairingPayload {
  v: number;
  name: string;
  host: string;
  port: number;
  pin: string;
  usbPort: number;
  webcamPort: number;
  remotePort: number;
  tunnelUrl?: string | null;
  token: string;
}

export interface RemoteConfig {
  receiveDir: string | null;
  tunnelUrl: string | null;
  tunnelEnabled: boolean;
}

export interface DiagnosticLog {
  id: string;
  time: string;
  source: string;
  message: string;
}

export interface EnvironmentTools {
  adbAvailable: boolean;
  adbVersion: string | null;
  adbPath: string | null;
  scrcpyAvailable: boolean;
  scrcpyVersion: string | null;
  scrcpyPath: string | null;
  receiveDir: string;
}

export interface CategoryStat {
  count: number;
  bytes: number;
}

export interface StorageStats {
  photos: CategoryStat;
  videos: CategoryStat;
  audio: CategoryStat;
  documents: CategoryStat;
  hidden: CategoryStat;
}

export interface ScrcpyDeviceStatus {
  deviceId: string;
  running: boolean;
  preset: string;
  message: string;
}

export interface WebcamStreamStatus {
  deviceId: string;
  active: boolean;
  lens: string;
  resolution: string;
  fps: number;
  bitrateMbps: number;
  audioActive: boolean;
  audioSampleRate: number;
  audioLevelPct: number;
  lastFrameMs: number;
}

export interface ModuleStatus {
  id: string;
  name: string;
  phase: number;
  state: 'standby' | 'armed' | 'active';
  summary: string;
}

export const MODE_LABELS: Record<ConnectionMode, string> = {
  usb: 'USB',
  wifi: 'Wi-Fi',
  hotspot: 'Hotspot',
  bluetooth: 'Bluetooth',
  internet: 'Internet',
};
