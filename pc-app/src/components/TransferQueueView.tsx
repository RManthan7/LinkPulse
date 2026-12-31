import React from 'react';
import { ArrowDown, ArrowLeftRight, ArrowUp, Pause, Play } from 'lucide-react';
import { formatBytes, formatSpeed, pct } from '../lib/format';
import type { TransferItem } from '../types';

interface TransferQueueViewProps {
  items: TransferItem[];
  allPaused: boolean;
  onTogglePauseAll: () => void;
  onTogglePauseItem: (id: string) => void;
  onClearCompleted: () => void;
  onCancelAll: () => void;
}

export const TransferQueueView: React.FC<TransferQueueViewProps> = ({
  items,
  allPaused,
  onTogglePauseAll,
  onTogglePauseItem,
  onClearCompleted,
  onCancelAll,
}) => {
  const hasCompleted = items.some((i) => i.state === 'completed' || i.state === 'canceled' || i.state === 'failed');

  return (
    <section className="flex flex-col gap-5">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div>
          <h1 className="font-headline text-2xl font-semibold tracking-tight">Fast Transfer Queue</h1>
          <p className="text-sm text-dark-on-surface-variant">
            Chunked HTTP/TCP bidirectional engine with byte-exact Pause &amp; Resume
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {hasCompleted && (
            <button
              type="button"
              onClick={onClearCompleted}
              className="px-3.5 py-2 rounded-lg bg-dark-surface-container-low border border-dark-outline-variant hover:border-dark-primary/60 text-xs font-medium text-dark-on-surface-variant hover:text-dark-on-surface transition-colors"
            >
              Clear Completed
            </button>
          )}
          {items.length > 0 && (
            <button
              type="button"
              onClick={onCancelAll}
              className="px-3.5 py-2 rounded-lg bg-status-warning/15 border border-status-warning/40 hover:bg-status-warning/25 text-xs font-medium text-status-warning transition-colors"
            >
              Cancel All / Clear
            </button>
          )}
          <button
            id="d-pause-btn"
            type="button"
            disabled={items.length === 0}
            onClick={onTogglePauseAll}
            className="px-4 py-2 rounded-lg bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary disabled:opacity-40 text-sm font-medium transition-colors"
          >
            {allPaused ? 'Resume All' : 'Pause All'}
          </button>
        </div>
      </div>

      {items.length === 0 ? (
        <div className="p-12 rounded-2xl bg-dark-surface-container-low border border-dashed border-dark-outline-variant flex flex-col items-center gap-2.5 text-center">
          <ArrowLeftRight className="w-8 h-8 text-dark-on-surface-variant/50" />
          <h2 className="font-semibold text-base">Transfer queue is empty</h2>
          <p className="text-sm text-dark-on-surface-variant max-w-sm">
            Real uploads and downloads from your paired phones will appear here with live calculated MB/s speed.
          </p>
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          {items.map((item) => {
            const progress = pct(item.transferredBytes, item.totalBytes);
            const isPaused = item.state === 'paused';
            const isDone = item.state === 'completed';
            const isFailed = item.state === 'failed';

            const statusColor = isDone
              ? 'text-status-connected'
              : isPaused || isFailed
                ? 'text-status-warning'
                : 'text-dark-primary';

            const barColor = isDone
              ? 'bg-status-connected'
              : isPaused || isFailed
                ? 'bg-status-warning'
                : 'bg-dark-primary';

            const statusText = isDone
              ? 'Done'
              : isPaused
                ? `Paused • ${progress}%`
                : isFailed
                  ? 'Failed'
                  : item.state === 'queued'
                    ? 'Queued'
                    : `${progress}% • ${formatSpeed(item.speedMbps)}`;

            return (
              <div
                key={item.id}
                className="p-4 rounded-xl bg-dark-surface-container-low border border-dark-outline-variant flex flex-col gap-2.5 min-w-0"
              >
                <div className="flex justify-between items-center gap-3 text-sm min-w-0">
                  <div className="flex items-center gap-2.5 min-w-0 flex-1">
                    {item.direction === 'upload' ? (
                      <ArrowUp className="w-4 h-4 text-dark-primary shrink-0" />
                    ) : (
                      <ArrowDown className="w-4 h-4 text-dark-primary shrink-0" />
                    )}
                    <span className={`font-medium truncate ${item.name.startsWith('.') ? 'font-mono' : ''}`}>
                      {item.name}
                    </span>
                  </div>

                  <div className="flex items-center gap-3 shrink-0">
                    <span className={`font-mono text-xs tabular-nums ${statusColor}`}>
                      {statusText}
                    </span>
                    {!isDone && !isFailed && (
                      <button
                        type="button"
                        onClick={() => onTogglePauseItem(item.id)}
                        className="inline-flex items-center justify-center w-7 h-7 rounded-md bg-dark-surface-container-high border border-dark-outline-variant hover:border-dark-primary text-dark-on-surface transition-colors"
                        aria-label={isPaused ? `Resume ${item.name}` : `Pause ${item.name}`}
                      >
                        {isPaused ? <Play className="w-3.5 h-3.5" /> : <Pause className="w-3.5 h-3.5" />}
                      </button>
                    )}
                  </div>
                </div>

                <div className="w-full h-1.5 rounded-full bg-dark-surface-container-highest overflow-hidden">
                  <div
                    className={`h-full rounded-full transition-all duration-300 ${barColor}`}
                    style={{ width: `${progress}%` }}
                  />
                </div>

                <div className="flex flex-wrap justify-between gap-2 text-xs text-dark-on-surface-variant font-mono tabular-nums min-w-0">
                  <span className="truncate max-w-md">
                    {item.direction === 'upload' ? 'PC → Phone' : 'Phone → PC'} • {item.targetPath}
                  </span>
                  <span className="shrink-0">
                    {formatBytes(item.transferredBytes)} / {formatBytes(item.totalBytes)}
                  </span>
                </div>
                {item.error && (
                  <p className="text-xs font-mono text-status-warning truncate">{item.error}</p>
                )}
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
};
