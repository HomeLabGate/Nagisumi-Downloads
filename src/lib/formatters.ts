// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import type { DownloadCategory, DownloadItem } from './types.ts';

/** Formats byte counts using clean human-readable short units. */
export function formatShortFileSize(bytes: number): string {
  const safe = Math.max(0, Number.isFinite(bytes) ? bytes : 0);
  if (safe < 1024) return `${Math.round(safe)} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = safe / 1024;
  let unitIndex = 0;
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024;
    unitIndex += 1;
  }
  const decimals = value >= 100 ? 0 : value >= 10 ? 1 : 2;
  return `${value.toFixed(decimals)} ${units[unitIndex]}`;
}

export function formatSpeed(bytesPerSecond: number): string {
  if (!Number.isFinite(bytesPerSecond) || bytesPerSecond <= 0) return '0 B/s';
  return `${formatShortFileSize(bytesPerSecond)}/s`;
}

export function formatEta(seconds: number | null): string {
  if (seconds === null || !Number.isFinite(seconds) || seconds < 0) return '—';
  if (seconds < 60) return `${Math.max(1, Math.round(seconds))}s`;
  const mins = Math.floor(seconds / 60);
  const secs = Math.round(seconds % 60);
  if (mins < 60) return secs > 0 ? `${mins}m ${secs}s` : `${mins}m`;
  const hrs = Math.floor(mins / 60);
  const remMins = mins % 60;
  return remMins > 0 ? `${hrs}h ${remMins}m` : `${hrs}h`;
}

export function formatScheduledTime(timestamp: number): string {
  try {
    return new Intl.DateTimeFormat(undefined, {
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    }).format(new Date(timestamp));
  } catch {
    return new Date(timestamp).toLocaleTimeString();
  }
}

export function formatCategoryLabel(category: DownloadCategory): string {
  switch (category) {
    case 'documents':
      return 'Documents';
    case 'archives':
      return 'Archives';
    case 'media':
      return 'Media';
    case 'programs':
      return 'Programs';
    default:
      return 'Other';
  }
}

/** Maps a download item's status + reason to Nagisumi's clear user-facing labels. */
export function describeDownloadState(item: DownloadItem): string {
  switch (item.status) {
    case 'failed':
      switch (item.reason) {
        case 'insufficient_space':
          return 'Not enough storage';
        case 'file_already_exists':
          return 'File name is already in use';
        case 'too_many_redirects':
          return 'Too many redirects';
        case 'https_downgrade':
          return 'Blocked insecure HTTP redirect';
        case 'blocked_host':
          return 'Blocked private or local address';
        case 'http_error':
          return item.statusCode
            ? `Download failed (HTTP ${item.statusCode})`
            : 'Download failed';
        default:
          return 'Download failed';
      }
    case 'successful':
      return 'Saved to Downloads';
    case 'running':
      return item.segmentCount > 1
        ? `Downloading (${item.segmentCount} segments)`
        : 'Downloading';
    case 'scheduled':
      return item.scheduledFor
        ? `Scheduled · ${formatScheduledTime(item.scheduledFor)}`
        : 'Scheduled';
    case 'paused':
      switch (item.reason) {
        case 'waiting_for_network':
          return 'Waiting for a connection';
        case 'waiting_for_wifi':
          return 'Waiting for Wi-Fi';
        case 'user_paused':
          return 'Paused';
        default:
          return 'Waiting to continue';
      }
    case 'queued':
    default:
      return 'Queued';
  }
}

export function calculateProgressFraction(
  downloadedBytes: number,
  totalBytes: number,
): number | null {
  if (totalBytes <= 0) return null;
  return Math.max(0, Math.min(1, downloadedBytes / totalBytes));
}
