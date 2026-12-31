export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes === 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let idx = 0;
  let value = bytes;
  while (value >= 1024 && idx < units.length - 1) {
    value /= 1024;
    idx += 1;
  }
  const decimals = idx === 0 ? 0 : value >= 100 ? 0 : 1;
  return `${value.toFixed(decimals)} ${units[idx]}`;
}

export function cleanPath(raw: string | null | undefined): string {
  if (!raw) return '';
  if (raw.startsWith('\\\\?\\UNC\\')) return '\\\\' + raw.slice(8);
  if (raw.startsWith('\\\\?\\')) return raw.slice(4);
  return raw;
}

export function formatSpeed(mbps: number): string {
  if (!Number.isFinite(mbps) || mbps <= 0) return '0.0 MB/s';
  return `${mbps.toFixed(1)} MB/s`;
}

export function isDotfile(name: string): boolean {
  return name.startsWith('.') && name !== '.' && name !== '..';
}

export function generatePin(): string {
  const n = Math.floor(100000 + Math.random() * 900000);
  const s = String(n);
  return `${s.slice(0, 3)}-${s.slice(3)}`;
}

export function pct(done: number, total: number): number {
  if (total <= 0) return 0;
  return Math.min(100, Math.round((done / total) * 100));
}

export function classifyByName(
  name: string,
): 'photos' | 'videos' | 'audio' | 'documents' | 'hidden' | 'other' {
  if (isDotfile(name)) return 'hidden';
  const ext = name.split('.').pop()?.toLowerCase() ?? '';
  if (['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'heic', 'dng', 'raw'].includes(ext)) return 'photos';
  if (['mp4', 'mkv', 'mov', 'avi', 'webm', '3gp', 'm4v'].includes(ext)) return 'videos';
  if (['mp3', 'm4a', 'flac', 'wav', 'ogg', 'opus', 'aac'].includes(ext)) return 'audio';
  if (['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'md', 'csv', 'json', 'zip', 'apk'].includes(ext))
    return 'documents';
  return 'other';
}
