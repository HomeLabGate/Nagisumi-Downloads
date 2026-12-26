// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect, useState } from 'react';
import { Download, FileText, X } from 'lucide-react';
import { getFileUrl } from '../lib/api.ts';
import { formatShortFileSize } from '../lib/formatters.ts';
import { STRINGS } from '../lib/strings.ts';
import type { DownloadItem } from '../lib/types.ts';

interface FilePreviewDialogProps {
  entry: DownloadItem;
  onDismiss: () => void;
}

function isImageMime(mime: string): boolean {
  return (
    mime === 'image/png' ||
    mime === 'image/jpeg' ||
    mime === 'image/webp' ||
    mime === 'image/gif'
  );
}

function isTextMime(mime: string): boolean {
  return (
    mime.startsWith('text/') ||
    mime === 'application/json' ||
    mime === 'application/xml' ||
    mime === 'application/javascript'
  );
}

export function FilePreviewDialog({
  entry,
  onDismiss,
}: FilePreviewDialogProps) {
  const [textContent, setTextContent] = useState<string | null>(null);
  const [previewError, setPreviewError] = useState(false);

  const inlineUrl = getFileUrl(entry.id, false);
  const downloadUrl = getFileUrl(entry.id, true);
  const showImage = isImageMime(entry.mimeType);
  const showText = isTextMime(entry.mimeType);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onDismiss();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onDismiss]);

  useEffect(() => {
    if (!showText) return;
    let active = true;
    fetch(inlineUrl)
      .then((res) => {
        if (!res.ok) throw new Error('failed');
        return res.text();
      })
      .then((body) => {
        if (active) {
          setTextContent(
            body.length > 48_000
              ? `${body.slice(0, 48_000)}\n\n… (truncated for preview)`
              : body,
          );
        }
      })
      .catch(() => {
        if (active) setPreviewError(true);
      });
    return () => {
      active = false;
    };
  }, [inlineUrl, showText]);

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
        aria-labelledby="preview-dialog-title"
        className="glisse-surface glisse-dialog-enter flex max-h-[85vh] w-full max-w-2xl flex-col rounded-[24px] overflow-hidden"
      >
        <div className="flex items-center justify-between gap-4 border-b border-white/10 px-6 py-4">
          <div className="min-w-0">
            <h2
              id="preview-dialog-title"
              className="text-base font-semibold text-[#F2F2F2] truncate"
            >
              {entry.fileName}
            </h2>
            <p className="mt-0.5 font-mono text-xs text-[#9A9A9E] tabular-nums">
              {formatShortFileSize(entry.totalBytes)} · {entry.mimeType}
            </p>
          </div>
          <button
            type="button"
            onClick={onDismiss}
            aria-label={STRINGS.close}
            className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        <div className="flex-1 overflow-auto p-6">
          {showImage && !previewError ? (
            <div className="flex items-center justify-center rounded-[16px] bg-black p-4">
              <img
                src={inlineUrl}
                alt={entry.fileName}
                referrerPolicy="no-referrer"
                onError={() => setPreviewError(true)}
                className="max-h-[55vh] max-w-full rounded-lg object-contain"
              />
            </div>
          ) : showText && !previewError ? (
            <pre className="rounded-[16px] bg-[#0B0B0C] border border-white/8 p-4 font-mono text-xs leading-relaxed text-[#F2F2F2] whitespace-pre-wrap break-words">
              {textContent ?? 'Loading preview…'}
            </pre>
          ) : (
            <div className="flex flex-col items-center justify-center rounded-[16px] bg-[#0B0B0C] border border-white/8 px-6 py-12 text-center">
              <FileText
                className="h-10 w-10 text-[#6E6E73]"
                aria-hidden="true"
              />
              <p className="mt-4 text-sm font-medium text-[#F2F2F2]">
                {previewError
                  ? STRINGS.fileUnavailable
                  : 'Ready to save to your device'}
              </p>
              <p className="mt-1 text-xs text-[#9A9A9E]">
                Read-only file stored with a non-overwriting name.
              </p>
            </div>
          )}
        </div>

        <div className="flex flex-wrap items-center justify-end gap-2 border-t border-white/10 px-6 py-4">
          <button
            type="button"
            onClick={onDismiss}
            className="min-h-[44px] rounded-[14px] px-4 py-2 text-sm font-medium text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors"
          >
            {STRINGS.close}
          </button>
          <a
            href={downloadUrl}
            download={entry.fileName}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-[14px] bg-[#E7E9EA] px-5 py-2 text-sm font-semibold text-black hover:bg-white active:scale-[0.98] transition duration-150 whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            <Download className="h-4 w-4" aria-hidden="true" />
            <span>{STRINGS.saveFile} to Downloads</span>
          </a>
        </div>
      </div>
    </div>
  );
}
