import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  browseHostFiles,
  fetchPairingPayload,
  regeneratePinOnHost,
  setAllHostTransfersPaused,
  setHostTransferPaused,
  toggleHostModule,
} from '../lib/api';
import { classifyByName, generatePin, isDotfile } from '../lib/format';
import {
  MODE_SPEED_LABELS,
  type ConnectionMode,
  type DeviceInfo,
  type FileCategory,
  type FileEntry,
  type NavView,
  type PairingPayload,
  type TransferItem,
} from '../types';

const INITIAL_DEVICES: DeviceInfo[] = [
  {
    id: 'redmi',
    name: 'Redmi 12 5G',
    model: 'Redmi 12 5G',
    platform: 'android',
    host: '127.0.0.1',
    port: 47778,
    mode: 'usb',
    batteryPct: 84,
    freeBytes: 72 * 1024 * 1024 * 1024,
    paired: true,
    online: true,
    connectionLabel: 'Connected via USB Cable',
    counts: {
      photos: { count: 1420, sizeLabel: '4.8 GB' },
      videos: { count: 86, sizeLabel: '12.4 GB' },
      audio: { count: 312, sizeLabel: '1.9 GB' },
      hidden: { count: 48, sizeLabel: '320 MB' },
    },
  },
  {
    id: 'moto',
    name: 'Moto G96',
    model: 'Moto G96',
    platform: 'android',
    host: '192.168.1.48',
    port: 47778,
    mode: 'wifi',
    batteryPct: 68,
    freeBytes: 114 * 1024 * 1024 * 1024,
    paired: true,
    online: true,
    connectionLabel: 'Connected via Wi-Fi Direct',
    counts: {
      photos: { count: 892, sizeLabel: '3.1 GB' },
      videos: { count: 41, sizeLabel: '7.6 GB' },
      audio: { count: 184, sizeLabel: '1.1 GB' },
      hidden: { count: 29, sizeLabel: '148 MB' },
    },
  },
];

const INITIAL_FILES_BY_DEVICE: Record<string, FileEntry[]> = {
  redmi: [
    {
      name: 'IMG_4821_RAW.dng',
      path: '/DCIM/Camera/IMG_4821_RAW.dng',
      isDir: false,
      isHidden: false,
      category: 'photos',
      sizeBytes: 29_779_558,
      modifiedMs: Date.now() - 3600_000,
      mimeType: 'image/x-adobe-dng',
    },
    {
      name: 'Sunset_Ghat_HDR.jpg',
      path: '/DCIM/Camera/Sunset_Ghat_HDR.jpg',
      isDir: false,
      isHidden: false,
      category: 'photos',
      sizeBytes: 6_815_744,
      modifiedMs: Date.now() - 7200_000,
      mimeType: 'image/jpeg',
    },
    {
      name: 'Vacation_4K_Clip.mp4',
      path: '/DCIM/Camera/Vacation_4K_Clip.mp4',
      isDir: false,
      isHidden: false,
      category: 'videos',
      sizeBytes: 1_610_612_736,
      modifiedMs: Date.now() - 10_800_000,
      mimeType: 'video/mp4',
    },
    {
      name: 'Voice_Memo.m4a',
      path: '/Recordings/Voice_Memo.m4a',
      isDir: false,
      isHidden: false,
      category: 'audio',
      sizeBytes: 14_889_779,
      modifiedMs: Date.now() - 14_400_000,
      mimeType: 'audio/mp4',
    },
    {
      name: '.nomedia',
      path: '/Android/media/.nomedia',
      isDir: false,
      isHidden: true,
      category: 'hidden',
      sizeBytes: 12_288,
      modifiedMs: Date.now() - 86_400_000,
      mimeType: 'application/octet-stream',
    },
    {
      name: '.linkpulse_state.json',
      path: '/Documents/.linkpulse_state.json',
      isDir: false,
      isHidden: true,
      category: 'hidden',
      sizeBytes: 4_096,
      modifiedMs: Date.now() - 1800_000,
      mimeType: 'text/plain',
    },
  ],
  moto: [
    {
      name: 'PXL_Moto_Portrait.jpg',
      path: '/DCIM/Camera/PXL_Moto_Portrait.jpg',
      isDir: false,
      isHidden: false,
      category: 'photos',
      sizeBytes: 5_452_595,
      modifiedMs: Date.now() - 5000_000,
      mimeType: 'image/jpeg',
    },
    {
      name: 'Concert_Clip_60fps.mp4',
      path: '/DCIM/Camera/Concert_Clip_60fps.mp4',
      isDir: false,
      isHidden: false,
      category: 'videos',
      sizeBytes: 842_000_000,
      modifiedMs: Date.now() - 18_000_000,
      mimeType: 'video/mp4',
    },
    {
      name: 'Podcast_Cut.mp3',
      path: '/Music/Podcast_Cut.mp3',
      isDir: false,
      isHidden: false,
      category: 'audio',
      sizeBytes: 38_400_000,
      modifiedMs: Date.now() - 25_000_000,
      mimeType: 'audio/mpeg',
    },
    {
      name: '.nomedia',
      path: '/Pictures/.nomedia',
      isDir: false,
      isHidden: true,
      category: 'hidden',
      sizeBytes: 8_192,
      modifiedMs: Date.now() - 40_000_000,
      mimeType: 'application/octet-stream',
    },
  ],
};

