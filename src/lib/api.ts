// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import type {
  DownloadCategory,
  DownloadItem,
  ManagerSettings,
  ProbeResult,
  QueueSnapshot,
} from './types.ts';

export interface LicenseDocument {
  id: string;
  title: string;
  summary: string;
  text: string;
}

export async function fetchQueueSnapshot(): Promise<QueueSnapshot> {
  const res = await fetch('/api/downloads', { cache: 'no-store' });
  if (!res.ok) throw new Error('queue_unavailable');
  const data = (await res.json()) as Partial<QueueSnapshot>;
  return {
    items: Array.isArray(data.items) ? data.items : [],
    settings: data.settings ?? {
      maxConcurrent: 3,
      defaultSegments: 4,
      speedLimitKbps: 0,
    },
    globalSpeedBps:
      typeof data.globalSpeedBps === 'number' ? data.globalSpeedBps : 0,
  };
}

export async function probeLink(url: string): Promise<ProbeResult> {
  const res = await fetch('/api/probe', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ url }),
  });
  const data = (await res.json().catch(() => ({}))) as {
    probe?: ProbeResult;
    error?: string;
    statusCode?: number;
  };
  if (!res.ok || !data.probe) {
    const code = data.statusCode ? `HTTP ${data.statusCode}` : (data.error ?? 'probe_failed');
    throw new Error(code);
  }
  return data.probe;
}

export interface EnqueueRequest {
  url: string;
  category?: DownloadCategory;
  segments?: number;
  expectedSha256?: string;
  scheduledFor?: number | null;
  fileNameHint?: string;
}

export async function enqueueDownload(
  payload: EnqueueRequest,
): Promise<DownloadItem> {
  const res = await fetch('/api/downloads', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  const data = (await res.json().catch(() => ({}))) as {
    item?: DownloadItem;
    error?: string;
  };
  if (!res.ok || !data.item) {
    throw new Error(data.error ?? 'enqueue_failed');
  }
  return data.item;
}

export async function enqueueBatch(payload: {
  urls: string[];
  category?: DownloadCategory;
  segments?: number;
  scheduledFor?: number | null;
}): Promise<{ items: DownloadItem[]; rejected: number }> {
  const res = await fetch('/api/downloads/batch', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  const data = (await res.json().catch(() => ({}))) as {
    items?: DownloadItem[];
    rejected?: number;
    error?: string;
  };
  if (!res.ok || !Array.isArray(data.items)) {
    throw new Error(data.error ?? 'enqueue_failed');
  }
  return { items: data.items, rejected: data.rejected ?? 0 };
}

export async function pauseDownload(id: number): Promise<DownloadItem> {
  const res = await fetch(`/api/downloads/${id}/pause`, { method: 'POST' });
  const data = (await res.json().catch(() => ({}))) as { item?: DownloadItem };
  if (!res.ok || !data.item) throw new Error('pause_failed');
  return data.item;
}

export async function resumeDownload(id: number): Promise<DownloadItem> {
  const res = await fetch(`/api/downloads/${id}/resume`, { method: 'POST' });
  const data = (await res.json().catch(() => ({}))) as { item?: DownloadItem };
  if (!res.ok || !data.item) throw new Error('resume_failed');
  return data.item;
}

export async function cancelDownload(id: number): Promise<void> {
  const res = await fetch(`/api/downloads/${id}/cancel`, { method: 'POST' });
  if (!res.ok) throw new Error('cancel_failed');
}

export async function retryDownload(id: number): Promise<DownloadItem> {
  const res = await fetch(`/api/downloads/${id}/retry`, { method: 'POST' });
  const data = (await res.json().catch(() => ({}))) as { item?: DownloadItem };
  if (!res.ok || !data.item) throw new Error('retry_failed');
  return data.item;
}

export async function verifyChecksum(
  id: number,
  expectedSha256?: string,
): Promise<DownloadItem> {
  const res = await fetch(`/api/downloads/${id}/verify`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(
      expectedSha256 !== undefined ? { expectedSha256 } : {},
    ),
  });
  const data = (await res.json().catch(() => ({}))) as {
    item?: DownloadItem;
    error?: string;
  };
  if (!res.ok || !data.item) throw new Error(data.error ?? 'verify_failed');
  return data.item;
}

export async function pauseAllDownloads(): Promise<void> {
  const res = await fetch('/api/downloads/pause-all', { method: 'POST' });
  if (!res.ok) throw new Error('pause_failed');
}

export async function resumeAllDownloads(): Promise<void> {
  const res = await fetch('/api/downloads/resume-all', { method: 'POST' });
  if (!res.ok) throw new Error('resume_failed');
}

export async function clearCompletedDownloads(): Promise<void> {
  const res = await fetch('/api/downloads/completed', { method: 'DELETE' });
  if (!res.ok) throw new Error('clear_failed');
}

export async function updateSettings(
  patch: Partial<ManagerSettings>,
): Promise<ManagerSettings> {
  const res = await fetch('/api/settings', {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(patch),
  });
  const data = (await res.json().catch(() => ({}))) as {
    settings?: ManagerSettings;
  };
  if (!res.ok || !data.settings) throw new Error('settings_failed');
  return data.settings;
}

export function getFileUrl(id: number, forceDownload = false): string {
  return forceDownload
    ? `/api/downloads/${id}/file?download=1`
    : `/api/downloads/${id}/file`;
}

export async function fetchLicenses(): Promise<LicenseDocument[]> {
  const res = await fetch('/api/licenses');
  if (!res.ok) throw new Error('licenses_unavailable');
  const data = (await res.json()) as { licenses?: LicenseDocument[] };
  return Array.isArray(data.licenses) ? data.licenses : [];
}
