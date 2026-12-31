import React from 'react';
import {
  FolderOpen,
  MonitorSmartphone,
  QrCode,
  Sliders,
  Smartphone,
  Sparkles,
  Video,
  Zap,
} from 'lucide-react';
import type { NavView } from '../types';

interface SidebarProps {
  activeView: NavView;
  onSelect: (view: NavView) => void;
  activeQueueCount: number;
  pcName: string;
}

const NAV_ITEMS: Array<{
  id: NavView;
  label: string;
  Icon: React.ComponentType<{ className?: string }>;
}> = [
  { id: 'devices', label: 'Devices', Icon: Smartphone },
  { id: 'files', label: 'File Manager', Icon: FolderOpen },
  { id: 'queue', label: 'Transfer Queue', Icon: Zap },
  { id: 'mirror', label: 'App Mirror', Icon: MonitorSmartphone },
  { id: 'webcam', label: 'Webcam & Mic', Icon: Video },
  { id: 'remote', label: 'PC Remote', Icon: Sliders },
  { id: 'ai', label: 'LinkPulse AI', Icon: Sparkles },
];

export const Sidebar: React.FC<SidebarProps> = ({
  activeView,
  onSelect,
  activeQueueCount,
  pcName,
}) => {
  return (
    <aside className="hidden md:flex w-60 shrink-0 min-h-screen bg-dark-surface-container-lowest border-r border-dark-outline-variant flex-col justify-between p-4 sticky top-0 h-screen">
      <div className="flex flex-col gap-6 min-w-0">
        <div className="flex items-center gap-2.5 px-2">
          <img
            src="/linkpulse-icon.png"
            alt="LinkPulse"
            className="w-8 h-8 rounded-lg object-cover shrink-0"
          />
          <div className="flex flex-col leading-tight min-w-0">
            <span className="font-headline text-sm font-semibold tracking-tight truncate">
              LinkPulse
            </span>
            <span className="font-mono text-[11px] text-dark-on-surface-variant truncate">
              {pcName}
            </span>
          </div>
        </div>

        <nav className="flex flex-col gap-1" aria-label="Main navigation">
          {NAV_ITEMS.map(({ id, label, Icon }) => {
            const active = activeView === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => onSelect(id)}
                className={`flex items-center justify-between gap-2 px-3 py-2.5 rounded-lg text-sm font-medium text-left transition-colors ${
                  active
                    ? 'bg-dark-surface-container-high text-dark-primary border border-dark-outline-variant'
                    : 'text-dark-on-surface-variant hover:bg-dark-surface-container-low border border-transparent hover:text-dark-on-surface'
                }`}
              >
                <span className="flex items-center gap-2.5 min-w-0">
                  <Icon className="w-4 h-4 shrink-0" />
                  <span className="truncate">{label}</span>
                </span>
                {id === 'queue' && activeQueueCount > 0 && (
                  <span className="px-2 py-0.5 rounded-full bg-dark-primary text-dark-on-primary font-mono text-xs leading-none tabular-nums shrink-0">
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
        className={`rounded-xl bg-dark-surface-container-low border p-3.5 text-left flex flex-col gap-1.5 transition-colors ${
          activeView === 'pairing'
            ? 'border-dark-primary'
            : 'border-dark-outline-variant hover:border-dark-primary'
        }`}
      >
        <div className="flex items-center gap-2 text-dark-primary text-xs font-semibold">
          <QrCode className="w-4 h-4 shrink-0" />
          <span>Easy Pairing</span>
        </div>
        <p className="text-xs text-dark-on-surface-variant leading-relaxed">
          Plug in USB or scan QR to add a phone.
        </p>
      </button>
    </aside>
  );
};
