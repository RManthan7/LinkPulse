import React, { useMemo, useRef, useState } from 'react';
import { classifyByName, formatBytes, isDotfile } from '../lib/format';
import type { FileCategory, FileEntry } from '../types';
import { ToggleSwitch } from './ToggleSwitch';

interface FileManagerViewProps {
  deviceName: string;
  files: FileEntry[];
  showHidden: boolean;
  onToggleHidden: (next: boolean) => void;
  activeCategory: FileCategory;
  onSelectCategory: (cat: FileCategory) => void;
  onCopyToPc: (file: FileEntry) => void;
  onDropFiles: (files: FileList | File[]) => void;
  queuedNames: Set<string>;
}

const CAT_TABS: Array<{ id: FileCategory; label: string; hiddenOnly?: boolean }> = [
  { id: 'photos', label: 'Photos' },
  { id: 'videos', label: 'Videos' },
  { id: 'audio', label: 'Audio' },
  { id: 'hidden', label: 'Hidden .files', hiddenOnly: true },
  { id: 'all', label: 'All Files' },
];

export const FileManagerView: React.FC<FileManagerViewProps> = ({
  deviceName,
  files,
  showHidden,
  onToggleHidden,
  activeCategory,
  onSelectCategory,
  onCopyToPc,
  onDropFiles,
  queuedNames,
}) => {
  const [search, setSearch] = useState('');
  const [isDragging, setIsDragging] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const effectiveCategory: FileCategory =
    activeCategory === 'hidden' && !showHidden ? 'photos' : activeCategory;

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return files.filter((f) => {
      if (f.isHidden && !showHidden) return false;
      if (effectiveCategory !== 'all' && f.category !== effectiveCategory) return false;
      if (q && !f.name.toLowerCase().includes(q) && !f.path.toLowerCase().includes(q)) {
        return false;
      }
      return true;
    });
  }, [files, showHidden, effectiveCategory, search]);

  const handleDragOver = (e: React.DragEvent) => {
    e.preventDefault();
    if (!isDragging) setIsDragging(true);
  };

  const handleDragLeave = (e: React.DragEvent) => {
    if (e.currentTarget === e.target) setIsDragging(false);
  };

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
            Browse Photos, Videos, Audio, and Hidden .files on {deviceName}
          </p>
        </div>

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
                className={`px-4 py-1.5 rounded-full text-sm font-medium transition-colors ${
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

      {/* Drag & Drop upload zone */}
      <div
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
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
              {isDragging ? 'Drop files to send to phone' : 'Drag & drop files to send to phone'}
            </p>
            <p className="text-xs text-dark-on-surface-variant">
              Preserves dotfiles (e.g. <span className="font-mono">.nomedia</span>,{' '}
              <span className="font-mono">.env</span>) using 1 MB resumable chunks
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
            onClick={() => inputRef.current?.click()}
            className="px-3.5 py-1.5 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary text-xs font-medium text-dark-primary transition-colors"
          >
            Choose Files
          </button>
        </div>
      </div>

      {/* File list */}
      <article className="rounded-xl bg-dark-surface-container-low border border-dark-outline-variant p-4 flex flex-col gap-2">
        {filtered.length === 0 ? (
          <div className="py-10 text-center text-sm text-dark-on-surface-variant">
            No files match this filter.
            {!showHidden && (
              <span>
                {' '}
                Enable <strong className="text-dark-on-surface">Show Hidden .files</strong> to inspect dotfiles.
              </span>
            )}
          </div>
        ) : (
          filtered.map((file) => {
            const queued = queuedNames.has(file.name);
            const icon =
              file.isHidden || isDotfile(file.name)
                ? 'visibility_off'
                : classifyByName(file.name) === 'photos'
                  ? 'image'
                  : classifyByName(file.name) === 'videos'
                    ? 'movie'
                    : classifyByName(file.name) === 'audio'
                      ? 'music_note'
                      : 'description';
            return (
              <div
                key={file.path}
                className="p-3 rounded-lg bg-dark-surface-container border border-dark-outline-variant flex flex-wrap justify-between items-center gap-3 hover:border-dark-outline-variant/80"
              >
                <div className="flex items-center gap-3 min-w-0">
                  <span className="material-symbols-outlined text-dark-primary shrink-0">{icon}</span>
                  <div className="min-w-0">
                    <p
                      className={`text-sm font-medium truncate ${
                        file.isHidden ? 'font-mono text-dark-primary/95' : ''
                      }`}
                    >
                      {file.name}
                    </p>
                    <p className="font-mono text-xs text-dark-on-surface-variant truncate">
                      {file.path} • {formatBytes(file.sizeBytes)}
                    </p>
                  </div>
                </div>

                <button
                  type="button"
                  onClick={() => onCopyToPc(file)}
                  className={`px-3 py-1 rounded text-xs font-medium transition-colors shrink-0 ${
                    queued
                      ? 'bg-dark-surface-container-highest text-status-connected'
                      : 'bg-dark-surface-container-high hover:bg-dark-primary hover:text-dark-on-primary text-dark-primary'
                  }`}
                >
                  {queued ? 'Queued!' : 'Copy to PC'}
                </button>
              </div>
            );
          })
        )}
      </article>
    </section>
  );
};
