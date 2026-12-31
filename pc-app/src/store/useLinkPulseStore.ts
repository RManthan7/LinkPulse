import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  browseHostFiles,
  browsePhoneFiles,
  clearHostCompletedTransfers,
  connectUsbDevice,
  fetchEnvironmentTools,
  fetchHostTransfers,
  fetchPairedDevices,
  fetchPairingPayload,
  isTauriRuntime,
  queuePhoneDownload,
  regeneratePinOnHost,
  removePairedDevice,
  scanAvailableDevices,
  setAllHostTransfersPaused,
  setHostTransferPaused,
  toggleHostModule,
} from '../lib/api';
import { classifyByName, formatSpeed, generatePin, isDotfile } from '../lib/format';
import type {
  ConnectionMode,
  DeviceInfo,
  EnvironmentTools,
  FileCategory,
  FileEntry,
  NavView,
  PairingPayload,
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
  token: '',
};

export function useLinkPulseStore() {
  const [activeView, setActiveView] = useState<NavView>('devices');
  const [devices, setDevices] = useState<DeviceInfo[]>([]);
  const [discoveredDevices, setDiscoveredDevices] = useState<DeviceInfo[]>([]);
  const [activeDeviceId, setActiveDeviceId] = useState<string | null>(null);
  const [mode, setMode] = useState<ConnectionMode>('usb');
  const [showHidden, setShowHidden] = useState<boolean>(true);
  const [activeCategory, setActiveCategory] = useState<FileCategory>('all');
  const [currentPath, setCurrentPath] = useState<string>('');
  const [parentPath, setParentPath] = useState<string | null>(null);
  const [files, setFiles] = useState<FileEntry[]>([]);
  const [filesLoading, setFilesLoading] = useState<boolean>(false);
  const [filesError, setFilesError] = useState<string | null>(null);
  const [queue, setQueue] = useState<TransferItem[]>([]);
  const [allPaused, setAllPaused] = useState<boolean>(false);
  const [pairing, setPairing] = useState<PairingPayload>(() =>
    isTauriRuntime() ? EMPTY_PAIRING : { ...EMPTY_PAIRING, pin: generatePin() },
  );
  const [tools, setTools] = useState<EnvironmentTools | null>(null);
  const [statusNotice, setStatusNotice] = useState<string | null>(null);

  const activeDevice = useMemo(
    () => devices.find((d) => d.id === activeDeviceId) ?? devices[0] ?? null,
    [devices, activeDeviceId],
  );

  // Sync active mode with selected device's real transport when switching phones
  useEffect(() => {
    if (activeDevice) {
      setMode(activeDevice.mode);
    }
  }, [activeDevice?.id]);

  // Initial load: real paired devices, pairing payload, and adb/scrcpy environment check
  const refreshDevices = useCallback(async () => {
    if (!isTauriRuntime()) return;
    try {
      const [paired, available] = await Promise.all([
        fetchPairedDevices(),
        scanAvailableDevices(),
      ]);
      setDevices(paired);
      setDiscoveredDevices(
        available.filter((cand) => !paired.some((p) => p.id === cand.id)),
      );
      setActiveDeviceId((prev) => {
        if (prev && paired.some((p) => p.id === prev)) return prev;
        return paired[0]?.id ?? null;
      });
    } catch {
      // Keep current list on transient IPC error
    }
  }, []);

  useEffect(() => {
    refreshDevices();
    fetchPairingPayload()
      .then((p) => {
        if (p) setPairing(p);
      })
      .catch(() => {});
    fetchEnvironmentTools()
      .then((t) => {
        if (t) setTools(t);
      })
      .catch(() => {});

    if (!isTauriRuntime()) return;
    const timer = window.setInterval(() => {
      refreshDevices();
      fetchHostTransfers()
        .then((tx) => setQueue(tx))
        .catch(() => {});
    }, 2000);
    return () => window.clearInterval(timer);
  }, [refreshDevices]);

  // Load real files from selected phone (or show local Downloads/LinkPulse when viewing PC inbox)
  const refreshFiles = useCallback(
    async (pathOverride?: string) => {
      if (!isTauriRuntime()) {
        setFiles([]);
        setFilesError(null);
        return;
      }
      const targetPath = pathOverride !== undefined ? pathOverride : currentPath;
      setFilesLoading(true);
      setFilesError(null);
      try {
        if (activeDevice && activeDevice.online) {
          const res = await browsePhoneFiles(
            activeDevice.id,
            targetPath,
            showHidden,
            activeCategory,
          );
          setFiles(res.entries);
          setCurrentPath(res.path);
          setParentPath(res.parent);
        } else {
          const res = await browseHostFiles(targetPath, showHidden, activeCategory);
          if (res) {
            setFiles(res.entries);
            setCurrentPath(res.path);
            setParentPath(res.parent);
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
    [activeDevice, currentPath, showHidden, activeCategory],
  );

  useEffect(() => {
    if (activeView === 'files' || activeView === 'devices') {
      refreshFiles();
    }
  }, [activeView, activeDevice?.id, activeDevice?.online, showHidden, activeCategory]);

  // Real calculated aggregate MB/s speed across running transfers (0.0 MB/s when idle)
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
        if (isTauriRuntime()) {
          await refreshDevices();
        }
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
        setStatusNotice(`Queued ${file.name} from ${activeDevice.name}`);
      } catch (err) {
        setStatusNotice(err instanceof Error ? err.message : String(err));
      }
    },
    [activeDevice],
  );

  const dropFiles = useCallback(
    (fileList: FileList | File[]) => {
      if (!activeDevice) {
        setStatusNotice('Pair a phone first before sending files');
        return;
      }
      const list = Array.from(fileList);
      if (list.length === 0) return;

      // In Tauri/browser drop events without absolute native path, record queued upload status cleanly
      const queued: TransferItem[] = list.map((f, idx) => ({
        id: `up-${Date.now()}-${idx}`,
        name: f.name,
        sourcePath: f.name,
        targetPath: `${activeDevice.name}/${isDotfile(f.name) ? 'Android/media' : 'LinkPulse'}`,
        direction: 'upload',
        totalBytes: Math.max(f.size, 0),
        transferredBytes: 0,
        speedMbps: 0,
        state: 'queued',
        deviceId: activeDevice.id,
        error: isTauriRuntime() ? null : 'Open the LinkPulse Windows app for direct TCP upload',
      }));
      setQueue((prev) => [...queued, ...prev]);
      setActiveView('queue');
    },
    [activeDevice],
  );

  const togglePauseAll = useCallback(async () => {
    const next = !allPaused;
    setAllPaused(next);
    if (isTauriRuntime()) {
      await setAllHostTransfersPaused(next).catch(() => {});
    }
    setQueue((prev) =>
      prev.map((item) => {
        if (item.state === 'completed' || item.state === 'canceled') return item;
        return next
          ? { ...item, state: 'paused', speedMbps: 0 }
          : { ...item, state: 'running' };
      }),
    );
  }, [allPaused]);

  const togglePauseItem = useCallback(async (id: string) => {
    let nextPaused = false;
    setQueue((prev) =>
      prev.map((item) => {
        if (item.id !== id) return item;
        nextPaused = item.state !== 'paused';
        return {
          ...item,
          state: nextPaused ? 'paused' : 'running',
          speedMbps: nextPaused ? 0 : item.speedMbps,
        };
      }),
    );
    if (isTauriRuntime()) {
      await setHostTransferPaused(id, nextPaused).catch(() => {});
    }
  }, []);

  const clearCompleted = useCallback(async () => {
    if (isTauriRuntime()) {
      await clearHostCompletedTransfers().catch(() => {});
    }
    setQueue((prev) => prev.filter((item) => item.state !== 'completed' && item.state !== 'canceled'));
  }, []);

  const regeneratePin = useCallback(async () => {
    const fresh = await regeneratePinOnHost().catch(() => null);
    if (fresh) {
      setPairing(fresh);
    } else {
      setPairing((prev) => ({ ...prev, pin: generatePin() }));
    }
  }, []);

  const toggleModule = useCallback((id: string, enabled: boolean) => {
    toggleHostModule(id, enabled).catch(() => {});
  }, []);

  const jumpTo = useCallback((view: NavView, category?: FileCategory) => {
    setActiveView(view);
    if (category) setActiveCategory(category);
  }, []);

  // Compute real category counts from loaded file listing
  const realCounts = useMemo(() => {
    const counts = {
      photos: { count: 0, bytes: 0 },
      videos: { count: 0, bytes: 0 },
      audio: { count: 0, bytes: 0 },
      documents: { count: 0, bytes: 0 },
      hidden: { count: 0, bytes: 0 },
    };
    for (const f of files) {
      if (f.isDir) continue;
      const cat = f.isHidden ? 'hidden' : classifyByName(f.name);
      if (cat in counts) {
        const key = cat as keyof typeof counts;
        counts[key].count += 1;
        counts[key].bytes += f.sizeBytes;
      }
    }
    return counts;
  }, [files]);

  return {
    activeView,
    setActiveView,
    devices,
    discoveredDevices,
    activeDevice,
    activeDeviceId,
    setActiveDeviceId,
    mode,
    setMode,
    liveSpeedLabel,
    showHidden,
    setShowHidden,
    activeCategory,
    setActiveCategory,
    currentPath,
    parentPath,
    files,
    filesLoading,
    filesError,
    refreshFiles,
    realCounts,
    queue,
    activeQueueCount,
    allPaused,
    pairing,
    tools,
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
    regeneratePin,
    toggleModule,
    jumpTo,
  };
}
