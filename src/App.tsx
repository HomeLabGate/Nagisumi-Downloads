// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Download,
  Inbox,
  Info,
  Layers,
  Pause,
  Play,
  Plus,
  Search,
  SlidersHorizontal,
  Trash2,
} from 'lucide-react';
import { AboutDialog } from './components/AboutDialog.tsx';
import { CancelDialog } from './components/CancelDialog.tsx';
import { DownloadRow } from './components/DownloadRow.tsx';
import { FilePreviewDialog } from './components/FilePreviewDialog.tsx';
import { InspectorPanel } from './components/InspectorPanel.tsx';
import { NewDownloadModal } from './components/NewDownloadModal.tsx';
import { SettingsDialog } from './components/SettingsDialog.tsx';
import { Sidebar, type StatusFilter } from './components/Sidebar.tsx';
import {
  cancelDownload,
  clearCompletedDownloads,
  enqueueDownload,
  fetchQueueSnapshot,
  getFileUrl,
  pauseAllDownloads,
  pauseDownload,
  resumeAllDownloads,
  resumeDownload,
  retryDownload,
} from './lib/api.ts';
import { DownloadLink } from './lib/downloadLink.ts';
import { formatCategoryLabel } from './lib/formatters.ts';
import { STRINGS } from './lib/strings.ts';
import {
  isItemActive,
  isItemComplete,
  isItemFailed,
  isItemPaused,
  type DownloadCategory,
  type DownloadItem,
  type ManagerSettings,
} from './lib/types.ts';

type SortBy = 'newest' | 'name' | 'size';

const MOBILE_STATUS_TABS: { key: StatusFilter; label: string }[] = [
  { key: 'all', label: 'All' },
  { key: 'active', label: 'Active' },
  { key: 'paused', label: 'Paused' },
  { key: 'scheduled', label: 'Scheduled' },
  { key: 'complete', label: 'Completed' },
  { key: 'failed', label: 'Failed' },
];