const INITIAL_QUEUE: TransferItem[] = [
  {
    id: 'tx-1',
    name: 'Vacation_4K_Clip.mp4',
    sourcePath: '/DCIM/Camera/Vacation_4K_Clip.mp4',
    targetPath: 'Downloads/LinkPulse',
    direction: 'download',
    totalBytes: 1_572_864_000,
    transferredBytes: 1_163_919_360,
    speedMbps: 142.8,
    state: 'running',
    deviceId: 'redmi',
  },
  {
    id: 'tx-2',
    name: 'IMG_4821_RAW.dng',
    sourcePath: '/DCIM/Camera/IMG_4821_RAW.dng',
    targetPath: 'Downloads/LinkPulse',
    direction: 'download',
    totalBytes: 29_779_558,
    transferredBytes: 29_779_558,
    speedMbps: 0,
    state: 'completed',
    deviceId: 'redmi',
  },
  {
    id: 'tx-3',
    name: '.nomedia',
    sourcePath: '/Android/media/.nomedia',
    targetPath: 'Downloads/LinkPulse',
    direction: 'download',
    totalBytes: 12_288,
    transferredBytes: 4_096,
    speedMbps: 0,
    state: 'queued',
    deviceId: 'redmi',
  },
];

const INITIAL_PAIRING: PairingPayload = {
  v: 1,
  name: 'WIN11-PC',
  host: '192.168.1.42',
  port: 47778,
  pin: '482-910',
  usbPort: 47779,
  token: 'lp_v1_preview_token',
};

