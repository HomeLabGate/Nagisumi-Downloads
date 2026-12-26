// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import crypto from 'node:crypto';
import dns from 'node:dns/promises';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import express from 'express';
import type { Request, Response } from 'express';
import {
  buildSegmentPlan,
  calculateEtaSeconds,
  classifyCategory,
  computeThrottleDelayMs,
  extractDispositionFileName,
  isValidCategory,
  normalizeSha256,
} from './src/lib/downloadEngine.ts';
import { DownloadLink } from './src/lib/downloadLink.ts';
import {
  isRestrictedHostname,
  isRestrictedIpAddress,
} from './src/lib/networkGuard.ts';
import type {
  ChecksumStatus,
  DownloadCategory,
  DownloadItem,
  DownloadReason,
  DownloadStatus,
  ManagerSettings,
  ProbeResult,
  SegmentProgress,
} from './src/lib/types.ts';

const PORT = Number(process.env.PORT) || 3000;
const HOST = '127.0.0.1'; // Unauthenticated development preview; never expose to LAN/internet.
const MAX_REDIRECTS = 5;
const MAX_FILE_BYTES = 150 * 1024 * 1024; // 150 MB ceiling per transfer
const MAX_BATCH_SIZE = 25;
const CONNECT_TIMEOUT_MS = 20_000;
const SEGMENT_THRESHOLD_BYTES = 256 * 1024; // Only split into multiple ranges >= 256 KB
const STORAGE_DIR = path.resolve(os.tmpdir(), 'nagisumi-downloads');
const STATE_FILE = path.resolve(STORAGE_DIR, 'state.json');

fs.mkdirSync(STORAGE_DIR, { recursive: true });

interface StoredDownload {
  id: number;
  fileName: string;
  category: DownloadCategory;
  status: DownloadStatus;
  reason: DownloadReason;
  downloadedBytes: number;
  totalBytes: number;
  speedBps: number;
  etaSeconds: number | null;
  mimeType: string;
  resumable: boolean;
  segmentCount: number;
  requestedSegments: number;
  segments: SegmentProgress[];
  validator: string | null; // ETag or Last-Modified for safe If-Range resume
  sha256: string | null;
  expectedSha256: string | null;
  checksumStatus: ChecksumStatus;
  scheduledFor: number | null;
  createdAt: number;
  completedAt: number | null;
  statusCode?: number;
  internalUrl: string;
  diskPath: string;
  abortController?: AbortController;
  pauseRequested?: boolean;
  speedWindowStart?: number;
  speedWindowBytes?: number;
}

interface PersistedState {
  nextId: number;
  settings: ManagerSettings;
  items: Omit<
    StoredDownload,
    'abortController' | 'pauseRequested' | 'speedWindowStart' | 'speedWindowBytes'
  >[];
}

const downloads = new Map<number, StoredDownload>();
let nextId = 1;
const settings: ManagerSettings = {
  maxConcurrent: 3,
  defaultSegments: 4,
  speedLimitKbps: 0,
};

let persistTimer: ReturnType<typeof setTimeout> | null = null;

function schedulePersist(): void {
  if (persistTimer) return;
  persistTimer = setTimeout(() => {
    persistTimer = null;
    const payload: PersistedState = {
      nextId,
      settings,
      items: Array.from(downloads.values()).map((entry) => ({
        id: entry.id,
        fileName: entry.fileName,
        category: entry.category,
        status: entry.status,
        reason: entry.reason,
        downloadedBytes: entry.downloadedBytes,
        totalBytes: entry.totalBytes,
        speedBps: 0,
        etaSeconds: null,
        mimeType: entry.mimeType,
        resumable: entry.resumable,
        segmentCount: entry.segmentCount,
        requestedSegments: entry.requestedSegments,
        segments: entry.segments,
        validator: entry.validator,
        sha256: entry.sha256,
        expectedSha256: entry.expectedSha256,
        checksumStatus: entry.checksumStatus,
        scheduledFor: entry.scheduledFor,
        createdAt: entry.createdAt,
        completedAt: entry.completedAt,
        ...(entry.statusCode !== undefined
          ? { statusCode: entry.statusCode }
          : {}),
        internalUrl: entry.internalUrl,
        diskPath: entry.diskPath,
      })),
    };
    fs.promises
      .writeFile(STATE_FILE, JSON.stringify(payload, null, 2), { mode: 0o600 })
      .catch(() => {
        // Ephemeral storage write errors are non-fatal
      });
  }, 400);
}

function loadPersistedState(): void {
  try {
    if (!fs.existsSync(STATE_FILE)) return;
    const raw = fs.readFileSync(STATE_FILE, 'utf-8');
    const parsed = JSON.parse(raw) as Partial<PersistedState>;
    if (typeof parsed.nextId === 'number' && parsed.nextId > 0) {
      nextId = parsed.nextId;
    }
    if (parsed.settings) {
      settings.maxConcurrent = clampInt(parsed.settings.maxConcurrent, 1, 6, 3);
      settings.defaultSegments = clampInt(
        parsed.settings.defaultSegments,
        1,
        8,
        4,
      );
      settings.speedLimitKbps = clampInt(
        parsed.settings.speedLimitKbps,
        0,
        102400,
        0,
      );
    }
    if (Array.isArray(parsed.items)) {
      for (const item of parsed.items) {
        if (!item || typeof item.id !== 'number' || !item.fileName) continue;
        const confined = resolveConfinedPath(item.fileName);
        if (!confined) continue;
        const fileExists = fs.existsSync(confined);
        let restoredStatus = item.status;
        let restoredReason = item.reason;
        if (restoredStatus === 'successful' && !fileExists) {
          continue;
        }
        if (restoredStatus === 'running') {
          restoredStatus = item.resumable && fileExists ? 'paused' : 'queued';
          restoredReason =
            restoredStatus === 'paused' ? 'user_paused' : 'none';
        }
        downloads.set(item.id, {
          ...item,
          status: restoredStatus,
          reason: restoredReason,
          speedBps: 0,
          etaSeconds: null,
          diskPath: confined,
          segments: Array.isArray(item.segments) ? item.segments : [],
        });
      }
    }
  } catch {
    // Ignore corrupt state files
  }
}

