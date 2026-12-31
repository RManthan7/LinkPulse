import React, { useMemo, useRef, useState } from 'react';
import { classifyByName, formatBytes, isDotfile } from '../lib/format';
import type { DeviceInfo, FileCategory, FileEntry } from '../types';
import { ToggleSwitch } from './ToggleSwitch';

interface FileManagerViewProps {
  device: DeviceInfo | null;
  files: FileEntry[];
  currentPath: string;
  parentPath: string | null;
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
  { id: 'all', label: 'All' },
  { id: 'photos', label: 'Photos' },
  { id: 'videos', label: 'Videos' },
  { id: 'audio', label: 'Audio' },
  { id: 'documents', label: 'Documents' },
  { id: 'hidden', label: 'Hidden .files', hiddenOnly: true },
];

export const FileManagerView: React.FC<FileManagerViewProps> = ({
  device,
  files,
  currentPath,
  parentPath,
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
      if (effectiveCategory !== 'all' && !f.isDir && f.category !== effectiveCategory) return false;
      if (q && !f.name.toLowerCase().includes(q) && !f.path.toLowerCase().includes(q)) return false;
      return true;
    });
  }, [files, showHidden, effectiveCategory, search]);

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(false);
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      onDropFiles(e.dataTransfer.files);
    }
  };

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">File Manager</h1>
          <p className="text-sm text-dark-on-surface-variant">
            {device && device.online
              ? `Real storage on ${device.name} (${device.host}:${device.port})`
              : 'Local PC LinkPulse folder — pair & connect a phone to browse phone storage'}
          </p>
        </div>

        <div className="flex items-center gap-4">
          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary text-xs font-medium transition-colors"
          >
            <span className="material-symbols-outlined text-sm">refresh</span>
            <span>Refresh</span>
          </button>

          <label className="inline-flex items-center gap-2.5 text-sm cursor-pointer select-none">
            <span>Show Hidden .files</span>
            <ToggleSwitch
              id="d-hidden-toggle"
              checked={showHidden}
              onChange={onToggleHidden}
              label="Show Hidden .files"
            />
          </label>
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
          <span className="material-symbols-outlined text-dark-on-surface-variant text-base">search</span>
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
      {(currentPath || parentPath) && (
        <div className="flex items-center gap-2 px-3 py-2 rounded-lg bg-dark-surface-container-lowest border border-dark-outline-variant">
          {parentPath && (
            <button
              type="button"
              onClick={() => onNavigate(parentPath)}
              className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-dark-surface-container-high hover:border-dark-primary text-xs font-medium text-dark-primary shrink-0"
            >
              <span className="material-symbols-outlined text-sm">arrow_upward</span>
              Up
            </button>
          )}
          <span className="font-mono text-xs text-dark-on-surface-variant truncate">{currentPath}</span>
        </div>
      )}

      {/* Drag & Drop upload zone */}
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setIsDragging(true);
        }}
        onDragLeave={(e) => {
          if (e.currentTarget === e.target) setIsDragging(false);
        }}
        onDrop={handleDrop}
        className={`rounded-xl border border-dashed p-4 flex flex-wrap items-center justify-between gap-3 transition-colors ${
          isDragging
            ? 'border-dark-primary bg-dark-primary/10'
            : 'border-dark-outline-variant bg-dark-surface-container-lowest hover:border-dark-primary/60'
        }`}
      >
        <div className="flex items-center gap-3">
          <span className="material-symbols-outlined text-dark-primary text-2xl">cloud_upload</span>
          <div>
            <p className="text-sm font-medium">
              {isDragging
                ? 'Drop files to queue upload'
                : device
                  ? `Drag & drop files to send to ${device.name}`
                  : 'Pair a phone to drag & drop uploads'}
            </p>
            <p className="text-xs text-dark-on-surface-variant">
              Preserves dotfiles using 1 MB resumable HTTP/TCP chunks
            </p>
          </div>
        </div>
        <div>
          <input
            ref={inputRef}
            type="file"
            multiple
            className="hidden"
            onChange={(e) => {
              if (e.target.files && e.target.files.length > 0) {
                onDropFiles(e.target.files);
                e.target.value = '';
              }
            }}
          />
          <button
            type="button"
            disabled={!device}
            onClick={() => inputRef.current?.click()}
            className="px-3.5 py-1.5 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary disabled:opacity-40 text-xs font-medium text-dark-primary transition-colors"
          >
            Choose Files
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-xl bg-status-warning/10 border border-status-warning/40 px-4 py-3 text-xs font-mono text-status-warning">
          {error}
        </div>
      )}

      {/* File list / Empty state */}
      <article className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2">
        {loading ? (
          <div className="py-10 text-center text-sm text-dark-on-surface-variant">
            Loading storage listing...
          </div>
        ) : filtered.length === 0 ? (
          <div className="py-12 flex flex-col items-center gap-3 text-center">
            <span className="material-symbols-outlined text-3xl text-dark-on-surface-variant/50">
              folder_off
            </span>
            <p className="text-sm text-dark-on-surface-variant">
              {!device
                ? 'No phone connected — pair a device to browse its Photos, Videos, Audio, Documents, and hidden .files.'
                : 'This folder is empty or no files match the current filter.'}
            </p>
            {!device && (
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
            const icon = file.isDir
              ? 'folder'
              : file.isHidden || isDotfile(file.name)
                ? 'visibility_off'
                : cat === 'photos'
                  ? 'image'
                  : cat === 'videos'
                    ? 'movie'
                    : cat === 'audio'
                      ? 'music_note'
                      : 'description';
            return (
              <div
                key={file.path}
                className="p-3 rounded-lg bg-dark-surface-container border border-dark-outline-variant flex flex-wrap justify-between items-center gap-3"
              >
                <div
                  className={`flex items-center gap-3 min-w-0 flex-1 ${file.isDir ? 'cursor-pointer' : ''}`}
                  onClick={() => file.isDir && onNavigate(file.path)}
                >
                  <span className="material-symbols-outlined text-dark-primary shrink-0">{icon}</span>
                  <div className="min-w-0">
                    <p
                      className={`text-sm font-medium truncate ${
                        file.isHidden ? 'font-mono text-dark-primary' : ''
                      }`}
                    >
                      {file.name}
                    </p>
                    <p className="font-mono text-xs text-dark-on-surface-variant truncate">
                      {file.path} {file.isDir ? '• Folder' : `• ${formatBytes(file.sizeBytes)}`}
                    </p>
                  </div>
                </div>

                {file.isDir ? (
                  <button
                    type="button"
                    onClick={() => onNavigate(file.path)}
                    className="px-3 py-1 rounded bg-dark-surface-container-high hover:bg-dark-primary hover:text-dark-on-primary text-dark-primary text-xs font-medium transition-colors"
                  >
                    Open
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={!device || !device.online}
                    onClick={() => onCopyToPc(file)}
                    className="px-3 py-1 rounded bg-dark-surface-container-high hover:bg-dark-primary hover:text-dark-on-primary disabled:opacity-40 text-dark-primary text-xs font-medium transition-colors"
                  >
                    Copy to PC
                  </button>
                )}
              </div>
            );
          })
        )}
      </article>
    </section>
  );
};