export function useLinkPulseStore() {
  const [activeView, setActiveView] = useState<NavView>('devices');
  const [devices] = useState<DeviceInfo[]>(INITIAL_DEVICES);
  const [activeDeviceId, setActiveDeviceId] = useState<string>('redmi');
  const [mode, setMode] = useState<ConnectionMode>('usb');
  const [showHidden, setShowHidden] = useState<boolean>(true);
  const [activeCategory, setActiveCategory] = useState<FileCategory>('photos');
  const [filesByDevice, setFilesByDevice] = useState<Record<string, FileEntry[]>>(INITIAL_FILES_BY_DEVICE);
  const [queue, setQueue] = useState<TransferItem[]>(INITIAL_QUEUE);
  const [allPaused, setAllPaused] = useState<boolean>(false);
  const [queuedNames, setQueuedNames] = useState<Set<string>>(new Set());
  const [pairing, setPairing] = useState<PairingPayload>(INITIAL_PAIRING);

  const activeDevice = useMemo(
    () => devices.find((d) => d.id === activeDeviceId) ?? devices[0],
    [devices, activeDeviceId],
  );

  const activeFiles = useMemo(
    () => filesByDevice[activeDeviceId] ?? [],
    [filesByDevice, activeDeviceId],
  );

  // Sync live pairing payload & optional local files when running inside Tauri shell
  useEffect(() => {
    fetchPairingPayload().then((payload) => {
      if (payload) setPairing(payload);
    });
  }, []);

  useEffect(() => {
    browseHostFiles('', showHidden, activeCategory).then((hostEntries) => {
      if (hostEntries && hostEntries.length > 0) {
        setFilesByDevice((prev) => ({ ...prev, [activeDeviceId]: hostEntries }));
      }
    });
  }, [activeDeviceId, showHidden, activeCategory]);

  // Keep transfer speed responsive to selected mode (and update queued transfers visually in preview)
  const modeSpeedNum = useMemo(() => {
    const label = MODE_SPEED_LABELS[mode].speed;
    return parseFloat(label) || 142.8;
  }, [mode]);

  useEffect(() => {
    setQueue((prev) =>
      prev.map((item) =>
        item.state === 'running' ? { ...item, speedMbps: modeSpeedNum } : item,
      ),
    );
  }, [modeSpeedNum]);

  const activeQueueCount = useMemo(
    () => queue.filter((q) => q.state !== 'completed' && q.state !== 'canceled').length,
    [queue],
  );

  const liveSpeedLabel = allPaused ? 'Paused' : MODE_SPEED_LABELS[mode].speed;

  const copyToPc = useCallback(
    (file: FileEntry) => {
      setQueuedNames((prev) => new Set(prev).add(file.name));
      setQueue((prev) => {
        if (prev.some((q) => q.name === file.name && q.state !== 'completed')) return prev;
        return [
          {
            id: `tx-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
            name: file.name,
            sourcePath: file.path,
            targetPath: 'Downloads/LinkPulse',
            direction: 'download',
            totalBytes: file.sizeBytes,
            transferredBytes: 0,
            speedMbps: allPaused ? 0 : modeSpeedNum,
            state: allPaused ? 'paused' : 'running',
            deviceId: activeDeviceId,
          },
          ...prev,
        ];
      });
    },
    [activeDeviceId, allPaused, modeSpeedNum],
  );

  const dropFiles = useCallback(
    (fileList: FileList | File[]) => {
      const list = Array.from(fileList);
      if (list.length === 0) return;

      const newItems: TransferItem[] = list.map((f, idx) => ({
        id: `up-${Date.now()}-${idx}`,
        name: f.name,
        sourcePath: `PC/${f.name}`,
        targetPath: isDotfile(f.name) ? '/Android/media' : '/LinkPulse/Inbox',
        direction: 'upload',
        totalBytes: Math.max(f.size, 1024),
        transferredBytes: 0,
        speedMbps: allPaused ? 0 : modeSpeedNum,
        state: allPaused ? 'paused' : 'running',
        deviceId: activeDeviceId,
      }));

      setQueue((prev) => [...newItems, ...prev]);

      // Also surface dropped dotfiles/files inside current device file list
      const addedEntries: FileEntry[] = list.map((f) => ({
        name: f.name,
        path: `${isDotfile(f.name) ? '/Android/media' : '/LinkPulse/Inbox'}/${f.name}`,
        isDir: false,
        isHidden: isDotfile(f.name),
        category: classifyByName(f.name),
        sizeBytes: f.size,
        modifiedMs: Date.now(),
        mimeType: f.type || 'application/octet-stream',
      }));

      setFilesByDevice((prev) => ({
        ...prev,
        [activeDeviceId]: [...addedEntries, ...(prev[activeDeviceId] ?? [])],
      }));

      setActiveView('queue');
    },
    [activeDeviceId, allPaused, modeSpeedNum],
  );

  const togglePauseAll = useCallback(() => {
    setAllPaused((prev) => {
      const next = !prev;
      setHostTransferPaused('', next).catch(() => {});
      setAllHostTransfersPaused(next).catch(() => {});
      setQueue((q) =>
        q.map((item) => {
          if (item.state === 'completed' || item.state === 'canceled') return item;
          if (next) return { ...item, state: 'paused', speedMbps: 0 };
          return { ...item, state: 'running', speedMbps: modeSpeedNum };
        }),
      );
      return next;
    });
  }, [modeSpeedNum]);

  const togglePauseItem = useCallback(
    (id: string) => {
      setQueue((prev) =>
        prev.map((item) => {
          if (item.id !== id) return item;
          const nextPaused = item.state !== 'paused';
          setHostTransferPaused(id, nextPaused).catch(() => {});
          return {
            ...item,
            state: nextPaused ? 'paused' : 'running',
            speedMbps: nextPaused ? 0 : modeSpeedNum,
          };
        }),
      );
    },
    [modeSpeedNum],
  );

  const clearCompleted = useCallback(() => {
    setQueue((prev) => prev.filter((item) => item.state !== 'completed'));
  }, []);

  const regeneratePin = useCallback(() => {
    regeneratePinOnHost().then((fresh) => {
      if (fresh) {
        setPairing(fresh);
      } else {
        setPairing((prev) => ({ ...prev, pin: generatePin() }));
      }
    });
  }, []);

  const toggleModule = useCallback((id: string, enabled: boolean) => {
    toggleHostModule(id, enabled).catch(() => {});
  }, []);

  const jumpTo = useCallback((view: NavView, category?: FileCategory) => {
    setActiveView(view);
    if (category) setActiveCategory(category);
  }, []);

  return {
    activeView,
    setActiveView,
    devices,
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
    activeFiles,
    queue,
    activeQueueCount,
    allPaused,
    queuedNames,
    pairing,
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
