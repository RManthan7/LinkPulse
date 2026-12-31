import React, { useState } from 'react';
import {
  Cpu,
  EyeOff,
  FileText,
  Film,
  Image,
  Music,
  QrCode,
  RefreshCw,
  Smartphone,
  Usb,
  Wifi,
} from 'lucide-react';
import { formatBytes } from '../lib/format';
import { MODE_LABELS, type DeviceInfo, type FileCategory, type NavView } from '../types';

interface DevicesViewProps {
  device: DeviceInfo | null;
  devices: DeviceInfo[];
  showHidden: boolean;
  realCounts: {
    photos: { count: number; bytes: number };
    videos: { count: number; bytes: number };
    audio: { count: number; bytes: number };
    documents: { count: number; bytes: number };
    hidden: { count: number; bytes: number };
  };
  onJump: (view: NavView, category?: FileCategory) => void;
  onUnpair: (deviceId: string) => void;
  onRefresh: () => void;
}

export const DevicesView: React.FC<DevicesViewProps> = ({
  device,
  showHidden,
  realCounts,
  onJump,
  onUnpair,
  onRefresh,
}) => {
  const [confirmUnpair, setConfirmUnpair] = useState(false);

  if (!device) {
    return (
      <section className="flex flex-col gap-6">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">Devices</h1>
          <p className="text-sm text-dark-on-surface-variant mt-0.5">
            Pair one or more Android phones over USB ADB, Wi-Fi, or Hotspot
          </p>
        </div>

        <div className="rounded-2xl bg-dark-surface-container-low border border-dashed border-dark-outline-variant p-10 flex flex-col items-center text-center gap-4">
          <div className="w-14 h-14 rounded-2xl bg-dark-surface-container-high border border-dark-outline-variant flex items-center justify-center">
            <Smartphone className="w-7 h-7 text-dark-primary" />
          </div>
          <div className="max-w-md space-y-1.5">
            <h2 className="font-headline text-lg font-semibold text-dark-on-surface">
              No phone connected — Scan QR or plug in USB to pair
            </h2>
            <p className="text-sm text-dark-on-surface-variant leading-relaxed">
              Devices appear here only after a real handshake via QR code, 6-digit PIN, Wi-Fi mDNS, or USB ADB.
            </p>
          </div>
          <div className="flex flex-wrap justify-center gap-3 pt-1">
            <button
              type="button"
              onClick={() => onJump('pairing')}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg bg-dark-primary hover:bg-dark-accent text-dark-on-primary text-sm font-semibold transition-colors"
            >
              <QrCode className="w-4 h-4 shrink-0" />
              <span>Easy Pairing</span>
            </button>
            <button
              type="button"
              onClick={onRefresh}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary/60 text-sm font-medium transition-colors"
            >
              <RefreshCw className="w-4 h-4 shrink-0" />
              <span>Scan USB / LAN</span>
            </button>
          </div>
        </div>

        <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 grid grid-cols-1 sm:grid-cols-3 gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <Wifi className="w-5 h-5 text-status-connected shrink-0" />
            <div className="min-w-0">
              <p className="text-sm font-medium truncate">Local Discovery</p>
              <p className="text-xs text-dark-on-surface-variant font-mono truncate">mDNS + UDP :47777</p>
            </div>
          </div>
          <div className="flex items-center gap-3 sm:border-l sm:border-dark-outline-variant sm:pl-4 min-w-0">
            <Usb className="w-5 h-5 text-dark-primary shrink-0" />
            <div className="min-w-0">
              <p className="text-sm font-medium truncate">USB ADB Bridge</p>
              <p className="text-xs text-dark-on-surface-variant font-mono truncate">Ports :47778 / :47779 / :47780</p>
            </div>
          </div>
          <div className="flex items-center gap-3 sm:border-l sm:border-dark-outline-variant sm:pl-4 min-w-0">
            <Cpu className="w-5 h-5 text-dark-primary shrink-0" />
            <div className="min-w-0">
              <p className="text-sm font-medium truncate">Low-RAM Streaming</p>
              <p className="text-xs text-dark-on-surface-variant font-mono truncate">1 MB chunks • Tray ready</p>
            </div>
          </div>
        </div>
      </section>
    );
  }

  const storageLabel =
    device.freeBytes !== null && device.totalBytes !== null
      ? `${formatBytes(device.freeBytes)} free / ${formatBytes(device.totalBytes)}`
      : device.freeBytes !== null
        ? `${formatBytes(device.freeBytes)} free`
        : 'Storage pending';

  const cards: Array<{
    key: FileCategory;
    title: string;
    Icon: React.ComponentType<{ className?: string }>;
    subtitle: string;
    hiddenOnly?: boolean;
  }> = [
    {
      key: 'photos',
      title: 'Photos',
      Icon: Image,
      subtitle: `${realCounts.photos.count} • ${formatBytes(realCounts.photos.bytes)}`,
    },
    {
      key: 'videos',
      title: 'Videos',
      Icon: Film,
      subtitle: `${realCounts.videos.count} • ${formatBytes(realCounts.videos.bytes)}`,
    },
    {
      key: 'audio',
      title: 'Audio',
      Icon: Music,
      subtitle: `${realCounts.audio.count} • ${formatBytes(realCounts.audio.bytes)}`,
    },
    {
      key: 'documents',
      title: 'Documents',
      Icon: FileText,
      subtitle: `${realCounts.documents.count} • ${formatBytes(realCounts.documents.bytes)}`,
    },
    {
      key: 'hidden',
      title: 'Hidden .files',
      Icon: EyeOff,
      subtitle: `${realCounts.hidden.count} • ${formatBytes(realCounts.hidden.bytes)}`,
      hiddenOnly: true,
    },
  ];

  return (
    <section className="flex flex-col gap-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1 min-w-0">
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 id="dev-title" className="font-headline text-2xl font-semibold tracking-tight">
              {device.name}
            </h1>
            <span
              className={`text-[11px] font-mono uppercase px-2 py-0.5 rounded-full border shrink-0 ${
                device.online
                  ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
                  : 'bg-dark-surface-container-high border-dark-outline-variant text-dark-on-surface-variant'
              }`}
            >
              {device.online ? 'Paired • Online' : 'Paired • Offline'}
            </span>
          </div>
          <p id="dev-meta" className="text-xs sm:text-sm text-dark-on-surface-variant font-mono break-all">
            {MODE_LABELS[device.mode]} • {device.adbSerial ? `ADB ${device.adbSerial}` : `${device.host}:${device.port}`} •{' '}
            {device.batteryPct !== null ? `${device.batteryPct}% Battery` : 'Battery —'} • {storageLabel}
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => onJump('files', 'all')}
            className="px-4 py-2 rounded-lg bg-dark-primary hover:bg-dark-accent text-dark-on-primary text-sm font-semibold transition-colors"
          >
            Browse Files
          </button>
          <button
            type="button"
            onClick={() => onJump('mirror')}
            className="px-4 py-2 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary/60 text-sm font-medium transition-colors"
          >
            Mirror Screen
          </button>
          {confirmUnpair ? (
            <div className="inline-flex items-center gap-1.5">
              <button
                type="button"
                onClick={() => {
                  onUnpair(device.id);
                  setConfirmUnpair(false);
                }}
                className="px-3 py-2 rounded-lg bg-red-500/20 border border-red-400/50 text-red-300 text-xs font-semibold hover:bg-red-500/30 transition-colors"
              >
                Confirm Unpair
              </button>
              <button
                type="button"
                onClick={() => setConfirmUnpair(false)}
                className="px-2.5 py-2 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant text-xs font-medium"
              >
                Cancel
              </button>
            </div>
          ) : (
            <button
              type="button"
              onClick={() => setConfirmUnpair(true)}
              className="px-3.5 py-2 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-status-warning/60 text-dark-on-surface-variant hover:text-status-warning text-sm font-medium transition-colors"
            >
              Remove / Unpair
            </button>
          )}
        </div>
      </div>

      <div className="grid grid-cols-2 lg:grid-cols-5 gap-4">
        {cards
          .filter((c) => !c.hiddenOnly || showHidden)
          .map(({ key, title, Icon, subtitle }) => (
            <button
              key={key}
              type="button"
              onClick={() => onJump('files', key)}
              className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary p-4 text-left flex flex-col gap-3 transition-colors group min-w-0"
            >
              <div className="w-9 h-9 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant/60 flex items-center justify-center shrink-0">
                <Icon className="w-4 h-4 text-dark-primary" />
              </div>
              <div className="min-w-0">
                <h2 className="font-semibold text-sm truncate">{title}</h2>
                <p className="text-xs text-dark-on-surface-variant font-mono tabular-nums mt-0.5 truncate">
                  {subtitle}
                </p>
              </div>
            </button>
          ))}
      </div>
    </section>
  );
};
