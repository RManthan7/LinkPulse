import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  Camera,
  Cast,
  Home,
  MonitorSmartphone,
  RotateCw,
  Volume1,
  Volume2,
  Wifi,
} from 'lucide-react';
import {
  fetchScrcpyStatus,
  isTauriRuntime,
  sendDeviceControl,
  startScrcpySession,
  stopScrcpySession,
} from '../lib/api';
import type { DeviceInfo, EnvironmentTools } from '../types';

interface MirrorViewProps {
  device: DeviceInfo | null;
  tools: EnvironmentTools | null;
  onRefreshTools: () => void;
  onGoPair: () => void;
}

export const MirrorView: React.FC<MirrorViewProps> = ({ device, tools, onRefreshTools, onGoPair }) => {
  const [running, setRunning] = useState(false);
  const [preset, setPreset] = useState<'eco' | 'balanced' | 'sharp'>('eco');
  const [statusMsg, setStatusMsg] = useState('Idle — select a paired phone and start mirroring');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const presets = {
    eco: { label: '720p • 30 fps (Low RAM)', args: '--max-size=720 --video-bit-rate=4M --max-fps=30' },
    balanced: { label: '1080p • 60 fps', args: '--max-size=1080 --video-bit-rate=8M --max-fps=60' },
    sharp: { label: 'Native • 60 fps', args: '--video-bit-rate=12M --max-fps=60' },
  };

  useEffect(() => {
    if (!device || !isTauriRuntime()) {
      setRunning(false);
      return;
    }
    const poll = () => {
      fetchScrcpyStatus(device.id)
        .then((st) => {
          if (st) {
            setRunning(st.running);
            if (st.running) setStatusMsg(st.message);
          }
        })
        .catch(() => {});
    };
    poll();
    const timer = window.setInterval(poll, 2500);
    return () => window.clearInterval(timer);
  }, [device?.id]);

  const handleToggle = async () => {
    if (!device) return;
    setErrorMsg(null);
    if (!isTauriRuntime()) {
      setErrorMsg('Open the LinkPulse Windows desktop app to launch scrcpy.');
      return;
    }
    try {
      if (running) {
        const res = await stopScrcpySession(device.id);
        setRunning(res.running);
        setStatusMsg(res.message);
      } else {
        const res = await startScrcpySession(device.id, preset);
        setRunning(res.running);
        setStatusMsg(res.message);
      }
    } catch (err) {
      setRunning(false);
      setErrorMsg(err instanceof Error ? err.message : String(err));
    }
  };

  const handleControl = async (action: string) => {
    if (!device) return;
    setErrorMsg(null);
    if (!isTauriRuntime()) {
      setErrorMsg('Device controls require the LinkPulse Windows desktop app + ADB.');
      return;
    }
    try {
      const msg = await sendDeviceControl(device.id, action);
      setStatusMsg(msg);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    }
  };

  const controlButtons = [
    { label: 'Back', Icon: ArrowLeft, action: 'back' },
    { label: 'Home', Icon: Home, action: 'home' },
    { label: 'Screenshot', Icon: Camera, action: 'screenshot' },
    { label: 'Rotate', Icon: RotateCw, action: 'rotate' },
    { label: 'Vol Up', Icon: Volume2, action: 'vol_up' },
    { label: 'Vol Down', Icon: Volume1, action: 'vol_down' },
  ];

  const isWifiDevice = device && !device.adbSerial;

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">App Mirror &amp; Control</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Real Scrcpy screen mirroring &amp; ADB controls tuned for Intel i3-2130 / 8 GB RAM
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={onRefreshTools}
            className="px-3 py-2 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-on-surface transition-colors"
          >
            Check / Auto-Setup Paths
          </button>
          <button
            type="button"
            disabled={!device}
            onClick={handleToggle}
            className={`px-4 py-2 rounded-lg text-sm font-semibold transition-colors disabled:opacity-40 ${
              running
                ? 'bg-status-warning/20 text-status-warning border border-status-warning/40 hover:bg-status-warning/30'
                : 'bg-dark-primary text-dark-on-primary hover:bg-dark-accent'
            }`}
          >
            {running ? 'Stop Mirror' : 'Launch Scrcpy'}
          </button>
        </div>
      </div>

      {/* Tool status / auto-setup banner */}
      {tools && (!tools.scrcpyAvailable || !tools.adbAvailable) ? (
        <div className="rounded-xl bg-status-warning/10 border border-status-warning/40 p-4 text-xs text-status-warning flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1 min-w-0 flex-1">
            <p className="font-semibold flex items-center gap-1.5">
              <AlertTriangle className="w-4 h-4 shrink-0" />
              <span>Missing Windows CLI tools (checked PATH, WinGet, Android SDK &amp; Scoop)</span>
            </p>
            {!tools.adbAvailable && (
              <p className="font-mono">• adb not found — run: winget install Google.PlatformTools</p>
            )}
            {!tools.scrcpyAvailable && (
              <p className="font-mono">• scrcpy not found — run: winget install Genymobile.scrcpy</p>
            )}
          </div>
          <button
            type="button"
            onClick={onRefreshTools}
            className="px-3 py-1.5 rounded-lg bg-status-warning/20 border border-status-warning/50 hover:bg-status-warning/30 text-xs font-semibold shrink-0"
          >
            Re-scan Paths
          </button>
        </div>
      ) : (
        tools && (
          <div className="rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3.5 py-2 text-[11px] font-mono text-dark-on-surface-variant flex flex-wrap gap-x-4 gap-y-1">
            <span className="text-status-connected">✓ adb: {tools.adbPath}</span>
            <span className="text-status-connected">✓ scrcpy: {tools.scrcpyPath}</span>
          </div>
        )
      )}

      {/* Clear one-line Wi-Fi ADB helper guide */}
      {(isWifiDevice || (errorMsg && errorMsg.toLowerCase().includes('adb'))) && (
        <div className="rounded-xl bg-dark-surface-container-low border border-dark-primary/40 px-4 py-2.5 text-xs text-dark-on-surface flex items-center gap-2.5">
          <Wifi className="w-4 h-4 text-dark-primary shrink-0" />
          <span className="font-mono break-words">
            Wi-Fi ADB tip: Enable Wireless Debugging or plug in USB once and run{' '}
            <span className="text-dark-primary font-semibold">adb tcpip 5555</span>
          </span>
        </div>
      )}

      {!device ? (
        <div className="rounded-2xl bg-dark-surface-container-low border border-dashed border-dark-outline-variant p-12 flex flex-col items-center gap-3 text-center">
          <MonitorSmartphone className="w-9 h-9 text-dark-on-surface-variant/50" />
          <p className="text-sm text-dark-on-surface-variant">
            No phone paired — pair a device via USB ADB or Wi-Fi to mirror its screen.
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
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6 items-start">
          <div
            className={`rounded-2xl bg-dark-surface-container-lowest border-2 p-6 w-full h-80 flex flex-col items-center justify-center text-center gap-3 transition-colors ${
              running ? 'border-dark-primary' : 'border-dark-outline-variant'
            }`}
          >
            {running ? (
              <Cast className="w-12 h-12 text-dark-primary" />
            ) : (
              <MonitorSmartphone className="w-12 h-12 text-dark-on-surface-variant/40" />
            )}
            <span className="text-base font-medium text-dark-on-surface">
              {running ? `${device.name} mirroring in Scrcpy window` : `${device.name} Mirror Ready`}
            </span>
            <span className="font-mono text-[11px] text-dark-on-surface-variant px-3">
              Target: {device.adbSerial ?? `${device.host}:5555`}
            </span>
            <span className="font-mono text-[11px] text-dark-primary/90 px-3">
              {presets[preset].args}
            </span>
          </div>

          <div className="flex flex-col gap-4">
            <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2.5">
              <span className="text-xs font-medium text-dark-on-surface-variant">Scrcpy Quality Preset</span>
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
              {controlButtons.map(({ label, Icon, action }) => (
                <button
                  key={label}
                  type="button"
                  onClick={() => handleControl(action)}
                  className="p-4 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary flex items-center gap-2.5 text-sm font-medium transition-colors min-w-0"
                >
                  <Icon className="w-4 h-4 text-dark-primary shrink-0" />
                  <span className="truncate">{label}</span>
                </button>
              ))}
            </div>

            {errorMsg && (
              <p className="font-mono text-xs text-status-warning bg-status-warning/10 border border-status-warning/40 rounded-lg px-3 py-2 break-words">
                {errorMsg}
              </p>
            )}
            <p className="font-mono text-xs text-dark-on-surface-variant bg-dark-surface-container-lowest border border-dark-outline-variant rounded-lg px-3 py-2 break-words">
              {statusMsg}
            </p>
          </div>
        </div>
      )}
    </section>
  );
};
