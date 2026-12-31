import React, { useMemo, useRef, useState } from 'react';
import {
  ArrowUp,
  EyeOff,
  FileText,
  Film,
  Folder,
  FolderCog,
  FolderX,
  Image,
  Music,
  RefreshCw,
  Search,
  UploadCloud,
} from 'lucide-react';
import { classifyByName, cleanPath, formatBytes, isDotfile } from '../lib/format';
import type { DeviceInfo, FileCategory, FileEntry } from '../types';
import { ToggleSwitch } from './ToggleSwitch';

interface FileManagerViewProps {
  device: DeviceInfo | null;
  filesSource: 'phone' | 'pc';
  onSetSource: (src: 'phone' | 'pc') => void;
  files: FileEntry[];
  currentPath: string;
  parentPath: string | null;
  saveFolder: string;
  onChangeSaveFolder: () => void;
  onPickAndUpload: () => void;
  loading: boolean;
  error: string | null;
  showHidden: boolean;
  onToggleHidden: (next: boolean) => void;
  activeCategory: FileCategory;
  onSelectCategory: (cat: FileCategory) => void;
  onNavigate: (path: string) => void;
  onRefresh: () => void;
  onCopyToPc: (file: FileEntry) => void;
  onDropFiles: (files: FileList | File[]) => void;
  onGoPair: () => void;
}

const CAT_TABS: Array<{ id: FileCategory; label: string; hiddenOnly?: boolean }> = [
  { id: 'all', label: 'Folder' },
  { id: 'photos', label: 'Photos' },
  { id: 'videos', label: 'Videos' },
  { id: 'audio', label: 'Audio' },
  { id: 'documents', label: 'Documents' },
  { id: 'hidden', label: 'Hidden .files', hiddenOnly: true },
];

