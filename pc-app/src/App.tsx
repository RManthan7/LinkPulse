import React from 'react';
import { AiView } from './components/AiView';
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
          {store.statusNotice && (
            <div className="flex items-center justify-between gap-3 px-4 py-2.5 rounded-xl bg-dark-surface-container-high border border-dark-outline-variant text-xs font-mono text-dark-primary">
              <span>{store.statusNotice}</span>
              <button
                type="button"
                onClick={() => store.setStatusNotice(null)}
                className="text-dark-on-surface-variant hover:text-dark-on-surface"
                aria-label="Dismiss notice"
              >
                ×
              </button>
            </div>
          )}

          <div key={store.activeView} className="view-enter flex flex-col gap-6">
          {store.activeView === 'devices' && (
            <DevicesView
              device={store.activeDevice}
              devices={store.devices}
              showHidden={store.showHidden}
              realCounts={store.realCounts}
              onJump={store.jumpTo}
              onUnpair={store.unpairDevice}
              onRefresh={() => store.refreshDevices(true)}
            />
          )}

          {store.activeView === 'files' && (
            <FileManagerView
              device={store.activeDevice}
              filesSource={store.filesSource}
              onSetSource={store.setFilesSource}
              files={store.files}
              currentPath={store.currentPath}
              parentPath={store.parentPath}
              saveFolder={store.saveFolder}
              onChangeSaveFolder={store.handleChangeSaveFolder}
              onPickAndUpload={store.handlePickAndUpload}
              loading={store.filesLoading}
              error={store.filesError}
              showHidden={store.showHidden}
              onToggleHidden={store.setShowHidden}
              activeCategory={store.activeCategory}
              onSelectCategory={store.setActiveCategory}
              onNavigate={(p) => store.refreshFiles(p)}
              onRefresh={() => store.refreshFiles()}
              onCopyToPc={store.copyToPc}
              onDropFiles={store.dropFiles}
              onGoPair={() => store.setActiveView('pairing')}
            />
          )}

          {store.activeView === 'queue' && (
            <TransferQueueView
              items={store.queue}
              allPaused={store.allPaused}
              onTogglePauseAll={store.togglePauseAll}
              onTogglePauseItem={store.togglePauseItem}
              onClearCompleted={store.clearCompleted}
              onCancelAll={store.cancelAll}
            />
          )}

          {store.activeView === 'mirror' && (
            <MirrorView
              device={store.activeDevice}
              tools={store.tools}
              latencyMs={store.latencyMs}
              onRefreshTools={store.refreshTools}
              onGoPair={() => store.setActiveView('pairing')}
              onLogError={store.logError}
            />
          )}

          {store.activeView === 'webcam' && (
            <WebcamView
              device={store.activeDevice}
              onGoPair={() => store.setActiveView('pairing')}
            />
          )}

          {store.activeView === 'remote' && (
            <RemoteView
              device={store.activeDevice}
              mode={store.mode}
              latencyMs={store.latencyMs}
              onJumpMirror={() => store.setActiveView('mirror')}
            />
          )}

          {store.activeView === 'ai' && (
            <AiView
              device={store.activeDevice}
              latencyMs={store.latencyMs}
              liveSpeedMbps={store.liveSpeedMbps}
              files={store.files}
              logs={store.diagnosticLogs}
              onApplyEcoMirror={() => store.setActiveView('mirror')}
            />
          )}

          {store.activeView === 'pairing' && (
            <PairingView
              payload={store.pairing}
              pairedDevices={store.devices}
              discoveredDevices={store.discoveredDevices}
              onRegeneratePin={store.regeneratePin}
              onConnectUsb={store.connectUsb}
              onUnpair={store.unpairDevice}
              onRefresh={() => store.refreshDevices(true)}
            />
          )}
          </div>
        </main>
      </div>
    </div>
  );
};

export default App;
