// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect, useState } from 'react';
import { X } from 'lucide-react';
import { updateSettings } from '../lib/api.ts';
import { STRINGS } from '../lib/strings.ts';
import type { ManagerSettings } from '../lib/types.ts';

interface SettingsDialogProps {
  settings: ManagerSettings;
  onSaved: (next: ManagerSettings) => void;
  onDismiss: () => void;
}

const SPEED_PRESETS: { label: string; kbps: number }[] = [
  { label: 'Unlimited', kbps: 0 },
  { label: '256 KB/s', kbps: 256 },
  { label: '1 MB/s', kbps: 1024 },
  { label: '5 MB/s', kbps: 5120 },
];

export function SettingsDialog({
  settings,
  onSaved,
  onDismiss,
}: SettingsDialogProps) {
  const [maxConcurrent, setMaxConcurrent] = useState(settings.maxConcurrent);
  const [defaultSegments, setDefaultSegments] = useState(
    settings.defaultSegments,
  );
  const [speedLimitKbps, setSpeedLimitKbps] = useState(settings.speedLimitKbps);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onDismiss();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onDismiss]);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      const updated = await updateSettings({
        maxConcurrent,
        defaultSegments,
        speedLimitKbps,
      });
      onSaved(updated);
      onDismiss();
    } finally {
      setSaving(false);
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
        aria-labelledby="settings-dialog-title"
        className="glisse-surface glisse-dialog-enter w-full max-w-md rounded-[24px] overflow-hidden"
      >
        <div className="flex items-center justify-between gap-4 border-b border-white/10 px-6 py-4">
          <h2
            id="settings-dialog-title"
            className="text-base font-semibold text-[#F2F2F2]"
          >
            Engine settings
          </h2>
          <button
            type="button"
            onClick={onDismiss}
            aria-label={STRINGS.close}
            className="flex h-10 w-10 items-center justify-center rounded-full text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        <form onSubmit={handleSave} className="p-6 space-y-6">
          <div>
            <div className="flex items-center justify-between mb-2">
              <label
                htmlFor="setting-concurrent"
                className="text-sm font-medium text-[#F2F2F2]"
              >
                Max concurrent downloads
              </label>
              <span className="font-mono text-xs tabular-nums text-[#9A9A9E]">
                {maxConcurrent}
              </span>
            </div>
            <input
              id="setting-concurrent"
              type="range"
              min={1}
              max={6}
              value={maxConcurrent}
              onChange={(e) => setMaxConcurrent(Number(e.target.value))}
              className="w-full accent-[#E7E9EA]"
            />
          </div>

          <div>
            <span className="block text-sm font-medium text-[#F2F2F2] mb-2">
              Default parallel segments
            </span>
            <div className="grid grid-cols-4 gap-1.5 rounded-[14px] bg-black/60 border border-white/10 p-1">
              {[1, 2, 4, 8].map((n) => (
                <button
                  key={n}
                  type="button"
                  onClick={() => setDefaultSegments(n)}
                  aria-pressed={defaultSegments === n}
                  className={`min-h-[38px] rounded-[10px] font-mono text-xs font-medium transition-colors ${
                    defaultSegments === n
                      ? 'bg-[#E7E9EA] text-black'
                      : 'text-[#9A9A9E] hover:text-[#F2F2F2]'
                  }`}
                >
                  {n}×
                </button>
              ))}
            </div>
            <p className="mt-1.5 text-xs text-[#9A9A9E]">
              Applies automatically when the server supports HTTP Range requests
              on files ≥ 256 KB.
            </p>
          </div>

          <div className="space-y-2.5">
            <label
              htmlFor="setting-speed-limit"
              className="block text-sm font-medium text-[#F2F2F2]"
            >
              Global bandwidth cap
            </label>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
              {SPEED_PRESETS.map((preset) => (
                <button
                  key={preset.kbps}
                  type="button"
                  onClick={() => setSpeedLimitKbps(preset.kbps)}
                  aria-pressed={speedLimitKbps === preset.kbps}
                  className={`min-h-[38px] rounded-[12px] px-2.5 text-xs font-medium transition-colors ${
                    speedLimitKbps === preset.kbps
                      ? 'bg-[#E7E9EA] text-black'
                      : 'bg-black/50 border border-white/10 text-[#9A9A9E] hover:text-[#F2F2F2]'
                  }`}
                >
                  {preset.label}
                </button>
              ))}
            </div>
            <div className="flex items-center gap-2 pt-1">
              <input
                id="setting-speed-limit"
                type="number"
                min={0}
                max={102400}
                step={64}
                value={speedLimitKbps}
                onChange={(e) =>
                  setSpeedLimitKbps(Math.max(0, Number(e.target.value) || 0))
                }
                className="min-h-[42px] w-32 rounded-[12px] border border-white/14 bg-black/60 px-3 font-mono text-xs text-[#F2F2F2] focus:border-[#E7E9EA] focus:outline-none"
              />
              <span className="text-xs text-[#9A9A9E]">
                KB/s (0 = unlimited)
              </span>
            </div>
          </div>

          <div className="flex items-center justify-end gap-2 border-t border-white/10 pt-4">
            <button
              type="button"
              onClick={onDismiss}
              className="min-h-[44px] rounded-[14px] px-4 py-2 text-sm font-medium text-[#9A9A9E] hover:bg-white/8 hover:text-[#F2F2F2]"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={saving}
              className="glisse-btn-primary min-h-[44px] rounded-[14px] px-5 py-2 text-sm font-semibold disabled:opacity-40"
            >
              {saving ? 'Saving…' : 'Save settings'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