export function App() {
  const [quickInput, setQuickInput] = useState('');
  const [notice, setNotice] = useState<string | null>(null);
  const [entries, setEntries] = useState<DownloadItem[] | null>(null);
  const [settings, setSettings] = useState<ManagerSettings>({
    maxConcurrent: 3,
    defaultSegments: 4,
    speedLimitKbps: 0,
  });
  const [globalSpeedBps, setGlobalSpeedBps] = useState(0);
  const [speedSamples, setSpeedSamples] = useState<number[]>(() =>
    Array.from({ length: 24 }, () => 0),
  );
  const [queueReadFailed, setQueueReadFailed] = useState(false);
  const [working, setWorking] = useState(false);

  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [categoryFilter, setCategoryFilter] = useState<DownloadCategory | 'all'>('all');
  const [searchQuery, setSearchQuery] = useState('');
  const [sortBy, setSortBy] = useState<SortBy>('newest');

  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [composerState, setComposerState] = useState<{
    open: boolean;
    mode: 'single' | 'batch';
  }>({ open: false, mode: 'single' });
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [aboutState, setAboutState] = useState<{
    open: boolean;
    expandLicenses: boolean;
  }>({ open: false, expandLicenses: false });
  const [previewEntry, setPreviewEntry] = useState<DownloadItem | null>(null);
  const [shareNoticeId, setShareNoticeId] = useState<number | null>(null);
  const [isXlViewport, setIsXlViewport] = useState(() =>
    typeof window !== 'undefined'
      ? window.matchMedia('(min-width: 1280px)').matches
      : true,
  );

  const shareTimerRef = useRef<number | null>(null);

  useEffect(() => {
    const mq = window.matchMedia('(min-width: 1280px)');
    const onChange = (e: MediaQueryListEvent) => setIsXlViewport(e.matches);
    setIsXlViewport(mq.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    if (
      selectedId === null ||
      composerState.open ||
      settingsOpen ||
      cancellingId !== null ||
      aboutState.open ||
      previewEntry !== null
    ) {
      return;
    }
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setSelectedId(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [
    selectedId,
    composerState.open,
    settingsOpen,
    cancellingId,
    aboutState.open,
    previewEntry,
  ]);

  // Mirror MainActivity.acceptShare: ?url= or ?text= pre-fills input and NEVER auto-starts.
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const shared = params.get('url') ?? params.get('text');
    if (shared === null) return;
    const link = DownloadLink.parse(shared);
    if (link) {
      setQuickInput(link.url);
      setNotice(null);
    } else {
      setNotice(STRINGS.invalidLink);
    }
  }, []);

  const refresh = useCallback(async () => {
    try {
      const snapshot = await fetchQueueSnapshot();
      setEntries(snapshot.items);
      setSettings(snapshot.settings);
      setGlobalSpeedBps(snapshot.globalSpeedBps);
      setSpeedSamples((prev) => [...prev.slice(-23), snapshot.globalSpeedBps]);
      setQueueReadFailed(false);
    } catch {
      setQueueReadFailed(true);
    }
  }, []);

  const hasLiveWork = useMemo(
    () => (entries ?? []).some((item) => isItemActive(item)),
    [entries],
  );

  useEffect(() => {
    let cancelled = false;
    let timerId: number | null = null;

    const tick = async () => {
      await refresh();
      if (cancelled) return;
      timerId = window.setTimeout(tick, hasLiveWork ? 650 : 2400);
    };

    void tick();
    return () => {
      cancelled = true;
      if (timerId !== null) window.clearTimeout(timerId);
    };
  }, [refresh, hasLiveWork]);

  useEffect(() => {
    return () => {
      if (shareTimerRef.current !== null) {
        window.clearTimeout(shareTimerRef.current);
      }
    };
  }, []);

  const handleQuickDownload = async (e: React.FormEvent) => {
    e.preventDefault();
    if (working) return;
    const link = DownloadLink.parse(quickInput);
    if (!link) {
      setNotice(STRINGS.invalidLink);
      return;
    }

    const confirmed = quickInput;
    setWorking(true);
    setNotice(null);
    try {
      const created = await enqueueDownload({
        url: link.url,
        segments: settings.defaultSegments,
      });
      setQuickInput((curr) => (curr === confirmed ? '' : curr));
      setSelectedId((curr) => curr ?? created.id);
      setStatusFilter('all');
      setCategoryFilter('all');
      await refresh();
    } catch (err) {
      const code = err instanceof Error ? err.message : '';
      setNotice(
        code === 'invalid_link' ? STRINGS.invalidLink : STRINGS.enqueueFailed,
      );
      await refresh();
    } finally {
      setWorking(false);
    }
  };

  const runQueueAction = async (
    action: () => Promise<unknown>,
    failureNotice: string,
  ) => {
    if (working) return;
    setWorking(true);
    setNotice(null);
    try {
      await action();
      await refresh();
    } catch {
      setNotice(failureNotice);
      await refresh();
    } finally {
      setWorking(false);
    }
  };

  const handleConfirmCancel = async () => {
    if (cancellingId === null) return;
    const targetId = cancellingId;
    setCancellingId(null);
    if (selectedId === targetId) setSelectedId(null);
    await runQueueAction(
      () => cancelDownload(targetId),
      STRINGS.cancelFailed,
    );
  };

  const handleShare = async (entry: DownloadItem) => {
    const absoluteUrl = new URL(
      getFileUrl(entry.id, true),
      window.location.origin,
    ).href;
    try {
      if (typeof navigator.share === 'function') {
        await navigator.share({ title: entry.fileName, url: absoluteUrl });
        return;
      }
    } catch {
      // Fall back to clipboard copy
    }
    try {
      await navigator.clipboard.writeText(absoluteUrl);
      setShareNoticeId(entry.id);
      if (shareTimerRef.current !== null) {
        window.clearTimeout(shareTimerRef.current);
      }
      shareTimerRef.current = window.setTimeout(() => {
        setShareNoticeId(null);
      }, 2200);
    } catch {
      setNotice(STRINGS.fileUnavailable);
    }
  };

  const statusCounts = useMemo<Record<StatusFilter, number>>(() => {
    const list = entries ?? [];
    return {
      all: list.length,
      active: list.filter(
        (i) => i.status === 'running' || i.status === 'queued',
      ).length,
      paused: list.filter(isItemPaused).length,
      scheduled: list.filter((i) => i.status === 'scheduled').length,
      complete: list.filter(isItemComplete).length,
      failed: list.filter(isItemFailed).length,
    };
  }, [entries]);

  const categoryCounts = useMemo<Record<DownloadCategory, number>>(() => {
    const counts: Record<DownloadCategory, number> = {
      documents: 0,
      archives: 0,
      media: 0,
      programs: 0,
      other: 0,
    };
    for (const item of entries ?? []) {
      counts[item.category] = (counts[item.category] ?? 0) + 1;
    }
    return counts;
  }, [entries]);

  const filteredEntries = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const list = (entries ?? []).filter((item) => {
      if (categoryFilter !== 'all' && item.category !== categoryFilter) {
        return false;
      }
      switch (statusFilter) {
        case 'active':
          if (item.status !== 'running' && item.status !== 'queued') return false;
          break;
        case 'paused':
          if (!isItemPaused(item)) return false;
          break;
        case 'scheduled':
          if (item.status !== 'scheduled') return false;
          break;
        case 'complete':
          if (!isItemComplete(item)) return false;
          break;
        case 'failed':
          if (!isItemFailed(item)) return false;
          break;
        default:
          break;
      }
      if (q && !item.fileName.toLowerCase().includes(q)) return false;
      return true;
    });

    const sorted = [...list];
    if (sortBy === 'name') {
      sorted.sort((a, b) => a.fileName.localeCompare(b.fileName));
    } else if (sortBy === 'size') {
      sorted.sort((a, b) => b.totalBytes - a.totalBytes);
    } else {
      sorted.sort((a, b) => b.id - a.id);
    }
    return sorted;
  }, [entries, statusFilter, categoryFilter, searchQuery, sortBy]);

  const selectedEntry = useMemo(
    () => (entries ?? []).find((item) => item.id === selectedId) ?? null,
    [entries, selectedId],
  );

  const cancellingEntry = useMemo(
    () => (entries ?? []).find((item) => item.id === cancellingId) ?? null,
    [entries, cancellingId],
  );

  const activeViewTitle =
    categoryFilter !== 'all'
      ? formatCategoryLabel(categoryFilter)
      : statusFilter === 'all'
        ? 'All transfers'
        : MOBILE_STATUS_TABS.find((t) => t.key === statusFilter)?.label ??
          'Transfers';

  return (
    <div id="top" className="min-h-screen bg-black ng-canvas-glow text-[#F2F2F2] flex">
      <Sidebar
        statusFilter={statusFilter}
        categoryFilter={categoryFilter}
        statusCounts={statusCounts}
        categoryCounts={categoryCounts}
        speedSamples={speedSamples}
        globalSpeedBps={globalSpeedBps}
        settings={settings}
        onSelectStatus={setStatusFilter}
        onSelectCategory={setCategoryFilter}
        onOpenSettings={() => setSettingsOpen(true)}
        onOpenAbout={() => setAboutState({ open: true, expandLicenses: false })}
      />

      <div className="flex min-w-0 flex-1 flex-col">
        {/* Compact Liquid Glass Top Bar */}
        <header className="sticky top-0 z-30 h-14 border-b border-white/10 glisse-chrome">
          <div className="mx-auto flex h-full max-w-6xl items-center justify-between gap-2 sm:gap-4 px-4 sm:px-6">
            <div className="flex items-center gap-2 sm:gap-3 min-w-0 flex-1 lg:flex-none">
              <span className="lg:hidden text-[15px] sm:text-base font-semibold tracking-tight text-[#F2F2F2] truncate">
                {STRINGS.appName}
              </span>
              <span className="hidden lg:inline text-sm font-semibold text-[#F2F2F2] whitespace-nowrap">
                {activeViewTitle}
              </span>
              <span className="hidden lg:inline font-mono text-xs tabular-nums text-[#9A9A9E]">
                {filteredEntries.length}{' '}
                {filteredEntries.length === 1 ? 'item' : 'items'}
              </span>
            </div>

            <div className="hidden md:flex flex-1 max-w-sm items-center relative">
              <Search
                className="pointer-events-none absolute left-3 h-4 w-4 text-[#6E6E73]"
                aria-hidden="true"
              />
              <input
                type="search"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Filter by filename…"
                aria-label="Filter downloads by filename"
                className="h-9 w-full rounded-[12px] border border-white/10 bg-black/50 pl-9 pr-3 text-xs text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none transition-colors"
              />
            </div>

            <div className="flex items-center gap-1 sm:gap-2 shrink-0">
              <button
                type="button"
                onClick={() => setSettingsOpen(true)}
                aria-label={STRINGS.settings}
                className="lg:hidden flex h-10 w-10 items-center justify-center rounded-[12px] text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2]"
              >
                <SlidersHorizontal className="h-4 w-4" aria-hidden="true" />
              </button>
              <button
                type="button"
                onClick={() =>
                  setAboutState({ open: true, expandLicenses: false })
                }
                aria-label={STRINGS.aboutDownloads}
                className="lg:hidden flex h-10 w-10 items-center justify-center rounded-[12px] text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2]"
              >
                <Info className="h-4 w-4" aria-hidden="true" />
              </button>
              <button
                type="button"
                onClick={() =>
                  setComposerState({ open: true, mode: 'single' })
                }
                aria-label={STRINGS.newDownload}
                className="glisse-btn-primary inline-flex min-h-[40px] items-center gap-1.5 rounded-[14px] px-3 sm:px-4 py-2 text-xs font-semibold whitespace-nowrap shrink-0 focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
              >
                <Plus className="h-4 w-4" aria-hidden="true" />
                <span className="sm:hidden">New</span>
                <span className="hidden sm:inline">{STRINGS.newDownload}</span>
              </button>
            </div>
          </div>
        </header>

        <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6 lg:py-8 space-y-6">
          {/* Quick one-step HTTPS download bar (Nagisumi core flow) */}
          <section
            aria-label="Quick HTTPS download"
            className="glisse-surface rounded-[22px] p-4 sm:p-5 space-y-3"
          >
            <form
              onSubmit={handleQuickDownload}
              noValidate
              className="flex flex-col sm:flex-row gap-2.5"
            >
              <div className="flex-1">
                <label htmlFor="https-link-input" className="sr-only">
                  {STRINGS.linkLabel}
                </label>
                <input
                  id="https-link-input"
                  name="url"
                  type="url"
                  inputMode="url"
                  autoComplete="off"
                  spellCheck={false}
                  value={quickInput}
                  onChange={(e) => {
                    setQuickInput(e.target.value);
                    if (notice) setNotice(null);
                  }}
                  placeholder={STRINGS.linkLabel + ' — ' + STRINGS.linkPlaceholder}
                  aria-invalid={notice !== null}
                  className="min-h-[48px] w-full rounded-[16px] border border-white/14 bg-black/65 px-4 py-2.5 text-sm text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none transition-colors"
                />
              </div>

              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="submit"
                  disabled={working || quickInput.trim().length === 0}
                  className="glisse-btn-primary inline-flex min-h-[48px] flex-1 sm:flex-none items-center justify-center gap-2 rounded-[16px] px-5 py-2.5 text-sm font-semibold disabled:opacity-35 disabled:cursor-not-allowed whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                >
                  <Download className="h-4 w-4" aria-hidden="true" />
                  <span>{working ? 'Starting…' : STRINGS.downloadAction}</span>
                </button>
                <button
                  type="button"
                  onClick={() =>
                    setComposerState({ open: true, mode: 'batch' })
                  }
                  className="glisse-btn-glass inline-flex min-h-[48px] items-center justify-center gap-1.5 rounded-[16px] px-4 py-2.5 text-xs font-medium text-[#F2F2F2] whitespace-nowrap focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
                >
                  <Layers className="h-4 w-4" aria-hidden="true" />
                  <span>Batch & options</span>
                </button>
              </div>
            </form>

            {notice && (
              <p role="alert" className="text-sm text-[#FF453A]">
                {notice}
              </p>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[#9A9A9E]">
              <span>
                {STRINGS.destinationHint} HTTPS-only, explicit confirmation,
                zero cookies or credentials.
              </span>
              <span className="font-mono tabular-nums">
                {settings.defaultSegments}× segments · max{' '}
                {settings.maxConcurrent} active
                {settings.speedLimitKbps > 0
                  ? ` · ${settings.speedLimitKbps} KB/s cap`
                  : ''}
              </span>
            </div>
          </section>

          {/* Mobile status filter + search */}
          <div className="lg:hidden space-y-3">
            <div className="relative md:hidden">
              <Search
                className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-[#6E6E73]"
                aria-hidden="true"
              />
              <input
                type="search"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Filter by filename…"
                aria-label="Filter downloads by filename"
                className="min-h-[44px] w-full rounded-[14px] border border-white/10 bg-[#0B0B0D] pl-10 pr-3 text-sm text-[#F2F2F2] placeholder:text-[#6E6E73] focus:border-[#E7E9EA] focus:outline-none"
              />
            </div>

            <div
              role="tablist"
              aria-label="Filter downloads"
              className="flex items-center gap-1 overflow-x-auto pb-1"
            >
              {MOBILE_STATUS_TABS.map((tab) => {
                const selected =
                  statusFilter === tab.key && categoryFilter === 'all';
                const count = statusCounts[tab.key];
                return (
                  <button
                    key={tab.key}
                    type="button"
                    role="tab"
                    aria-selected={selected}
                    onClick={() => {
                      setStatusFilter(tab.key);
                      setCategoryFilter('all');
                    }}
                    className={`min-h-[38px] rounded-[12px] px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                      selected
                        ? 'bg-[#E7E9EA] text-black'
                        : 'bg-[#0B0B0D] border border-white/8 text-[#9A9A9E]'
                    }`}
                  >
                    <span>{tab.label}</span>
                    {count > 0 && (
                      <span
                        className={`ml-1 font-mono tabular-nums ${
                          selected ? 'text-black/70' : 'text-[#6E6E73]'
                        }`}
                      >
                        {' '}
                        {count}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Queue toolbar (sort + bulk actions) */}
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <label htmlFor="queue-sort" className="text-xs text-[#9A9A9E]">
                Sort
              </label>
              <select
                id="queue-sort"
                value={sortBy}
                onChange={(e) => setSortBy(e.target.value as SortBy)}
                className="min-h-[36px] rounded-[12px] border border-white/10 bg-[#0B0B0D] px-2.5 text-xs text-[#F2F2F2] focus:border-[#E7E9EA] focus:outline-none"
              >
                <option value="newest">Newest first</option>
                <option value="name">Filename (A–Z)</option>
                <option value="size">File size</option>
              </select>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {statusCounts.active + statusCounts.scheduled > 0 && (
                <button
                  type="button"
                  disabled={working}
                  onClick={() =>
                    runQueueAction(pauseAllDownloads, STRINGS.pauseFailed)
                  }
                  className="inline-flex min-h-[36px] items-center gap-1.5 rounded-[12px] border border-white/10 bg-[#0B0B0D] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 disabled:opacity-40 whitespace-nowrap"
                >
                  <Pause className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Pause all</span>
                </button>
              )}

              {statusCounts.paused > 0 && (
                <button
                  type="button"
                  disabled={working}
                  onClick={() =>
                    runQueueAction(resumeAllDownloads, STRINGS.resumeFailed)
                  }
                  className="inline-flex min-h-[36px] items-center gap-1.5 rounded-[12px] border border-white/10 bg-[#0B0B0D] px-3 py-1.5 text-xs font-medium text-[#F2F2F2] hover:bg-white/10 disabled:opacity-40 whitespace-nowrap"
                >
                  <Play className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Resume all</span>
                </button>
              )}

              {statusCounts.complete > 0 && (
                <button
                  type="button"
                  disabled={working}
                  onClick={() =>
                    runQueueAction(
                      clearCompletedDownloads,
                      'Could not clear completed transfers.',
                    )
                  }
                  className="inline-flex min-h-[36px] items-center gap-1.5 rounded-[12px] border border-white/10 bg-[#0B0B0D] px-3 py-1.5 text-xs font-medium text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] disabled:opacity-40 whitespace-nowrap"
                >
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Clear completed</span>
                </button>
              )}
            </div>
          </div>

          {/* Main Queue + Inspector Split */}
          <div
            className={`grid grid-cols-1 gap-6 items-start ${
              selectedEntry ? 'xl:grid-cols-12' : ''
            }`}
          >
            <section
              aria-label="Transfer queue"
              className={`space-y-3 ${selectedEntry ? 'xl:col-span-7' : ''}`}
            >
              {queueReadFailed ? (
                <div className="glisse-card rounded-[20px] px-6 py-12 text-center">
                  <p className="text-sm text-[#9A9A9E]">
                    {STRINGS.queueUnavailable}
                  </p>
                </div>
              ) : entries === null ? (
                <div className="glisse-card rounded-[20px] px-6 py-12 text-center">
                  <p className="text-sm text-[#9A9A9E]">
                    {STRINGS.queueLoading}
                  </p>
                </div>
              ) : filteredEntries.length === 0 ? (
                <div className="glisse-card flex flex-col items-center justify-center rounded-[22px] px-6 py-16 text-center">
                  <Inbox
                    className="h-10 w-10 text-[#6E6E73]"
                    aria-hidden="true"
                  />
                  <p className="mt-4 text-base font-medium text-[#F2F2F2]">
                    {entries.length === 0
                      ? STRINGS.queueEmpty
                      : 'No matching transfers.'}
                  </p>
                  <p className="mt-1.5 max-w-sm text-sm text-[#9A9A9E]">
                    {entries.length === 0
                      ? 'Paste an HTTPS link above or open Batch & options to inspect size, pick segments, schedule a transfer, or verify a SHA-256 checksum.'
                      : 'Clear your search query or switch filters to view all transfers.'}
                  </p>
                  {entries.length === 0 && (
                    <button
                      type="button"
                      onClick={() =>
                        setComposerState({ open: true, mode: 'single' })
                      }
                      className="glisse-btn-glass mt-5 inline-flex min-h-[42px] items-center gap-2 rounded-[14px] px-4 py-2 text-xs font-medium text-[#F2F2F2]"
                    >
                      <Plus className="h-4 w-4" aria-hidden="true" />
                      <span>{STRINGS.newDownload}</span>
                    </button>
                  )}
                </div>
              ) : (
                filteredEntries.map((entry) => (
                  <DownloadRow
                    key={entry.id}
                    entry={entry}
                    selected={selectedId === entry.id}
                    working={working}
                    shareNoticeId={shareNoticeId}
                    onSelect={(item) =>
                      setSelectedId((curr) =>
                        curr === item.id ? null : item.id,
                      )
                    }
                    onPause={(id) =>
                      runQueueAction(
                        () => pauseDownload(id),
                        STRINGS.pauseFailed,
                      )
                    }
                    onResume={(id) =>
                      runQueueAction(
                        () => resumeDownload(id),
                        STRINGS.resumeFailed,
                      )
                    }
                    onCancel={(id) => setCancellingId(id)}
                    onRetry={(id) =>
                      runQueueAction(
                        () => retryDownload(id),
                        STRINGS.retryFailed,
                      )
                    }
                    onOpen={(item) => setPreviewEntry(item)}
                    onShare={handleShare}
                  />
                ))
              )}
            </section>

            {selectedEntry && isXlViewport && (
              <div className="xl:col-span-5 xl:sticky xl:top-20">
                <InspectorPanel
                  entry={selectedEntry}
                  working={working}
                  onUpdated={() => void refresh()}
                  onPause={(id) =>
                    runQueueAction(() => pauseDownload(id), STRINGS.pauseFailed)
                  }
                  onResume={(id) =>
                    runQueueAction(
                      () => resumeDownload(id),
                      STRINGS.resumeFailed,
                    )
                  }
                  onCancel={(id) => setCancellingId(id)}
                  onRetry={(id) =>
                    runQueueAction(() => retryDownload(id), STRINGS.retryFailed)
                  }
                  onOpen={(item) => setPreviewEntry(item)}
                  onClose={() => setSelectedId(null)}
                />
              </div>
            )}
          </div>
        </main>
      </div>

      {selectedEntry && !isXlViewport && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Transfer inspector"
          onClick={(e) => {
            if (e.target === e.currentTarget) setSelectedId(null);
          }}
          className="fixed inset-0 z-40 flex items-end sm:items-center justify-center bg-black/75 backdrop-blur-sm p-3 sm:p-4"
        >
          <div className="w-full max-w-lg max-h-[85vh] overflow-y-auto glisse-dialog-enter">
            <InspectorPanel
              entry={selectedEntry}
              working={working}
              onUpdated={() => void refresh()}
              onPause={(id) =>
                runQueueAction(() => pauseDownload(id), STRINGS.pauseFailed)
              }
              onResume={(id) =>
                runQueueAction(() => resumeDownload(id), STRINGS.resumeFailed)
              }
              onCancel={(id) => setCancellingId(id)}
              onRetry={(id) =>
                runQueueAction(() => retryDownload(id), STRINGS.retryFailed)
              }
              onOpen={(item) => setPreviewEntry(item)}
              onClose={() => setSelectedId(null)}
            />
          </div>
        </div>
      )}

      {composerState.open && (
        <NewDownloadModal
          initialUrl={quickInput}
          initialMode={composerState.mode}
          defaultSegments={settings.defaultSegments}
          onSuccess={() => {
            setComposerState({ open: false, mode: 'single' });
            setQuickInput('');
            setStatusFilter('all');
            setCategoryFilter('all');
            void refresh();
          }}
          onDismiss={() => setComposerState({ open: false, mode: 'single' })}
        />
      )}

      {settingsOpen && (
        <SettingsDialog
          settings={settings}
          onSaved={(updated) => setSettings(updated)}
          onDismiss={() => setSettingsOpen(false)}
        />
      )}

      {cancellingEntry && (
        <CancelDialog
          fileName={cancellingEntry.fileName}
          onConfirm={handleConfirmCancel}
          onDismiss={() => setCancellingId(null)}
        />
      )}

      {aboutState.open && (
        <AboutDialog
          initialExpandLicenses={aboutState.expandLicenses}
          onDismiss={() =>
            setAboutState({ open: false, expandLicenses: false })
          }
        />
      )}

      {previewEntry && (
        <FilePreviewDialog
          entry={previewEntry}
          onDismiss={() => setPreviewEntry(null)}
        />
      )}
    </div>
  );
}

export default App;
