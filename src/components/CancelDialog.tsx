// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect } from 'react';
import { STRINGS } from '../lib/strings.ts';

interface CancelDialogProps {
  fileName: string;
  onConfirm: () => void;
  onDismiss: () => void;
}

export function CancelDialog({
  fileName,
  onConfirm,
  onDismiss,
}: CancelDialogProps) {
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onDismiss();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onDismiss]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-5"
      onClick={(e) => {
        if (e.target === e.currentTarget) onDismiss();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="cancel-dialog-title"
        className="glisse-surface glisse-dialog-enter w-full max-w-md rounded-[24px] p-6"
      >
        <h2
          id="cancel-dialog-title"
          className="text-lg font-semibold text-[#F2F2F2]"
        >
          {STRINGS.cancelPrompt}
        </h2>
        <p className="mt-2 text-sm leading-relaxed text-[#9A9A9E]">
          {STRINGS.cancelExplainer}
        </p>
        <p className="mt-2 font-mono text-xs text-[#9A9A9E] break-all">
          {fileName}
        </p>

        <div className="mt-6 flex flex-wrap items-center justify-end gap-2">
          <button
            type="button"
            onClick={onDismiss}
            className="min-h-[44px] rounded-[14px] px-4 py-2 text-sm font-medium text-[#F2F2F2] hover:bg-white/10 active:scale-[0.98] transition duration-150 whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            {STRINGS.keepDownload}
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className="min-h-[44px] rounded-[14px] bg-[#FF453A] px-4 py-2 text-sm font-semibold text-white hover:bg-[#ff5a50] active:scale-[0.98] transition duration-150 whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            {STRINGS.cancelDownload}
          </button>
        </div>
      </div>
    </div>
  );
}
