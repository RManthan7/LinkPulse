import React from 'react';
import { Lock, MousePointer, PlayCircle, ShieldCheck } from 'lucide-react';

export const RemoteView: React.FC = () => {
  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">PC Remote</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Control media playback, wireless trackpad, and Lock PC directly from paired Android phones
          </p>
        </div>
        <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-status-connected/15 border border-status-connected/40 text-xs font-mono text-status-connected">
          <ShieldCheck className="w-3.5 h-3.5 shrink-0" />
          <span>Token-Protected Active</span>
        </span>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        {[
          {
            label: 'Media Controls',
            Icon: PlayCircle,
            desc: 'Play/Pause, Next, Previous, Vol+/Vol−, and Mute via Win32 media keys',
          },
          {
            label: 'Wireless Trackpad',
            Icon: MousePointer,
            desc: 'Zero-latency cursor move, tap-to-click, and right-click from phone screen',
          },
          {
            label: 'Lock PC',
            Icon: Lock,
            desc: 'Instant LockWorkStation command with zero flashing CMD windows',
          },
        ].map(({ label, Icon, desc }) => (
          <div
            key={label}
            className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col items-center gap-2.5 text-center"
          >
            <div className="w-11 h-11 rounded-xl bg-dark-surface-container-high border border-dark-outline-variant/70 flex items-center justify-center">
              <Icon className="w-5 h-5 text-dark-primary" />
            </div>
            <span className="text-sm font-semibold">{label}</span>
            <span className="text-xs text-dark-on-surface-variant leading-relaxed">{desc}</span>
          </div>
        ))}
      </div>

      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant p-4 text-xs font-mono text-dark-on-surface-variant leading-relaxed">
        Endpoint: <span className="text-dark-primary">POST /api/remote</span> — requires valid{' '}
        <span className="text-dark-on-surface">X-LinkPulse-Token</span> from a paired device. Closing LinkPulse minimizes it to the Windows System Tray so Remote, Webcam &amp; File Sharing keep running safely.
      </div>
    </section>
  );
};
