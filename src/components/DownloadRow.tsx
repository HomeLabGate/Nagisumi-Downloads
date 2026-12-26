// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import {
  AlertCircle,
  Archive,
  CalendarClock,
  CheckCircle2,
  Clock,
  Cpu,
  Download,
  ExternalLink,
  FileText,
  Film,
  Folder,
  Pause,
  Play,
  RotateCcw,
  Share2,
  ShieldAlert,
  ShieldCheck,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import { getFileUrl } from '../lib/api.ts';
import {
  calculateProgressFraction,
  describeDownloadState,
  formatCategoryLabel,
  formatEta,
  formatShortFileSize,
  formatSpeed,
} from '../lib/formatters.ts';
import { STRINGS } from '../lib/strings.ts';
import {
  isItemComplete,
  isItemFailed,
  isItemInProgressOrPaused,
  type DownloadCategory,
  type DownloadItem,
} from '../lib/types.ts';

interface DownloadRowProps {
  entry: DownloadItem;
  selected: boolean;
  working: boolean;
  shareNoticeId: number | null;
  onSelect: (entry: DownloadItem) => void;
  onPause: (id: number) => void;
  onResume: (id: number) => void;
  onCancel: (id: number) => void;
  onRetry: (id: number) => void;
  onOpen: (entry: DownloadItem) => void;
  onShare: (entry: DownloadItem) => void;
}

function FileGlyph({ category }: { category: DownloadCategory }) {
  switch (category) {
    case 'documents':
      return <FileText className="h-4 w-4" aria-hidden="true" />;
    case 'archives':
      return <Archive className="h-4 w-4" aria-hidden="true" />;
    case 'media':
      return <Film className="h-4 w-4" aria-hidden="true" />;
    case 'programs':
      return <Cpu className="h-4 w-4" aria-hidden="true" />;
    default:
      return <Folder className="h-4 w-4" aria-hidden="true" />;
  }
}

