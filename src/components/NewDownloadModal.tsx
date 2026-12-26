// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect, useMemo, useState } from 'react';
import {
  CheckCircle2,
  Download,
  Loader2,
  SearchCheck,
  ShieldCheck,
  X,
} from 'lucide-react';
import { enqueueBatch, enqueueDownload, probeLink } from '../lib/api.ts';
import {
  ALL_CATEGORIES,
  normalizeSha256,
  splitBatchInput,
} from '../lib/downloadEngine.ts';
import { DownloadLink } from '../lib/downloadLink.ts';
import { formatCategoryLabel, formatShortFileSize } from '../lib/formatters.ts';
import { STRINGS } from '../lib/strings.ts';
import type { DownloadCategory, ProbeResult } from '../lib/types.ts';

interface NewDownloadModalProps {
  initialUrl: string;
  initialMode?: 'single' | 'batch';
  defaultSegments: number;
  onSuccess: () => void;
  onDismiss: () => void;
}

const SEGMENT_OPTIONS = [1, 2, 4, 8];

export function NewDownloadModal({
  initialUrl,
  initialMode = 'single',
  defaultSegments,
  onSuccess,
  onDismiss,
}: NewDownloadModalProps) {
  const [mode, setMode] = useState<'single' | 'batch'>(initialMode);
  const [singleUrl, setSingleUrl] = useState(initialUrl);
  const [batchText, setBatchText] = useState(initialUrl);
  const [category, setCategory] = useState<DownloadCategory | 'auto'>('auto');
  const [segments, setSegments] = useState(defaultSegments);
  const [expectedSha256, setExpectedSha256] = useState('');
  const [scheduleValue, setScheduleValue] = useState('');
  const [probing, setProbing] = useState(false);
  const [probeResult, setProbeResult] = useState<ProbeResult | null>(null);
  const [probeError, setProbeError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onDismiss();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onDismiss]);

  const batchSummary = useMemo(() => {
    const lines = splitBatchInput(batchText);
    const valid: string[] = [];
    let invalid = 0;
    for (const line of lines) {
      const parsed = DownloadLink.parse(line);
      if (parsed) valid.push(parsed.url);
      else invalid += 1;
    }
    return { total: lines.length, valid, invalid };
  }, [batchText]);

  const handleProbe = async () => {
    const parsed = DownloadLink.parse(singleUrl);
    if (!parsed) {
      setError(STRINGS.invalidLink);
      return;
    }
    setError(null);
    setProbeError(null);
    setProbing(true);
    try {
      const result = await probeLink(parsed.url);
      setProbeResult(result);
      if (category === 'auto') {
        setCategory(result.category);
      }
      if (!result.acceptRanges) {
        setSegments(1);
      }
    } catch (err) {
      setProbeResult(null);
      setProbeError(
        err instanceof Error
          ? `Could not inspect link (${err.message}).`
          : 'Could not inspect link.',
      );
    } finally {
      setProbing(false);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting) return;
    setError(null);

    let scheduledFor: number | null = null;
    if (scheduleValue) {
      const parsedTime = Date.parse(scheduleValue);
      if (!Number.isFinite(parsedTime) || parsedTime <= Date.now()) {
        setError('Scheduled time must be in the future.');
        return;
      }
      scheduledFor = parsedTime;
    }

    if (mode === 'single') {
      const link = DownloadLink.parse(singleUrl);
      if (!link) {
        setError(STRINGS.invalidLink);
        return;
      }
      const trimmedHash = expectedSha256.trim();
      if (trimmedHash && !normalizeSha256(trimmedHash)) {
        setError(STRINGS.invalidChecksum);
        return;
      }

      setSubmitting(true);
      try {
        await enqueueDownload({
          url: link.url,
          category: category === 'auto' ? undefined : category,
          segments,
          expectedSha256: trimmedHash || undefined,
          scheduledFor,
          fileNameHint: probeResult?.suggestedName,
        });
        onSuccess();
      } catch (err) {
        const msg = err instanceof Error ? err.message : '';
        setError(
          msg === 'invalid_checksum'
            ? STRINGS.invalidChecksum
            : msg === 'invalid_link'
              ? STRINGS.invalidLink
              : STRINGS.enqueueFailed,
        );
      } finally {
        setSubmitting(false);
      }
      return;
    }

    if (batchSummary.valid.length === 0) {
      setError('Enter at least one valid HTTPS link (one per line).');
      return;
    }

    setSubmitting(true);
    try {
      await enqueueBatch({
        urls: batchSummary.valid.slice(0, 25),
        category: category === 'auto' ? undefined : category,
        segments,
        scheduledFor,
      });
      onSuccess();
    } catch {
      setError(STRINGS.enqueueFailed);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4 sm:p-6"
      onClick={(e) => {
        if (e.target === e.currentTarget) onDismiss();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="composer-dialog-title"
        className="glisse-surface glisse-dialog-enter flex max-h-[90vh] w-full max-w-xl flex-col rounded-[24px] overflow-hidden"
      >
        <div className="flex items-center justify-between gap-4 border-b border-white/10 px-6 py-4">
          <div className="flex items-center gap-3">
            <h2
              id="composer-dialog-title"
              className="text-base font-semibold text-[#F2F2F2]"
            >
              {STRINGS.newDownload}
            </h2>
            <div
              role="tablist"
              aria-label="Composer mode"
              className="flex items-center gap-1 rounded-[12px] bg-black/50 border border-white/10 p-0.5"
            >
              <button
                type="button"
                role="tab"
                aria-selected={mode === 'single'}
                onClick={() => {
                  setMode('single');
                  setError(null);
                }}
                className={`rounded-[9px] px-3 py-1 text-xs font-medium transition-colors ${
                  mode === 'single'
                    ? 'bg-[#E7E9EA] text-black'
                    : 'text-[#9A9A9E] hover:text-[#F2F2F2]'
                }`}
              >
                Single link
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={mode === 'batch'}
                onClick={() => {
                  setMode('batch');
                  setError(null);
                }}
                className={`rounded-[9px] px-3 py-1 text-xs font-medium transition-colors ${
                  mode === 'batch'
                    ? 'bg-[#E7E9EA] text-black'
                    : 'text-[#9A9A9E] hover:text-[#F2F2F2]'
                }`}
              >
                Batch
              </button>
            </div>
          </div>

          <button
            type="button"
            onClick={onDismiss}
            aria-label={STRINGS.close}
            className="flex h-10 w-10 items-center justify-center rounded-full text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        <form
          onSubmit={handleSubmit}
          noValidate
          className="flex-1 overflow-y-auto px-6 py-5 space-y-5"
        >
          {mode === 'single' ? (
            <div className="space-y-3">
              <div>
                <label
                  htmlFor="modal-single-url"
                  className="block text-xs font-medium text-[#F2F2F2] mb-1.5"
                >
                  {STRINGS.linkLabel}
                </label>
                <div className="flex flex-col sm:flex-row gap-2">
                  <input
                    id="modal-single-url"
                    type="url"
                    inputMode="url"
                    autoComplete="off"
                    spellCheck={false}
                    value={singleUrl}
                    onChange={(e) => {
                      setSingleUrl(e.target.value);
                      setProbeResult(null);
                      setProbeError(null);
                      if (error) setError(null);
                    }}
                    placeholder={STRINGS.linkPlaceholder}
                    className="min-h-[46px] flex-1 rounded-[14px] border border-white/14 bg-black/60 px-3.5 py-2.5 text-sm text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none"
                  />
                  <button
                    type="button"
                    disabled={probing || !singleUrl.trim()}
                    onClick={handleProbe}
                    className="glisse-btn-glass inline-flex min-h-[46px] items-center justify-center gap-1.5 rounded-[14px] px-4 py-2 text-xs font-medium text-[#F2F2F2] disabled:opacity-40 whitespace-nowrap shrink-0 focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                  >
                    {probing ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
                    ) : (
                      <SearchCheck className="h-3.5 w-3.5" aria-hidden="true" />
                    )}
                    <span>{probing ? 'Inspecting…' : STRINGS.inspectLink}</span>
                  </button>
                </div>
              </div>

              {probeResult && (
                <div className="rounded-[16px] bg-black/50 border border-white/10 p-3.5 space-y-1.5 text-xs">
                  <div className="flex items-center gap-1.5 font-medium text-[#F2F2F2]">
                    <CheckCircle2
                      className="h-3.5 w-3.5 text-[#30D158] shrink-0"
                      aria-hidden="true"
                    />
                    <span className="truncate">{probeResult.suggestedName}</span>
                  </div>
                  <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[#9A9A9E] font-mono tabular-nums">
                    <span>
                      {probeResult.totalBytes >= 0
                        ? formatShortFileSize(probeResult.totalBytes)
                        : 'Size unknown'}
                    </span>
                    <span aria-hidden="true">·</span>
                    <span>{probeResult.mimeType}</span>
                    <span aria-hidden="true">·</span>
                    <span>
                      {probeResult.acceptRanges
                        ? 'Resumable (Range supported)'
                        : 'Single-stream'}
                    </span>
                  </div>
                </div>
              )}

              {probeError && (
                <p className="text-xs text-[#FF9F0A]">{probeError}</p>
              )}
            </div>
          ) : (
            <div className="space-y-2">
              <label
                htmlFor="modal-batch-urls"
                className="block text-xs font-medium text-[#F2F2F2]"
              >
                {STRINGS.batchLabel}
              </label>
              <textarea
                id="modal-batch-urls"
                rows={5}
                spellCheck={false}
                value={batchText}
                onChange={(e) => {
                  setBatchText(e.target.value);
                  if (error) setError(null);
                }}
                placeholder={
                  'https://example.com/file-1.pdf\nhttps://example.com/file-2.zip'
                }
                className="w-full rounded-[14px] border border-white/14 bg-black/60 p-3.5 font-mono text-xs leading-relaxed text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none"
              />
              <div className="flex items-center justify-between text-xs text-[#9A9A9E]">
                <span className="font-mono tabular-nums">
                  {batchSummary.valid.length} valid HTTPS{' '}
                  {batchSummary.valid.length === 1 ? 'link' : 'links'}
                  {batchSummary.invalid > 0
                    ? ` · ${batchSummary.invalid} skipped`
                    : ''}
                </span>
                <span>Up to 25 per batch</span>
              </div>
            </div>
          )}

          {/* Transfer controls grid */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label
                htmlFor="composer-category"
                className="block text-xs font-medium text-[#9A9A9E] mb-1.5"
              >
                Category
              </label>
              <select
                id="composer-category"
                value={category}
                onChange={(e) =>
                  setCategory(e.target.value as DownloadCategory | 'auto')
                }
                className="min-h-[44px] w-full rounded-[14px] border border-white/14 bg-black/60 px-3 text-sm text-[#F2F2F2] focus:border-[#E7E9EA] focus:outline-none"
              >
                <option value="auto">Auto-detect</option>
                {ALL_CATEGORIES.map((cat) => (
                  <option key={cat} value={cat}>
                    {formatCategoryLabel(cat)}
                  </option>
                ))}
              </select>
            </div>

            <div>
              <span className="block text-xs font-medium text-[#9A9A9E] mb-1.5">
                Parallel connections
              </span>
              <div className="grid grid-cols-4 gap-1 rounded-[14px] bg-black/60 border border-white/10 p-1">
                {SEGMENT_OPTIONS.map((count) => (
                  <button
                    key={count}
                    type="button"
                    onClick={() => setSegments(count)}
                    aria-pressed={segments === count}
                    className={`min-h-[34px] rounded-[10px] font-mono text-xs font-medium transition-colors ${
                      segments === count
                        ? 'bg-[#E7E9EA] text-black'
                        : 'text-[#9A9A9E] hover:text-[#F2F2F2]'
                    }`}
                  >
                    {count}×
                  </button>
                ))}
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label
                htmlFor="composer-schedule"
                className="block text-xs font-medium text-[#9A9A9E] mb-1.5"
              >
                Schedule start (optional)
              </label>
              <input
                id="composer-schedule"
                type="datetime-local"
                value={scheduleValue}
                onChange={(e) => {
                  setScheduleValue(e.target.value);
                  if (error) setError(null);
                }}
                className="min-h-[44px] w-full rounded-[14px] border border-white/14 bg-black/60 px-3 text-xs text-[#F2F2F2] focus:border-[#E7E9EA] focus:outline-none"
              />
            </div>

            {mode === 'single' && (
              <div>
                <label
                  htmlFor="composer-sha256"
                  className="block text-xs font-medium text-[#9A9A9E] mb-1.5"
                >
                  Expected SHA-256 (optional)
                </label>
                <input
                  id="composer-sha256"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  value={expectedSha256}
                  onChange={(e) => {
                    setExpectedSha256(e.target.value);
                    if (error) setError(null);
                  }}
                  placeholder="64-char hex digest"
                  className="min-h-[44px] w-full rounded-[14px] border border-white/14 bg-black/60 px-3 font-mono text-xs text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none"
                />
              </div>
            )}
          </div>

          <div className="flex items-start gap-2 text-xs text-[#9A9A9E]">
            <ShieldCheck
              className="h-4 w-4 shrink-0 mt-0.5 text-[#9A9A9E]"
              aria-hidden="true"
            />
            <span>
              HTTPS-only without cookies, referrer headers, or credentials.
              Signed query strings stay private.
            </span>
          </div>

          {error && (
            <p role="alert" className="text-sm text-[#FF453A]">
              {error}
            </p>
          )}

          <div className="flex items-center justify-end gap-2 pt-2 border-t border-white/10">
            <button
              type="button"
              onClick={onDismiss}
              className="min-h-[44px] rounded-[14px] px-4 py-2 text-sm font-medium text-[#9A9A9E] hover:bg-white/8 hover:text-[#F2F2F2] transition-colors"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="glisse-btn-primary inline-flex min-h-[44px] items-center gap-2 rounded-[14px] px-5 py-2 text-sm font-semibold disabled:opacity-40 whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
            >
              <Download className="h-4 w-4" aria-hidden="true" />
              <span>
                {submitting
                  ? 'Queueing…'
                  : scheduleValue
                    ? 'Schedule transfer'
                    : mode === 'batch'
                      ? `Queue ${batchSummary.valid.length || ''} links`.trim()
                      : STRINGS.downloadAction}
              </span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
