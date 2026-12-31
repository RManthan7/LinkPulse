import React from 'react';

export const RemoteView: React.FC = () => {
  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">PC Remote</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Media controls, wireless trackpad, Lock PC &amp; Internet relay
          </p>
        </div>
        <span className="px-3 py-1 rounded-full bg-dark-surface-container-high border border-dark-outline-variant text-xs font-mono text-dark-primary">
          Scheduled for Phase 4
        </span>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4 opacity-80">
        {[
          { label: 'Media Controls', icon: 'play_pause', desc: 'Play/pause, skip & volume' },
          { label: 'Wireless Trackpad', icon: 'touch_app', desc: 'Low-latency cursor & scroll' },
          { label: 'Lock PC', icon: 'lock', desc: 'One-tap Windows workstation lock' },
        ].map((item) => (
          <div
            key={item.label}
            className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col items-center gap-2 text-center"
          >
            <span className="material-symbols-outlined text-2xl text-dark-primary">{item.icon}</span>
            <span className="text-sm font-medium">{item.label}</span>
            <span className="text-xs text-dark-on-surface-variant">{item.desc}</span>
          </div>
        ))}
      </div>

      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant p-4 text-xs font-mono text-dark-on-surface-variant">
        Phase 4 placeholder — remote input &amp; Internet relay are intentionally left for the next milestone.
      </div>
    </section>
  );
};
