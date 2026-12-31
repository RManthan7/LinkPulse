import React, { useMemo, useState } from 'react';
import { Activity, FolderSearch, KeyRound, Sparkles, Terminal } from 'lucide-react';
import type { DeviceInfo, DiagnosticLog, FileEntry } from '../types';

interface AiViewProps {
  device: DeviceInfo | null;
  latencyMs: number | null;
  liveSpeedMbps: number;
  files: FileEntry[];
  logs: DiagnosticLog[];
  onApplyEcoMirror?: () => void;
}

const KEY_STORAGE = 'linkpulse_gemini_api_key';
const MODEL_STORAGE = 'linkpulse_gemini_model';
const LANG_STORAGE = 'linkpulse_ai_lang';

const MODELS = [
  { id: 'gemini-3.5-flash-lite', label: 'gemini-3.5-flash-lite (Recommended)' },
  { id: 'gemini-2.5-flash-lite', label: 'gemini-2.5-flash-lite' },
  { id: 'gemini-2.5-flash', label: 'gemini-2.5-flash' },
];

export const AiView: React.FC<AiViewProps> = ({
  device,
  latencyMs,
  liveSpeedMbps,
  files,
  logs,
  onApplyEcoMirror,
}) => {
  const [apiKey, setApiKey] = useState(() => localStorage.getItem(KEY_STORAGE) ?? '');
  const [model, setModel] = useState(() => localStorage.getItem(MODEL_STORAGE) ?? 'gemini-3.5-flash-lite');
  const [lang, setLang] = useState<'en' | 'hinglish'>(
    () => (localStorage.getItem(LANG_STORAGE) === 'hinglish' ? 'hinglish' : 'en'),
  );
  const [prompt, setPrompt] = useState('');
  const [reply, setReply] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const savePrefs = () => {
    localStorage.setItem(KEY_STORAGE, apiKey.trim());
    localStorage.setItem(MODEL_STORAGE, model);
    localStorage.setItem(LANG_STORAGE, lang);
    setSavedNotice('Saved locally on this PC (never uploaded to LinkPulse servers).');
    setTimeout(() => setSavedNotice(null), 2500);
  };

  // Zero-RAM On-Device Auto Latency Optimizer (always active, no API key needed)
  const optimizer = useMemo(() => {
    const isUsb = Boolean(device?.adbSerial);
    if (!device) {
      return {
        status: 'Idle',
        tone: 'neutral' as const,
        scrcpy: '720p • 30 fps (Low RAM)',
        chunk: '1 MB',
        tip: 'Pair a phone over USB or Wi-Fi to activate live RTT tuning.',
      };
    }
    if (isUsb) {
      return {
        status: 'Optimal (USB)',
        tone: 'good' as const,
        scrcpy: '1080p • 60 fps',
        chunk: '1 MB',
        tip: 'USB ADB tunnel active — minimal latency & maximum throughput.',
      };
    }
    if (latencyMs === null) {
      return {
        status: 'Measuring...',
        tone: 'neutral' as const,
        scrcpy: '720p • 30 fps (Safe)',
        chunk: '512 KB',
        tip: 'Waiting for live ping sample from your paired device.',
      };
    }
    if (latencyMs > 120) {
      return {
        status: `High Latency (${latencyMs} ms)`,
        tone: 'warn' as const,
        scrcpy: '720p • 30 fps (2–3 Mbps)',
        chunk: '256 KB',
        tip: 'Wi-Fi congested! Switch to USB cable if plugged in, or drop Scrcpy to 720p 30fps.',
      };
    }
    if (latencyMs > 60) {
      return {
        status: `Moderate (${latencyMs} ms)`,
        tone: 'warn' as const,
        scrcpy: '720p • 30 fps',
        chunk: '512 KB',
        tip: 'Wi-Fi slightly unstable. 720p 30fps and 512 KB chunks avoid stutters.',
      };
    }
    return {
      status: `Fast Wi-Fi (${latencyMs} ms)`,
      tone: 'good' as const,
      scrcpy: '1080p • 60 fps',
      chunk: '1 MB',
      tip: 'Smooth local link — full quality mirroring and 1 MB chunks recommended.',
    };
  }, [device, latencyMs]);

  // Local folder summary (works instantly with zero API key!)
  const localFolderSummary = useMemo(() => {
    const regular = files.filter((f) => !f.isDir);
    const hidden = regular.filter((f) => f.isHidden);
    const sorted = [...regular].sort((a, b) => b.sizeBytes - a.sizeBytes).slice(0, 5);
    const seen = new Map<string, number>();
    let dupCount = 0;
    for (const f of regular) {
      const k = `${f.name.toLowerCase()}::${f.sizeBytes}`;
      const prev = seen.get(k) ?? 0;
      if (prev >= 1) dupCount += 1;
      seen.set(k, prev + 1);
    }
    return { total: regular.length, hiddenCount: hidden.length, dupCount, largest: sorted };
  }, [files]);

  const askGemini = async (userTask: string) => {
    const trimmedKey = apiKey.trim();
    if (!trimmedKey) {
      // Zero-key local fallback diagnostics
      const langNote = lang === 'hinglish';
      const joined = logs.map((l) => l.message.toLowerCase()).join(' ');
      if (joined.includes('adb') || joined.includes('not found')) {
        setReply(
          langNote
            ? 'On-device Fix: ADB/Scrcpy missing hai. App Mirror tab mein "Install via WinGet" click karo, ya phone par Wireless Debugging ON karke USB se ek baar `adb tcpip 5555` run karo.'
            : 'On-device Fix: ADB/Scrcpy was not found. Click "Install via WinGet" in App Mirror, or enable Wireless Debugging on your phone and run `adb tcpip 5555` once over USB.',
        );
      } else if (joined.includes('reset') || joined.includes('timeout')) {
        setReply(
          langNote
            ? 'On-device Fix: Connection reset detect hua. Chunk size chhota (256-512 KB) rakho, phone aur PC same Wi-Fi/hotspot par confirm karo, ya best speed ke liye USB cable use karo.'
            : 'On-device Fix: Connection reset detected. Ensure phone and PC share the same Wi-Fi/hotspot, keep LinkPulse open in the system tray, or switch to USB for rock-solid transfers.',
        );
      } else {
        setReply(
          langNote
            ? `On-device Summary: Latency ${latencyMs ?? 'N/A'} ms • Recommended Scrcpy: ${optimizer.scrcpy} • Chunk: ${optimizer.chunk}. Gemini API key add karke detailed Hinglish help paa sakte ho!`
            : `On-device Summary: Latency ${latencyMs ?? 'N/A'} ms • Recommended Scrcpy: ${optimizer.scrcpy} • Chunk: ${optimizer.chunk}. Add your optional Gemini API key above for deep AI troubleshooting!`,
        );
      }
      return;
    }

    setLoading(true);
    setReply(null);
    const context = JSON.stringify({
      device: device ? { name: device.name, mode: device.mode, online: device.online, host: device.host } : null,
      latencyMs,
      speedMbps: liveSpeedMbps,
      recentLogs: logs.slice(0, 12),
      folderSummary: {
        totalFiles: localFolderSummary.total,
        hiddenDotfiles: localFolderSummary.hiddenCount,
        potentialDuplicates: localFolderSummary.dupCount,
        largest: localFolderSummary.largest.map((f) => ({ name: f.name, bytes: f.sizeBytes })),
      },
    });
    const sysLang = lang === 'hinglish' ? 'Reply clearly in simple Hinglish (Roman Hindi + English).' : 'Reply concisely in plain English.';
    const fullPrompt = `You are LinkPulse AI, a lightweight Windows 11 + Android companion assistant. ${sysLang}\nLive Diagnostics:\n${context}\nUser request: ${userTask}`;

    try {
      const res = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(trimmedKey)}`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            contents: [{ parts: [{ text: fullPrompt }] }],
          }),
        },
      );
      const data = await res.json();
      if (!res.ok) {
        setReply(`Gemini API error (${res.status}): ${data?.error?.message ?? 'Check API key and model name.'}`);
      } else {
        const text = data?.candidates?.[0]?.content?.parts?.[0]?.text ?? 'No response text returned.';
        setReply(text);
      }
    } catch (err) {
      setReply(`Network error: ${err instanceof Error ? err.message : String(err)}`);
    } finally {
      setLoading(false);
    }
  };

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight flex items-center gap-2">
            <Sparkles className="w-6 h-6 text-dark-primary shrink-0" />
            <span>LinkPulse AI</span>
          </h1>
          <p className="text-sm text-dark-on-surface-variant">
            Zero-RAM On-Device Latency Optimizer + optional BYOK Gemini Helper (English / Hinglish)
          </p>
        </div>
        <span
          className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-full font-mono text-xs border ${
            optimizer.tone === 'good'
              ? 'bg-status-connected/15 border-status-connected/40 text-status-connected'
              : optimizer.tone === 'warn'
                ? 'bg-status-warning/15 border-status-warning/40 text-status-warning'
                : 'bg-dark-surface-container-low border-dark-outline-variant text-dark-on-surface-variant'
          }`}
        >
          <Activity className="w-3.5 h-3.5 shrink-0" />
          <span>{optimizer.status}</span>
        </span>
      </div>

      {/* Zero-RAM Auto Optimizer */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-5 grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="p-3.5 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant">
          <p className="text-[11px] font-mono text-dark-on-surface-variant uppercase">Live RTT / Speed</p>
          <p className="text-lg font-mono font-semibold text-dark-primary mt-1">
            {latencyMs !== null ? `${latencyMs} ms` : '—'} • {liveSpeedMbps.toFixed(1)} MB/s
          </p>
        </div>
        <div className="p-3.5 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant">
          <p className="text-[11px] font-mono text-dark-on-surface-variant uppercase">Recommended Scrcpy</p>
          <p className="text-sm font-semibold text-dark-on-surface mt-1.5">{optimizer.scrcpy}</p>
        </div>
        <div className="p-3.5 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant">
          <p className="text-[11px] font-mono text-dark-on-surface-variant uppercase">Chunk Size Target</p>
          <p className="text-sm font-semibold text-dark-on-surface mt-1.5">{optimizer.chunk}</p>
        </div>
        <div className="md:col-span-3 flex flex-wrap items-center justify-between gap-2 text-xs text-dark-on-surface-variant">
          <span>{optimizer.tip}</span>
          {onApplyEcoMirror && (
            <button
              type="button"
              onClick={onApplyEcoMirror}
              className="px-3 py-1 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-primary"
            >
              Open App Mirror
            </button>
          )}
        </div>
      </div>

      {/* BYOK Gemini Config */}
      <div className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="inline-flex items-center gap-2 text-sm font-semibold">
            <KeyRound className="w-4 h-4 text-dark-primary" />
            Gemini API Key (Optional BYOK — stored locally only)
          </span>
          <div className="inline-flex rounded-lg border border-dark-outline-variant overflow-hidden text-xs">
            <button
              type="button"
              onClick={() => setLang('en')}
              className={`px-3 py-1 ${lang === 'en' ? 'bg-dark-primary text-dark-on-primary font-semibold' : 'text-dark-on-surface-variant'}`}
            >
              English
            </button>
            <button
              type="button"
              onClick={() => setLang('hinglish')}
              className={`px-3 py-1 ${lang === 'hinglish' ? 'bg-dark-primary text-dark-on-primary font-semibold' : 'text-dark-on-surface-variant'}`}
            >
              Hinglish
            </button>
          </div>
        </div>

        <div className="flex flex-wrap gap-2.5">
          <input
            type="password"
            value={apiKey}
            onChange={(e) => setApiKey(e.target.value)}
            placeholder="AIza... (leave empty for free on-device diagnostics)"
            className="flex-1 min-w-[200px] rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-2 font-mono text-xs text-dark-on-surface outline-none focus:border-dark-primary"
          />
          <select
            value={model}
            onChange={(e) => setModel(e.target.value)}
            className="rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-2 font-mono text-xs text-dark-on-surface"
          >
            {MODELS.map((m) => (
              <option key={m.id} value={m.id}>
                {m.label}
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={savePrefs}
            className="px-4 py-2 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold shrink-0"
          >
            Save Locally
          </button>
        </div>
        {savedNotice && <p className="text-[11px] font-mono text-status-connected">{savedNotice}</p>}
      </div>

      {/* Quick Actions */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
        <button
          type="button"
          disabled={loading}
          onClick={() => askGemini('Diagnose recent connection/transfer errors and give exact step-by-step fixes.')}
          className="p-4 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary flex items-center gap-3 text-left transition-colors"
        >
          <Terminal className="w-5 h-5 text-dark-primary shrink-0" />
          <div>
            <p className="text-sm font-semibold">Troubleshoot Recent Errors</p>
            <p className="text-xs text-dark-on-surface-variant">
              Reads {logs.length} real diagnostic log(s) + current RTT
            </p>
          </div>
        </button>

        <button
          type="button"
          disabled={loading}
          onClick={() => askGemini('Summarize the currently open folder: largest files, potential duplicates, and hidden .files.')}
          className="p-4 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary flex items-center gap-3 text-left transition-colors"
        >
          <FolderSearch className="w-5 h-5 text-dark-primary shrink-0" />
          <div>
            <p className="text-sm font-semibold">Summarize Current Folder</p>
            <p className="text-xs text-dark-on-surface-variant">
              {localFolderSummary.total} files • {localFolderSummary.hiddenCount} hidden .files • {localFolderSummary.dupCount} dup(s)
            </p>
          </div>
        </button>
      </div>

      {/* Free-form prompt */}
      <div className="flex gap-2">
        <input
          type="text"
          value={prompt}
          onChange={(e) => setPrompt(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && prompt.trim()) askGemini(prompt.trim());
          }}
          placeholder={lang === 'hinglish' ? 'Poochein: "Wi-Fi slow kyun chal raha hai?"' : 'Ask LinkPulse AI about speed, Scrcpy, ADB, or files...'}
          className="flex-1 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant px-3 py-2 text-xs text-dark-on-surface outline-none focus:border-dark-primary"
        />
        <button
          type="button"
          disabled={loading || !prompt.trim()}
          onClick={() => askGemini(prompt.trim())}
          className="px-4 py-2 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold disabled:opacity-40"
        >
          {loading ? 'Thinking...' : 'Ask'}
        </button>
      </div>

      {reply && (
        <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-primary/40 p-4 text-xs text-dark-on-surface whitespace-pre-wrap leading-relaxed font-sans">
          {reply}
        </div>
      )}

      {/* Real recent error log viewer */}
      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant p-4 space-y-2">
        <p className="text-xs font-semibold text-dark-on-surface-variant">Recent Diagnostic Logs</p>
        {logs.length === 0 ? (
          <p className="text-xs font-mono text-dark-on-surface-variant/70">
            No connection or transfer errors recorded in this session.
          </p>
        ) : (
          <div className="space-y-1 max-h-40 overflow-y-auto">
            {logs.map((l) => (
              <p key={l.id} className="text-[11px] font-mono text-status-warning break-words">
                [{l.time}] ({l.source}) {l.message}
              </p>
            ))}
          </div>
        )}
      </div>
    </section>
  );
};
