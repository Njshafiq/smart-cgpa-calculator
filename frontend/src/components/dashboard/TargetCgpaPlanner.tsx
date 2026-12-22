import React, { useState } from 'react';
import { Target, Sparkles, CheckCircle2, AlertCircle } from 'lucide-react';

interface TargetCgpaPlannerProps {
  currentCgpa: number;
  totalCreditsEarned: number;
  totalDegreeCredits?: number;
}

export const TargetCgpaPlanner: React.FC<TargetCgpaPlannerProps> = ({
  currentCgpa,
  totalCreditsEarned,
  totalDegreeCredits = 160,
}) => {
  const [targetCgpa, setTargetCgpa] = useState<number>(8.5);
  const remainingCredits = Math.max(0, totalDegreeCredits - totalCreditsEarned);

  // Math: Required GPA = (TargetCGPA * TotalCredits - CurrentCGPA * CurrentCredits) / RemainingCredits
  const requiredGradePoints = targetCgpa * totalDegreeCredits - currentCgpa * totalCreditsEarned;
  const requiredFutureGpa = remainingCredits > 0 ? requiredGradePoints / remainingCredits : 0;
  const isAchievable = requiredFutureGpa <= 10.0 && requiredFutureGpa >= 0;

  const presets = [7.5, 8.0, 8.5, 9.0];

  return (
    <div className="bg-white dark:bg-slate-900 rounded-3xl border border-slate-200/90 dark:border-slate-700 p-6 sm:p-7 shadow-xs space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 border-b border-slate-100 dark:border-slate-800 pb-4">
        <div className="flex items-center space-x-2.5">
          <div className="w-9 h-9 rounded-xl bg-indigo-50 dark:bg-indigo-950/50 border border-indigo-200/80 dark:border-indigo-800 flex items-center justify-center text-indigo-600 dark:text-indigo-400">
            <Target className="w-4 h-4" />
          </div>
          <div>
            <h3 className="font-bold text-slate-900 dark:text-slate-100 text-base sm:text-lg">
              Target CGPA Simulator & Degree Planner
            </h3>
            <p className="text-xs text-slate-500 dark:text-slate-400">
              Calculate the minimum average SGPA required in future semesters to reach your target honors or distinction.
            </p>
          </div>
        </div>

        <span className="text-[11px] font-semibold px-2.5 py-1 rounded-full bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-400 border border-slate-200 dark:border-slate-700 flex items-center gap-1 self-start sm:self-auto">
          <Sparkles className="w-3 h-3 text-indigo-600 dark:text-indigo-400" />
          Simulation Model
        </span>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 items-stretch">
        {/* Target CGPA Input & Presets */}
        <div className="p-4 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700 space-y-3">
          <div className="flex items-center justify-between">
            <label htmlFor="target-cgpa-input" className="block text-xs font-bold text-slate-700 dark:text-slate-300">
              Target CGPA
            </label>
            <span className="text-xs font-mono font-bold text-indigo-700 dark:text-indigo-300">
              {targetCgpa.toFixed(2)} / 10.00
            </span>
          </div>

          <div className="flex items-center gap-2">
            <input
              id="target-cgpa-input"
              type="number"
              step="0.05"
              min="5.0"
              max="10.0"
              value={targetCgpa}
              onChange={(e) => setTargetCgpa(parseFloat(e.target.value) || 0)}
              className="w-full text-xl font-bold px-3 py-2 border rounded-xl text-indigo-900 dark:text-indigo-200 bg-white dark:bg-slate-900 focus:outline-none focus:ring-2 focus:ring-indigo-500 font-mono shadow-2xs"
            />
          </div>

          <div className="flex items-center gap-1.5 pt-1">
            <span className="text-[11px] text-slate-400 dark:text-slate-500 font-semibold mr-1">Quick:</span>
            {presets.map((val) => (
              <button
                key={val}
                type="button"
                onClick={() => setTargetCgpa(val)}
                className={`px-2 py-0.5 text-xs rounded-lg font-mono font-bold transition-all ${
                  targetCgpa === val
                    ? 'bg-indigo-600 text-white shadow-2xs'
                    : 'bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                {val.toFixed(1)}
              </button>
            ))}
          </div>
        </div>

        {/* Remaining Credits Info */}
        <div className="p-4 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700 flex flex-col justify-between">
          <div>
            <span className="text-xs font-bold text-slate-500 dark:text-slate-400 block uppercase tracking-wider">
              Remaining Degree Credits
            </span>
            <div className="flex items-baseline gap-1 mt-1">
              <span className="text-3xl font-extrabold text-slate-900 dark:text-slate-100 font-mono">
                {remainingCredits}
              </span>
              <span className="text-xs text-slate-400 dark:text-slate-500 font-mono">/ {totalDegreeCredits} Total</span>
            </div>
          </div>
          <p className="text-[11px] text-slate-500 dark:text-slate-400 mt-2">
            Based on Anna University B.E./B.Tech degree requirement of {totalDegreeCredits} credits.
          </p>
        </div>

        {/* Required Future Average GPA */}
        <div
          className={`p-4 rounded-2xl border flex flex-col justify-between transition-all ${
            isAchievable
              ? 'bg-indigo-50/60 dark:bg-indigo-950/50 border-indigo-200/80 dark:border-indigo-800 text-indigo-950 dark:text-indigo-200'
              : 'bg-rose-50/70 dark:bg-rose-950/50 border-rose-200 dark:border-rose-800 text-rose-950 dark:text-rose-200'
          }`}
        >
          <div>
            <div className="flex items-center justify-between mb-1">
              <span className="text-xs font-bold uppercase tracking-wider text-slate-700 dark:text-slate-300">
                Required Future SGPA
              </span>
              {isAchievable ? (
                <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-100 dark:bg-emerald-900/50 text-emerald-800 dark:text-emerald-300">
                  <CheckCircle2 className="w-3 h-3" /> Achievable
                </span>
              ) : (
                <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2 py-0.5 rounded-full bg-rose-100 dark:bg-rose-900/50 text-rose-800 dark:text-rose-300">
                  <AlertCircle className="w-3 h-3" /> Exceeds 10.0
                </span>
              )}
            </div>

            <div className="flex items-baseline gap-1 mt-1">
              <span
                className={`text-3xl font-black font-mono tracking-tight ${
                  isAchievable ? 'text-indigo-950 dark:text-indigo-200' : 'text-rose-700 dark:text-rose-300'
                }`}
              >
                {remainingCredits > 0 ? requiredFutureGpa.toFixed(2) : 'Completed'}
              </span>
              {remainingCredits > 0 && (
                <span className="text-xs text-slate-500 dark:text-slate-400 font-semibold font-mono">/ 10.00</span>
              )}
            </div>
          </div>

          <p className="text-[11px] text-slate-500 dark:text-slate-400 mt-2">
            {isAchievable
              ? `You need an average SGPA of ${requiredFutureGpa.toFixed(2)} across your remaining ${remainingCredits} credits.`
              : 'Target cannot be reached with the remaining degree credits (maximum SGPA is 10.00).'}
          </p>
        </div>
      </div>
    </div>
  );
};
