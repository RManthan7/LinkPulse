import React from 'react';
import type { NavView } from '../types';

interface SidebarProps {
  activeView: NavView;
  onSelect: (view: NavView) => void;
  activeQueueCount: number;
  pcName: string;
}

const NAV_ITEMS: Array<{ id: NavView; label: string; icon: string }> = [
  { id: 'devices', label: 'Devices', icon: 'devices' },
  { id: 'files', label: 'File Manager', icon: 'folder_open' },
  { id: 'queue', label: 'Transfer Queue', icon: 'bolt' },
  { id: 'mirror', label: 'App Mirror', icon: 'phonelink' },
  { id: 'webcam', label: 'Webcam & Mic', icon: 'videocam' },
  { id: 'remote', label: 'PC Remote', icon: 'settings_remote' },
];

export const Sidebar: React.FC<SidebarProps> = ({
  activeView,
  onSelect,
  activeQueueCount,
  pcName,
}) => {
  return (
    <aside className="hidden md:flex w-60 shrink-0 min-h-screen bg-dark-surface-container-lowest border-r border-dark-outline-variant flex-col justify-between p-4 sticky top-0 h-screen">
      <div className="flex flex-col gap-6">
        <div className="flex items-center gap-2.5 px-2">
          <div className="w-8 h-8 rounded bg-dark-primary text-dark-on-primary flex items-center justify-center shrink-0">
            <span className="material-symbols-outlined text-base">hub</span>
          </div>
          <div className="flex flex-col leading-tight">
            <span className="font-headline text-sm font-semibold tracking-tight">LinkPulse</span>
            <span className="font-mono text-[11px] text-dark-on-surface-variant">{pcName}</span>
          </div>
        </div>

        <nav className="flex flex-col gap-1" aria-label="Main navigation">
          {NAV_ITEMS.map((item) => {
            const active = activeView === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelect(item.id)}
                className={`flex items-center justify-between gap-2 px-3 py-2 rounded-lg text-sm font-medium text-left transition-colors ${
                  active
                    ? 'bg-dark-surface-container-high text-dark-primary border border-dark-outline-variant'
                    : 'text-dark-on-surface-variant hover:bg-dark-surface-container-low border border-transparent hover:text-dark-on-surface'
                }`}
              >
                <span className="flex items-center gap-2">
                  <span className="material-symbols-outlined text-base">{item.icon}</span>
                  <span>{item.label}</span>
                </span>
                {item.id === 'queue' && activeQueueCount > 0 && (
                  <span className="px-2 py-0.5 rounded-full bg-dark-primary text-dark-on-primary font-mono text-xs leading-none tabular-nums">
                    {activeQueueCount}
                  </span>
                )}
              </button>
            );
          })}
        </nav>
      </div>

      <button
        type="button"
        onClick={() => onSelect('pairing')}
        className={`rounded-xl bg-dark-surface-container-low border p-3 text-left flex flex-col gap-1 transition-colors ${
          activeView === 'pairing'
            ? 'border-dark-primary'
            : 'border-dark-outline-variant hover:border-dark-primary'
        }`}
      >
        <div className="flex items-center gap-1.5 text-dark-primary text-xs font-medium">
          <span className="material-symbols-outlined text-sm">qr_code_2</span>
          <span>Easy Pairing</span>
        </div>
        <p className="text-xs text-dark-on-surface-variant leading-relaxed">
          Plug in USB or scan QR to add a phone.
        </p>
      </button>
    </aside>
  );
};
