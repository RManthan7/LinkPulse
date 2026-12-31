import React, { useEffect, useState } from 'react';
import {
  fetchWebcamFrame,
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
  const [frameUrl, setFrameUrl] = useState<string | null>(null);
  const [streamStatus, setStreamStatus] = useState<WebcamStreamStatus | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  // Poll live CameraX JPEG frame & 48 kHz PCM audio VU level from TCP :47780
  useEffect(() => {
    if (!device || !isTauriRuntime()) {
      setFrameUrl(null);
      setStreamStatus(null);
      return;
    }
    let cancelled = false;
    const poll = async () => {
      try {
        const st = await fetchWebcamStatus(device.id);
        if (cancelled) return;
        setStreamStatus(st);
        if (st && st.active) {
          const url = await fetchWebcamFrame(device.id);
          if (!cancelled) setFrameUrl(url);
        } else {
          setFrameUrl(null);
        }
      } catch {
        // Ignore transient poll errors
      }
    };
    poll();
    const timer = window.setInterval(poll, 120);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [device?.id]);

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
            CameraX live video + 48 kHz PCM microphone stream over USB / Wi-Fi (TCP port :47780)
          </p>
        </div>
        {streamStatus && (
          <span
            className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-full font-mono text-xs border ${
              streamStatus.active
                ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
                : 'bg-dark-surface-container-low border-dark-outline-variant text-dark-on-surface-variant'
            }`}
          >
            <span
              className={`w-2 h-2 rounded-full ${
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
          <span className="material-symbols-outlined text-3xl text-dark-on-surface-variant/50">
            videocam_off
          </span>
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
          {/* Live Video Preview */}
          <div className="xl:col-span-7 min-w-0 rounded-2xl bg-dark-surface-container-lowest border border-dark-outline-variant overflow-hidden aspect-video flex items-center justify-center relative">
            {frameUrl ? (
              <img
                src={frameUrl}
                alt={`Live camera feed from ${device.name}`}
                className="w-full h-full object-contain bg-black"
              />
            ) : (
              <div className="flex flex-col items-center gap-2 text-center p-6">
                <span className="material-symbols-outlined text-4xl text-dark-on-surface-variant/40">
                  videocam
                </span>
                <p className="text-sm text-dark-on-surface-variant">
                  No live video received on TCP :47780
                </p>
                <p className="text-xs font-mono text-dark-on-surface-variant/75">
                  Enable Webcam &amp; Mic on {device.name} or toggle below
                </p>
              </div>
            )}
          </div>

          {/* Controls */}
          <div className="xl:col-span-5 min-w-0 flex flex-col gap-4">
            <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-3 min-w-0 overflow-hidden">
              <div className="flex justify-between items-center gap-3 min-w-0">
                <div className="min-w-0 flex-1">
                  <span className="text-sm font-medium block truncate">
                    {resolution} {lens === 'rear' ? 'Rear' : 'Front'} Camera
                  </span>
                  <span className="text-xs text-dark-on-surface-variant block truncate">
                    CameraX JPEG frames over :47780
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
                    48 kHz mono PCM16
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

              {/* Audio VU Meter */}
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
                      {r === '720p' ? '720p (Low CPU)' : '1080p HD'}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {errorMsg && (
              <p className="font-mono text-xs text-status-warning bg-status-warning/10 border border-status-warning/40 rounded-lg px-3 py-2">
                {errorMsg}
              </p>
            )}
          </div>
        </div>
      )}
    </section>
  );
};
