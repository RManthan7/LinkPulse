import React from 'react';
import type { DeviceInfo, FileCategory, NavView } from '../types';

interface DevicesViewProps {
  device: DeviceInfo;
  showHidden: boolean;
  onJump: (view: NavView, category?: FileCategory) => void;
  onQuickTransfer: () => void;
}

export const DevicesView: React.FC<DevicesViewProps> = ({
  device,
  showHidden,
  onJump,
  onQuickTransfer,
}) => {
  const cards: Array<{
    key: FileCategory;
    title: string;
    icon: string;
    subtitle: string;
    hiddenOnly?: boolean;
  }> = [
    {
      key: 'photos',
      title: 'Photos',
      icon: 'photo_library',
      subtitle: `${device.counts.photos.count.toLocaleString()} • ${device.counts.photos.sizeLabel}`,
    },
    {
      key: 'videos',
      title: 'Videos',
      icon: 'movie',
      subtitle: `${device.counts.videos.count.toLocaleString()} • ${device.counts.videos.sizeLabel}`,
    },
    {
      key: 'audio',
      title: 'Audio',
      icon: 'music_note',
      subtitle: `${device.counts.audio.count.toLocaleString()} • ${device.counts.audio.sizeLabel}`,
    },
    {
      key: 'hidden',
      title: 'Hidden .files',
      icon: 'visibility_off',
      subtitle: `${device.counts.hidden.count.toLocaleString()} • ${device.counts.hidden.sizeLabel}`,
      hiddenOnly: true,
    },
  ];

  const freeGb = Math.round(device.freeBytes / (1024 * 1024 * 1024));

  return (
    <section className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 id="dev-title" className="font-headline text-2xl font-semibold tracking-tight">
            {device.name} Hub
          </h1>
          <p id="dev-meta" className="text-sm text-dark-on-surface-variant mt-0.5">
            {device.connectionLabel} • {device.batteryPct}% Battery • {freeGb} GB free
          </p>
        </div>
        <div className="flex gap-2">
          <button
            type="button"
            onClick={() => onJump('pairing')}
            className="px-4 py-2 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary/60 text-sm font-medium transition-colors"
          >
            Pair Phone
          </button>
          <button
            type="button"
            onClick={onQuickTransfer}
            className="px-4 py-2 rounded-lg bg-dark-primary hover:bg-dark-accent text-dark-on-primary text-sm font-semibold transition-colors"
          >
            Send Files
          </button>
        </div>
      </div>

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        {cards
          .filter((c) => !c.hiddenOnly || showHidden)
          .map((card) => (
            <button
              key={card.key}
              type="button"
              onClick={() => onJump('files', card.key)}
              className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary p-4 text-left flex flex-col gap-2.5 transition-colors group"
            >
              <span className="material-symbols-outlined text-dark-primary text-2xl group-hover:scale-105 transition-transform">
                {card.icon}
              </span>
              <div>
                <h2 className="font-semibold text-base">{card.title}</h2>
                <p className="text-xs text-dark-on-surface-variant font-mono tabular-nums mt-0.5">
                  {card.subtitle}
                </p>
              </div>
            </button>
          ))}
      </div>

      {/* Phase 1 Core Engine Status Strip */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div className="flex items-center gap-3">
          <span className="material-symbols-outlined text-status-connected text-xl">wifi_tethering</span>
          <div>
            <p className="text-sm font-medium">Local Discovery</p>
            <p className="text-xs text-dark-on-surface-variant font-mono">mDNS + UDP :47777</p>
          </div>
        </div>
        <div className="flex items-center gap-3 sm:border-l sm:border-dark-outline-variant sm:pl-4">
          <span className="material-symbols-outlined text-dark-primary text-xl">usb</span>
          <div>
            <p className="text-sm font-medium">USB ADB Bridge</p>
            <p className="text-xs text-dark-on-surface-variant font-mono">Tunnel :47778 / :47779</p>
          </div>
        </div>
        <div className="flex items-center gap-3 sm:border-l sm:border-dark-outline-variant sm:pl-4">
          <span className="material-symbols-outlined text-dark-primary text-xl">memory</span>
          <div>
            <p className="text-sm font-medium">Low-RAM Streaming</p>
            <p className="text-xs text-dark-on-surface-variant font-mono">1 MB chunks • i3-2130 tuned</p>
          </div>
        </div>
      </div>
    </section>
  );
};
