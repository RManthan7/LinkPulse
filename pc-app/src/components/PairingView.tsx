import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { Globe, RefreshCw, ShieldCheck } from 'lucide-react';
import { fetchRemoteConfig, isTauriRuntime, saveRemoteConfig } from '../lib/api';
import { MODE_LABELS, type DeviceInfo, type PairingPayload } from '../types';

interface PairingViewProps {
  payload: PairingPayload;
  pairedDevices: DeviceInfo[];
  discoveredDevices: DeviceInfo[];
  onRegeneratePin: () => void;
  onConnectUsb: (serial: string) => void;
  onUnpair: (deviceId: string) => void;
  onRefresh: () => void;
}

export const PairingView: React.FC<PairingViewProps> = ({
  payload,
  pairedDevices,
  discoveredDevices,
  onRegeneratePin,
  onConnectUsb,
  onUnpair,
  onRefresh,
}) => {
  const [qrSvg, setQrSvg] = useState<string>('');
  const [copied, setCopied] = useState(false);
  const [tunnelUrl, setTunnelUrl] = useState('');
  const [tunnelEnabled, setTunnelEnabled] = useState(false);
  const [tunnelStatus, setTunnelStatus] = useState<'idle' | 'online' | 'offline'>('idle');
  const [tunnelMsg, setTunnelMsg] = useState<string | null>(null);

  useEffect(() => {
    if (!isTauriRuntime()) return;
    fetchRemoteConfig()
      .then((cfg) => {
        if (cfg) {
          setTunnelUrl(cfg.tunnelUrl ?? '');
          setTunnelEnabled(cfg.tunnelEnabled);
        }
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    const encoded = JSON.stringify({
      v: payload.v,
      name: payload.name,
      host: payload.host,
      port: payload.port,
      pin: payload.pin,
      usb_port: payload.usbPort,
      webcam_port: payload.webcamPort,
      remote_port: payload.remotePort,
      tunnel_url: tunnelEnabled && tunnelUrl.trim() ? tunnelUrl.trim() : null,
      token: payload.token,
    });
    let cancelled = false;
    QRCode.toString(encoded, {
      type: 'svg',
      width: 148,
      margin: 1,
      color: { dark: '#090F11', light: '#FFFFFF' },
    })
      .then((svg) => {
        if (!cancelled) setQrSvg(svg);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [payload, tunnelEnabled, tunnelUrl]);

  const copyPin = async () => {
    try {
      await navigator.clipboard.writeText(payload.pin);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard unavailable
    }
  };

  const handleSaveTunnel = async () => {
    setTunnelMsg(null);
    const cleaned = tunnelUrl.trim().replace(/\/+$/, '');
    if (tunnelEnabled && cleaned && !/^https?:\/\//i.test(cleaned)) {
      setTunnelMsg('Enter a valid URL starting with https:// (recommended) or http://');
      return;
    }
    try {
      if (isTauriRuntime()) {
        await saveRemoteConfig(cleaned || null, tunnelEnabled);
      }
      setTunnelMsg('Saved! Re-scan QR on phone to sync Internet Remote URL.');
      if (tunnelEnabled && cleaned) {
        await handleTestTunnel(cleaned);
      } else {
        setTunnelStatus('idle');
      }
    } catch (err) {
      setTunnelMsg(err instanceof Error ? err.message : String(err));
    }
  };

  const handleTestTunnel = async (overrideUrl?: string) => {
    const target = (overrideUrl ?? tunnelUrl).trim().replace(/\/+$/, '');
    if (!target) {
      setTunnelMsg('Enter your Tailscale / Cloudflare Tunnel URL first');
      return;
    }
    setTunnelMsg('Testing encrypted tunnel /api/ping...');
    try {
      const ctrl = new AbortController();
      const t = window.setTimeout(() => ctrl.abort(), 5000);
      const res = await fetch(`${target}/api/ping`, { signal: ctrl.signal });
      window.clearTimeout(t);
      if (res.ok) {
        setTunnelStatus('online');
        setTunnelMsg('Tunnel Online — reachable over Mobile Data / outside Wi-Fi.');
      } else {
        setTunnelStatus('offline');
        setTunnelMsg(`Tunnel responded HTTP ${res.status}`);
      }
    } catch (err) {
      setTunnelStatus('offline');
      setTunnelMsg(`Tunnel Offline: ${err instanceof Error ? err.message : 'Unreachable'}`);
    }
  };

  return (
    <section className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">
            Easy Pairing &amp; Remote Access
          </h1>
          <p className="text-sm text-dark-on-surface-variant">
            Pair over USB ADB, QR code, 6-digit PIN, Wi-Fi mDNS, or encrypted Internet tunnel
          </p>
        </div>
        <button
          type="button"
          onClick={onRefresh}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium"
        >
          <RefreshCw className="w-3.5 h-3.5 shrink-0" />
          <span>Refresh Devices</span>
        </button>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
        <div className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col justify-between gap-4">
          <div className="space-y-3">
            <div>
              <h2 className="font-semibold text-lg">1. Plug in USB Cable (ADB)</h2>
              <p className="text-sm text-dark-on-surface-variant mt-1 leading-relaxed">
                Fastest mode for file transfer, Scrcpy mirroring, webcam, and 60Hz trackpad.
              </p>
            </div>
            <div className="rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant p-3 font-mono text-[11px] text-dark-on-surface-variant space-y-1">
              <p>adb forward tcp:{payload.port} tcp:{payload.port}</p>
              <p>adb reverse tcp:{payload.usbPort} tcp:{payload.port}</p>
              <p>adb reverse tcp:{payload.webcamPort} tcp:{payload.webcamPort}</p>
              <p>adb reverse tcp:{payload.remotePort} tcp:{payload.remotePort}</p>
            </div>

            {discoveredDevices.length > 0 && (
              <div className="space-y-2 pt-2">
                <p className="text-xs font-medium text-dark-primary">Detected Nearby / USB</p>
                {discoveredDevices.map((d) => (
                  <div
                    key={d.id}
                    className="p-2.5 rounded-lg bg-dark-surface-container border border-dark-outline-variant flex items-center justify-between gap-2"
                  >
                    <div className="min-w-0">
                      <p className="text-sm font-medium truncate">{d.name}</p>
                      <p className="text-[11px] font-mono text-dark-on-surface-variant truncate">
                        {MODE_LABELS[d.mode]} • {d.adbSerial ?? d.host}
                      </p>
                    </div>
                    {d.adbSerial && (
                      <button
                        type="button"
                        onClick={() => onConnectUsb(d.adbSerial!)}
                        className="px-3 py-1 rounded bg-dark-primary text-dark-on-primary text-xs font-semibold shrink-0"
                      >
                        Pair USB
                      </button>
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="flex flex-col gap-1 font-mono text-xs text-dark-primary">
            <div className="flex items-center gap-2">
              <span className="w-2 h-2 rounded-full bg-status-connected pulse-dot shrink-0" />
              <span className="truncate">
                Listening on 0.0.0.0:{payload.port} (Active IP: {payload.host})
              </span>
            </div>
            {(payload.host.startsWith('192.168.43.') ||
              payload.host.startsWith('192.168.137.') ||
              payload.host.startsWith('172.20.10.') ||
              payload.host.startsWith('10.42.')) && (
              <span className="text-[11px] text-status-connected pl-4">
                Hotspot subnet detected — phone can connect directly to {payload.host}:{payload.port}
              </span>
            )}
          </div>
        </div>

        <div className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-primary flex flex-col items-center justify-center gap-4 text-center">
          <h2 className="font-semibold text-lg">2. Scan QR from Android App</h2>

          <div
            className="p-2.5 rounded-lg bg-white shadow-sm w-[168px] h-[168px] flex items-center justify-center"
            dangerouslySetInnerHTML={{ __html: qrSvg }}
            aria-label={`Pairing QR code for PIN ${payload.pin}`}
          />

          <div className="flex items-center gap-2 flex-wrap justify-center">
            <span className="font-mono text-base font-medium text-dark-primary tracking-wider">
              PIN: {payload.pin}
            </span>
            <button
              type="button"
              onClick={copyPin}
              className="px-2.5 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-medium text-dark-on-surface hover:border-dark-primary transition-colors"
            >
              {copied ? 'Copied' : 'Copy'}
            </button>
            <button
              type="button"
              onClick={onRegeneratePin}
              className="px-2.5 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-medium text-dark-on-surface hover:border-dark-primary transition-colors"
            >
              New PIN
            </button>
          </div>
        </div>
      </div>

      {/* Internet / Remote Access (Tailscale / Cloudflare Tunnel) */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Globe className="w-4 h-4 text-dark-primary shrink-0" />
            <h2 className="font-semibold text-base">Internet Remote Access (Encrypted Tunnel)</h2>
          </div>
          <span
            className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full font-mono text-[11px] border ${
              tunnelStatus === 'online'
                ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
                : tunnelStatus === 'offline'
                  ? 'bg-status-warning/15 border-status-warning/40 text-status-warning'
                  : 'bg-dark-surface-container border-dark-outline-variant text-dark-on-surface-variant'
            }`}
          >
            <ShieldCheck className="w-3 h-3 shrink-0" />
            {tunnelStatus === 'online' ? 'Online' : tunnelStatus === 'offline' ? 'Offline' : 'USB → Wi-Fi → Internet'}
          </span>
        </div>

        <p className="text-xs text-dark-on-surface-variant leading-relaxed">
          Access files &amp; PC Remote outside Wi-Fi (over Mobile Data) using your own Tailscale Serve/Funnel, Cloudflare Tunnel, or HTTPS relay URL. All endpoints remain locked behind <span className="font-mono text-dark-on-surface">X-LinkPulse-Token</span>.
        </p>

        <div className="flex flex-wrap items-center gap-3">
          <input
            type="url"
            value={tunnelUrl}
            onChange={(e) => setTunnelUrl(e.target.value)}
            placeholder="https://my-pc.tailnet.ts.net or https://linkpulse.example.com"
            className="flex-1 min-w-[220px] rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-2 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
          />
          <label className="inline-flex items-center gap-2 text-xs text-dark-on-surface cursor-pointer shrink-0">
            <input
              type="checkbox"
              checked={tunnelEnabled}
              onChange={(e) => setTunnelEnabled(e.target.checked)}
              className="accent-cyan-400"
            />
            <span>Enable</span>
          </label>
          <button
            type="button"
            onClick={handleSaveTunnel}
            className="px-3.5 py-2 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold shrink-0"
          >
            Save &amp; Test
          </button>
          <button
            type="button"
            onClick={() => handleTestTunnel()}
            className="px-3 py-2 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant text-xs font-medium shrink-0"
          >
            Test Ping
          </button>
        </div>

        {tunnelMsg && (
          <p className="font-mono text-[11px] text-dark-primary bg-dark-surface-container-lowest border border-dark-outline-variant rounded-lg px-3 py-2">
            {tunnelMsg}
          </p>
        )}
      </div>

      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-5 space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="font-semibold text-base">Saved Paired Devices</h2>
          <span className="font-mono text-xs text-dark-on-surface-variant">
            {pairedDevices.length} saved
          </span>
        </div>

        {pairedDevices.length === 0 ? (
          <p className="text-sm text-dark-on-surface-variant py-3">
            No saved devices yet. Pair a phone above to persist it across restarts.
          </p>
        ) : (
          <div className="flex flex-col gap-2">
            {pairedDevices.map((d) => (
              <div
                key={d.id}
                className="p-3 rounded-lg bg-dark-surface-container border border-dark-outline-variant flex flex-wrap items-center justify-between gap-3"
              >
                <div className="min-w-0">
                  <p className="text-sm font-medium truncate">{d.name}</p>
                  <p className="text-xs font-mono text-dark-on-surface-variant truncate">
                    {d.online ? 'Online' : 'Offline'} • {MODE_LABELS[d.mode]} •{' '}
                    {d.adbSerial ? `ADB ${d.adbSerial}` : `${d.host}:${d.port}`}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => onUnpair(d.id)}
                  className="px-3 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant hover:border-status-warning text-xs font-medium text-dark-on-surface-variant hover:text-status-warning transition-colors shrink-0"
                >
                  Remove / Unpair
                </button>
              </div>
            ))}
          </div>
        )}
      </div>
    </section>
  );
};
