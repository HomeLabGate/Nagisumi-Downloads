// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import type { DownloadCategory, SegmentProgress } from './types.ts';

const DOCUMENT_EXTS = new Set([
  'pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'md', 'csv',
  'rtf', 'epub', 'odt', 'ods', 'json', 'xml', 'yaml', 'yml', 'html', 'htm',
]);
const ARCHIVE_EXTS = new Set([
  'zip', 'tar', 'gz', 'tgz', 'bz2', 'xz', '7z', 'rar', 'zst', 'lz4', 'iso',
]);
const MEDIA_EXTS = new Set([
  'mp4', 'mkv', 'webm', 'mov', 'avi', 'mp3', 'flac', 'wav', 'ogg', 'm4a',
  'opus', 'png', 'jpg', 'jpeg', 'webp', 'gif', 'avif', 'svg',
]);
const PROGRAM_EXTS = new Set([
  'apk', 'exe', 'msi', 'dmg', 'pkg', 'deb', 'rpm', 'appimage', 'bin', 'wasm',
  'jar', 'sh', 'bat', 'ps1',
]);

export const ALL_CATEGORIES: DownloadCategory[] = [
  'documents',
  'archives',
  'media',
  'programs',
  'other',
];

export function isValidCategory(value: unknown): value is DownloadCategory {
  return (
    typeof value === 'string' &&
    (ALL_CATEGORIES as string[]).includes(value)
  );
}

/** Infers download category from filename extension first, then MIME type. */
export function classifyCategory(
  fileName: string,
  mimeType = '',
): DownloadCategory {
  const dotIdx = fileName.lastIndexOf('.');
  const ext = dotIdx >= 0 ? fileName.slice(dotIdx + 1).toLowerCase() : '';
  if (DOCUMENT_EXTS.has(ext)) return 'documents';
  if (ARCHIVE_EXTS.has(ext)) return 'archives';
  if (MEDIA_EXTS.has(ext)) return 'media';
  if (PROGRAM_EXTS.has(ext)) return 'programs';

  const mime = mimeType.split(';')[0]?.trim().toLowerCase() ?? '';
  if (
    mime.startsWith('image/') ||
    mime.startsWith('video/') ||
    mime.startsWith('audio/')
  ) {
    return 'media';
  }
  if (
    mime === 'application/zip' ||
    mime === 'application/gzip' ||
    mime === 'application/x-tar' ||
    mime === 'application/x-7z-compressed' ||
    mime === 'application/x-rar-compressed' ||
    mime === 'application/x-xz'
  ) {
    return 'archives';
  }
  if (
    mime.startsWith('text/') ||
    mime === 'application/pdf' ||
    mime === 'application/json' ||
    mime === 'application/xml'
  ) {
    return 'documents';
  }
  if (
    mime === 'application/vnd.android.package-archive' ||
    mime === 'application/x-msdownload' ||
    mime === 'application/x-apple-diskimage' ||
    mime === 'application/wasm'
  ) {
    return 'programs';
  }

  return 'other';
}

/**
 * Splits a known byte length into N contiguous inclusive byte ranges [start, end].
 * Falls back to a single range when totalBytes is small or segments <= 1.
 */
export function buildSegmentPlan(
  totalBytes: number,
  requestedSegments: number,
  minChunkBytes = 64 * 1024,
): SegmentProgress[] {
  if (!Number.isFinite(totalBytes) || totalBytes <= 0) {
    return [];
  }
  const safeRequested = Math.max(1, Math.min(8, Math.floor(requestedSegments)));
  const maxUseful = Math.max(1, Math.floor(totalBytes / minChunkBytes));
  const count = Math.min(safeRequested, maxUseful);

  const baseSize = Math.floor(totalBytes / count);
  const segments: SegmentProgress[] = [];

  for (let i = 0; i < count; i += 1) {
    const start = i * baseSize;
    const end = i === count - 1 ? totalBytes - 1 : (i + 1) * baseSize - 1;
    segments.push({
      index: i,
      start,
      end,
      downloaded: 0,
      done: false,
    });
  }
  return segments;
}

/** Calculates estimated remaining seconds, or null when speed/size is unknown. */
export function calculateEtaSeconds(
  downloadedBytes: number,
  totalBytes: number,
  speedBps: number,
): number | null {
  if (totalBytes <= 0 || speedBps <= 0) return null;
  const remaining = Math.max(0, totalBytes - downloadedBytes);
  if (remaining === 0) return 0;
  return Math.ceil(remaining / speedBps);
}

/** Validates and normalizes an optional SHA-256 hex digest (64 hex chars). */
export function normalizeSha256(input: string | null | undefined): string | null {
  if (typeof input !== 'string') return null;
  const trimmed = input.trim().toLowerCase();
  if (!trimmed) return null;
  return /^[a-f0-9]{64}$/.test(trimmed) ? trimmed : null;
}

/** Safely extracts a leaf filename from an HTTP Content-Disposition header. */
export function extractDispositionFileName(header: string | null): string | null {
  if (!header) return null;
  // RFC 5987 filename*=UTF-8''...
  const starMatch = /filename\*\s*=\s*UTF-8''([^;\r\n]+)/i.exec(header);
  if (starMatch?.[1]) {
    try {
      const decoded = decodeURIComponent(starMatch[1].trim());
      return sanitizeLeafCandidate(decoded);
    } catch {
      // Fall through to plain filename=
    }
  }
  const plainMatch = /filename\s*=\s*(?:"([^"\r\n]+)"|([^;\r\n]+))/i.exec(header);
  const raw = plainMatch?.[1] ?? plainMatch?.[2];
  return raw ? sanitizeLeafCandidate(raw) : null;
}

function sanitizeLeafCandidate(raw: string): string | null {
  const leaf = raw.split(/[\\/]/).pop()?.trim() ?? '';
  const cleaned = leaf
    .replace(/[^A-Za-z0-9._-]+/g, '_')
    .replace(/^[._-]+|[._-]+$/g, '');
  return cleaned || null;
}

/** Parses newline-separated batch link input into unique trimmed lines. */
export function splitBatchInput(raw: string): string[] {
  return raw
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0);
}

/** Computes throttle sleep duration in ms for a chunk given a KB/s limit. */
export function computeThrottleDelayMs(
  chunkBytes: number,
  speedLimitKbps: number,
  activeTransfers: number,
): number {
  if (speedLimitKbps <= 0 || chunkBytes <= 0) return 0;
  const perTransferBps = (speedLimitKbps * 1024) / Math.max(1, activeTransfers);
  const delayMs = (chunkBytes / perTransferBps) * 1000;
  return Math.min(2000, Math.max(0, Math.round(delayMs)));
}