function clampInt(
  value: unknown,
  min: number,
  max: number,
  fallback: number,
): number {
  const num = Number(value);
  if (!Number.isFinite(num)) return fallback;
  return Math.max(min, Math.min(max, Math.round(num)));
}

function toPublicItem(entry: StoredDownload): DownloadItem {
  return {
    id: entry.id,
    fileName: entry.fileName,
    category: entry.category,
    status: entry.status,
    reason: entry.reason,
    downloadedBytes: entry.downloadedBytes,
    totalBytes: entry.totalBytes,
    speedBps: entry.status === 'running' ? entry.speedBps : 0,
    etaSeconds: entry.status === 'running' ? entry.etaSeconds : null,
    mimeType: entry.mimeType,
    resumable: entry.resumable,
    segmentCount: entry.segmentCount,
    segments: entry.segments.map((s) => ({ ...s })),
    sha256: entry.sha256,
    expectedSha256: entry.expectedSha256,
    checksumStatus: entry.checksumStatus,
    scheduledFor: entry.scheduledFor,
    createdAt: entry.createdAt,
    completedAt: entry.completedAt,
    ...(entry.statusCode !== undefined ? { statusCode: entry.statusCode } : {}),
  };
}

function isCancellableStatus(status: DownloadStatus): boolean {
  return (
    status === 'queued' ||
    status === 'scheduled' ||
    status === 'running' ||
    status === 'paused'
  );
}

function resolveConfinedPath(fileName: string): string | null {
  const safeBase = path.basename(fileName);
  if (!safeBase || safeBase !== fileName) return null;
  const resolved = path.resolve(STORAGE_DIR, safeBase);
  if (!resolved.startsWith(STORAGE_DIR + path.sep)) return null;
  return resolved;
}

async function assertPublicHost(hostname: string): Promise<boolean> {
  if (isRestrictedHostname(hostname)) {
    return false;
  }
  try {
    const records = await dns.lookup(hostname, { all: true });
    if (records.length === 0) return false;
    return records.every((rec) => !isRestrictedIpAddress(rec.address));
  } catch {
    return false;
  }
}

