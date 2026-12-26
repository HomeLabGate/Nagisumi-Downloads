// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, X } from 'lucide-react';
import { fetchLicenses, type LicenseDocument } from '../lib/api.ts';
import { STRINGS } from '../lib/strings.ts';

interface AboutDialogProps {
  initialExpandLicenses: boolean;
  onDismiss: () => void;
}

export function AboutDialog({
  initialExpandLicenses,
  onDismiss,
}: AboutDialogProps) {
  const [licenses, setLicenses] = useState<LicenseDocument[]>([]);
  const [loading, setLoading] = useState(true);
  const [expandedId, setExpandedId] = useState<string | null>(
    initialExpandLicenses ? 'notice' : null,
  );

  useEffect(() => {
    let active = true;
    fetchLicenses()
      .then((docs) => {
        if (active) {
          setLicenses(docs);
          setLoading(false);
        }
      })
      .catch(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onDismiss();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onDismiss]);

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
        aria-labelledby="about-dialog-title"
        className="glisse-surface glisse-dialog-enter flex max-h-[85vh] w-full max-w-2xl flex-col rounded-[24px] overflow-hidden"
      >
        <div className="flex items-center justify-between gap-4 border-b border-white/10 px-6 py-4">
          <h2
            id="about-dialog-title"
            className="text-lg font-semibold text-[#F2F2F2]"
          >
            {STRINGS.aboutDownloads}
          </h2>
          <button
            type="button"
            onClick={onDismiss}
            aria-label={STRINGS.close}
            className="flex h-11 w-11 items-center justify-center rounded-full text-[#9A9A9E] hover:bg-white/10 hover:text-[#F2F2F2] transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto px-6 py-5 space-y-5">
          <div className="space-y-2 text-sm leading-relaxed text-[#F2F2F2]">
            <p className="font-medium">{STRINGS.aboutStandalone}</p>
            <p className="text-[#9A9A9E]">{STRINGS.aboutCredit}</p>
            <p className="text-[#9A9A9E]">{STRINGS.aboutLicense}</p>
          </div>

          <section aria-label="Open source licenses" className="space-y-2.5">
            <h3 className="text-xs font-medium text-[#9A9A9E]">
              Bundled licenses and notices
            </h3>
            {loading ? (
              <p className="text-sm text-[#9A9A9E]">Loading notices…</p>
            ) : (
              <div className="divide-y divide-white/8 overflow-hidden rounded-[20px] bg-[#0B0B0C] border border-white/8">
                {licenses.map((doc) => {
                  const isOpen = expandedId === doc.id;
                  return (
                    <div key={doc.id}>
                      <button
                        type="button"
                        aria-expanded={isOpen}
                        onClick={() =>
                          setExpandedId(isOpen ? null : doc.id)
                        }
                        className="flex min-h-[56px] w-full items-center justify-between gap-3 px-4 py-3.5 text-left hover:bg-white/5 transition-colors focus-visible:outline-2 focus-visible:outline-inset focus-visible:outline-[#E7E9EA]"
                      >
                        <div className="min-w-0">
                          <div className="text-sm font-medium text-[#F2F2F2]">
                            {doc.title}
                          </div>
                          <div className="text-xs text-[#9A9A9E] mt-0.5">
                            {doc.summary}
                          </div>
                        </div>
                        {isOpen ? (
                          <ChevronDown
                            className="h-4 w-4 shrink-0 text-[#9A9A9E]"
                            aria-hidden="true"
                          />
                        ) : (
                          <ChevronRight
                            className="h-4 w-4 shrink-0 text-[#9A9A9E]"
                            aria-hidden="true"
                          />
                        )}
                      </button>
                      {isOpen && (
                        <pre className="max-h-64 overflow-auto border-t border-white/8 bg-black/60 px-4 py-3 font-mono text-xs leading-relaxed text-[#9A9A9E] whitespace-pre-wrap break-words">
                          {doc.text}
                        </pre>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </section>
        </div>

        <div className="flex justify-end border-t border-white/10 px-6 py-3.5">
          <button
            type="button"
            onClick={onDismiss}
            className="min-h-[44px] rounded-[14px] bg-[#E7E9EA] px-5 py-2 text-sm font-semibold text-black hover:bg-white active:scale-[0.98] transition duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E7E9EA]"
          >
            {STRINGS.ok}
          </button>
        </div>
      </div>
    </div>
  );
}
