import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  AppWindow,
  ArrowLeft,
  Camera,
  Cast,
  Copy,
  Download,
  Home,
  MonitorSmartphone,
  RotateCw,
  Volume1,
  Volume2,
  Wifi,
} from 'lucide-react';
import {
  connectWifiAdb,
  fetchScrcpyStatus,
  installCliTools,
  isTauriRuntime,
  listPhoneApps,
  pairWifiAdb,
  sendDeviceControl,
  startScrcpySession,
  stopScrcpySession,
} from '../lib/api';
import type { DeviceInfo, EnvironmentTools } from '../types';

interface MirrorViewProps {
  device: DeviceInfo | null;
  tools: EnvironmentTools | null;
  latencyMs: number | null;
  onRefreshTools: () => void;
  onGoPair: () => void;
  onLogError?: (source: string, message: string) => void;
}

export const MirrorView: React.FC<MirrorViewProps> = ({
  device,
  tools,
  latencyMs,
  onRefreshTools,
  onGoPair,
  onLogError,
}) => {
  const [running, setRunning] = useState(false);
  const [preset, setPreset] = useState<'eco' | 'balanced' | 'sharp'>('eco');
  const [controlMode, setControlMode] = useState<'mirror' | 'single-app' | 'otg'>('mirror');
  const [turnScreenOff, setTurnScreenOff] = useState(false);
  const [newDisplay, setNewDisplay] = useState(true);
  const [selectedPkg, setSelectedPkg] = useState('');
  const [apps, setApps] = useState<string[]>([]);
  const [pairAddr, setPairAddr] = useState('');
  const [pairCode, setPairCode] = useState('');
  const [wifiAddr, setWifiAddr] = useState('');
  const [installing, setInstalling] = useState(false);
  const [copiedCmd, setCopiedCmd] = useState(false);
  const [statusMsg, setStatusMsg] = useState('Idle — select a paired phone and start mirroring');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const singleAppMode = controlMode === 'single-app';
  const otgMode = controlMode === 'otg';

  useEffect(() => {
    if (device?.host && !device.adbSerial && !wifiAddr) {
      setWifiAddr(`${device.host}:`);
    }
  }, [device?.host, device?.adbSerial]);

  const presets = {
    eco: { label: '720p • 30 fps (Low RAM)', args: '--max-size=720 --video-bit-rate=4M --max-fps=30' },
    balanced: { label: '1080p • 60 fps', args: '--max-size=1080 --video-bit-rate=8M --max-fps=60' },
    sharp: { label: 'Native • 60 fps', args: '--video-bit-rate=12M --max-fps=60' },
  };

  useEffect(() => {
    if (!device || !isTauriRuntime()) {
      setRunning(false);
      return;
    }
    const poll = () => {
      fetchScrcpyStatus(device.id)
        .then((st) => {
          if (st) {
            setRunning(st.running);
            if (st.running) setStatusMsg(st.message);
          }
        })
        .catch(() => {});
    };
    poll();
    const timer = window.setInterval(poll, 2500);
    return () => window.clearInterval(timer);
  }, [device?.id]);

  const handleToggle = async () => {
    if (!device) return;
    setErrorMsg(null);
    if (!isTauriRuntime()) {
      setErrorMsg('Open the LinkPulse Windows desktop app to launch scrcpy.');
      return;
    }
    try {
      if (running) {
        const res = await stopScrcpySession(device.id);
        setRunning(res.running);
        setStatusMsg(res.message);
      } else {
        const pkg = singleAppMode ? selectedPkg.trim() : undefined;
        const res = await startScrcpySession(
          device.id,
          preset,
          pkg,
          singleAppMode && newDisplay,
          !otgMode && turnScreenOff,
          otgMode,
        );
        setRunning(res.running);
        setStatusMsg(res.message);
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setRunning(false);
      setErrorMsg(msg);
      onLogError?.('scrcpy', msg);
    }
  };

  const handleControl = async (action: string) => {
    if (!device) return;
    setErrorMsg(null);
    if (!isTauriRuntime()) {
      setErrorMsg('Device controls require the LinkPulse Windows desktop app + ADB.');
      return;
    }
    try {
      const msg = await sendDeviceControl(device.id, action);
      setStatusMsg(msg);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setErrorMsg(msg);
      onLogError?.('adb', msg);
    }
  };

  const handleInstallWinget = async () => {
    if (!isTauriRuntime()) return;
    setInstalling(true);
    setErrorMsg(null);
    setStatusMsg('Installing missing tools silently via WinGet (may take 30–60s)...');
    try {
      const res = await installCliTools(!tools?.adbAvailable, !tools?.scrcpyAvailable);
      setStatusMsg(res);
      onRefreshTools();
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setErrorMsg(msg);
      onLogError?.('winget', msg);
    } finally {
      setInstalling(false);
    }
  };

  const handleCopyInstallCmd = async () => {
    const cmds = [
      !tools?.adbAvailable ? 'winget install Google.PlatformTools' : null,
      !tools?.scrcpyAvailable ? 'winget install Genymobile.scrcpy' : null,
    ].filter(Boolean);
    const line = cmds.join(' && ') || 'winget install Google.PlatformTools && winget install Genymobile.scrcpy';
    try {
      await navigator.clipboard.writeText(line);
      setCopiedCmd(true);
      setTimeout(() => setCopiedCmd(false), 1500);
    } catch {
      // Clipboard unavailable
    }
  };

  const handlePairWifi = async () => {
    if (!isTauriRuntime()) return;
    setErrorMsg(null);
    setStatusMsg(`Pairing Wireless Debugging at ${pairAddr || 'phone'}...`);
    try {
      const msg = await pairWifiAdb(pairAddr, pairCode);
      setStatusMsg(`Paired! ${msg} — Now enter the main IP:PORT below and click Connect.`);
      setPairCode('');
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setErrorMsg(msg);
      onLogError?.('wifi-adb-pair', msg);
    }
  };

  const handleConnectWifi = async () => {
    if (!isTauriRuntime()) return;
    setErrorMsg(null);
    setStatusMsg(`Connecting Wi-Fi ADB to ${wifiAddr || 'phone'}...`);
    try {
      const msg = await connectWifiAdb(wifiAddr);
      setStatusMsg(msg);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setErrorMsg(msg);
      onLogError?.('wifi-adb', msg);
    }
  };

  const handleLoadApps = async () => {
    if (!device || !isTauriRuntime()) return;
    setErrorMsg(null);
    try {
      const list = await listPhoneApps(device.id);
      setApps(list);
      if (list.length > 0 && !selectedPkg) setSelectedPkg(list[0]);
      setStatusMsg(`Loaded ${list.length} user app package(s) from ${device.name}`);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setErrorMsg(msg);
      onLogError?.('scrcpy-apps', msg);
    }
  };

  const controlButtons = [
    { label: 'Back', Icon: ArrowLeft, action: 'back' },
    { label: 'Home', Icon: Home, action: 'home' },
    { label: 'Screenshot', Icon: Camera, action: 'screenshot' },
    { label: 'Rotate', Icon: RotateCw, action: 'rotate' },
    { label: 'Vol Up', Icon: Volume2, action: 'vol_up' },
    { label: 'Vol Down', Icon: Volume1, action: 'vol_down' },
  ];

  const isWifiDevice = device && !device.adbSerial;
  const highLatency = latencyMs !== null && latencyMs > 80;

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">App Mirror &amp; Control</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Scrcpy mirroring, Single-App Window Mode &amp; Wi-Fi ADB tuned for Intel i3-2130 / 8 GB RAM
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={onRefreshTools}
            className="px-3 py-2 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-on-surface transition-colors"
          >
            Check Paths
          </button>
          <button
            type="button"
            disabled={!device}
            onClick={handleToggle}
            className={`px-4 py-2 rounded-lg text-sm font-semibold transition-colors disabled:opacity-40 ${
              running
                ? 'bg-status-warning/20 text-status-warning border border-status-warning/40 hover:bg-status-warning/30'
                : 'bg-dark-primary text-dark-on-primary hover:bg-dark-accent'
            }`}
          >
            {running
              ? 'Stop Mirror'
              : otgMode
                ? 'Launch OTG Control'
                : singleAppMode && selectedPkg
                  ? 'Launch App Window'
                  : 'Launch Scrcpy'}
          </button>
        </div>
      </div>

      {/* Tool status / One-click WinGet Installer banner */}
      {tools && (!tools.scrcpyAvailable || !tools.adbAvailable) ? (
        <div className="rounded-xl bg-status-warning/10 border border-status-warning/40 p-4 text-xs text-status-warning flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1.5 min-w-0 flex-1">
            <p className="font-semibold flex items-center gap-1.5">
              <AlertTriangle className="w-4 h-4 shrink-0" />
              <span>Missing Windows CLI tools (checked PATH, WinGet, Android SDK &amp; Scoop)</span>
            </p>
            {!tools.adbAvailable && (
              <p className="font-mono">• adb not found — winget install Google.PlatformTools</p>
            )}
            {!tools.scrcpyAvailable && (
              <p className="font-mono">• scrcpy not found — winget install Genymobile.scrcpy</p>
            )}
          </div>
          <div className="flex flex-wrap gap-2 shrink-0">
            <button
              type="button"
              onClick={handleCopyInstallCmd}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-status-warning/40 text-xs font-medium"
            >
              <Copy className="w-3.5 h-3.5 shrink-0" />
              <span>{copiedCmd ? 'Copied!' : 'Copy Command'}</span>
            </button>
            <button
              type="button"
              disabled={installing}
              onClick={handleInstallWinget}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold disabled:opacity-50"
            >
              <Download className="w-3.5 h-3.5 shrink-0" />
              <span>{installing ? 'Installing...' : 'Install via WinGet'}</span>
            </button>
          </div>
        </div>
      ) : (
        tools && (
          <div className="rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3.5 py-2 text-[11px] font-mono text-dark-on-surface-variant flex flex-wrap gap-x-4 gap-y-1">
            <span className="text-status-connected">✓ adb: {tools.adbPath}</span>
            <span className="text-status-connected">✓ scrcpy: {tools.scrcpyPath}</span>
          </div>
        )
      )}

      {/* Latency Optimizer suggestion */}
      {highLatency && preset !== 'eco' && (
        <div className="rounded-xl bg-dark-primary/10 border border-dark-primary/40 px-4 py-2.5 text-xs flex flex-wrap items-center justify-between gap-2">
          <span className="font-mono text-dark-primary">
            LinkPulse AI Optimizer: High latency ({latencyMs} ms) — switch to 720p • 30 fps for smoother control.
          </span>
          <button
            type="button"
            onClick={() => setPreset('eco')}
            className="px-3 py-1 rounded bg-dark-primary text-dark-on-primary text-[11px] font-semibold"
          >
            Apply 720p 30fps
          </button>
        </div>
      )}

      {/* Android 11+ Wireless Debugging Pair & Connect Helper */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-xs text-dark-primary font-semibold">
            <Wifi className="w-4 h-4 shrink-0" />
            <span>Wireless Debugging (Android 11+) &amp; Wi-Fi ADB</span>
          </div>
          <span className="font-mono text-[10px] text-dark-on-surface-variant">
            Developer Options → Wireless debugging (read-only pair/connect)
          </span>
        </div>

        {/* Step 1: Pair with pairing code */}
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-[11px] font-mono text-dark-on-surface-variant w-14 shrink-0">1. Pair</span>
          <input
            type="text"
            value={pairAddr}
            onChange={(e) => setPairAddr(e.target.value)}
            placeholder="Pairing IP:PORT (e.g. 192.168.1.12:37123)"
            className="flex-1 min-w-[180px] rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-1.5 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
          />
          <input
            type="text"
            value={pairCode}
            onChange={(e) => setPairCode(e.target.value)}
            placeholder="6-digit code"
            maxLength={7}
            className="w-28 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-1.5 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
          />
          <button
            type="button"
            onClick={handlePairWifi}
            className="px-3 py-1.5 rounded-lg bg-dark-surface-container-high border border-dark-primary/40 hover:border-dark-primary text-xs font-medium text-dark-primary"
          >
            Pair
          </button>
        </div>

        {/* Step 2: Connect using main Wireless Debugging IP:PORT */}
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-[11px] font-mono text-dark-on-surface-variant w-14 shrink-0">2. Conn</span>
          <input
            type="text"
            value={wifiAddr}
            onChange={(e) => setWifiAddr(e.target.value)}
            placeholder="Connect IP:PORT (e.g. 192.168.1.12:41235)"
            className="flex-1 min-w-[180px] rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-1.5 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
          />
          <button
            type="button"
            onClick={handleConnectWifi}
            className="px-3 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold"
          >
            Connect
          </button>
        </div>

        <p className="font-mono text-[10px] text-dark-on-surface-variant leading-relaxed">
          Android 11+: Pair once using the <span className="text-dark-on-surface">pairing port + 6-digit code</span>, then connect with the main Wireless Debugging <span className="text-dark-primary">IP:PORT</span> (port is dynamic, not always 5555). For USB phones, just plug in and click Launch.
        </p>
        {(isWifiDevice || errorMsg) && (
          <p className="font-mono text-[11px] text-dark-on-surface-variant break-words">
            {errorMsg ? (
              <span className="text-status-warning">{errorMsg}</span>
            ) : (
              statusMsg
            )}
          </p>
        )}
      </div>

      {!device ? (
        <div className="rounded-2xl bg-dark-surface-container-low border border-dashed border-dark-outline-variant p-12 flex flex-col items-center gap-3 text-center">
          <MonitorSmartphone className="w-9 h-9 text-dark-on-surface-variant/50" />
          <p className="text-sm text-dark-on-surface-variant">
            No phone paired — pair a device via USB ADB or Wi-Fi to mirror its screen.
          </p>
          <button
            type="button"
            onClick={onGoPair}
            className="px-4 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold"
          >
            Easy Pairing
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6 items-start">
          <div
            className={`rounded-2xl bg-dark-surface-container-lowest border-2 p-6 w-full h-80 flex flex-col items-center justify-center text-center gap-3 transition-colors ${
              running ? 'border-dark-primary' : 'border-dark-outline-variant'
            }`}
          >
            {running ? (
              <Cast className="w-12 h-12 text-dark-primary" />
            ) : singleAppMode ? (
              <AppWindow className="w-12 h-12 text-dark-primary/70" />
            ) : (
              <MonitorSmartphone className="w-12 h-12 text-dark-on-surface-variant/40" />
            )}
            <span className="text-base font-medium text-dark-on-surface">
              {running
                ? otgMode
                  ? `${device.name} OTG Mouse & Keyboard Active`
                  : `${device.name} mirroring in Scrcpy window`
                : otgMode
                  ? 'OTG Mouse & Keyboard Only Ready'
                  : singleAppMode
                    ? 'Single-App Window Mode Ready'
                    : `${device.name} Mirror Ready`}
            </span>
            <span className="font-mono text-[11px] text-dark-on-surface-variant px-3">
              Target: {device.adbSerial ?? `${device.host}:5555`}
            </span>
            <span className="font-mono text-[11px] text-dark-primary/90 px-3">
              {otgMode
                ? '--otg (HID mouse & keyboard, zero video lag)'
                : `${presets[preset].args} --stay-awake${turnScreenOff ? ' --turn-screen-off' : ''}${singleAppMode && selectedPkg ? ` --start-app=${selectedPkg}` : ''}${singleAppMode && newDisplay ? ' --new-display=1080x2400' : ''}`}
            </span>
          </div>

          <div className="flex flex-col gap-4">
            {/* PC -> Phone Control Mode Selector */}
            <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 space-y-3">
              <span className="text-xs font-semibold text-dark-on-surface">
                PC → Phone Control Mode (Scrcpy)
              </span>
              <div className="flex flex-wrap gap-2">
                {([
                  { id: 'mirror', label: 'Full Mirror + Mouse/KB' },
                  { id: 'single-app', label: 'Single-App Window' },
                  { id: 'otg', label: 'OTG Mouse/KB Only' },
                ] as const).map((m) => (
                  <button
                    key={m.id}
                    type="button"
                    onClick={() => setControlMode(m.id)}
                    className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                      controlMode === m.id
                        ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                        : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant hover:text-dark-on-surface'
                    }`}
                  >
                    {m.label}
                  </button>
                ))}
              </div>
              {otgMode ? (
                <p className="text-[11px] text-dark-on-surface-variant leading-relaxed">
                  Pure USB HID keyboard &amp; mouse control with zero video encoding overhead — ideal for ultra-low RAM PCs.
                </p>
              ) : (
                <label className="inline-flex items-center gap-2 text-[11px] text-dark-on-surface-variant cursor-pointer">
                  <input
                    type="checkbox"
                    checked={turnScreenOff}
                    onChange={(e) => setTurnScreenOff(e.target.checked)}
                    className="accent-cyan-400"
                  />
                  <span>Turn phone screen off while mirroring (--turn-screen-off, stays awake via ADB)</span>
                </label>
              )}
              {singleAppMode && (
                <div className="space-y-2 pt-1 border-t border-dark-outline-variant/60">
                  <div className="flex items-center justify-between gap-2 pt-2">
                    <span className="text-[11px] text-dark-on-surface-variant">App Package (--start-app)</span>
                    <button
                      type="button"
                      onClick={handleLoadApps}
                      className="px-2.5 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-medium hover:border-dark-primary"
                    >
                      Load Apps
                    </button>
                  </div>
                  {apps.length > 0 ? (
                    <select
                      value={selectedPkg}
                      onChange={(e) => setSelectedPkg(e.target.value)}
                      className="w-full rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-2.5 py-1.5 font-mono text-xs text-dark-on-surface"
                    >
                      {apps.map((pkg) => (
                        <option key={pkg} value={pkg}>
                          {pkg}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      type="text"
                      value={selectedPkg}
                      onChange={(e) => setSelectedPkg(e.target.value)}
                      placeholder="e.g. com.whatsapp or com.google.android.youtube"
                      className="w-full rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-2.5 py-1.5 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
                    />
                  )}
                  <label className="inline-flex items-center gap-2 text-[11px] text-dark-on-surface-variant cursor-pointer">
                    <input
                      type="checkbox"
                      checked={newDisplay}
                      onChange={(e) => setNewDisplay(e.target.checked)}
                      className="accent-cyan-400"
                    />
                    <span>Open in virtual display (--new-display=1080x2400)</span>
                  </label>
                </div>
              )}
            </div>

            {!otgMode && (
              <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2.5">
                <span className="text-xs font-medium text-dark-on-surface-variant">Scrcpy Quality Preset</span>
                <div className="flex flex-wrap gap-2">
                  {(Object.keys(presets) as Array<keyof typeof presets>).map((k) => (
                    <button
                      key={k}
                      type="button"
                      onClick={() => setPreset(k)}
                      className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                        preset === k
                          ? 'bg-dark-primary text-dark-on-primary border-dark-primary'
                          : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant hover:text-dark-on-surface'
                      }`}
                    >
                      {presets[k].label}
                    </button>
                  ))}
                </div>
              </div>
            )}

            <div className="grid grid-cols-2 gap-3">
              {controlButtons.map(({ label, Icon, action }) => (
                <button
                  key={label}
                  type="button"
                  onClick={() => handleControl(action)}
                  className="p-3.5 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary flex items-center gap-2.5 text-sm font-medium transition-colors min-w-0"
                >
                  <Icon className="w-4 h-4 text-dark-primary shrink-0" />
                  <span className="truncate">{label}</span>
                </button>
              ))}
            </div>

            {errorMsg && (
              <p className="font-mono text-xs text-status-warning bg-status-warning/10 border border-status-warning/40 rounded-lg px-3 py-2 break-words">
                {errorMsg}
              </p>
            )}
            <p className="font-mono text-xs text-dark-on-surface-variant bg-dark-surface-container-lowest border border-dark-outline-variant rounded-lg px-3 py-2 break-words">
              {statusMsg}
            </p>
          </div>
        </div>
      )}
    </section>
  );
};
