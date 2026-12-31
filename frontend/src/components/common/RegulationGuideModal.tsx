import React from 'react';
import { X, ShieldCheck, Award, Info, BookOpen } from 'lucide-react';
import { useModalFocus } from './useModalFocus';

interface RegulationGuideModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export const RegulationGuideModal: React.FC<RegulationGuideModalProps> = ({
  isOpen,
  onClose,
}) => {
  // Escape closes, Tab is trapped, focus returns to the opener.
  const dialogRef = useModalFocus<HTMLDivElement>(isOpen, onClose);
  if (!isOpen) return null;

  return (
    <div
      ref={dialogRef}
      role="dialog"
      aria-modal="true"
      aria-labelledby="reg-guide-title"
      className="fixed inset-0 z-50 flex items-center justify-center p-4 sm:p-6 bg-slate-900/60 backdrop-blur-sm animate-fadeIn"
    >
      <div className="modal-glass rounded-3xl border border-slate-200/90 dark:border-slate-700 shadow-2xl max-w-2xl w-full max-h-[90vh] flex flex-col overflow-hidden">
        {/* Header */}
        <div className="px-6 py-5 border-b border-slate-100 dark:border-slate-800 flex items-center justify-between bg-slate-50/60 dark:bg-slate-800/70">
          <div className="flex items-center gap-3">
            <div className="w-9 h-9 rounded-xl bg-amber-50 dark:bg-amber-950/50 border border-amber-200/80 dark:border-amber-800 flex items-center justify-center text-amber-600 dark:text-amber-400">
              <BookOpen className="w-4 h-4" />
            </div>
            <div>
              <h3 id="reg-guide-title" className="text-base font-bold text-slate-900 dark:text-slate-100">
                Curriculum & Grading Guide
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Official Anna University Regulations (R-2025, R-2021 & R-2017)
              </p>
            </div>
          </div>
          <button
            onClick={onClose}
            aria-label="Close guide"
            className="w-10 h-10 shrink-0 flex items-center justify-center rounded-xl text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Content */}
        <div className="p-6 overflow-y-auto space-y-6 text-xs sm:text-sm text-slate-600 dark:text-slate-400">
          {/* Rule D-21 Notice */}
          <div className="p-4 rounded-2xl bg-amber-50/80 dark:bg-amber-950/50 border border-amber-200/80 dark:border-amber-800 flex items-start gap-3">
            <ShieldCheck className="w-5 h-5 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5" />
            <div className="space-y-1">
              <h4 className="font-bold text-amber-950 dark:text-amber-200 text-xs sm:text-sm">
                Rule D-21 Subject Visibility Standard
              </h4>
              <p className="text-xs text-amber-900/80 dark:text-amber-200 leading-relaxed">
                Wherever a subject code is displayed across Smart CGPA, its complete, official university subject title is explicitly paired alongside it (<span className="font-mono font-bold">[CODE] — [FULL NAME]</span>). No subject is rendered as a standalone ambiguous code.
              </p>
            </div>
          </div>

          {/* Grade Points Scale Table */}
          <div className="space-y-2">
            <h4 className="font-bold text-slate-900 dark:text-slate-100 flex items-center gap-1.5">
              <Award className="w-4 h-4 text-amber-600 dark:text-amber-400" />
              <span>Grade Point Scale Comparison</span>
            </h4>
            <div className="border border-slate-300 dark:border-slate-600 rounded-2xl overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="bg-slate-50 dark:bg-slate-800/70 text-[11px] font-bold text-slate-600 dark:text-slate-400 border-b border-slate-200 dark:border-slate-700 uppercase tracking-wider">
                    <th className="py-2.5 px-4">Letter Grade</th>
                    <th className="py-2.5 px-4">Grade Point</th>
                    <th className="py-2.5 px-4">Performance</th>
                    <th className="py-2.5 px-4">Applicable Regulation</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800 font-medium text-xs">
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-amber-700 dark:text-amber-300">O / S</td>
                    <td className="py-2 px-4 font-mono font-bold">10</td>
                    <td className="py-2 px-4 text-emerald-700 dark:text-emerald-300 font-semibold">Outstanding</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">R-2025 (S), R-2021/R-2017 (O)</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-amber-700 dark:text-amber-300">A+</td>
                    <td className="py-2 px-4 font-mono font-bold">9</td>
                    <td className="py-2 px-4 text-slate-700 dark:text-slate-300">Excellent</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">All regulations</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-blue-700 dark:text-blue-300">A</td>
                    <td className="py-2 px-4 font-mono font-bold">8</td>
                    <td className="py-2 px-4 text-slate-700 dark:text-slate-300">Very Good</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">All regulations</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-amber-600 dark:text-amber-400">B+</td>
                    <td className="py-2 px-4 font-mono font-bold">7</td>
                    <td className="py-2 px-4 text-slate-700 dark:text-slate-300" >Good</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">All regulations</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-violet-600 dark:text-violet-400">B</td>
                    <td className="py-2 px-4 font-mono font-bold">6 / 6.5</td>
                    <td className="py-2 px-4 text-slate-700 dark:text-slate-300">Above Average (6.5 in R-2025)</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">All regulations</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                    <td className="py-2 px-4 font-mono font-bold text-amber-700 dark:text-amber-300">C+ / C</td>
                    <td className="py-2 px-4 font-mono font-bold">6 / 5</td>
                    <td className="py-2 px-4 text-slate-700 dark:text-slate-300">Average / Satisfactory (C+ only in R-2025; no C in R-2017)</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">R-2025 & R-2021</td>
                  </tr>
                  <tr className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50 bg-rose-50/30 dark:bg-rose-950/50">
                    <td className="py-2 px-4 font-mono font-bold text-rose-700 dark:text-rose-300">RA / U</td>
                    <td className="py-2 px-4 font-mono font-bold text-rose-700 dark:text-rose-300">0</td>
                    <td className="py-2 px-4 text-rose-700 dark:text-rose-300 font-semibold">Re-Appear (Arrear)</td>
                    <td className="py-2 px-4 text-slate-500 dark:text-slate-400">R-2025 (U), R-2021 (U/RA), R-2017 (RA)</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>

          {/* Formulas */}
          <div className="space-y-2">
            <h4 className="font-bold text-slate-900 dark:text-slate-100 flex items-center gap-1.5">
              <Info className="w-4 h-4 text-amber-600 dark:text-amber-400" />
              <span>Calculation Formulas</span>
            </h4>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div className="p-3.5 rounded-xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700">
                <span className="font-bold text-slate-800 dark:text-slate-200 block mb-1">Semester SGPA Formula:</span>
                <p className="font-mono text-amber-700 dark:text-amber-300 font-semibold">
                  SGPA = Σ(Credit × GradePoint) / Σ(Cleared Credits)
                </p>
                <p className="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
                  Passed subjects only — arrears (RA/U), absent (SA) and withdrawn (W/WD/WC) are excluded until cleared. Rounded to 2 decimals, Half-Up.
                </p>
              </div>
              <div className="p-3.5 rounded-xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700">
                <span className="font-bold text-slate-800 dark:text-slate-200 block mb-1">Percentage Equivalent:</span>
                <p className="font-mono text-emerald-700 dark:text-emerald-300 font-semibold">
                  Percentage = SGPA × 10
                </p>
                <p className="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
                  Official Anna University conversion standard.
                </p>
              </div>
            </div>
          </div>
        </div>

        {/* Footer */}
        <div className="px-6 py-4 bg-slate-50 dark:bg-slate-800/70 border-t border-slate-100 dark:border-slate-800 flex justify-end">
          <button
            onClick={onClose}
            className="px-5 py-2.5 min-h-[44px] text-xs font-bold text-white bg-amber-600 hover:bg-amber-700 rounded-xl transition-colors shadow-xs"
          >
            Got It
          </button>
        </div>
      </div>
    </div>
  );
};

