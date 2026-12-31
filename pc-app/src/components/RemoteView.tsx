import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Camera,
  Clipboard,
  Home,
  Keyboard,
  Lock,
  MonitorSmartphone,
  Moon,
  MousePointer,
  PlayCircle,
  ShieldCheck,
  Volume1,
  Volume2,
  Wifi,
} from 'lucide-react';
import { fetchRemoteStats, isTauriRuntime, sendDeviceControl, startScrcpySession } from '../lib/api';
import { MODE_LABELS, type ConnectionMode, type DeviceInfo } from '../types';

interface RemoteViewProps {
  device: DeviceInfo | null;
  mode: ConnectionMode;
  latencyMs: number | null;
  onJumpMirror: () => void;
}

export const RemoteView: React.FC<RemoteViewProps> = ({
  device,
  mode,
  latencyMs,
  onJumpMirror,
}) => {
  const [packets, setPackets] = useState(0);
  const [lastEventMs, setLastEventMs] = useState(0);
  const [ctrlMsg, setCtrlMsg] = useState<string | null>(null);

  useEffect(() => {
    if (!isTauriRuntime()) return;
    const poll = () => {
      fetchRemoteStats()
        .then((s) => {
          if (s) {
            setPackets(s.packetsReceived);
            setLastEventMs(s.lastEventMs);
          }
        })
        .catch(() => {});
    };
    poll();
    const t = window.setInterval(poll, 2000);
    return () => window.clearInterval(t);
  }, []);

  const routeTarget =
    mode === 'usb'
      ? '127.0.0.1:47781 (USB ADB reverse)'
      : mode === 'internet'
        ? 'Encrypted HTTPS Tunnel'
        : device
          ? `${device.host}:47781 (${MODE_LABELS[mode]})`
          : `0.0.0.0:47781 (${MODE_LABELS[mode]})`;

  const trackpadActive = lastEventMs > 0 && Date.now() - lastEventMs < 15_000;

  const handlePhoneControl = async (action: string) => {
    if (!device || !isTauriRuntime()) {
      setCtrlMsg('Pair & connect a phone in the desktop app first.');
      return;
    }
    try {
      const msg = await sendDeviceControl(device.id, action);
      setCtrlMsg(msg);
    } catch (err) {
      setCtrlMsg(err instanceof Error ? err.message : String(err));
    }
  };

  const handleLaunchScrcpy = async (otgOnly: boolean) => {
    if (!device || !isTauriRuntime()) {
      setCtrlMsg('Pair & connect a phone in the desktop app first.');
      return;
    }
    try {
      const res = await startScrcpySession(device.id, 'eco', undefined, false, false, otgOnly);
      setCtrlMsg(res.message);
    } catch (err) {
      setCtrlMsg(err instanceof Error ? err.message : String(err));
    }
  };

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">PC Remote</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Bidirectional control: Phone → PC (60Hz trackpad/keyboard) &amp; PC → Phone (Scrcpy/ADB)
          </p>
        </div>
        <span
          className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-full border text-xs font-mono ${
            trackpadActive
              ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
              : 'bg-dark-surface-container-low border-dark-outline-variant text-dark-on-surface-variant'
          }`}
        >
          <ShieldCheck className="w-3.5 h-3.5 shrink-0" />
          <span>{trackpadActive ? 'Trackpad Live' : 'UDP/TCP :47781 Armed'}</span>
        </span>
      </div>

      {/* Active Route & Live Trackpad Status */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-9 h-9 rounded-lg bg-dark-surface-container-high flex items-center justify-center shrink-0">
            <Wifi className="w-4 h-4 text-dark-primary" />
          </div>
          <div className="min-w-0">
            <p className="text-xs text-dark-on-surface-variant">Active Connection Route</p>
            <p className="font-mono text-xs sm:text-sm text-dark-on-surface truncate">
              {routeTarget}
            </p>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-3 font-mono text-xs">
          <span className="px-2.5 py-1 rounded-md bg-dark-surface-container-lowest border border-dark-outline-variant text-dark-primary tabular-nums">
            RTT: {latencyMs !== null ? `${latencyMs} ms` : '—'}
          </span>
          <span className="px-2.5 py-1 rounded-md bg-dark-surface-container-lowest border border-dark-outline-variant text-dark-on-surface tabular-nums">
            Packets: {packets}
          </span>
        </div>
      </div>

      {/* PC -> Phone Quick Control Card */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-primary/35 p-5 flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <MonitorSmartphone className="w-5 h-5 text-dark-primary shrink-0" />
            <div>
              <h2 className="text-sm font-semibold">PC → Phone Control (Scrcpy)</h2>
              <p className="text-xs text-dark-on-surface-variant">
                {device
                  ? `Target: ${device.name} (${device.adbSerial ?? `${device.host}:5555`})`
                  : 'Pair a phone via USB or Wi-Fi ADB to control it from PC'}
              </p>
            </div>
          </div>
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              disabled={!device}
              onClick={() => handleLaunchScrcpy(false)}
              className="px-3.5 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold disabled:opacity-40"
            >
              Full Mirror
            </button>
            <button
              type="button"
              disabled={!device}
              onClick={() => handleLaunchScrcpy(true)}
              className="px-3.5 py-1.5 rounded-lg bg-dark-surface-container-high border border-dark-primary/40 hover:border-dark-primary text-dark-primary text-xs font-semibold disabled:opacity-40"
            >
              OTG Mouse/KB Only
            </button>
            <button
              type="button"
              onClick={onJumpMirror}
              className="px-3.5 py-1.5 rounded-lg bg-dark-surface-container border border-dark-outline-variant hover:border-dark-primary text-xs font-medium"
            >
              Single-App / Options
            </button>
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          {[
            { label: 'Back', Icon: ArrowLeft, action: 'back' },
            { label: 'Home', Icon: Home, action: 'home' },
            { label: 'Screenshot', Icon: Camera, action: 'screenshot' },
            { label: 'Vol +', Icon: Volume2, action: 'vol_up' },
            { label: 'Vol −', Icon: Volume1, action: 'vol_down' },
          ].map(({ label, Icon, action }) => (
            <button
              key={action}
              type="button"
              disabled={!device}
              onClick={() => handlePhoneControl(action)}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container border border-dark-outline-variant hover:border-dark-primary disabled:opacity-40 text-xs font-medium"
            >
              <Icon className="w-3.5 h-3.5 text-dark-primary shrink-0" />
              <span>{label}</span>
            </button>
          ))}
        </div>

        {ctrlMsg && (
          <p className="font-mono text-[11px] text-dark-primary bg-dark-surface-container-lowest border border-dark-outline-variant rounded-lg px-3 py-1.5">
            {ctrlMsg}
          </p>
        )}
      </div>

      {/* Phone -> PC Feature Cards */}
      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
        {[
          {
            label: '60Hz Laptop Trackpad',
            Icon: MousePointer,
            desc: 'UDP/TCP binary deltas (16ms batch). Single tap = Left, 2-finger tap = Right, 2-finger drag = Scroll, Double-tap hold = Drag & Drop.',
          },
          {
            label: 'Remote Keyboard & Actions',
            Icon: Keyboard,
            desc: 'Ctrl+C/V/X/Z/A, Backspace, Enter, Esc, Alt+Tab, Win+D, and Unicode Type Text via Win32 SendInput.',
          },
          {
            label: 'Two-Way Clipboard Sync',
            Icon: Clipboard,
            desc: 'Push or pull text directly between Phone ↔ PC using token-authenticated /api/clipboard.',
          },
          {
            label: 'Media & Volume Keys',
            Icon: PlayCircle,
            desc: 'Prev, Play/Pause, Next, Vol−, Mute, and Vol+ via silent Win32 media keys.',
          },
          {
            label: 'Lock PC',
            Icon: Lock,
            desc: 'Instant LockWorkStation command with zero flashing CMD windows.',
          },
          {
            label: 'Sleep PC',
            Icon: Moon,
            desc: 'Silent SetSuspendState power action protected by pairing token.',
          },
        ].map(({ label, Icon, desc }) => (
          <div
            key={label}
            className="card-smooth p-5 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col items-start gap-2.5"
          >
            <div className="w-10 h-10 rounded-xl bg-dark-surface-container-high border border-dark-outline-variant/70 flex items-center justify-center">
              <Icon className="w-5 h-5 text-dark-primary" />
            </div>
            <span className="text-sm font-semibold">{label}</span>
            <span className="text-xs text-dark-on-surface-variant leading-relaxed">{desc}</span>
          </div>
        ))}
      </div>
    </section>
  );
};
