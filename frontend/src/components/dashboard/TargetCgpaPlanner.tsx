import React, { useState } from 'react';
import { Target, Sparkles } from 'lucide-react';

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

  return (
    <div className="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-5">
      <div className="flex items-center justify-between">
        <div className="flex items-center space-x-2">
          <Target className="w-5 h-5 text-indigo-600" />
          <h3 className="font-bold text-slate-800 text-lg">Target CGPA Simulator & Planner</h3>
        </div>
        <span className="text-[11px] font-semibold px-2 py-0.5 rounded bg-amber-50 text-amber-800 border border-amber-200 flex items-center gap-1">
          <Sparkles className="w-3 h-3 text-amber-600" />
          Simulation (Estimate)
        </span>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4 items-center">
        <div>
          <label className="block text-xs font-semibold text-slate-600 mb-1">Desired Target CGPA</label>
          <input
            type="number"
            step="0.05"
            min="5.0"
            max="10.0"
            value={targetCgpa}
            onChange={(e) => setTargetCgpa(parseFloat(e.target.value) || 0)}
            className="w-full text-xl font-bold px-3 py-2 border rounded-xl text-indigo-700 bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500"
          />
        </div>

        <div className="p-4 rounded-xl bg-slate-50 border border-slate-200">
          <span className="text-xs text-slate-500 block">Remaining Degree Credits</span>
          <span className="text-2xl font-bold text-slate-800 mt-0.5 block">{remainingCredits}</span>
          <span className="text-[11px] text-slate-400">Based on 160 Total Degree Credits</span>
        </div>

        <div className={`p-4 rounded-xl border ${isAchievable ? 'bg-indigo-50 border-indigo-200' : 'bg-red-50 border-red-200'}`}>
          <span className="text-xs font-semibold block text-slate-600">Required Future Average GPA</span>
          <div className="flex items-center space-x-2 mt-0.5">
            <span className={`text-2xl font-black ${isAchievable ? 'text-indigo-900' : 'text-red-700'}`}>
              {remainingCredits > 0 ? requiredFutureGpa.toFixed(2) : 'Completed'}
            </span>
            {isAchievable ? (
              <span className="text-xs font-semibold px-2 py-0.5 rounded bg-emerald-100 text-emerald-800">
                Achievable
              </span>
            ) : (
              <span className="text-xs font-semibold px-2 py-0.5 rounded bg-red-100 text-red-800">
                Mathematically Impossible (&gt; 10.0)
              </span>
            )}
          </div>
          <span className="text-[11px] text-slate-500 mt-1 block">
            Minimum average SGPA required in all remaining semesters.
          </span>
        </div>
      </div>
    </div>
  );
};
