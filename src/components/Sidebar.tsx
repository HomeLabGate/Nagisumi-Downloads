// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import {
  AlertCircle,
  Archive,
  CalendarClock,
  CheckCircle2,
  Cpu,
  Download,
  FileText,
  Film,
  Folder,
  Info,
  Layers,
  PauseCircle,
  SlidersHorizontal,
} from 'lucide-react';
import { ALL_CATEGORIES } from '../lib/downloadEngine.ts';
import { formatCategoryLabel } from '../lib/formatters.ts';
import { STRINGS } from '../lib/strings.ts';
import type { DownloadCategory, ManagerSettings } from '../lib/types.ts';
import { SpeedSparkline } from './SpeedSparkline.tsx';

export type StatusFilter =
  | 'all'
  | 'active'
  | 'paused'
  | 'scheduled'
  | 'complete'
  | 'failed';

interface SidebarProps {
  statusFilter: StatusFilter;
  categoryFilter: DownloadCategory | 'all';
  statusCounts: Record<StatusFilter, number>;
  categoryCounts: Record<DownloadCategory, number>;
  speedSamples: number[];
  globalSpeedBps: number;
  settings: ManagerSettings;
  onSelectStatus: (status: StatusFilter) => void;
  onSelectCategory: (category: DownloadCategory | 'all') => void;
  onOpenSettings: () => void;
  onOpenAbout: () => void;
}

const STATUS_ITEMS: {
  key: StatusFilter;
  label: string;
  Icon: typeof Layers;
}[] = [
  { key: 'all', label: 'All transfers', Icon: Layers },
  { key: 'active', label: 'Active', Icon: Download },
  { key: 'paused', label: 'Paused', Icon: PauseCircle },
  { key: 'scheduled', label: 'Scheduled', Icon: CalendarClock },
  { key: 'complete', label: 'Completed', Icon: CheckCircle2 },
  { key: 'failed', label: 'Failed', Icon: AlertCircle },
];

function CategoryIcon({ category }: { category: DownloadCategory }) {
  switch (category) {
    case 'documents':
      return <FileText className="h-4 w-4 shrink-0" aria-hidden="true" />;
    case 'archives':
      return <Archive className="h-4 w-4 shrink-0" aria-hidden="true" />;
    case 'media':
      return <Film className="h-4 w-4 shrink-0" aria-hidden="true" />;
    case 'programs':
      return <Cpu className="h-4 w-4 shrink-0" aria-hidden="true" />;
    default:
      return <Folder className="h-4 w-4 shrink-0" aria-hidden="true" />;
  }
}

export function Sidebar({
  statusFilter,
  categoryFilter,
  statusCounts,
  categoryCounts,
  speedSamples,
  globalSpeedBps,
  settings,
  onSelectStatus,
  onSelectCategory,
  onOpenSettings,
  onOpenAbout,
}: SidebarProps) {
  return (
    <aside
      aria-label="Download navigation"
      className="hidden lg:flex lg:w-[252px] lg:shrink-0 lg:flex-col border-r border-white/10 glisse-chrome h-screen sticky top-0"
    >
      <div className="flex h-14 items-center px-5 border-b border-white/10">
        <span className="text-base font-semibold tracking-tight text-[#F2F2F2] whitespace-nowrap">
          {STRINGS.appName}
        </span>
      </div>

      <div className="flex-1 overflow-y-auto px-3 py-4 space-y-6">
        <nav aria-label="Transfer status" className="space-y-1">
          <div className="px-3 pb-1 text-xs font-medium text-[#6E6E73]">
            Queue
          </div>
          {STATUS_ITEMS.map(({ key, label, Icon }) => {
            const selected = statusFilter === key && categoryFilter === 'all';
            const count = statusCounts[key];
            return (
              <button
                key={key}
                type="button"
                onClick={() => {
                  onSelectStatus(key);
                  onSelectCategory('all');
                }}
                aria-current={selected ? 'page' : undefined}
                className={`flex min-h-[40px] w-full items-center justify-between gap-2 rounded-[14px] px-3 py-2 text-sm font-medium transition-colors duration-150 focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none ${
                  selected
                    ? 'bg-white/12 text-[#F2F2F2] shadow-[inset_0_1px_0_rgba(255,255,255,0.14)]'
                    : 'text-[#9A9A9E] hover:bg-white/6 hover:text-[#F2F2F2]'
                }`}
              >
                <span className="flex items-center gap-2.5 min-w-0">
                  <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span className="truncate">{label}</span>
                </span>
                {count > 0 && (
                  <span className="font-mono text-xs tabular-nums text-[#9A9A9E]">
                    {' '}
                    {count}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        <nav aria-label="File categories" className="space-y-1">
          <div className="px-3 pb-1 text-xs font-medium text-[#6E6E73]">
            Categories
          </div>
          {ALL_CATEGORIES.map((cat) => {
            const selected = categoryFilter === cat;
            const count = categoryCounts[cat];
            return (
              <button
                key={cat}
                type="button"
                onClick={() => {
                  onSelectStatus('all');
                  onSelectCategory(selected ? 'all' : cat);
                }}
                aria-current={selected ? 'page' : undefined}
                className={`flex min-h-[40px] w-full items-center justify-between gap-2 rounded-[14px] px-3 py-2 text-sm font-medium transition-colors duration-150 focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none ${
                  selected
                    ? 'bg-white/12 text-[#F2F2F2] shadow-[inset_0_1px_0_rgba(255,255,255,0.14)]'
                    : 'text-[#9A9A9E] hover:bg-white/6 hover:text-[#F2F2F2]'
                }`}
              >
                <span className="flex items-center gap-2.5 min-w-0">
                  <CategoryIcon category={cat} />
                  <span className="truncate">{formatCategoryLabel(cat)}</span>
                </span>
                {count > 0 && (
                  <span className="font-mono text-xs tabular-nums text-[#9A9A9E]">
                    {' '}
                    {count}
                  </span>
                )}
              </button>
            );
          })}
        </nav>
      </div>

      <div className="border-t border-white/10 p-4 space-y-4">
        <SpeedSparkline
          samples={speedSamples}
          currentBps={globalSpeedBps}
          limitKbps={settings.speedLimitKbps}
        />

        <div className="flex items-center gap-2 pt-1 border-t border-white/8">
          <button
            type="button"
            onClick={onOpenSettings}
            className="flex min-h-[40px] flex-1 items-center justify-center gap-1.5 rounded-[12px] px-3 py-2 text-xs font-medium text-[#9A9A9E] hover:bg-white/8 hover:text-[#F2F2F2] transition-colors focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
          >
            <SlidersHorizontal className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{STRINGS.settings}</span>
          </button>
          <button
            type="button"
            onClick={onOpenAbout}
            className="flex min-h-[40px] flex-1 items-center justify-center gap-1.5 rounded-[12px] px-3 py-2 text-xs font-medium text-[#9A9A9E] hover:bg-white/8 hover:text-[#F2F2F2] transition-colors focus-visible:ring-2 focus-visible:ring-[#E7E9EA] focus-visible:outline-none"
          >
            <Info className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{STRINGS.aboutDownloads}</span>
          </button>
        </div>
      </div>
    </aside>
  );
}
