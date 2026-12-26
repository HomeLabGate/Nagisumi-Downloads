// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

export type DownloadStatus =
  | 'queued'
  | 'scheduled'
  | 'running'
  | 'paused'
  | 'successful'
  | 'failed';

export type DownloadReason =
  | 'none'
  | 'insufficient_space'
  | 'file_already_exists'
  | 'too_many_redirects'
  | 'https_downgrade'
  | 'blocked_host'
  | 'http_error'
  | 'waiting_for_network'
  | 'waiting_for_wifi'
  | 'user_paused'
  | 'scheduled_wait'
  | 'unknown';

export type DownloadCategory =
  | 'documents'
  | 'archives'
  | 'media'
  | 'programs'
  | 'other';

export type ChecksumStatus = 'none' | 'computed' | 'verified' | 'mismatch';

export interface SegmentProgress {
  index: number;
  start: number;
  end: number;
  downloaded: number;
  done: boolean;
}

export interface DownloadItem {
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
  segments: SegmentProgress[];
  sha256: string | null;
  expectedSha256: string | null;
  checksumStatus: ChecksumStatus;
  scheduledFor: number | null;
  createdAt: number;
  completedAt: number | null;
  statusCode?: number;
}

export interface ManagerSettings {
  maxConcurrent: number;
  defaultSegments: number;
  speedLimitKbps: number; // 0 = unlimited
}

export interface ProbeResult {
  suggestedName: string;
  totalBytes: number;
  mimeType: string;
  acceptRanges: boolean;
  category: DownloadCategory;
}

export interface QueueSnapshot {
  items: DownloadItem[];
  settings: ManagerSettings;
  globalSpeedBps: number;
}

export function isItemActive(item: DownloadItem): boolean {
  return (
    item.status === 'queued' ||
    item.status === 'running' ||
    item.status === 'scheduled'
  );
}

export function isItemPaused(item: DownloadItem): boolean {
  return item.status === 'paused';
}

export function isItemInProgressOrPaused(item: DownloadItem): boolean {
  return isItemActive(item) || isItemPaused(item);
}

export function isItemComplete(item: DownloadItem): boolean {
  return item.status === 'successful';
}

export function isItemFailed(item: DownloadItem): boolean {
  return item.status === 'failed';
}