export function DownloadRow({
  entry,
  selected,
  working,
  shareNoticeId,
  onSelect,
  onPause,
  onResume,
  onCancel,
  onRetry,
  onOpen,
  onShare,
}: DownloadRowProps) {
  const inProgressOrPaused = isItemInProgressOrPaused(entry);
  const complete = isItemComplete(entry);
  const failed = isItemFailed(entry);
  const isPaused = entry.status === 'paused';
  const isScheduled = entry.status === 'scheduled';
  const isRunning = entry.status === 'running';
  const stateLabel = describeDownloadState(entry);
  const progress = calculateProgressFraction(
    entry.downloadedBytes,
    entry.totalBytes,
  );
  const justShared = shareNoticeId === entry.id;

  const statusTone = failed
    ? 'text-[#FF453A]'
    : isPaused || isScheduled
      ? 'text-[#FF9F0A]'
      : complete
        ? 'text-[#E7E9EA]'
        : 'text-[#9A9A9E]';

  return (
    <article
      aria-label={`Download ${entry.fileName}`}
      className={`glisse-card rounded-[20px] p-4 sm:p-5 ${
        selected ? 'glisse-card-selected' : ''
      }`}
    >
      <div className="flex items-start gap-3.5">
        <div className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-[14px] bg-white/6 border border-white/8 text-[#9A9A9E]">
          <FileGlyph category={entry.category} />
        </div>

        <div className="min-w-0 flex-1">
          <div className="flex items-start justify-between gap-3">
            <button
              type="button"
              onClick={() => onSelect(entry)}
              className="min-w-0 text-left group focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none rounded-md"
            >
              <h3 className="text-[15px] font-medium text-[#F2F2F2] group-hover:text-white break-words [overflow-wrap:anywhere] leading-snug">
                {entry.fileName}
              </h3>
            </button>

            <button
              type="button"
              onClick={() => onSelect(entry)}
              aria-label={`Inspect ${entry.fileName}`}
              className="flex min-h-[36px] min-w-[36px] shrink-0 items-center justify-center rounded-[12px] text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
            >
              <SlidersHorizontal className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>

          {/* Clean unboxed inline metadata with typographic separators (zero pill clutter) */}
          <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-[#9A9A9E]">
            <span className={`inline-flex items-center gap-1.5 ${statusTone}`}>
              {failed && <AlertCircle className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
              {complete && <CheckCircle2 className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
              {isScheduled && <CalendarClock className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
              {isPaused && <Pause className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
              {(isRunning || entry.status === 'queued') && (
                <Clock className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              )}
              <span>{stateLabel}</span>
            </span>

            <span aria-hidden="true">·</span>
            <span>{formatCategoryLabel(entry.category)}</span>

            {entry.totalBytes >= 0 && (
              <>
                <span aria-hidden="true">·</span>
                <span className="font-mono tabular-nums">
                  {complete
                    ? formatShortFileSize(entry.totalBytes)
                    : `${formatShortFileSize(entry.downloadedBytes)} / ${formatShortFileSize(entry.totalBytes)}`}
                </span>
              </>
            )}

            {isRunning && entry.speedBps > 0 && (
              <>
                <span aria-hidden="true">·</span>
                <span className="font-mono tabular-nums text-[#F2F2F2]">
                  {formatSpeed(entry.speedBps)}
                </span>
                {entry.etaSeconds !== null && (
                  <>
                    <span aria-hidden="true">·</span>
                    <span className="font-mono tabular-nums">
                      {formatEta(entry.etaSeconds)} left
                    </span>
                  </>
                )}
              </>
            )}

            {complete && entry.checksumStatus === 'verified' && (
              <>
                <span aria-hidden="true">·</span>
                <span className="inline-flex items-center gap-1 text-[#30D158]">
                  <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>SHA-256 verified</span>
                </span>
              </>
            )}

            {complete && entry.checksumStatus === 'mismatch' && (
              <>
                <span aria-hidden="true">·</span>
                <span className="inline-flex items-center gap-1 text-[#FF453A]">
                  <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Checksum mismatch</span>
                </span>
              </>
            )}
          </div>

          {/* Segmented chunk progress map or smooth single progress bar */}
          {inProgressOrPaused && !isScheduled && (
            <div className="mt-3">
              {entry.segments.length > 1 ? (
                <div
                  role="progressbar"
                  aria-label={`Segmented progress for ${entry.fileName}`}
                  aria-valuemin={0}
                  aria-valuemax={100}
                  aria-valuenow={
                    progress !== null ? Math.round(progress * 100) : undefined
                  }
                  className="grid gap-1"
                  style={{
                    gridTemplateColumns: `repeat(${entry.segments.length}, minmax(0, 1fr))`,
                  }}
                >
                  {entry.segments.map((seg) => {
                    const segTotal = Math.max(1, seg.end - seg.start + 1);
                    const segFraction = Math.max(
                      0,
                      Math.min(1, seg.downloaded / segTotal),
                    );
                    return (
                      <div
                        key={seg.index}
                        className="h-1.5 overflow-hidden rounded-full bg-white/10"
                      >
                        <div
                          className={`h-full origin-left rounded-full transition-transform duration-150 ${
                            isPaused ? 'bg-[#FF9F0A]/80' : 'bg-[#E7E9EA]'
                          }`}
                          style={{ transform: `scaleX(${segFraction})` }}
                        />
                      </div>
                    );
                  })}
                </div>
              ) : (
                <div
                  role="progressbar"
                  aria-label={`Progress for ${entry.fileName}`}
                  aria-valuemin={0}
                  aria-valuemax={100}
                  aria-valuenow={
                    progress !== null ? Math.round(progress * 100) : undefined
                  }
                  className="h-1.5 w-full overflow-hidden rounded-full bg-white/10"
                >
                  {progress !== null ? (
                    <div
                      className={`h-full origin-left rounded-full transition-transform duration-150 ${
                        isPaused ? 'bg-[#FF9F0A]/80' : 'bg-[#E7E9EA]'
                      }`}
                      style={{ transform: `scaleX(${progress})` }}
                    />
                  ) : (
                    <div className="ng-progress-indeterminate h-full w-1/3 rounded-full bg-[#E7E9EA]" />
                  )}
                </div>
              )}
            </div>
          )}

          {/* Action bar with >=40px/44px accessible targets */}
          <div className="mt-3.5 flex flex-wrap items-center gap-1.5 border-t border-white/8 pt-2.5">
            {(isRunning || entry.status === 'queued') && (
              <button
                type="button"
                disabled={working}
                onClick={() => onPause(entry.id)}
                aria-label={`${STRINGS.pauseDownload} ${entry.fileName}`}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 disabled:opacity-40 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
              >
                <Pause className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{STRINGS.pauseDownload}</span>
              </button>
            )}

            {(isPaused || isScheduled) && (
              <button
                type="button"
                disabled={working}
                onClick={() => onResume(entry.id)}
                aria-label={`${isScheduled ? STRINGS.startNow : STRINGS.resumeDownload} ${entry.fileName}`}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 disabled:opacity-40 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
              >
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{isScheduled ? STRINGS.startNow : STRINGS.resumeDownload}</span>
              </button>
            )}

            {inProgressOrPaused && (
              <button
                type="button"
                disabled={working}
                onClick={() => onCancel(entry.id)}
                aria-label={`${STRINGS.cancelDownload} ${entry.fileName}`}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#FF453A] hover:bg-[#FF453A]/10 disabled:opacity-40 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
              >
                <X className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{STRINGS.cancelDownload}</span>
              </button>
            )}

            {failed && (
              <button
                type="button"
                disabled={working}
                onClick={() => onRetry(entry.id)}
                aria-label={`${STRINGS.retryDownload} ${entry.fileName}`}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 disabled:opacity-40 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
              >
                <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{STRINGS.retryDownload}</span>
              </button>
            )}

            {complete && (
              <>
                <button
                  type="button"
                  onClick={() => onOpen(entry)}
                  aria-label={`${STRINGS.openFile} ${entry.fileName}`}
                  className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                >
                  <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>{STRINGS.openFile}</span>
                </button>

                <a
                  href={getFileUrl(entry.id, true)}
                  download={entry.fileName}
                  aria-label={`${STRINGS.saveFile} ${entry.fileName}`}
                  className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                >
                  <Download className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>{STRINGS.saveFile}</span>
                </a>

                <button
                  type="button"
                  onClick={() => onShare(entry)}
                  aria-label={`${STRINGS.shareFile} ${entry.fileName}`}
                  className="inline-flex min-h-[40px] items-center gap-1.5 rounded-[12px] px-3 py-1.5 text-xs font-medium text-[#9A9A9E] hover:text-[#F2F2F2] hover:bg-white/10 transition-colors whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                >
                  <Share2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>{justShared ? 'Link copied' : STRINGS.shareFile}</span>
                </button>
              </>
            )}
          </div>
        </div>
      </div>
    </article>
  );
}
