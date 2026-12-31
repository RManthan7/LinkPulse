import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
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

  useEffect(() => {
    const encoded = JSON.stringify(payload);
    let cancelled = false;
    QRCode.toString(encoded, {
      type: 'svg',
      width: 148,
      margin: 1,
      color: {
        dark: '#090F11',
        light: '#FFFFFF',
      },
    })
      .then((svg) => {
        if (!cancelled) setQrSvg(svg);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [payload]);

  const copyPin = async () => {
    try {
      await navigator.clipboard.writeText(payload.pin);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard unavailable
    }
  };

  return (
    <section className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">
            Easy Pairing &amp; QR Code
          </h1>
          <p className="text-sm text-dark-on-surface-variant">
            Pair real Android devices over USB ADB, QR code, 6-digit PIN, or Wi-Fi/Hotspot mDNS
          </p>
        </div>
        <button
          type="button"
          onClick={onRefresh}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium"
        >
          <span className="material-symbols-outlined text-sm">refresh</span>
          <span>Refresh Devices</span>
        </button>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
        {/* USB ADB & LAN Discovery */}
        <div className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col justify-between gap-4">
          <div className="space-y-3">
            <div>
              <h2 className="font-semibold text-lg">1. Plug in USB Cable (ADB)</h2>
              <p className="text-sm text-dark-on-surface-variant mt-1 leading-relaxed">
                Enables high-speed file transfer, Scrcpy mirroring, and webcam streaming over USB.
              </p>
            </div>
            <div className="rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant p-3 font-mono text-[11px] text-dark-on-surface-variant space-y-1">
              <p>adb forward tcp:{payload.port} tcp:{payload.port}</p>
              <p>adb reverse tcp:{payload.usbPort} tcp:{payload.port}</p>
              <p>adb reverse tcp:{payload.webcamPort} tcp:{payload.webcamPort}</p>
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

          <div className="flex items-center gap-2 font-mono text-xs text-dark-primary">
            <span className="w-2 h-2 rounded-full bg-status-connected pulse-dot" />
            <span>Listening on USB &amp; LAN ({payload.host}:{payload.port})...</span>
          </div>
        </div>

        {/* QR & 6-Digit PIN */}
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

      {/* Saved / Paired Devices with Remove / Unpair */}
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
                <div>
                  <p className="text-sm font-medium">{d.name}</p>
                  <p className="text-xs font-mono text-dark-on-surface-variant">
                    {d.online ? 'Online' : 'Offline'} • {MODE_LABELS[d.mode]} •{' '}
                    {d.adbSerial ? `ADB ${d.adbSerial}` : `${d.host}:${d.port}`}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => onUnpair(d.id)}
                  className="px-3 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant hover:border-status-warning text-xs font-medium text-dark-on-surface-variant hover:text-status-warning transition-colors"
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
