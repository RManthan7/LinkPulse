import React, { useState } from 'react';

interface RemoteViewProps {
  onToggleModule: (enabled: boolean) => void;
}

export const RemoteView: React.FC<RemoteViewProps> = ({ onToggleModule }) => {
  const [status, setStatus] = useState('Ready — Phase 2 input & Internet relay (:47781)');
  const [activeTool, setActiveTool] = useState<'media' | 'trackpad' | 'lock'>('media');

  const trigger = (tool: 'media' | 'trackpad' | 'lock', msg: string) => {
    setActiveTool(tool);
    setStatus(msg);
    onToggleModule(true);
  };

  return (
    <section className="flex flex-col gap-5">
      <div>
        <h1 className="font-headline text-2xl font-semibold tracking-tight">PC Remote</h1>
        <p className="text-sm text-dark-on-surface-variant">
          Control Windows 11 playback, wireless trackpad, and lock screen from your phone
        </p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <button
          type="button"
          onClick={() => trigger('media', 'Media controls armed (Play/Pause, Next, Volume)')}
          className={`p-6 rounded-xl bg-dark-surface-container-low border flex flex-col items-center gap-2 transition-colors ${
            activeTool === 'media'
              ? 'border-dark-primary'
              : 'border-dark-outline-variant hover:border-dark-primary'
          }`}
        >
          <span className="material-symbols-outlined text-2xl text-dark-primary">play_pause</span>
          <span className="text-sm font-medium">Media Controls</span>
        </button>

        <button
          type="button"
          onClick={() => trigger('trackpad', 'Wireless trackpad listener armed (Phase 2)')}
          className={`p-6 rounded-xl bg-dark-surface-container-low border flex flex-col items-center gap-2 transition-colors ${
            activeTool === 'trackpad'
              ? 'border-dark-primary'
              : 'border-dark-outline-variant hover:border-dark-primary'
          }`}
        >
          <span className="material-symbols-outlined text-2xl text-dark-primary">touch_app</span>
          <span className="text-sm font-medium">Wireless Trackpad</span>
        </button>

        <button
          type="button"
          onClick={() => trigger('lock', 'Lock PC command staged (Win+L / LockWorkStation)')}
          className={`p-6 rounded-xl bg-dark-surface-container-low border flex flex-col items-center gap-2 transition-colors ${
            activeTool === 'lock'
              ? 'border-dark-primary'
              : 'border-dark-outline-variant hover:border-dark-primary'
          }`}
        >
          <span className="material-symbols-outlined text-2xl text-dark-primary">lock</span>
          <span className="text-sm font-medium">Lock PC</span>
        </button>
      </div>

      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant p-4 flex items-center justify-between gap-3">
        <span className="font-mono text-xs text-dark-on-surface-variant">{status}</span>
        <span className="px-2.5 py-0.5 rounded-full bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-mono text-dark-primary shrink-0">
          Phase 2 Module
        </span>
      </div>
    </section>
  );
};
