import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  browseHostFiles,
  browsePhoneFiles,
  cancelAllHostTransfers,
  chooseSaveFolder,
  clearHostCompletedTransfers,
  connectUsbDevice,
  fetchEnvironmentTools,
  fetchHostTransfers,
  fetchPairedDevices,
  fetchPairingPayload,
  fetchPhoneStats,
  getSaveFolder,
  isTauriRuntime,
  pickAndUploadFiles,
  pingDeviceLatency,
  queuePhoneDownload,
  regeneratePinOnHost,
  removePairedDevice,
  scanAvailableDevices,
  setAllHostTransfersPaused,
  setHostTransferPaused,
  switchConnectionMode,
  toggleHostModule,
} from '../lib/api';
import { cleanPath, formatSpeed, generatePin, isDotfile } from '../lib/format';
import type {
  ConnectionMode,
  DeviceInfo,
  DiagnosticLog,
  EnvironmentTools,
  FileCategory,
  FileEntry,
  NavView,
  PairingPayload,
  StorageStats,
  TransferItem,
} from '../types';

const EMPTY_PAIRING: PairingPayload = {
  v: 1,
  name: 'LinkPulse PC',
  host: '0.0.0.0',
  port: 47778,
  pin: '------',
  usbPort: 47779,
  webcamPort: 47780,
  remotePort: 47781,
  tunnelUrl: null,
  token: '',
};

const EMPTY_STATS: StorageStats = {
  photos: { count: 0, bytes: 0 },
  videos: { count: 0, bytes: 0 },
  audio: { count: 0, bytes: 0 },
  documents: { count: 0, bytes: 0 },
  hidden: { count: 0, bytes: 0 },
};