export const FileManagerView: React.FC<FileManagerViewProps> = ({
  device,
  filesSource,
  onSetSource,
  files,
  currentPath,
  parentPath,
  saveFolder,
  onChangeSaveFolder,
  onPickAndUpload,
  loading,
  error,
  showHidden,
  onToggleHidden,
  activeCategory,
  onSelectCategory,
  onNavigate,
  onRefresh,
  onCopyToPc,
  onDropFiles,
  onGoPair,
}) => {
  const [search, setSearch] = useState('');
  const [isDragging, setIsDragging] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const effectiveCategory: FileCategory =
    activeCategory === 'hidden' && !showHidden ? 'all' : activeCategory;

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return files.filter((f) => {
      if (f.isHidden && !showHidden) return false;
      if (filesSource === 'pc' && effectiveCategory !== 'all' && !f.isDir && f.category !== effectiveCategory) {
        return false;
      }
      if (q && !f.name.toLowerCase().includes(q) && !f.path.toLowerCase().includes(q)) return false;
      return true;
    });
  }, [files, showHidden, filesSource, effectiveCategory, search]);

  return (
    <section className="flex flex-col gap-4 min-w-0">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="min-w-0">
          <h1 className="font-headline text-2xl font-semibold tracking-tight">File Manager</h1>
          <p className="text-sm text-dark-on-surface-variant">
            {filesSource === 'phone'
              ? device && device.online
                ? `Browsing real storage on ${device.name}`
                : 'Pair & connect a phone to browse Photos, Videos, Audio, Documents & hidden .files'
              : 'Browsing local PC save folder (accessible from Android PC Files tab)'}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <div className="inline-flex p-1 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant">
            {(['phone', 'pc'] as const).map((src) => (
              <button
                key={src}
                type="button"
                onClick={() => onSetSource(src)}
                className={`px-3 py-1 rounded-md text-xs font-semibold transition-colors ${
                  filesSource === src
                    ? 'bg-dark-primary text-dark-on-primary'
                    : 'text-dark-on-surface-variant hover:text-dark-on-surface'
                }`}
              >
                {src === 'phone' ? 'Phone Files' : 'PC Save Folder'}
              </button>
            ))}
          </div>

          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium"
          >
            <RefreshCw className="w-3.5 h-3.5 shrink-0" />
            <span>Refresh</span>
          </button>

          <label className="inline-flex items-center gap-2 text-xs sm:text-sm cursor-pointer select-none">
            <span>Show Hidden .files</span>
            <ToggleSwitch
              id="d-hidden-toggle"
              checked={showHidden}
              onChange={onToggleHidden}
              label="Show Hidden .files"
              compact
            />
          </label>
        </div>
      </div>

      {/* Save Location Picker Bar */}
      <div className="rounded-xl bg-dark-surface-container-lowest border border-dark-outline-variant px-4 py-2.5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2 min-w-0 flex-1">
          <FolderCog className="w-4 h-4 text-dark-primary shrink-0" />
          <span className="text-xs text-dark-on-surface-variant shrink-0">Save folder:</span>
          <span className="font-mono text-xs text-dark-on-surface truncate">
            {cleanPath(saveFolder) || 'Default (Downloads\\LinkPulse)'}
          </span>
        </div>
        <div className="flex flex-wrap items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={onChangeSaveFolder}
            className="px-3 py-1.5 rounded-md bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-primary transition-colors"
          >
            Change Save Folder
          </button>
          <button
            type="button"
            disabled={!device || !device.online}
            onClick={onPickAndUpload}
            className="px-3 py-1.5 rounded-md bg-dark-primary hover:bg-dark-accent disabled:opacity-40 text-dark-on-primary text-xs font-semibold transition-colors"
          >
            Send File to Phone
          </button>
        </div>
      </div>

      {/* Category tabs + search */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2">
          {CAT_TABS.filter((t) => !t.hiddenOnly || showHidden).map((tab) => {
            const active = effectiveCategory === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => onSelectCategory(tab.id)}
                className={`px-3.5 py-1.5 rounded-full text-xs font-medium transition-colors ${
                  active
                    ? 'bg-dark-primary text-dark-on-primary'
                    : 'bg-dark-surface-container-low border border-dark-outline-variant text-dark-on-surface-variant hover:text-dark-on-surface hover:border-dark-primary/60'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        <div className="flex items-center gap-2 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant focus-within:border-dark-primary">
          <Search className="w-4 h-4 text-dark-on-surface-variant shrink-0" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Filter files or .dotfiles..."
            className="bg-transparent border-0 outline-none text-sm text-dark-on-surface placeholder:text-dark-on-surface-variant/60 w-44"
          />
        </div>
      </div>

      {/* Path Bar */}
      {(currentPath || parentPath) && (filesSource === 'pc' || effectiveCategory === 'all') && (
        <div className="flex items-center gap-2 px-3 py-2 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant min-w-0">
          {parentPath && (
            <button
              type="button"
              onClick={() => onNavigate(parentPath)}
              className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-dark-surface-container-high text-xs font-medium text-dark-primary shrink-0"
            >
              <ArrowUp className="w-3.5 h-3.5 shrink-0" />
              <span>Up</span>
            </button>
          )}
          <span className="font-mono text-xs text-dark-on-surface-variant truncate">
            {cleanPath(currentPath)}
          </span>
        </div>
      )}

      {/* Drag & Drop hint */}
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setIsDragging(true);
        }}
        onDragLeave={(e) => {
          if (e.currentTarget === e.target) setIsDragging(false);
        }}
        onDrop={(e) => {
          e.preventDefault();
          setIsDragging(false);
          if (e.dataTransfer.files?.length) onDropFiles(e.dataTransfer.files);
        }}
        className={`rounded-xl border border-dashed px-4 py-3 flex flex-wrap items-center justify-between gap-3 transition-colors ${
          isDragging
            ? 'border-dark-primary bg-dark-primary/10'
            : 'border-dark-outline-variant bg-dark-surface-container-lowest'
        }`}
      >
        <div className="flex items-center gap-2.5 min-w-0">
          <UploadCloud className="w-5 h-5 text-dark-primary shrink-0" />
          <span className="text-xs text-dark-on-surface-variant truncate">
            {device
              ? `Use "Send File to Phone" above for direct chunked upload to ${device.name}, or drag files here.`
              : 'Pair a phone to send or pull files directly.'}
          </span>
        </div>
        <input
          ref={inputRef}
          type="file"
          multiple
          className="hidden"
          onChange={(e) => {
            if (e.target.files?.length) {
              onDropFiles(e.target.files);
              e.target.value = '';
            }
          }}
        />
      </div>

      {error && (
        <div className="rounded-xl bg-status-warning/10 border border-status-warning/40 px-4 py-3 text-xs font-mono text-status-warning flex flex-wrap items-center justify-between gap-2">
          <span className="break-words min-w-0 flex-1">{error}</span>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={onRefresh}
              className="px-2.5 py-1 rounded bg-dark-surface-container-high border border-dark-outline-variant text-dark-on-surface text-[11px] font-medium"
            >
              Retry
            </button>
            <button
              type="button"
              onClick={onGoPair}
              className="px-2.5 py-1 rounded bg-dark-primary text-dark-on-primary text-[11px] font-semibold"
            >
              Re-pair
            </button>
          </div>
        </div>
      )}

      <article className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2 min-w-0">
        {loading ? (
          <div className="py-10 text-center text-sm text-dark-on-surface-variant">
            Loading storage listing...
          </div>
        ) : filtered.length === 0 ? (
          <div className="py-12 flex flex-col items-center gap-3 text-center">
            <FolderX className="w-9 h-9 text-dark-on-surface-variant/50" />
            <p className="text-sm text-dark-on-surface-variant max-w-md">
              {filesSource === 'phone' && (!device || !device.online)
                ? 'No online phone connected — pair a device or switch to PC Save Folder.'
                : 'This view is empty or no files match the current filter.'}
            </p>
            {filesSource === 'phone' && !device && (
              <button
                type="button"
                onClick={onGoPair}
                className="px-4 py-1.5 rounded-lg bg-dark-primary text-dark-on-primary text-xs font-semibold"
              >
                Pair Phone
              </button>
            )}
          </div>
        ) : (
          filtered.map((file) => {
            const cat = classifyByName(file.name);
            const Icon = file.isDir
              ? Folder
              : file.isHidden || isDotfile(file.name)
                ? EyeOff
                : cat === 'photos'
                  ? Image
                  : cat === 'videos'
                    ? Film
                    : cat === 'audio'
                      ? Music
                      : FileText;
            return (
              <div
                key={file.path}
                className="p-3 rounded-lg bg-dark-surface-container border border-dark-outline-variant flex items-center justify-between gap-3 min-w-0"
              >
                <div
                  className={`flex items-center gap-3 min-w-0 flex-1 ${file.isDir ? 'cursor-pointer' : ''}`}
                  onClick={() => file.isDir && onNavigate(file.path)}
                >
                  <div className="w-8 h-8 rounded-md bg-dark-surface-container-high flex items-center justify-center shrink-0">
                    <Icon className="w-4 h-4 text-dark-primary" />
                  </div>
                  <div className="min-w-0 flex-1">
                    <p
                      className={`text-sm font-medium truncate ${
                        file.isHidden ? 'font-mono text-dark-primary' : ''
                      }`}
                    >
                      {file.name}
                    </p>
                    <p className="font-mono text-xs text-dark-on-surface-variant truncate">
                      {cleanPath(file.path)} {file.isDir ? '• Folder' : `• ${formatBytes(file.sizeBytes)}`}
                    </p>
                  </div>
                </div>

                {file.isDir ? (
                  <button
                    type="button"
                    onClick={() => onNavigate(file.path)}
                    className="px-3 py-1.5 rounded-md bg-dark-surface-container-high hover:bg-dark-primary hover:text-dark-on-primary text-dark-primary text-xs font-medium shrink-0 transition-colors"
                  >
                    Open
                  </button>
                ) : filesSource === 'phone' ? (
                  <button
                    type="button"
                    disabled={!device || !device.online}
                    onClick={() => onCopyToPc(file)}
                    className="px-3 py-1.5 rounded-md bg-dark-surface-container-high hover:bg-dark-primary hover:text-dark-on-primary disabled:opacity-40 text-dark-primary text-xs font-medium shrink-0 transition-colors"
                  >
                    Copy to PC
                  </button>
                ) : null}
              </div>
            );
          })
        )}
      </article>
    </section>
  );
};
