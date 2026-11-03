import React, { useState, useEffect } from 'react';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import { SubjectBadge } from '../common/SubjectBadge';
import { TargetCgpaPlanner } from './TargetCgpaPlanner';
import {
  Award,
  BookOpen,
  TrendingUp,
  Calendar,
  ChevronDown,
  ChevronUp,
  Sparkles,
  AlertTriangle,
  Trash2,
} from 'lucide-react';

interface AcademicDashboardProps {
  isGuest?: boolean;
}

export const AcademicDashboard: React.FC<AcademicDashboardProps> = ({ isGuest = false }) => {
  const [semesters, setSemesters] = useState<any[]>([]);
  const [, setLoading] = useState(true);
  const [expandedSem, setExpandedSem] = useState<number | null>(null);

  useEffect(() => {
    loadSemesters();
  }, [isGuest]);

  const loadSemesters = async () => {
    setLoading(true);
    if (isGuest) {
      setSemesters(guestStorage.getSemesters());
      setLoading(false);
    } else {
      const token = authService.getToken();
      if (!token) {
        setSemesters(guestStorage.getSemesters());
        setLoading(false);
        return;
      }
      try {
        const res = await fetch('/api/records/semesters', {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok) {
          const data = await res.json();
          setSemesters(data);
        } else if (res.status === 401 || res.status === 403) {
          authService.clearSession();
          setSemesters(guestStorage.getSemesters());
        }
      } catch {
        setSemesters(guestStorage.getSemesters());
      } finally {
        setLoading(false);
      }
    }
  };

  const handleDeleteSemester = async (e: React.MouseEvent, sem: any) => {
    e.stopPropagation();
    const confirmed = window.confirm(
      `Are you sure you want to delete Semester ${sem.semesterNumber}? This will recalculate your cumulative CGPA.`
    );
    if (!confirmed) return;

    try {
      if (isGuest || !authService.getToken()) {
        guestStorage.deleteSemester(sem.semesterNumber);
        await loadSemesters();
      } else {
        const token = authService.getToken();
        const res = await fetch(`/api/records/semesters/${sem.id}`, {
          method: 'DELETE',
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok || res.status === 204 || res.status === 404) {
          await loadSemesters();
        } else {
          alert('Failed to delete semester. Please try again.');
        }
      }
    } catch {
      alert('Network error while deleting semester.');
    }
  };

  const handleClearAllHistory = async () => {
    const confirmed = window.confirm(
      'Are you sure you want to delete your entire academic progression history? All saved semesters will be permanently removed.'
    );
    if (!confirmed) return;

    try {
      if (isGuest || !authService.getToken()) {
        guestStorage.clearAll();
        await loadSemesters();
      } else {
        const token = authService.getToken();
        const res = await fetch('/api/records/history', {
          method: 'DELETE',
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok || res.status === 204) {
          await loadSemesters();
        } else {
          alert('Failed to clear history. Please try again.');
        }
      }
    } catch {
      alert('Network error while clearing history.');
    }
  };

  const cumulativeCgpa =
    semesters.length > 0
      ? (semesters.reduce((acc, s) => acc + Number(s.sgpa || 0), 0) / semesters.length).toFixed(2)
      : '0.00';

  const totalCredits = semesters.reduce((acc, s) => acc + (Number(s.totalCreditsEarned) || 0), 0);
  const degreeTargetCredits = 160.0;
  const progressPercent = Math.min(100, Math.round((totalCredits / degreeTargetCredits) * 100));

  return (
    <div className="space-y-8">
      {/* Metrics Row */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4 sm:gap-6">
        {/* Cumulative CGPA Card */}
        <div className="bg-white p-6 rounded-3xl border border-slate-200/90 shadow-xs relative overflow-hidden group">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-bold text-slate-400 uppercase tracking-wider">Cumulative CGPA</span>
            <div className="w-8 h-8 rounded-xl bg-indigo-50 text-indigo-600 flex items-center justify-center">
              <Award className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {cumulativeCgpa}
            </span>
            <span className="text-xs font-semibold text-slate-400">/ 10.00</span>
          </div>
          <div className="flex items-center gap-1.5 mt-3 text-xs font-semibold text-emerald-600">
            <TrendingUp className="w-3.5 h-3.5" />
            <span>Deterministic Java Average</span>
          </div>
        </div>

        {/* Percentage Equivalent Card */}
        <div className="bg-white p-6 rounded-3xl border border-slate-200/90 shadow-xs">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-bold text-slate-400 uppercase tracking-wider">Percentage Eqv.</span>
            <div className="w-8 h-8 rounded-xl bg-emerald-50 text-emerald-600 flex items-center justify-center">
              <Sparkles className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {(Number(cumulativeCgpa) * 10).toFixed(2)}%
            </span>
          </div>
          <p className="text-[11px] text-slate-400 mt-3 font-medium">Anna Univ Standard: CGPA × 10</p>
        </div>

        {/* Earned Credits & Degree Progress */}
        <div className="bg-white p-6 rounded-3xl border border-slate-200/90 shadow-xs space-y-2">
          <div className="flex items-center justify-between">
            <span className="text-xs font-bold text-slate-400 uppercase tracking-wider">Degree Credits</span>
            <div className="w-8 h-8 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center">
              <BookOpen className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1.5">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {totalCredits}
            </span>
            <span className="text-xs font-semibold text-slate-400">/ {degreeTargetCredits}</span>
          </div>

          <div className="w-full bg-slate-100 rounded-full h-2 mt-2 overflow-hidden">
            <div
              className="bg-indigo-600 h-2 rounded-full transition-all duration-500"
              style={{ width: `${progressPercent}%` }}
            />
          </div>
        </div>

        {/* Semesters Logged Card */}
        <div className="bg-white p-6 rounded-3xl border border-slate-200/90 shadow-xs">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-bold text-slate-400 uppercase tracking-wider">Semesters Logged</span>
            <div className="w-8 h-8 rounded-xl bg-purple-50 text-purple-600 flex items-center justify-center">
              <Calendar className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1.5">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {semesters.length}
            </span>
            <span className="text-xs font-semibold text-slate-400">Semesters</span>
          </div>
          <p className="text-[11px] text-slate-400 mt-3 font-medium">Verified Academic Timeline</p>
        </div>
      </div>

      {/* Target CGPA Simulator Planner */}
      <TargetCgpaPlanner currentCgpa={parseFloat(cumulativeCgpa)} totalCreditsEarned={totalCredits} />

      {/* Semester History Table */}
      <div className="bg-white rounded-3xl border border-slate-200/90 p-6 sm:p-8 shadow-xs space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="font-bold text-slate-900 text-lg sm:text-xl tracking-tight">
              Semester Progression History
            </h3>
            <p className="text-xs sm:text-sm text-slate-400 mt-0.5">
              Click any semester to expand courses, grades, and Rule D-21 subject details.
            </p>
          </div>
          {semesters.length > 0 && (
            <div className="flex items-center gap-2">
              <span className="text-xs font-bold px-3 py-1 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200/80">
                {semesters.length} Semesters Recorded
              </span>
              <button
                type="button"
                onClick={handleClearAllHistory}
                className="text-xs font-bold px-3 py-1 rounded-full bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 transition-colors flex items-center gap-1.5 shadow-2xs"
                title="Delete all saved semesters and academic history"
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Delete All History</span>
              </button>
            </div>
          )}
        </div>

        {semesters.length === 0 ? (
          <div className="text-center py-12 border-2 border-dashed border-slate-200 rounded-2xl p-8 space-y-3">
            <div className="w-12 h-12 rounded-2xl bg-indigo-50 text-indigo-600 flex items-center justify-center mx-auto">
              <Calendar className="w-6 h-6" />
            </div>
            <p className="text-sm font-semibold text-slate-700">No semester records saved yet</p>
            <p className="text-xs text-slate-400 max-w-sm mx-auto">
              Calculate an SGPA or upload marksheet images to automatically build your academic history.
            </p>
          </div>
        ) : (
          <div className="space-y-3">
            {semesters.map((sem, idx) => (
              <div
                key={idx}
                className="border border-slate-200/90 rounded-2xl overflow-hidden shadow-2xs transition-all"
              >
                <div
                  onClick={() => setExpandedSem(expandedSem === idx ? null : idx)}
                  className="p-4 sm:p-5 bg-slate-50/80 hover:bg-slate-100/60 cursor-pointer flex items-center justify-between transition-colors"
                >
                  <div className="flex flex-wrap items-center gap-3 sm:gap-4">
                    <span className="font-bold text-slate-900 text-sm sm:text-base">
                      Semester {sem.semesterNumber}
                    </span>
                    <span className="text-xs px-3 py-1 rounded-xl bg-indigo-100/80 text-indigo-800 font-extrabold font-mono shadow-2xs">
                      SGPA: {Number(sem.sgpa).toFixed(2)}
                    </span>
                    <span className="text-xs font-medium text-slate-500">
                      Credits: {sem.totalCreditsEarned} / {sem.totalCreditsRegistered}
                    </span>
                    {sem.hasArrears && (
                      <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-rose-100 text-rose-700">
                        <AlertTriangle className="w-3 h-3" /> {sem.arrearsCount} Backlog
                      </span>
                    )}
                  </div>

                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={(e) => handleDeleteSemester(e, sem)}
                      className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 transition-colors"
                      title={`Delete Semester ${sem.semesterNumber}`}
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                    <span className="text-xs font-semibold text-slate-400 hidden sm:inline">
                      {expandedSem === idx ? 'Collapse' : 'View Subjects'}
                    </span>
                    {expandedSem === idx ? (
                      <ChevronUp className="w-5 h-5 text-slate-500" />
                    ) : (
                      <ChevronDown className="w-5 h-5 text-slate-500" />
                    )}
                  </div>
                </div>

                {expandedSem === idx && sem.subjects && (
                  <div className="p-5 space-y-3 border-t border-slate-200/80 bg-white">
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                      {sem.subjects.map((sub: any, sIdx: number) => (
                        <div
                          key={sIdx}
                          className="flex items-center justify-between p-3 rounded-xl bg-slate-50/70 border border-slate-100"
                        >
                          <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                          <div className="flex items-center space-x-2 text-xs font-bold shrink-0 pl-2">
                            <span className="text-slate-400 font-mono">{sub.credits} C</span>
                            <span className="px-2.5 py-1 rounded-lg bg-white border border-slate-200 font-mono text-indigo-700 shadow-2xs">
                              {sub.grade}
                            </span>
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
};
