import React, { useEffect, useState } from 'react';
import {
  Clipboard,
  Keyboard,
  Lock,
  Moon,
  MousePointer,
  PlayCircle,
  ShieldCheck,
} from 'lucide-react';
import { fetchRemoteStats, isTauriRuntime } from '../lib/api';

export const RemoteView: React.FC = () => {
  const [packets, setPackets] = useState(0);

  useEffect(() => {
    if (!isTauriRuntime()) return;
    const poll = () => {
      fetchRemoteStats()
        .then((s) => {
          if (s) setPackets(s.packetsReceived);
        })
        .catch(() => {});
    };
    poll();
    const t = window.setInterval(poll, 2000);
    return () => window.clearInterval(t);
  }, []);

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">PC Remote</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Zero-lag 60Hz laptop trackpad, full keyboard, clipboard sync, media &amp; power controls
          </p>
        </div>
        <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-status-connected/15 border border-status-connected/40 text-xs font-mono text-status-connected">
          <ShieldCheck className="w-3.5 h-3.5 shrink-0" />
          <span>UDP/TCP :47781 Active</span>
        </span>
      </div>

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
            desc: 'Ctrl+C/V/X/Z/A, Backspace, Enter, Esc, Alt+Tab, Win+D, and full Unicode Type Text via Win32 SendInput.',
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
            className="p-5 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col items-start gap-2.5"
          >
            <div className="w-10 h-10 rounded-xl bg-dark-surface-container-high border border-dark-outline-variant/70 flex items-center justify-center">
              <Icon className="w-5 h-5 text-dark-primary" />
            </div>
            <span className="text-sm font-semibold">{label}</span>
            <span className="text-xs text-dark-on-surface-variant leading-relaxed">{desc}</span>
          </div>
        ))}
      </div>

      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant p-4 text-xs font-mono text-dark-on-surface-variant flex flex-wrap items-center justify-between gap-2">
        <span>
          Endpoints: <span className="text-dark-primary">UDP/TCP :47781</span> •{' '}
          <span className="text-dark-primary">POST /api/remote</span> •{' '}
          <span className="text-dark-primary">GET/POST /api/clipboard</span> (Token required)
        </span>
        <span className="text-dark-on-surface tabular-nums">Packets received: {packets}</span>
      </div>
    </section>
  );
};
