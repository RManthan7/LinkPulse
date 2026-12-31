import React from 'react';
import { Gauge } from 'lucide-react';
import { MODE_LABELS, type ConnectionMode, type DeviceInfo, type NavView } from '../types';

interface TopBarProps {
  devices: DeviceInfo[];
  activeDeviceId: string | null;
  onSelectDevice: (id: string) => void;
  mode: ConnectionMode;
  onSelectMode: (mode: ConnectionMode) => void;
  liveSpeedLabel: string;
  onSelectView: (view: NavView) => void;
  activeView: NavView;
}

const MODES: ConnectionMode[] = ['usb', 'wifi', 'hotspot', 'bluetooth', 'internet'];

export const TopBar: React.FC<TopBarProps> = ({
  devices,
  activeDeviceId,
  onSelectDevice,
  mode,
  onSelectMode,
  liveSpeedLabel,
  onSelectView,
  activeView,
}) => {
  return (
    <header className="sticky top-0 z-20 bg-dark-surface/95 backdrop-blur-sm border-b border-dark-outline-variant px-4 md:px-6 py-3 flex flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-2 flex-wrap min-w-0">
        {devices.length === 0 ? (
          <button
            type="button"
            onClick={() => onSelectView('pairing')}
            className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-dark-surface-container-low border border-dashed border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-on-surface-variant hover:text-dark-primary transition-colors"
          >
            <span className="w-2 h-2 rounded-full bg-status-warning shrink-0" />
            <span>No phone paired • Pair device</span>
          </button>
        ) : (
          devices.map((dev) => {
            const active = dev.id === activeDeviceId;
            return (
              <button
                key={dev.id}
                type="button"
                onClick={() => onSelectDevice(dev.id)}
                className={`inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full text-sm font-medium transition-colors border ${
                  active
                    ? 'bg-dark-surface-container-high border-dark-primary text-dark-on-surface shadow-sm'
                    : 'bg-dark-surface-container-low border-dark-outline-variant text-dark-on-surface-variant hover:text-dark-on-surface hover:border-dark-on-surface-variant/60'
                }`}
              >
                <span
                  className={`w-2 h-2 rounded-full shrink-0 ${
                    dev.online ? 'bg-status-connected' : 'bg-dark-on-surface-variant/50'
                  }`}
                />
                <span className="truncate max-w-[160px]">{dev.name}</span>
                <span
                  className={`text-[10px] font-mono uppercase px-1.5 py-0.5 rounded shrink-0 ${
                    dev.online
                      ? 'bg-status-connected/15 text-status-connected'
                      : 'bg-dark-surface-container-highest text-dark-on-surface-variant'
                  }`}
                >
                  {dev.online ? 'Online' : 'Offline'}
                </span>
              </button>
            );
          })
        )}

        <select
          aria-label="Switch view"
          value={activeView}
          onChange={(e) => onSelectView(e.target.value as NavView)}
          className="md:hidden bg-dark-surface-container-low border border-dark-outline-variant rounded-full px-3 py-1.5 text-xs text-dark-on-surface"
        >
          <option value="devices">Devices</option>
          <option value="files">File Manager</option>
          <option value="queue">Transfer Queue</option>
          <option value="mirror">App Mirror</option>
          <option value="webcam">Webcam &amp; Mic</option>
          <option value="remote">PC Remote</option>
          <option value="ai">LinkPulse AI</option>
          <option value="pairing">Easy Pairing</option>
        </select>
      </div>

      <div className="flex items-center gap-2.5 flex-wrap min-w-0 justify-end">
        <div
          role="group"
          aria-label="Connection mode"
          className="inline-flex items-center gap-0.5 p-1 rounded-full bg-dark-surface-container-low border border-dark-outline-variant overflow-x-auto max-w-full"
        >
          {MODES.map((m) => {
            const active = m === mode;
            return (
              <button
                key={m}
                type="button"
                onClick={() => onSelectMode(m)}
                className={`px-2.5 py-1 rounded-full text-xs font-medium transition-colors shrink-0 ${
                  active
                    ? 'bg-dark-primary text-dark-on-primary'
                    : 'text-dark-on-surface-variant hover:text-dark-on-surface'
                }`}
              >
                {MODE_LABELS[m]}
              </button>
            );
          })}
        </div>

        <span
          className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border font-mono text-xs tabular-nums shrink-0 ${
            liveSpeedLabel === 'Paused'
              ? 'bg-status-warning/10 border-status-warning/40 text-status-warning'
              : 'bg-dark-surface-container-high border-dark-outline-variant text-dark-primary'
          }`}
        >
          <Gauge className="w-3.5 h-3.5 shrink-0" />
          <span id="live-speed">{liveSpeedLabel}</span>
        </span>
      </div>
    </header>
  );
};
