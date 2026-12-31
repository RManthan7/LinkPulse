import React, { useState } from 'react';
import type { DeviceInfo } from '../types';
import { ToggleSwitch } from './ToggleSwitch';

interface WebcamViewProps {
  device: DeviceInfo;
  onToggleModule: (enabled: boolean) => void;
}

export const WebcamView: React.FC<WebcamViewProps> = ({ device, onToggleModule }) => {
  const [camEnabled, setCamEnabled] = useState(true);
  const [micEnabled, setMicEnabled] = useState(false);
  const [lens, setLens] = useState<'rear' | 'front'>('rear');
  const [resolution, setResolution] = useState<'720p' | '1080p'>('1080p');

  const handleCam = (next: boolean) => {
    setCamEnabled(next);
    onToggleModule(next || micEnabled);
  };

  const handleMic = (next: boolean) => {
    setMicEnabled(next);
    onToggleModule(camEnabled || next);
  };

  return (
    <section className="flex flex-col gap-5">
      <div>
        <h1 className="font-headline text-2xl font-semibold tracking-tight">Webcam &amp; Mic</h1>
        <p className="text-sm text-dark-on-surface-variant">
          Use {device.name} as a low-latency CameraX webcam &amp; microphone (Phase 2 port :47780)
        </p>
      </div>

      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-3">
        <div className="flex justify-between items-center gap-3">
          <div>
            <span className="text-sm font-medium block">
              {resolution} {lens === 'rear' ? 'Rear' : 'Front'} Camera
            </span>
            <span className="text-xs text-dark-on-surface-variant">
              Streams MJPEG / H.264 directly over USB or Wi-Fi
            </span>
          </div>
          <div className="flex items-center gap-3">
            <span className={`font-mono text-xs ${camEnabled ? 'text-status-connected' : 'text-dark-on-surface-variant'}`}>
              {camEnabled ? 'Ready' : 'Off'}
            </span>
            <ToggleSwitch checked={camEnabled} onChange={handleCam} label="Toggle phone camera" />
          </div>
        </div>

        <div className="flex justify-between items-center gap-3 border-t border-dark-outline-variant pt-3">
          <div>
            <span className="text-sm font-medium block">Phone Microphone</span>
            <span className="text-xs text-dark-on-surface-variant">48 kHz mono PCM low-CPU bridge</span>
          </div>
          <div className="flex items-center gap-3">
            <span className={`font-mono text-xs ${micEnabled ? 'text-status-connected' : 'text-dark-on-surface-variant'}`}>
              {micEnabled ? 'Armed' : 'Standby'}
            </span>
            <ToggleSwitch checked={micEnabled} onChange={handleMic} label="Toggle phone microphone" />
          </div>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2">
          <span className="text-xs text-dark-on-surface-variant">Camera Lens</span>
          <div className="flex gap-2">
            {(['rear', 'front'] as const).map((l) => (
              <button
                key={l}
                type="button"
                onClick={() => setLens(l)}
                className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                  lens === l
                    ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                    : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant'
                }`}
              >
                {l === 'rear' ? 'Rear Lens' : 'Front Selfie'}
              </button>
            ))}
          </div>
        </div>

        <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2">
          <span className="text-xs text-dark-on-surface-variant">Resolution Preset</span>
          <div className="flex gap-2">
            {(['720p', '1080p'] as const).map((r) => (
              <button
                key={r}
                type="button"
                onClick={() => setResolution(r)}
                className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                  resolution === r
                    ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                    : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant'
                }`}
              >
                {r === '720p' ? '720p (Low CPU)' : '1080p HD'}
              </button>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
};
