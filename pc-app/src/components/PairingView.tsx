import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import type { PairingPayload } from '../types';

interface PairingViewProps {
  payload: PairingPayload;
  onRegeneratePin: () => void;
}

export const PairingView: React.FC<PairingViewProps> = ({ payload, onRegeneratePin }) => {
  const [qrSvg, setQrSvg] = useState<string>('');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    const encoded = JSON.stringify(payload);
    let cancelled = false;
    QRCode.toString(encoded, {
      type: 'svg',
      width: 144,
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
      // Clipboard unavailable in restricted contexts
    }
  };

  return (
    <section className="flex flex-col gap-5">
      <div>
        <h1 className="font-headline text-2xl font-semibold tracking-tight">
          Easy Pairing &amp; QR Code
        </h1>
        <p className="text-sm text-dark-on-surface-variant">
          Connect over USB ADB for instant zero-config speeds, or scan the QR code on Wi-Fi / Hotspot
        </p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
        <div className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col justify-between gap-4">
          <div>
            <h2 className="font-semibold text-lg">1. Plug in USB Cable</h2>
            <p className="text-sm text-dark-on-surface-variant mt-1 leading-relaxed">
              Auto-connects via ADB and switches seamlessly to Wi-Fi or Hotspot when unplugged.
            </p>
            <div className="mt-4 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant p-3 font-mono text-xs text-dark-on-surface-variant space-y-1">
              <p>adb forward tcp:{payload.port} tcp:{payload.port}</p>
              <p>adb reverse tcp:{payload.usbPort} tcp:{payload.port}</p>
            </div>
          </div>

          <div className="flex items-center gap-2 font-mono text-xs text-dark-primary">
            <span className="w-2 h-2 rounded-full bg-status-connected pulse-dot" />
            <span>Listening on USB &amp; LAN ({payload.host}:{payload.port})...</span>
          </div>
        </div>

        <div className="p-6 rounded-xl bg-dark-surface-container-low border border-dark-primary flex flex-col items-center gap-4 text-center">
          <h2 className="font-semibold text-lg">2. Scan QR from Android App</h2>

          <div
            className="p-2.5 rounded-lg bg-white shadow-sm w-[164px] h-[164px] flex items-center justify-center"
            dangerouslySetInnerHTML={{ __html: qrSvg }}
            aria-label={`Pairing QR code for PIN ${payload.pin}`}
          />

          <div className="flex items-center gap-2">
            <span className="font-mono text-base font-medium text-dark-primary tracking-wider">
              PIN: {payload.pin}
            </span>
            <button
              type="button"
              onClick={copyPin}
              className="px-2 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-medium text-dark-on-surface hover:border-dark-primary transition-colors"
            >
              {copied ? 'Copied' : 'Copy'}
            </button>
            <button
              type="button"
              onClick={onRegeneratePin}
              className="px-2 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-[11px] font-medium text-dark-on-surface hover:border-dark-primary transition-colors"
            >
              New PIN
            </button>
          </div>
        </div>
      </div>
    </section>
  );
};
