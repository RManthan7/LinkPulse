import React from 'react';
import { DevicesView } from './components/DevicesView';
import { FileManagerView } from './components/FileManagerView';
import { MirrorView } from './components/MirrorView';
import { PairingView } from './components/PairingView';
import { RemoteView } from './components/RemoteView';
import { Sidebar } from './components/Sidebar';
import { TopBar } from './components/TopBar';
import { TransferQueueView } from './components/TransferQueueView';
import { WebcamView } from './components/WebcamView';
import { useLinkPulseStore } from './store/useLinkPulseStore';

export const App: React.FC = () => {
  const store = useLinkPulseStore();

  return (
    <div className="min-h-screen flex bg-dark-surface text-dark-on-surface">
      <Sidebar
        activeView={store.activeView}
        onSelect={store.setActiveView}
        activeQueueCount={store.activeQueueCount}
        pcName={store.pairing.name}
      />

      <div className="flex-1 min-w-0 flex flex-col">
        <TopBar
          devices={store.devices}
          activeDeviceId={store.activeDeviceId}
          onSelectDevice={store.setActiveDeviceId}
          mode={store.mode}
          onSelectMode={store.setMode}
          liveSpeedLabel={store.liveSpeedLabel}
          activeView={store.activeView}
          onSelectView={store.setActiveView}
        />

        <main className="flex-1 p-4 md:p-6 max-w-6xl w-full mx-auto flex flex-col gap-6">
          {store.activeView === 'devices' && (
            <DevicesView
              device={store.activeDevice}
              showHidden={store.showHidden}
              onJump={store.jumpTo}
              onQuickTransfer={() => store.setActiveView('files')}
            />
          )}

          {store.activeView === 'files' && (
            <FileManagerView
              deviceName={store.activeDevice.name}
              files={store.activeFiles}
              showHidden={store.showHidden}
              onToggleHidden={store.setShowHidden}
              activeCategory={store.activeCategory}
              onSelectCategory={store.setActiveCategory}
              onCopyToPc={store.copyToPc}
              onDropFiles={store.dropFiles}
              queuedNames={store.queuedNames}
            />
          )}

          {store.activeView === 'queue' && (
            <TransferQueueView
              items={store.queue}
              allPaused={store.allPaused}
              onTogglePauseAll={store.togglePauseAll}
              onTogglePauseItem={store.togglePauseItem}
              onClearCompleted={store.clearCompleted}
            />
          )}

          {store.activeView === 'mirror' && (
            <MirrorView
              device={store.activeDevice}
              onToggleModule={(on) => store.toggleModule('scrcpy_mirror', on)}
            />
          )}

          {store.activeView === 'webcam' && (
            <WebcamView
              device={store.activeDevice}
              onToggleModule={(on) => store.toggleModule('webcam_mic', on)}
            />
          )}

          {store.activeView === 'remote' && (
            <RemoteView onToggleModule={(on) => store.toggleModule('pc_remote', on)} />
          )}

          {store.activeView === 'pairing' && (
            <PairingView
              payload={store.pairing}
              onRegeneratePin={store.regeneratePin}
            />
          )}
        </main>
      </div>
    </div>
  );
};

export default App;