function sanitizeMimeType(headerValue: string | null): string {
  if (!headerValue) return 'application/octet-stream';
  const base = headerValue.split(';')[0]?.trim().toLowerCase() ?? '';
  if (/^[a-z0-9!#$&^_.+-]+\/[a-z0-9!#$&^_.+-]+$/.test(base)) {
    return base;
  }
  return 'application/octet-stream';
}

async function safeUnlink(filePath: string): Promise<void> {
  try {
    await fs.promises.unlink(filePath);
  } catch {
    // Ignore missing files
  }
}

function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (ms <= 0) return Promise.resolve();
  return new Promise((resolve) => {
    if (signal?.aborted) {
      resolve();
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      resolve();
    };
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

async function fetchWithHttpsRedirectGuard(
  initialLink: DownloadLink,
  options: {
    method?: 'GET' | 'HEAD';
    extraHeaders?: Record<string, string>;
    signal: AbortSignal;
  },
): Promise<
  | { ok: true; response: globalThis.Response; finalLink: DownloadLink }
  | { ok: false; reason: DownloadReason; statusCode?: number }
> {
  let current = initialLink;

  for (let hop = 0; hop <= MAX_REDIRECTS; hop += 1) {
    const publicHost = await assertPublicHost(current.hostname);
    if (!publicHost) {
      return { ok: false, reason: 'blocked_host' };
    }

    const timeoutController = new AbortController();
    const timer = setTimeout(() => timeoutController.abort(), CONNECT_TIMEOUT_MS);
    const combinedSignal = AbortSignal.any([
      options.signal,
      timeoutController.signal,
    ]);

    let response: globalThis.Response;
    try {
      // Never send cookies, Referer, or account credentials.
      response = await fetch(current.url, {
        method: options.method ?? 'GET',
        redirect: 'manual',
        signal: combinedSignal,
        headers: {
          'User-Agent': 'Nagisumi-Downloads/0.2.0',
          Accept: '*/*',
          ...(options.extraHeaders ?? {}),
        },
      });
    } catch {
      clearTimeout(timer);
      return { ok: false, reason: 'unknown' };
    } finally {
      clearTimeout(timer);
    }

    if (
      response.status >= 300 &&
      response.status < 400 &&
      response.headers.has('location')
    ) {
      const location = response.headers.get('location') ?? '';
      try {
        await response.body?.cancel();
      } catch {
        // Ignore
      }
      if (hop === MAX_REDIRECTS) {
        return { ok: false, reason: 'too_many_redirects' };
      }
      let resolvedHref: string;
      try {
        resolvedHref = new URL(location, current.url).href;
      } catch {
        return { ok: false, reason: 'unknown' };
      }
      if (/^http:\/\//i.test(resolvedHref)) {
        return { ok: false, reason: 'https_downgrade' };
      }
      const nextLink = DownloadLink.parse(resolvedHref);
      if (!nextLink) {
        return { ok: false, reason: 'https_downgrade' };
      }
      current = nextLink;
      continue;
    }

    if (!response.ok) {
      try {
        await response.body?.cancel();
      } catch {
        // Ignore
      }
      return { ok: false, reason: 'http_error', statusCode: response.status };
    }

    return { ok: true, response, finalLink: current };
  }

  return { ok: false, reason: 'too_many_redirects' };
}

async function computeFileSha256(filePath: string): Promise<string> {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('end', () => resolve(hash.digest('hex')));
    stream.on('error', reject);
  });
}

function updateThroughput(entry: StoredDownload, chunkBytes: number): void {
  const now = Date.now();
  if (!entry.speedWindowStart) {
    entry.speedWindowStart = now;
    entry.speedWindowBytes = chunkBytes;
    return;
  }
  entry.speedWindowBytes = (entry.speedWindowBytes ?? 0) + chunkBytes;
  const elapsedMs = now - entry.speedWindowStart;
  if (elapsedMs >= 350) {
    const instant = (entry.speedWindowBytes / elapsedMs) * 1000;
    entry.speedBps =
      entry.speedBps > 0 ? Math.round(entry.speedBps * 0.4 + instant * 0.6) : Math.round(instant);
    entry.etaSeconds = calculateEtaSeconds(
      entry.downloadedBytes,
      entry.totalBytes,
      entry.speedBps,
    );
    entry.speedWindowStart = now;
    entry.speedWindowBytes = 0;
  }
}

function countRunningTransfers(): number {
  let count = 0;
  for (const item of downloads.values()) {
    if (item.status === 'running') count += 1;
  }
  return count;
}

function pumpQueue(): void {
  const now = Date.now();
  let running = 0;
  for (const item of downloads.values()) {
    if (item.status === 'running') {
      running += 1;
    } else if (
      item.status === 'scheduled' &&
      item.scheduledFor !== null &&
      item.scheduledFor <= now
    ) {
      item.status = 'queued';
      item.reason = 'none';
      item.scheduledFor = null;
      schedulePersist();
    }
  }

  if (running >= settings.maxConcurrent) return;

  const queued = Array.from(downloads.values())
    .filter((item) => item.status === 'queued')
    .sort((a, b) => a.createdAt - b.createdAt);

  for (const entry of queued) {
    if (running >= settings.maxConcurrent) break;
    const link = DownloadLink.parse(entry.internalUrl);
    if (!link) {
      entry.status = 'failed';
      entry.reason = 'unknown';
      schedulePersist();
      continue;
    }
    running += 1;
    startTransfer(entry, link);
  }
}

async function finalizeSuccess(entry: StoredDownload): Promise<void> {
  if (entry.totalBytes <= 0) {
    entry.totalBytes = entry.downloadedBytes;
  }
  entry.speedBps = 0;
  entry.etaSeconds = 0;
  entry.status = 'successful';
  entry.reason = 'none';
  entry.completedAt = Date.now();
  entry.abortController = undefined;

  if (entry.expectedSha256) {
    try {
      const digest = await computeFileSha256(entry.diskPath);
      entry.sha256 = digest;
      entry.checksumStatus =
        digest === entry.expectedSha256 ? 'verified' : 'mismatch';
    } catch {
      entry.checksumStatus = 'none';
    }
  }
  schedulePersist();
  pumpQueue();
}

function startTransfer(entry: StoredDownload, initialLink: DownloadLink): void {
  const controller = new AbortController();
  entry.abortController = controller;
  entry.pauseRequested = false;
  entry.status = 'running';
  entry.reason = 'none';
  entry.speedBps = 0;
  entry.speedWindowStart = Date.now();
  entry.speedWindowBytes = 0;
  schedulePersist();

  void (async () => {
    try {
      // Step 1: Probe metadata via HEAD if we don't yet know range support or size
      let targetLink = initialLink;
      if (entry.totalBytes <= 0 || !entry.resumable) {
        const headResult = await fetchWithHttpsRedirectGuard(initialLink, {
          method: 'HEAD',
          signal: controller.signal,
        });

        if (!downloads.has(entry.id) || controller.signal.aborted) {
          handleAbortExit(entry);
          return;
        }

        if (headResult.ok) {
          targetLink = headResult.finalLink;
          const headers = headResult.response.headers;
          entry.mimeType = sanitizeMimeType(headers.get('content-type'));
          const len = Number(headers.get('content-length') ?? '-1');
          if (Number.isFinite(len) && len >= 0) {
            if (len > MAX_FILE_BYTES) {
              markFailed(entry, 'insufficient_space');
              return;
            }
            entry.totalBytes = len;
          }
          const acceptRanges = (headers.get('accept-ranges') ?? '').toLowerCase();
          entry.resumable = acceptRanges.includes('bytes') && entry.totalBytes > 0;
          entry.validator = headers.get('etag') ?? headers.get('last-modified');
          if (entry.category === 'other') {
            entry.category = classifyCategory(entry.fileName, entry.mimeType);
          }
        } else if (
          headResult.reason === 'blocked_host' ||
          headResult.reason === 'https_downgrade' ||
          headResult.reason === 'too_many_redirects'
        ) {
          markFailed(entry, headResult.reason, headResult.statusCode);
          return;
        }
      }

      // Step 2: Decide multi-segment vs single-stream
      const useMultiSegment =
        entry.resumable &&
        entry.totalBytes >= SEGMENT_THRESHOLD_BYTES &&
        entry.requestedSegments > 1;

      if (useMultiSegment) {
        await runSegmentedTransfer(entry, targetLink, controller.signal);
      } else {
        await runSingleStreamTransfer(entry, targetLink, controller.signal);
      }
    } catch {
      if (entry.pauseRequested) {
        handleAbortExit(entry);
        return;
      }
      if (downloads.has(entry.id) && !controller.signal.aborted) {
        markFailed(entry, 'unknown');
      }
    }
  })();
}

function handleAbortExit(entry: StoredDownload): void {
  entry.abortController = undefined;
  entry.speedBps = 0;
  entry.etaSeconds = null;
  if (!downloads.has(entry.id)) {
    void safeUnlink(entry.diskPath);
  } else if (entry.pauseRequested) {
    entry.status = 'paused';
    entry.reason = 'user_paused';
    schedulePersist();
  }
  pumpQueue();
}

function markFailed(
  entry: StoredDownload,
  reason: DownloadReason,
  statusCode?: number,
): void {
  entry.status = 'failed';
  entry.reason = reason;
  entry.statusCode = statusCode;
  entry.speedBps = 0;
  entry.etaSeconds = null;
  entry.abortController = undefined;
  void safeUnlink(entry.diskPath);
  schedulePersist();
  pumpQueue();
}

async function runSegmentedTransfer(
  entry: StoredDownload,
  targetLink: DownloadLink,
  signal: AbortSignal,
): Promise<void> {
  const fileExists = fs.existsSync(entry.diskPath);
  if (entry.segments.length === 0 || !fileExists) {
    entry.segments = buildSegmentPlan(entry.totalBytes, entry.requestedSegments);
    entry.segmentCount = entry.segments.length;
    entry.downloadedBytes = 0;
  } else {
    entry.segmentCount = entry.segments.length;
    entry.downloadedBytes = entry.segments.reduce(
      (sum, seg) => sum + seg.downloaded,
      0,
    );
  }

  const flags = fileExists && entry.downloadedBytes > 0 ? 'r+' : 'w+';
  const fileHandle = await fs.promises.open(entry.diskPath, flags);

  try {
    if (flags === 'w+') {
      await fileHandle.truncate(entry.totalBytes);
    }

    const activeSegments = entry.segments.filter((seg) => !seg.done);
    let fallbackNeeded = false;
    let firstFailure: { reason: DownloadReason; statusCode?: number } | null = null;

    await Promise.all(
      activeSegments.map(async (seg) => {
        if (signal.aborted || fallbackNeeded || firstFailure) return;
        const rangeStart = seg.start + seg.downloaded;
        if (rangeStart > seg.end) {
          seg.done = true;
          return;
        }
        const headers: Record<string, string> = {
          Range: `bytes=${rangeStart}-${seg.end}`,
        };
        if (entry.validator) {
          headers['If-Range'] = entry.validator;
        }

        const res = await fetchWithHttpsRedirectGuard(targetLink, {
          method: 'GET',
          extraHeaders: headers,
          signal,
        });

        if (signal.aborted || !downloads.has(entry.id)) return;
        if (!res.ok) {
          firstFailure = { reason: res.reason, statusCode: res.statusCode };
          return;
        }

        // If server ignored Range (200 instead of 206), fall back cleanly to single stream
        if (res.response.status !== 206) {
          try {
            await res.response.body?.cancel();
          } catch {
            // Ignore
          }
          fallbackNeeded = true;
          return;
        }

        const body = res.response.body;
        if (!body) {
          seg.done = true;
          return;
        }

        const reader = body.getReader();
        try {
          while (true) {
            if (signal.aborted || !downloads.has(entry.id) || fallbackNeeded) {
              await reader.cancel();
              return;
            }
            const { done, value } = await reader.read();
            if (done) break;
            if (value && value.byteLength > 0) {
              const remainingInSegment = seg.end - (seg.start + seg.downloaded) + 1;
              const bytesToWrite = Math.min(value.byteLength, remainingInSegment);
              if (bytesToWrite > 0) {
                const writeOffset = seg.start + seg.downloaded;
                await fileHandle.write(value, 0, bytesToWrite, writeOffset);
                seg.downloaded += bytesToWrite;
                entry.downloadedBytes += bytesToWrite;
                updateThroughput(entry, bytesToWrite);

                if (settings.speedLimitKbps > 0) {
                  const delayMs = computeThrottleDelayMs(
                    bytesToWrite,
                    settings.speedLimitKbps,
                    countRunningTransfers() * Math.max(1, activeSegments.length),
                  );
                  if (delayMs > 0) await sleep(delayMs, signal);
                }
              }
            }
          }
          seg.done = seg.start + seg.downloaded > seg.end;
        } finally {
          reader.releaseLock();
        }
      }),
    );

    await fileHandle.close();

    if (signal.aborted || !downloads.has(entry.id) || entry.pauseRequested) {
      handleAbortExit(entry);
      return;
    }

    if (fallbackNeeded) {
      entry.segments = [];
      entry.segmentCount = 1;
      entry.resumable = false;
      entry.downloadedBytes = 0;
      await safeUnlink(entry.diskPath);
      await runSingleStreamTransfer(entry, targetLink, signal);
      return;
    }

    if (firstFailure) {
      const fail = firstFailure as { reason: DownloadReason; statusCode?: number };
      markFailed(entry, fail.reason, fail.statusCode);
      return;
    }

    await finalizeSuccess(entry);
  } catch (err) {
    try {
      await fileHandle.close();
    } catch {
      // Ignore close error
    }
    throw err;
  }
}

async function runSingleStreamTransfer(
  entry: StoredDownload,
  targetLink: DownloadLink,
  signal: AbortSignal,
): Promise<void> {
  entry.segmentCount = 1;
  const fileExists = fs.existsSync(entry.diskPath);
  const canResumeFromDisk =
    entry.resumable && fileExists && entry.downloadedBytes > 0;

  const extraHeaders: Record<string, string> = {};
  if (canResumeFromDisk) {
    extraHeaders.Range = `bytes=${entry.downloadedBytes}-`;
    if (entry.validator) {
      extraHeaders['If-Range'] = entry.validator;
    }
  }

  const result = await fetchWithHttpsRedirectGuard(targetLink, {
    method: 'GET',
    extraHeaders,
    signal,
  });

  if (!downloads.has(entry.id) || signal.aborted || entry.pauseRequested) {
    handleAbortExit(entry);
    return;
  }

  if (!result.ok) {
    markFailed(entry, result.reason, result.statusCode);
    return;
  }

  const { response } = result;
  entry.mimeType = sanitizeMimeType(response.headers.get('content-type'));
  if (entry.category === 'other') {
    entry.category = classifyCategory(entry.fileName, entry.mimeType);
  }
  const acceptRanges = (response.headers.get('accept-ranges') ?? '').toLowerCase();
  const isPartial = response.status === 206;
  if (acceptRanges.includes('bytes') || isPartial) {
    entry.resumable = true;
  }
  entry.validator =
    response.headers.get('etag') ??
    response.headers.get('last-modified') ??
    entry.validator;

  const contentLength = Number(response.headers.get('content-length') ?? '-1');
  if (isPartial && canResumeFromDisk) {
    if (Number.isFinite(contentLength) && contentLength >= 0) {
      entry.totalBytes = entry.downloadedBytes + contentLength;
    }
  } else {
    entry.downloadedBytes = 0;
    if (Number.isFinite(contentLength) && contentLength >= 0) {
      if (contentLength > MAX_FILE_BYTES) {
        try {
          await response.body?.cancel();
        } catch {
          // Ignore
        }
        markFailed(entry, 'insufficient_space');
        return;
      }
      entry.totalBytes = contentLength;
    }
  }

  if (entry.totalBytes > 0) {
    entry.segments = [
      {
        index: 0,
        start: 0,
        end: entry.totalBytes - 1,
        downloaded: entry.downloadedBytes,
        done: false,
      },
    ];
  } else {
    entry.segments = [];
  }

  if (!response.body) {
    await fs.promises.writeFile(entry.diskPath, Buffer.alloc(0));
    entry.downloadedBytes = 0;
    entry.totalBytes = 0;
    await finalizeSuccess(entry);
    return;
  }

  const writeStream = fs.createWriteStream(entry.diskPath, {
    flags: isPartial && canResumeFromDisk ? 'a' : 'w',
  });
  const reader = response.body.getReader();

  try {
    while (true) {
      if (signal.aborted || !downloads.has(entry.id) || entry.pauseRequested) {
        await reader.cancel();
        writeStream.destroy();
        handleAbortExit(entry);
        return;
      }

      const { done, value } = await reader.read();
      if (done) break;
      if (value && value.byteLength > 0) {
        entry.downloadedBytes += value.byteLength;
        if (entry.segments[0]) {
          entry.segments[0].downloaded = entry.downloadedBytes;
        }
        if (entry.downloadedBytes > MAX_FILE_BYTES) {
          await reader.cancel();
          writeStream.destroy();
          markFailed(entry, 'insufficient_space');
          return;
        }
        if (!writeStream.write(value)) {
          await new Promise<void>((resolve, reject) => {
            writeStream.once('drain', resolve);
            writeStream.once('error', reject);
          });
        }
        updateThroughput(entry, value.byteLength);

        if (settings.speedLimitKbps > 0) {
          const delayMs = computeThrottleDelayMs(
            value.byteLength,
            settings.speedLimitKbps,
            countRunningTransfers(),
          );
          if (delayMs > 0) await sleep(delayMs, signal);
        }
      }
    }

    await new Promise<void>((resolve, reject) => {
      writeStream.end(() => resolve());
      writeStream.once('error', reject);
    });

    if (signal.aborted || !downloads.has(entry.id) || entry.pauseRequested) {
      handleAbortExit(entry);
      return;
    }

    if (entry.segments[0]) {
      entry.segments[0].done = true;
    }
    await finalizeSuccess(entry);
  } catch (err) {
    writeStream.destroy();
    if (entry.pauseRequested || signal.aborted) {
      handleAbortExit(entry);
      return;
    }
    throw err;
  } finally {
    reader.releaseLock();
  }
}

interface EnqueueOptions {
  category?: DownloadCategory;
  segments?: number;
  expectedSha256?: string | null;
  scheduledFor?: number | null;
  customFileNameHint?: string | null;
}

function enqueueLink(
  link: DownloadLink,
  options: EnqueueOptions = {},
): StoredDownload | null {
  const suffix = crypto.randomUUID().replace(/-/g, '').slice(0, 12);
  let fileName = link.fileName(suffix);
  if (options.customFileNameHint) {
    const cleanHint = options.customFileNameHint
      .replace(/[^A-Za-z0-9._-]+/g, '_')
      .replace(/^[._-]+|[._-]+$/g, '');
    if (cleanHint) {
      const dot = cleanHint.lastIndexOf('.');
      const ext = dot > 0 ? cleanHint.slice(dot + 1) : '';
      const validExt = /^[A-Za-z0-9]{1,12}$/.test(ext) ? ext : null;
      const stem = (validExt ? cleanHint.slice(0, dot) : cleanHint)
        .slice(0, 72)
        .replace(/[._-]+$/g, '');
      if (stem) {
        fileName = validExt
          ? `${stem}-${suffix}.${validExt}`
          : `${stem}-${suffix}`;
      }
    }
  }

  const diskPath = resolveConfinedPath(fileName);
  if (!diskPath) return null;

  const requestedSegments = clampInt(
    options.segments ?? settings.defaultSegments,
    1,
    8,
    settings.defaultSegments,
  );
  const category = options.category ?? classifyCategory(fileName);
  const scheduledFor =
    typeof options.scheduledFor === 'number' &&
    Number.isFinite(options.scheduledFor) &&
    options.scheduledFor > Date.now() + 2000
      ? options.scheduledFor
      : null;

  const entry: StoredDownload = {
    id: nextId++,
    fileName,
    category,
    status: scheduledFor ? 'scheduled' : 'queued',
    reason: scheduledFor ? 'scheduled_wait' : 'none',
    downloadedBytes: 0,
    totalBytes: -1,
    speedBps: 0,
    etaSeconds: null,
    mimeType: 'application/octet-stream',
    resumable: false,
    segmentCount: 1,
    requestedSegments,
    segments: [],
    validator: null,
    sha256: null,
    expectedSha256: normalizeSha256(options.expectedSha256),
    checksumStatus: 'none',
    scheduledFor,
    createdAt: Date.now(),
    completedAt: null,
    internalUrl: link.url,
    diskPath,
  };

  downloads.set(entry.id, entry);
  schedulePersist();
  pumpQueue();
  return entry;
}

function parseNumericId(raw: string | string[] | undefined): number | null {
  if (typeof raw !== 'string' || !/^\d+$/.test(raw)) return null;
  const parsed = Number(raw);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null;
}

const LICENSE_FILES = [
  {
    id: 'license',
    title: 'GNU General Public License v3.0',
    summary: 'Nagisumi Downloads source license (GPL-3.0-or-later)',
    file: 'LICENSE',
  },
  {
    id: 'notice',
    title: 'NOTICE',
    summary: 'Attribution, origin, and included work notices',
    file: 'NOTICE',
  },
  {
    id: 'third-party',
    title: 'Third-party notices',
    summary: 'Libraries and build tools',
    file: 'THIRD_PARTY_NOTICES.md',
  },
] as const;

async function createApp() {
  loadPersistedState();
  pumpQueue();
  setInterval(pumpQueue, 1000).unref();

  const app = express();
  app.use(express.json({ limit: '64kb' }));

  app.get('/api/downloads', (_req: Request, res: Response) => {
    const items = Array.from(downloads.values())
      .sort((a, b) => b.id - a.id)
      .map(toPublicItem);
    const globalSpeedBps = items.reduce(
      (sum, item) => sum + (item.status === 'running' ? item.speedBps : 0),
      0,
    );
    res.json({ items, settings, globalSpeedBps });
  });

  app.post('/api/probe', async (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const link = DownloadLink.parse(rawUrl);
    if (!link) {
      res.status(400).json({ error: 'invalid_link' });
      return;
    }

    const controller = new AbortController();
    const result = await fetchWithHttpsRedirectGuard(link, {
      method: 'HEAD',
      signal: controller.signal,
    });

    if (!result.ok) {
      res.status(422).json({
        error: result.reason,
        statusCode: result.statusCode,
      });
      return;
    }

    const headers = result.response.headers;
    const mimeType = sanitizeMimeType(headers.get('content-type'));
    const rawLen = Number(headers.get('content-length') ?? '-1');
    const totalBytes = Number.isFinite(rawLen) && rawLen >= 0 ? rawLen : -1;
    const acceptRanges = (headers.get('accept-ranges') ?? '')
      .toLowerCase()
      .includes('bytes');
    const dispositionName = extractDispositionFileName(
      headers.get('content-disposition'),
    );
    const fallbackName = link.fileName('preview').replace(/-preview(?=\.|$)/, '');
    const suggestedName = dispositionName ?? fallbackName;
    const category = classifyCategory(suggestedName, mimeType);

    const payload: ProbeResult = {
      suggestedName,
      totalBytes,
      mimeType,
      acceptRanges,
      category,
    };
    res.json({ probe: payload });
  });

  app.post('/api/downloads', (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const link = DownloadLink.parse(rawUrl);
    if (!link) {
      res.status(400).json({ error: 'invalid_link' });
      return;
    }

    const rawExpected =
      typeof req.body?.expectedSha256 === 'string'
        ? req.body.expectedSha256.trim()
        : '';
    if (rawExpected && !normalizeSha256(rawExpected)) {
      res.status(400).json({ error: 'invalid_checksum' });
      return;
    }

    const entry = enqueueLink(link, {
      category: isValidCategory(req.body?.category)
        ? req.body.category
        : undefined,
      segments:
        req.body?.segments !== undefined
          ? clampInt(req.body.segments, 1, 8, settings.defaultSegments)
          : undefined,
      expectedSha256: rawExpected || null,
      scheduledFor:
        typeof req.body?.scheduledFor === 'number'
          ? req.body.scheduledFor
          : null,
      customFileNameHint:
        typeof req.body?.fileNameHint === 'string'
          ? req.body.fileNameHint
          : null,
    });

    if (!entry) {
      res.status(500).json({ error: 'enqueue_failed' });
      return;
    }

    res.status(201).json({ item: toPublicItem(entry) });
  });

  app.post('/api/downloads/batch', (req: Request, res: Response) => {
    const rawUrls = Array.isArray(req.body?.urls) ? req.body.urls : [];
    if (rawUrls.length === 0 || rawUrls.length > MAX_BATCH_SIZE) {
      res.status(400).json({ error: 'invalid_batch' });
      return;
    }

    const category = isValidCategory(req.body?.category)
      ? req.body.category
      : undefined;
    const segments =
      req.body?.segments !== undefined
        ? clampInt(req.body.segments, 1, 8, settings.defaultSegments)
        : undefined;
    const scheduledFor =
      typeof req.body?.scheduledFor === 'number' ? req.body.scheduledFor : null;

    const added: DownloadItem[] = [];
    let rejected = 0;

    for (const candidate of rawUrls) {
      const link = typeof candidate === 'string' ? DownloadLink.parse(candidate) : null;
      if (!link) {
        rejected += 1;
        continue;
      }
      const entry = enqueueLink(link, { category, segments, scheduledFor });
      if (entry) {
        added.push(toPublicItem(entry));
      } else {
        rejected += 1;
      }
    }

    if (added.length === 0) {
      res.status(400).json({ error: 'invalid_link', rejected });
      return;
    }

    res.status(201).json({ items: added, rejected });
  });

  app.post('/api/downloads/pause-all', (_req: Request, res: Response) => {
    let pausedCount = 0;
    for (const entry of downloads.values()) {
      if (entry.status === 'running') {
        entry.pauseRequested = true;
        entry.abortController?.abort();
        entry.status = 'paused';
        entry.reason = 'user_paused';
        entry.speedBps = 0;
        entry.etaSeconds = null;
        pausedCount += 1;
      } else if (entry.status === 'queued' || entry.status === 'scheduled') {
        entry.status = 'paused';
        entry.reason = 'user_paused';
        pausedCount += 1;
      }
    }
    schedulePersist();
    res.json({ pausedCount });
  });

  app.post('/api/downloads/resume-all', (_req: Request, res: Response) => {
    let resumedCount = 0;
    for (const entry of downloads.values()) {
      if (entry.status === 'paused') {
        entry.status = 'queued';
        entry.reason = 'none';
        entry.scheduledFor = null;
        resumedCount += 1;
      }
    }
    schedulePersist();
    pumpQueue();
    res.json({ resumedCount });
  });

  app.delete('/api/downloads/completed', async (_req: Request, res: Response) => {
    let removed = 0;
    for (const [id, entry] of downloads.entries()) {
      if (entry.status === 'successful') {
        downloads.delete(id);
        await safeUnlink(entry.diskPath);
        removed += 1;
      }
    }
    schedulePersist();
    res.json({ removed });
  });

  app.post('/api/downloads/:id/pause', (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(400).json({ error: 'pause_failed' });
      return;
    }
    const entry = downloads.get(id);
    if (
      !entry ||
      (entry.status !== 'running' &&
        entry.status !== 'queued' &&
        entry.status !== 'scheduled')
    ) {
      res.status(409).json({ error: 'pause_failed' });
      return;
    }

    if (entry.status === 'running') {
      entry.pauseRequested = true;
      entry.abortController?.abort();
    }
    entry.status = 'paused';
    entry.reason = 'user_paused';
    entry.speedBps = 0;
    entry.etaSeconds = null;
    schedulePersist();
    pumpQueue();
    res.json({ item: toPublicItem(entry) });
  });

  app.post('/api/downloads/:id/resume', (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(400).json({ error: 'resume_failed' });
      return;
    }
    const entry = downloads.get(id);
    if (!entry || (entry.status !== 'paused' && entry.status !== 'scheduled')) {
      res.status(409).json({ error: 'resume_failed' });
      return;
    }

    entry.status = 'queued';
    entry.reason = 'none';
    entry.scheduledFor = null;
    schedulePersist();
    pumpQueue();
    res.json({ item: toPublicItem(entry) });
  });

  app.post('/api/downloads/:id/cancel', async (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(400).json({ error: 'cancel_failed' });
      return;
    }

    const entry = downloads.get(id);
    if (!entry || !isCancellableStatus(entry.status)) {
      res.status(409).json({ error: 'cancel_failed' });
      return;
    }

    downloads.delete(id);
    entry.abortController?.abort();
    await safeUnlink(entry.diskPath);
    schedulePersist();
    pumpQueue();
    res.json({ ok: true });
  });

  app.post('/api/downloads/:id/retry', async (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(400).json({ error: 'retry_failed' });
      return;
    }

    const existing = downloads.get(id);
    if (!existing || existing.status !== 'failed') {
      res.status(409).json({ error: 'retry_failed' });
      return;
    }

    const link = DownloadLink.parse(existing.internalUrl);
    if (!link) {
      res.status(400).json({ error: 'retry_failed' });
      return;
    }

    const replacement = enqueueLink(link, {
      category: existing.category,
      segments: existing.requestedSegments,
      expectedSha256: existing.expectedSha256,
    });
    if (!replacement) {
      res.status(500).json({ error: 'retry_failed' });
      return;
    }

    // Failed entry only. Successful files stay intact.
    downloads.delete(id);
    await safeUnlink(existing.diskPath);
    schedulePersist();
    res.status(201).json({ item: toPublicItem(replacement) });
  });

  app.post('/api/downloads/:id/verify', async (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(400).json({ error: 'verify_failed' });
      return;
    }

    const entry = downloads.get(id);
    if (!entry || entry.status !== 'successful') {
      res.status(409).json({ error: 'verify_failed' });
      return;
    }

    const rawExpected =
      typeof req.body?.expectedSha256 === 'string'
        ? req.body.expectedSha256.trim()
        : undefined;
    if (rawExpected !== undefined && rawExpected.length > 0) {
      const normalized = normalizeSha256(rawExpected);
      if (!normalized) {
        res.status(400).json({ error: 'invalid_checksum' });
        return;
      }
      entry.expectedSha256 = normalized;
    } else if (rawExpected === '') {
      entry.expectedSha256 = null;
    }

    const confined = resolveConfinedPath(entry.fileName);
    if (!confined || confined !== entry.diskPath) {
      res.status(404).json({ error: 'file_unavailable' });
      return;
    }

    try {
      const digest = await computeFileSha256(confined);
      entry.sha256 = digest;
      entry.checksumStatus = entry.expectedSha256
        ? digest === entry.expectedSha256
          ? 'verified'
          : 'mismatch'
        : 'computed';
      schedulePersist();
      res.json({ item: toPublicItem(entry) });
    } catch {
      res.status(500).json({ error: 'verify_failed' });
    }
  });

  app.patch('/api/settings', (req: Request, res: Response) => {
    if (req.body?.maxConcurrent !== undefined) {
      settings.maxConcurrent = clampInt(
        req.body.maxConcurrent,
        1,
        6,
        settings.maxConcurrent,
      );
    }
    if (req.body?.defaultSegments !== undefined) {
      settings.defaultSegments = clampInt(
        req.body.defaultSegments,
        1,
        8,
        settings.defaultSegments,
      );
    }
    if (req.body?.speedLimitKbps !== undefined) {
      settings.speedLimitKbps = clampInt(
        req.body.speedLimitKbps,
        0,
        102400,
        settings.speedLimitKbps,
      );
    }
    schedulePersist();
    pumpQueue();
    res.json({ settings });
  });

  app.get('/api/downloads/:id/file', async (req: Request, res: Response) => {
    const id = parseNumericId(req.params.id);
    if (id === null) {
      res.status(404).json({ error: 'file_unavailable' });
      return;
    }

    const entry = downloads.get(id);
    if (!entry || entry.status !== 'successful') {
      res.status(404).json({ error: 'file_unavailable' });
      return;
    }

    const confined = resolveConfinedPath(entry.fileName);
    if (!confined || confined !== entry.diskPath) {
      res.status(404).json({ error: 'file_unavailable' });
      return;
    }

    try {
      await fs.promises.access(confined, fs.constants.R_OK);
    } catch {
      res.status(404).json({ error: 'file_unavailable' });
      return;
    }

    const forceDownload = req.query.download === '1';
    const disposition = forceDownload ? 'attachment' : 'inline';
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('Content-Security-Policy', "default-src 'none'; sandbox");
    res.setHeader('Content-Type', entry.mimeType);
    res.setHeader(
      'Content-Disposition',
      `${disposition}; filename="${entry.fileName}"`,
    );

    const stream = fs.createReadStream(confined);
    stream.on('error', () => {
      if (!res.headersSent) {
        res.status(404).json({ error: 'file_unavailable' });
      }
    });
    stream.pipe(res);
  });

  app.get('/api/licenses', async (_req: Request, res: Response) => {
    const rootDir = process.cwd();
    const texts = await Promise.all(
      LICENSE_FILES.map(async (item) => {
        const fullPath = path.resolve(rootDir, item.file);
        let text = '';
        try {
          text = await fs.promises.readFile(fullPath, 'utf-8');
        } catch {
          text = 'Notice file not available.';
        }
        return {
          id: item.id,
          title: item.title,
          summary: item.summary,
          text,
        };
      }),
    );
    res.json({ licenses: texts });
  });

  if (process.env.NODE_ENV !== 'production') {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distDir));
    app.use((_req: Request, res: Response) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, HOST, () => {
    console.log(`Nagisumi Downloads listening on http://${HOST}:${PORT}`);
  });
}

void createApp();
