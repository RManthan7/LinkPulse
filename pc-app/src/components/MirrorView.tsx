import React, { useState } from 'react';
import type { DeviceInfo } from '../types';

interface MirrorViewProps {
  device: DeviceInfo;
  onToggleModule: (enabled: boolean) => void;
}

export const MirrorView: React.FC<MirrorViewProps> = ({ device, onToggleModule }) => {
  const [running, setRunning] = useState(false);
  const [preset, setPreset] = useState<'eco' | 'balanced' | 'sharp'>('balanced');
  const [lastAction, setLastAction] = useState<string>('Standby — ready for Scrcpy bridge');

  const presets = {
    eco: { label: '720p • 30 fps (Low RAM)', args: '--max-size=720 --video-bit-rate=4M --max-fps=30' },
    balanced: { label: '1080p • 60 fps', args: '--max-size=1080 --video-bit-rate=8M --max-fps=60' },
    sharp: { label: 'Native • 60 fps', args: '--video-bit-rate=12M --max-fps=60' },
  };

  const handleToggle = () => {
    const next = !running;
    setRunning(next);
    onToggleModule(next);
    setLastAction(next ? `Scrcpy armed for ${device.name} (${presets[preset].label})` : 'Mirror stopped');
  };

  const sendControl = (action: string) => {
    setLastAction(`Queued ADB/Scrcpy input: ${action} → ${device.name}`);
  };

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">App Mirror &amp; Control</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Modular Phase 2 Scrcpy engine tuned for Intel i3-2130 / 8 GB RAM
          </p>
        </div>
        <button
          type="button"
          onClick={handleToggle}
          className={`px-4 py-2 rounded-lg text-sm font-semibold transition-colors ${
            running
              ? 'bg-status-warning/20 text-status-warning border border-status-warning/40'
              : 'bg-dark-primary text-dark-on-primary hover:bg-dark-accent'
          }`}
        >
          {running ? 'Stop Mirror' : 'Start Scrcpy Mirror'}
        </button>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-6 items-start">
        <div
          className={`rounded-2xl bg-dark-surface-container-lowest border-2 p-4 max-w-xs w-full mx-auto h-80 flex flex-col items-center justify-center text-center gap-3 transition-colors ${
            running ? 'border-dark-primary' : 'border-dark-outline-variant'
          }`}
        >
          <span className={`material-symbols-outlined text-4xl ${running ? 'text-dark-primary' : 'text-dark-on-surface-variant opacity-50'}`}>
            phonelink
          </span>
          <span className="text-sm font-medium text-dark-on-surface">
            {running ? `${device.name} Mirror Armed` : 'Live Scrcpy Mirror Frame (60 fps)'}
          </span>
          <span className="font-mono text-[11px] text-dark-on-surface-variant px-3">
            {presets[preset].args}
          </span>
        </div>

        <div className="flex flex-col gap-4">
          <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2">
            <span className="text-xs text-dark-on-surface-variant">Hardware Preset</span>
            <div className="flex flex-wrap gap-2">
              {(Object.keys(presets) as Array<keyof typeof presets>).map((k) => (
                <button
                  key={k}
                  type="button"
                  onClick={() => setPreset(k)}
                  className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                    preset === k
                      ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                      : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant hover:text-dark-on-surface'
                  }`}
                >
                  {presets[k].label}
                </button>
              ))}
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            {[
              { label: 'Back', icon: 'arrow_back' },
              { label: 'Home', icon: 'home' },
              { label: 'Screenshot', icon: 'screenshot' },
              { label: 'Rotate', icon: 'screen_rotation' },
              { label: 'Vol Up', icon: 'volume_up' },
              { label: 'Vol Down', icon: 'volume_down' },
            ].map((btn) => (
              <button
                key={btn.label}
                type="button"
                onClick={() => sendControl(btn.label)}
                className="p-4 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary flex items-center gap-2 text-sm font-medium transition-colors"
              >
                <span className="material-symbols-outlined text-dark-primary">{btn.icon}</span>
                <span>{btn.label}</span>
              </button>
            ))}
          </div>

          <p className="font-mono text-xs text-dark-on-surface-variant bg-dark-surface-container-lowest border border-dark-outline-variant rounded-lg px-3 py-2">
            {lastAction}
          </p>
        </div>
      </div>
    </section>
  );
};
