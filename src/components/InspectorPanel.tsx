// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  ExternalLink,
  Loader2,
  Pause,
  Play,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  X,
} from 'lucide-react';
import { getFileUrl, verifyChecksum } from '../lib/api.ts';
import { normalizeSha256 } from '../lib/downloadEngine.ts';
import {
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
  type DownloadItem,
} from '../lib/types.ts';

interface InspectorPanelProps {
  entry: DownloadItem;
  working: boolean;
  onUpdated: () => void;
  onPause: (id: number) => void;
  onResume: (id: number) => void;
  onCancel: (id: number) => void;
  onRetry: (id: number) => void;
  onOpen: (entry: DownloadItem) => void;
  onClose: () => void;
}

export function InspectorPanel({
  entry,
  working,
  onUpdated,
  onPause,
  onResume,
  onCancel,
  onRetry,
  onOpen,
  onClose,
}: InspectorPanelProps) {
  const [expectedInput, setExpectedInput] = useState(entry.expectedSha256 ?? '');
  const [verifying, setVerifying] = useState(false);
  const [verifyError, setVerifyError] = useState<string | null>(null);
  const [copiedHash, setCopiedHash] = useState(false);

  useEffect(() => {
    setExpectedInput(entry.expectedSha256 ?? '');
    setVerifyError(null);
    setCopiedHash(false);
  }, [entry.id, entry.expectedSha256]);

  const complete = isItemComplete(entry);
  const failed = isItemFailed(entry);
  const activeOrPaused = isItemInProgressOrPaused(entry);

  const handleVerify = async () => {
    const trimmed = expectedInput.trim();
    if (trimmed && !normalizeSha256(trimmed)) {
      setVerifyError(STRINGS.invalidChecksum);
      return;
    }
    setVerifyError(null);
    setVerifying(true);
    try {
      await verifyChecksum(entry.id, trimmed);
      onUpdated();
    } catch {
      setVerifyError('Could not compute SHA-256 digest for this file.');
    } finally {
      setVerifying(false);
    }
  };

  const handleCopyHash = async () => {
    if (!entry.sha256) return;
    try {
      await navigator.clipboard.writeText(entry.sha256);
      setCopiedHash(true);
      window.setTimeout(() => setCopiedHash(false), 1800);
    } catch {
      // Ignore clipboard failure
    }
  };

  return (
    <aside
      aria-label="Transfer inspector"
      className="glisse-surface rounded-[24px] p-5 space-y-5"
    >
      <div className="flex items-start justify-between gap-3 border-b border-white/10 pb-4">
        <div className="min-w-0">
          <div className="text-xs font-medium text-[#9A9A9E]">Inspector</div>
          <h2 className="mt-1 text-sm font-semibold text-[#F2F2F2] break-words [overflow-wrap:anywhere]">
            {entry.fileName}
          </h2>
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close inspector"
          className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      {/* Key metadata grid */}
      <dl className="grid grid-cols-2 gap-x-4 gap-y-3 text-xs">
        <div>
          <dt className="text-[#6E6E73]">Status</dt>
          <dd className="mt-0.5 font-medium text-[#F2F2F2]">
            {describeDownloadState(entry)}
          </dd>
        </div>
        <div>
          <dt className="text-[#6E6E73]">Category</dt>
          <dd className="mt-0.5 font-medium text-[#F2F2F2]">
            {formatCategoryLabel(entry.category)}
          </dd>
        </div>
        <div>
          <dt className="text-[#6E6E73]">Transferred</dt>
          <dd className="mt-0.5 font-mono tabular-nums text-[#F2F2F2]">
            {entry.totalBytes >= 0
              ? `${formatShortFileSize(entry.downloadedBytes)} / ${formatShortFileSize(entry.totalBytes)}`
              : formatShortFileSize(entry.downloadedBytes)}
          </dd>
        </div>
        <div>
          <dt className="text-[#6E6E73]">Resume support</dt>
          <dd className="mt-0.5 text-[#F2F2F2]">
            {entry.resumable ? 'HTTP Range' : 'Single-stream'}
          </dd>
        </div>
        <div>
          <dt className="text-[#6E6E73]">MIME type</dt>
          <dd className="mt-0.5 font-mono text-[#9A9A9E] truncate">
            {entry.mimeType}
          </dd>
        </div>
        <div>
          <dt className="text-[#6E6E73]">Speed / ETA</dt>
          <dd className="mt-0.5 font-mono tabular-nums text-[#F2F2F2]">
            {entry.status === 'running'
              ? `${formatSpeed(entry.speedBps)} · ${formatEta(entry.etaSeconds)}`
              : '—'}
          </dd>
        </div>
      </dl>

      {/* Segment map */}
      {entry.segments.length > 0 && (
        <div className="space-y-2 border-t border-white/10 pt-4">
          <div className="flex items-center justify-between text-xs">
            <span className="font-medium text-[#F2F2F2]">Segment map</span>
            <span className="font-mono tabular-nums text-[#9A9A9E]">
              {entry.segments.length}{' '}
              {entry.segments.length === 1 ? 'chunk' : 'chunks'}
            </span>
          </div>
          <div className="space-y-2">
            {entry.segments.map((seg) => {
              const size = Math.max(1, seg.end - seg.start + 1);
              const pct = Math.min(100, Math.round((seg.downloaded / size) * 100));
              return (
                <div key={seg.index} className="space-y-1">
                  <div className="flex items-center justify-between font-mono text-[11px] tabular-nums text-[#9A9A9E]">
                    <span>Chunk {seg.index + 1}</span>
                    <span>
                      {formatShortFileSize(seg.downloaded)} /{' '}
                      {formatShortFileSize(size)} ({pct}%)
                    </span>
                  </div>
                  <div className="h-1.5 overflow-hidden rounded-full bg-white/10">
                    <div
                      className="h-full origin-left rounded-full bg-[#E7E9EA] transition-transform duration-150"
                      style={{ transform: `scaleX(${pct / 100})` }}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* SHA-256 checksum verification */}
      {complete && (
        <div className="space-y-3 border-t border-white/10 pt-4">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-medium text-[#F2F2F2]">
              SHA-256 Integrity
            </span>
            {entry.checksumStatus === 'verified' && (
              <span className="inline-flex items-center gap-1 text-xs text-[#30D158]">
                <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Verified match</span>
              </span>
            )}
            {entry.checksumStatus === 'mismatch' && (
              <span className="inline-flex items-center gap-1 text-xs text-[#FF453A]">
                <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Mismatch</span>
              </span>
            )}
          </div>

          {entry.sha256 && (
            <div className="rounded-[14px] bg-black/60 border border-white/10 p-3 flex items-start justify-between gap-2">
              <code className="text-[11px] leading-relaxed text-[#9A9A9E] break-all">
                {entry.sha256}
              </code>
              <button
                type="button"
                onClick={handleCopyHash}
                aria-label="Copy SHA-256 digest"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-[10px] text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2]"
              >
                {copiedHash ? (
                  <Check className="h-3.5 w-3.5 text-[#30D158]" aria-hidden="true" />
                ) : (
                  <Copy className="h-3.5 w-3.5" aria-hidden="true" />
                )}
              </button>
            </div>
          )}

          <div className="space-y-2">
            <label
              htmlFor="inspector-expected-sha"
              className="block text-[11px] text-[#9A9A9E]"
            >
              Compare against expected SHA-256 (optional)
            </label>
            <input
              id="inspector-expected-sha"
              type="text"
              spellCheck={false}
              value={expectedInput}
              onChange={(e) => {
                setExpectedInput(e.target.value);
                if (verifyError) setVerifyError(null);
              }}
              placeholder="Paste 64-char hex digest"
              className="min-h-[40px] w-full rounded-[12px] border border-white/12 bg-black/60 px-3 font-mono text-xs text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none"
            />
            {verifyError && (
              <p role="alert" className="text-xs text-[#FF453A]">
                {verifyError}
              </p>
            )}
            <button
              type="button"
              disabled={verifying}
              onClick={handleVerify}
              className="glisse-btn-glass inline-flex min-h-[40px] w-full items-center justify-center gap-1.5 rounded-[12px] px-3.5 py-2 text-xs font-medium text-[#F2F2F2] disabled:opacity-40 focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
            >
              {verifying ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
              ) : (
                <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              )}
              <span>
                {verifying
                  ? 'Computing…'
                  : expectedInput.trim()
                    ? 'Verify SHA-256'
                    : 'Compute SHA-256'}
              </span>
            </button>
          </div>
        </div>
      )}

      {/* Quick actions */}
      <div className="flex flex-wrap items-center gap-2 border-t border-white/10 pt-4">
        {complete && (
          <>
            <button
              type="button"
              onClick={() => onOpen(entry)}
              className="glisse-btn-primary inline-flex min-h-[42px] flex-1 items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-semibold whitespace-nowrap"
            >
              <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{STRINGS.openFile}</span>
            </button>
            <a
              href={getFileUrl(entry.id, true)}
              download={entry.fileName}
              className="glisse-btn-glass inline-flex min-h-[42px] flex-1 items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-medium text-[#F2F2F2] whitespace-nowrap"
            >
              <Download className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{STRINGS.saveFile}</span>
            </a>
          </>
        )}

        {activeOrPaused && (
          <>
            {entry.status === 'paused' || entry.status === 'scheduled' ? (
              <button
                type="button"
                disabled={working}
                onClick={() => onResume(entry.id)}
                className="glisse-btn-primary inline-flex min-h-[42px] flex-1 items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-semibold whitespace-nowrap"
              >
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                <span>
                  {entry.status === 'scheduled'
                    ? STRINGS.startNow
                    : STRINGS.resumeDownload}
                </span>
              </button>
            ) : (
              <button
                type="button"
                disabled={working}
                onClick={() => onPause(entry.id)}
                className="glisse-btn-glass inline-flex min-h-[42px] flex-1 items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-medium text-[#F2F2F2] whitespace-nowrap"
              >
                <Pause className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{STRINGS.pauseDownload}</span>
              </button>
            )}
            <button
              type="button"
              disabled={working}
              onClick={() => onCancel(entry.id)}
              className="inline-flex min-h-[42px] items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-medium text-[#FF453A] hover:bg-[#FF453A]/10 transition-colors whitespace-nowrap"
            >
              <X className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Cancel</span>
            </button>
          </>
        )}

        {failed && (
          <button
            type="button"
            disabled={working}
            onClick={() => onRetry(entry.id)}
            className="glisse-btn-primary inline-flex min-h-[42px] flex-1 items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-semibold whitespace-nowrap"
          >
            <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{STRINGS.retryDownload}</span>
          </button>
        )}
      </div>
    </aside>
  );
}