export function useLinkPulseStore() {
  const [activeView, setActiveView] = useState<NavView>('devices');
  const [devices, setDevices] = useState<DeviceInfo[]>([]);
  const [discoveredDevices, setDiscoveredDevices] = useState<DeviceInfo[]>([]);
  const [activeDeviceId, setActiveDeviceId] = useState<string | null>(null);
  const [mode, setMode] = useState<ConnectionMode>('usb');
  const [showHidden, setShowHidden] = useState<boolean>(true);
  const [filesSource, setFilesSource] = useState<'phone' | 'pc'>('phone');
  const [activeCategory, setActiveCategory] = useState<FileCategory>('all');
  const [currentPath, setCurrentPath] = useState<string>('');
  const [parentPath, setParentPath] = useState<string | null>(null);
  const [files, setFiles] = useState<FileEntry[]>([]);
  const [filesLoading, setFilesLoading] = useState<boolean>(false);
  const [filesError, setFilesError] = useState<string | null>(null);
  const [phoneStats, setPhoneStats] = useState<StorageStats>(EMPTY_STATS);
  const [saveFolder, setSaveFolder] = useState<string>('');
  const [queue, setQueue] = useState<TransferItem[]>([]);
  const [allPaused, setAllPaused] = useState<boolean>(false);
  const [pairing, setPairing] = useState<PairingPayload>(() =>
    isTauriRuntime() ? EMPTY_PAIRING : { ...EMPTY_PAIRING, pin: generatePin() },
  );
  const [tools, setTools] = useState<EnvironmentTools | null>(null);
  const [statusNotice, setStatusNotice] = useState<string | null>(null);
  const [latencyMs, setLatencyMs] = useState<number | null>(null);
  const [diagnosticLogs, setDiagnosticLogs] = useState<DiagnosticLog[]>([]);

  const logError = useCallback((source: string, message: string) => {
    const time = new Date().toLocaleTimeString([], { hour12: false });
    setDiagnosticLogs((prev) => [{ id: `${Date.now()}-${Math.random()}`, time, source, message }, ...prev].slice(0, 30));
  }, []);

  const activeDevice = useMemo(
    () => devices.find((d) => d.id === activeDeviceId) ?? devices[0] ?? null,
    [devices, activeDeviceId],
  );

  useEffect(() => {
    if (activeDevice) {
      setMode(activeDevice.mode);
    }
  }, [activeDevice?.id]);

  // Real RTT ping every 5s when a paired device is online (feeds AI Latency Optimizer)
  useEffect(() => {
    if (!activeDevice || !activeDevice.online || !isTauriRuntime()) {
      setLatencyMs(null);
      return;
    }
    let cancelled = false;
    const ping = () => {
      pingDeviceLatency(activeDevice.id)
        .then((ms) => {
          if (!cancelled && ms !== null) setLatencyMs(ms);
        })
        .catch(() => {
          if (!cancelled) setLatencyMs(null);
        });
    };
    ping();
    const t = window.setInterval(ping, 5000);
    return () => {
      cancelled = true;
      window.clearInterval(t);
    };
  }, [activeDevice?.id, activeDevice?.online]);

  const refreshTools = useCallback(async () => {
    const t = await fetchEnvironmentTools().catch(() => null);
    if (t) {
      setTools(t);
      setSaveFolder(cleanPath(t.receiveDir));
    }
    return t;
  }, []);

  const refreshDevices = useCallback(async (force = false) => {
    if (!isTauriRuntime()) return;
    try {
      const [paired, available] = await Promise.all([
        fetchPairedDevices(force),
        scanAvailableDevices(force),
      ]);
      setDevices(paired);
      setDiscoveredDevices(available.filter((cand) => !paired.some((p) => p.id === cand.id)));
      setActiveDeviceId((prev) => {
        if (prev && paired.some((p) => p.id === prev)) return prev;
        return paired[0]?.id ?? null;
      });
    } catch {
      // Transient IPC error
    }
  }, []);

  useEffect(() => {
    refreshDevices(false);
    refreshTools();
    getSaveFolder()
      .then((d) => {
        if (d) setSaveFolder(cleanPath(d));
      })
      .catch(() => {});
    fetchPairingPayload()
      .then((p) => {
        if (p) setPairing(p);
      })
      .catch(() => {});

    if (!isTauriRuntime()) return;
    // Fast transfer queue poll (pure in-memory state, zero subprocesses)
    const queueTimer = window.setInterval(() => {
      fetchHostTransfers()
        .then((tx) => setQueue(tx))
        .catch(() => {});
    }, 1500);
    // Slow device/ADB poll (12s interval + 15s Rust backoff when adb is missing/failing)
    const deviceTimer = window.setInterval(() => {
      refreshDevices(false);
    }, 12_000);
    return () => {
      window.clearInterval(queueTimer);
      window.clearInterval(deviceTimer);
    };
  }, [refreshDevices, refreshTools]);

  // Fetch REAL category counts/sizes from paired phone (fixes 0 • 0 B on Devices cards!)
  const refreshStats = useCallback(async () => {
    if (!activeDevice || !activeDevice.online || !isTauriRuntime()) {
      setPhoneStats(EMPTY_STATS);
      return;
    }
    try {
      const stats = await fetchPhoneStats(activeDevice.id, showHidden);
      if (stats) setPhoneStats(stats);
    } catch {
      // Ignore if older phone build doesn't answer yet
    }
  }, [activeDevice?.id, activeDevice?.online, showHidden]);

  useEffect(() => {
    refreshStats();
  }, [refreshStats]);

  // Load REAL files directly from phone or PC save folder without needing to send first
  const refreshFiles = useCallback(
    async (pathOverride?: string, sourceOverride?: 'phone' | 'pc', catOverride?: FileCategory) => {
      if (!isTauriRuntime()) {
        setFiles([]);
        setFilesError(null);
        return;
      }
      const src = sourceOverride ?? filesSource;
      const cat = catOverride ?? activeCategory;
      // When browsing a specific category on Phone, pass empty path so Android scans across storage
      const usePath =
        pathOverride !== undefined
          ? pathOverride
          : src === 'phone' && cat !== 'all'
            ? ''
            : currentPath;

      setFilesLoading(true);
      setFilesError(null);
      try {
        if (src === 'phone') {
          if (!activeDevice || !activeDevice.online) {
            setFiles([]);
            setCurrentPath('');
            setParentPath(null);
            return;
          }
          const res = await browsePhoneFiles(activeDevice.id, usePath, showHidden, cat);
          setFiles(res.entries.map((e) => ({ ...e, path: cleanPath(e.path) })));
          setCurrentPath(cleanPath(res.path));
          setParentPath(res.parent ? cleanPath(res.parent) : null);
        } else {
          const res = await browseHostFiles(usePath, showHidden, cat);
          if (res) {
            setFiles(res.entries.map((e) => ({ ...e, path: cleanPath(e.path) })));
            setCurrentPath(cleanPath(res.path));
            setParentPath(res.parent ? cleanPath(res.parent) : null);
          } else {
            setFiles([]);
          }
        }
      } catch (err) {
        setFiles([]);
        setFilesError(err instanceof Error ? err.message : String(err));
      } finally {
        setFilesLoading(false);
      }
    },
    [activeDevice, filesSource, currentPath, showHidden, activeCategory],
  );

  useEffect(() => {
    if (activeView === 'files') {
      refreshFiles();
    }
  }, [activeView, filesSource, activeDevice?.id, activeDevice?.online, showHidden, activeCategory]);

  const handleChangeSaveFolder = useCallback(async () => {
    if (!isTauriRuntime()) {
      setStatusNotice('Folder picker requires the LinkPulse Windows desktop app');
      return;
    }
    try {
      const picked = await chooseSaveFolder();
      if (picked) {
        const clean = cleanPath(picked);
        setSaveFolder(clean);
        setStatusNotice(`Save folder updated: ${clean}`);
        if (filesSource === 'pc') {
          refreshFiles(clean, 'pc');
        }
      }
    } catch (err) {
      setStatusNotice(err instanceof Error ? err.message : String(err));
    }
  }, [filesSource, refreshFiles]);

  const handlePickAndUpload = useCallback(async () => {
    if (!activeDevice) {
      setStatusNotice('Pair a phone first before sending files');
      return;
    }
    if (!isTauriRuntime()) {
      setStatusNotice('Native file upload requires the LinkPulse Windows desktop app');
      return;
    }
    try {
      const count = await pickAndUploadFiles(activeDevice.id);
      if (count > 0) {
        const tx = await fetchHostTransfers();
        setQueue(tx);
        setStatusNotice(`Started uploading ${count} file(s) to ${activeDevice.name}`);
        setActiveView('queue');
      }
    } catch (err) {
      setStatusNotice(err instanceof Error ? err.message : String(err));
    }
  }, [activeDevice]);

  const liveSpeedMbps = useMemo(() => {
    if (allPaused) return 0;
    return queue
      .filter((q) => q.state === 'running')
      .reduce((acc, q) => acc + (q.speedMbps || 0), 0);
  }, [queue, allPaused]);

  const liveSpeedLabel = allPaused ? 'Paused' : formatSpeed(liveSpeedMbps);

  const activeQueueCount = useMemo(
    () => queue.filter((q) => q.state !== 'completed' && q.state !== 'canceled').length,
    [queue],
  );

  const connectUsb = useCallback(
    async (serial: string) => {
      setStatusNotice(`Connecting USB ADB device ${serial}...`);
      try {
        const dev = await connectUsbDevice(serial);
        await refreshDevices();
        setActiveDeviceId(dev.id);
        setStatusNotice(`Paired ${dev.name} over USB ADB`);
      } catch (err) {
        setStatusNotice(err instanceof Error ? err.message : String(err));
      }
    },
    [refreshDevices],
  );

  const unpairDevice = useCallback(
    async (deviceId: string) => {
      try {
        await removePairedDevice(deviceId);
        setDevices((prev) => {
          const next = prev.filter((d) => d.id !== deviceId);
          setActiveDeviceId((cur) => (cur === deviceId ? next[0]?.id ?? null : cur));
          return next;
        });
        setStatusNotice('Device unpaired and removed');
        if (isTauriRuntime()) await refreshDevices();
      } catch (err) {
        setStatusNotice(err instanceof Error ? err.message : String(err));
      }
    },
    [refreshDevices],
  );

  const copyToPc = useCallback(
    async (file: FileEntry) => {
      if (!activeDevice) {
        setStatusNotice('No paired phone selected');
        return;
      }
      if (!isTauriRuntime()) {
        setStatusNotice('Download requires the LinkPulse Desktop app');
        return;
      }
      try {
        await queuePhoneDownload(activeDevice.id, file.path, file.name, file.sizeBytes);
        const tx = await fetchHostTransfers();
        setQueue(tx);
        setStatusNotice(`Downloading ${file.name} → ${saveFolder || 'Downloads\\LinkPulse'}`);
      } catch (err) {
        setStatusNotice(err instanceof Error ? err.message : String(err));
      }
    },
    [activeDevice, saveFolder],
  );

  const dropFiles = useCallback(
    (fileList: FileList | File[]) => {
      if (!activeDevice) {
        setStatusNotice('Pair a phone first before sending files');
        return;
      }
      const list = Array.from(fileList);
      if (list.length === 0) return;
      const queued: TransferItem[] = list.map((f, idx) => ({
        id: `up-${Date.now()}-${idx}`,
        name: f.name,
        sourcePath: f.name,
        targetPath: `${activeDevice.name}/${isDotfile(f.name) ? 'Android/media' : 'Downloads/LinkPulse'}`,
        direction: 'upload',
        totalBytes: Math.max(f.size, 0),
        transferredBytes: 0,
        speedMbps: 0,
        state: 'queued',
        deviceId: activeDevice.id,
        error: 'Use "Send File to Phone" button for direct TCP upload from disk',
      }));
      setQueue((prev) => [...queued, ...prev]);
      setActiveView('queue');
    },
    [activeDevice],
  );

  const togglePauseAll = useCallback(async () => {
    const next = !allPaused;
    setAllPaused(next);
    if (isTauriRuntime()) await setAllHostTransfersPaused(next).catch(() => {});
    setQueue((prev) =>
      prev.map((item) => {
        if (item.state === 'completed' || item.state === 'canceled') return item;
        return next ? { ...item, state: 'paused', speedMbps: 0 } : { ...item, state: 'running' };
      }),
    );
  }, [allPaused]);

  const togglePauseItem = useCallback(async (id: string) => {
    let nextPaused = false;
    setQueue((prev) =>
      prev.map((item) => {
        if (item.id !== id) return item;
        nextPaused = item.state !== 'paused';
        return { ...item, state: nextPaused ? 'paused' : 'running', speedMbps: nextPaused ? 0 : item.speedMbps };
      }),
    );
    if (isTauriRuntime()) await setHostTransferPaused(id, nextPaused).catch(() => {});
  }, []);

  const clearCompleted = useCallback(async () => {
    if (isTauriRuntime()) await clearHostCompletedTransfers().catch(() => {});
    setQueue((prev) => prev.filter((item) => item.state !== 'completed' && item.state !== 'canceled'));
  }, []);

  const cancelAll = useCallback(async () => {
    if (isTauriRuntime()) await cancelAllHostTransfers().catch(() => {});
    setQueue([]);
    setAllPaused(false);
    setStatusNotice('Transfer queue cleared');
  }, []);

  const regeneratePin = useCallback(async () => {
    const fresh = await regeneratePinOnHost().catch(() => null);
    if (fresh) setPairing(fresh);
    else setPairing((prev) => ({ ...prev, pin: generatePin() }));
  }, []);

  const toggleModule = useCallback((id: string, enabled: boolean) => {
    toggleHostModule(id, enabled).catch(() => {});
  }, []);

  const jumpTo = useCallback((view: NavView, category?: FileCategory) => {
    setActiveView(view);
    if (category) {
      setFilesSource('phone');
      setActiveCategory(category);
    }
  }, []);

  const handleSetMode = useCallback(
    async (nextMode: ConnectionMode) => {
      setMode(nextMode);
      if (!activeDevice || !isTauriRuntime()) return;
      try {
        const updated = await switchConnectionMode(activeDevice.id, nextMode);
        setDevices((prev) => prev.map((d) => (d.id === updated.id ? updated : d)));
        if (nextMode === 'usb') {
          setStatusNotice(`USB ADB tunnel active (${updated.host}:${updated.port} / ${updated.adbSerial})`);
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        setStatusNotice(msg);
        logError('mode', msg);
      }
    },
    [activeDevice, logError],
  );

  return {
    activeView,
    setActiveView,
    devices,
    discoveredDevices,
    activeDevice,
    activeDeviceId,
    setActiveDeviceId,
    mode,
    setMode: handleSetMode,
    liveSpeedMbps,
    liveSpeedLabel,
    latencyMs,
    diagnosticLogs,
    logError,
    showHidden,
    setShowHidden,
    filesSource,
    setFilesSource,
    activeCategory,
    setActiveCategory,
    currentPath,
    parentPath,
    files,
    filesLoading,
    filesError,
    refreshFiles,
    realCounts: phoneStats,
    saveFolder,
    handleChangeSaveFolder,
    handlePickAndUpload,
    queue,
    activeQueueCount,
    allPaused,
    pairing,
    tools,
    refreshTools,
    statusNotice,
    setStatusNotice,
    refreshDevices,
    connectUsb,
    unpairDevice,
    copyToPc,
    dropFiles,
    togglePauseAll,
    togglePauseItem,
    clearCompleted,
    cancelAll,
    regeneratePin,
    toggleModule,
    jumpTo,
  };
}
