import React, { useEffect, useState } from 'react';
import { Video, VideoOff } from 'lucide-react';
import {
  fetchWebcamStatus,
  isTauriRuntime,
  setPhoneWebcamEnabled,
} from '../lib/api';
import type { DeviceInfo, WebcamStreamStatus } from '../types';
import { ToggleSwitch } from './ToggleSwitch';

interface WebcamViewProps {
  device: DeviceInfo | null;
  onGoPair: () => void;
}

export const WebcamView: React.FC<WebcamViewProps> = ({ device, onGoPair }) => {
  const [camEnabled, setCamEnabled] = useState(false);
  const [micEnabled, setMicEnabled] = useState(false);
  const [lens, setLens] = useState<'rear' | 'front'>('rear');
  const [resolution, setResolution] = useState<'720p' | '1080p'>('720p');
  const [streamStatus, setStreamStatus] = useState<WebcamStreamStatus | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [streamKey, setStreamKey] = useState(0);

  // Poll lightweight stream stats only (video renders natively via zero-overhead HTTP MJPEG!)
  useEffect(() => {
    if (!device || !isTauriRuntime()) {
      setStreamStatus(null);
      return;
    }
    let cancelled = false;
    const poll = async () => {
      try {
        const st = await fetchWebcamStatus(device.id);
        if (!cancelled) setStreamStatus(st);
      } catch {
        // Ignore transient poll errors
      }
    };
    poll();
    const timer = window.setInterval(poll, 500);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [device?.id]);

  const mjpegUrl =
    device && isTauriRuntime() && streamStatus?.active
      ? `http://127.0.0.1:47778/api/webcam/stream?device_id=${encodeURIComponent(device.id)}&k=${streamKey}`
      : null;

  const pushConfig = async (
    nextCam: boolean,
    nextMic: boolean,
    nextLens: 'rear' | 'front',
    nextRes: '720p' | '1080p',
  ) => {
    if (!device) return;
    setErrorMsg(null);
    if (!isTauriRuntime()) {
      setErrorMsg('Live webcam streaming requires the LinkPulse Windows desktop app.');
      return;
    }
    try {
      await setPhoneWebcamEnabled(device.id, nextCam || nextMic, nextLens, nextRes, nextMic);
      setStreamKey((k) => k + 1);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    }
  };

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">Webcam &amp; Mic</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Zero-lag MJPEG video (20–30 fps) + 48 kHz PCM microphone over TCP :47780
          </p>
        </div>
        {streamStatus && (
          <span
            className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-full font-mono text-xs border shrink-0 ${
              streamStatus.active
                ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
                : 'bg-dark-surface-container-low border-dark-outline-variant text-dark-on-surface-variant'
            }`}
          >
            <span
              className={`w-2 h-2 rounded-full shrink-0 ${
                streamStatus.active ? 'bg-status-connected' : 'bg-dark-on-surface-variant/40'
              }`}
            />
            {streamStatus.active
              ? `Live • ${streamStatus.fps.toFixed(1)} fps • ${streamStatus.bitrateMbps.toFixed(2)} MB/s`
              : 'Waiting for stream'}
          </span>
        )}
      </div>

      {!device ? (
        <div className="rounded-2xl bg-dark-surface-container-low border border-dashed border-dark-outline-variant p-12 flex flex-col items-center gap-3 text-center">
          <VideoOff className="w-9 h-9 text-dark-on-surface-variant/50" />
          <p className="text-sm text-dark-on-surface-variant">
            Pair a phone over USB or Wi-Fi to stream its camera and microphone.
          </p>
          <button
            type="button"
            onClick={onGoPair}
            className="px-4 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold"
          >
            Easy Pairing
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 xl:grid-cols-12 gap-5 items-start min-w-0">
          {/* Native MJPEG Video Preview — zero Base64 IPC overhead! */}
          <div className="xl:col-span-7 min-w-0 rounded-2xl bg-dark-surface-container-lowest border border-dark-outline-variant overflow-hidden aspect-video flex items-center justify-center relative">
            {mjpegUrl ? (
              <img
                src={mjpegUrl}
                alt={`Live camera feed from ${device.name}`}
                onError={() => setStreamKey((k) => k + 1)}
                className="w-full h-full object-contain bg-black"
              />
            ) : (
              <div className="flex flex-col items-center gap-2 text-center p-6">
                <Video className="w-10 h-10 text-dark-on-surface-variant/40" />
                <p className="text-sm text-dark-on-surface-variant">
                  No live video received on TCP :47780
                </p>
                <p className="text-xs font-mono text-dark-on-surface-variant/75">
                  Route: {device.mode === 'usb' ? 'USB 127.0.0.1:47780' : `${device.host}:47780`} • Enable Webcam &amp; Mic on {device.name}
                </p>
                <button
                  type="button"
                  onClick={() => pushConfig(true, micEnabled, lens, resolution)}
                  className="mt-1 px-3 py-1 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-primary"
                >
                  Retry Stream
                </button>
              </div>
            )}
          </div>

          {/* Controls */}
          <div className="xl:col-span-5 min-w-0 flex flex-col gap-4">
            <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-3 min-w-0 overflow-hidden">
              <div className="flex justify-between items-center gap-3 min-w-0">
                <div className="min-w-0 flex-1">
                  <span className="text-sm font-medium block truncate">
                    {resolution === '720p' ? '640×480 Fast' : '720p HD'} {lens === 'rear' ? 'Rear' : 'Front'} Camera
                  </span>
                  <span className="text-xs text-dark-on-surface-variant block truncate">
                    Raw binary JPEG stream (:47780 → MJPEG)
                  </span>
                </div>
                <div className="shrink-0">
                  <ToggleSwitch
                    checked={camEnabled}
                    onChange={(next) => {
                      setCamEnabled(next);
                      pushConfig(next, micEnabled, lens, resolution);
                    }}
                    label="Toggle phone camera"
                  />
                </div>
              </div>

              <div className="flex justify-between items-center gap-3 border-t border-dark-outline-variant pt-3 min-w-0">
                <div className="min-w-0 flex-1">
                  <span className="text-sm font-medium block truncate">Phone Microphone</span>
                  <span className="text-xs text-dark-on-surface-variant block truncate">
                    48 kHz mono PCM16 (background safe)
                  </span>
                </div>
                <div className="shrink-0">
                  <ToggleSwitch
                    checked={micEnabled}
                    onChange={(next) => {
                      setMicEnabled(next);
                      pushConfig(camEnabled, next, lens, resolution);
                    }}
                    label="Toggle phone microphone"
                  />
                </div>
              </div>

              <div className="pt-1 space-y-1">
                <div className="flex justify-between text-[11px] font-mono text-dark-on-surface-variant">
                  <span>Mic Input Level</span>
                  <span>{streamStatus?.audioLevelPct ?? 0}%</span>
                </div>
                <div className="w-full h-1.5 rounded-full bg-dark-surface-container-highest overflow-hidden">
                  <div
                    className="h-full rounded-full bg-status-connected transition-all duration-100"
                    style={{ width: `${streamStatus?.audioLevelPct ?? 0}%` }}
                  />
                </div>
              </div>
            </div>

            <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 space-y-3">
              <div>
                <span className="text-xs text-dark-on-surface-variant block mb-1.5">Camera Lens</span>
                <div className="flex gap-2">
                  {(['rear', 'front'] as const).map((l) => (
                    <button
                      key={l}
                      type="button"
                      onClick={() => {
                        setLens(l);
                        if (camEnabled) pushConfig(camEnabled, micEnabled, l, resolution);
                      }}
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

              <div>
                <span className="text-xs text-dark-on-surface-variant block mb-1.5">Resolution Preset</span>
                <div className="flex gap-2">
                  {(['720p', '1080p'] as const).map((r) => (
                    <button
                      key={r}
                      type="button"
                      onClick={() => {
                        setResolution(r);
                        if (camEnabled) pushConfig(camEnabled, micEnabled, lens, r);
                      }}
                      className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                        resolution === r
                          ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                          : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant'
                      }`}
                    >
                      {r === '720p' ? '640×480 (Smooth 30 fps)' : '720p HD'}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {errorMsg && (
              <p className="font-mono text-xs text-status-warning bg-status-warning/10 border border-status-warning/40 rounded-lg px-3 py-2 break-words">
                {errorMsg}
              </p>
            )}
          </div>
        </div>
      )}
    </section>
  );
};
