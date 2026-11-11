import React, { useState, useEffect, useMemo } from 'react';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import { apiUrl } from '../../config/api';
import { SubjectBadge } from '../common/SubjectBadge';
import { TargetCgpaPlanner } from './TargetCgpaPlanner';
import { AcademicReportModal } from './AcademicReportModal';
import { auditBacklogsAndRetakes } from '../../utils/backlogTracker';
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
  BarChart3,
  Layers,
  FileText,
  ShieldCheck,
  CheckCircle2,
} from 'lucide-react';

interface AcademicDashboardProps {
  isGuest?: boolean;
  onNavigateToCalculator?: () => void;
}

export const AcademicDashboard: React.FC<AcademicDashboardProps> = ({
  isGuest = false,
  onNavigateToCalculator,
}) => {
  const [semesters, setSemesters] = useState<any[]>([]);
  const [, setLoading] = useState(true);
  const [expandedSem, setExpandedSem] = useState<number | null>(null);
  const [showReportModal, setShowReportModal] = useState(false);
  const currentUser = authService.getUser();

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
        const res = await fetch(apiUrl('/api/records/semesters'), {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok) {
          const data = await res.json();
          // If backend returns semesters with subjects, use them; also check guest storage as local backup
          const localSemesters = guestStorage.getSemesters();
          const enriched = data.map((dSem: any) => {
            if (dSem.subjects && dSem.subjects.length > 0) return dSem;
            const matchLocal = localSemesters.find((l) => l.semesterNumber === dSem.semesterNumber);
            return matchLocal ? { ...dSem, subjects: matchLocal.subjects } : dSem;
          });
          setSemesters(enriched);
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
        const res = await fetch(apiUrl(`/api/records/semesters/${sem.id}`), {
          method: 'DELETE',
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok || res.status === 204 || res.status === 404) {
          guestStorage.deleteSemester(sem.semesterNumber);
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
        const res = await fetch(apiUrl('/api/records/history'), {
          method: 'DELETE',
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.ok || res.status === 204) {
          guestStorage.clearAll();
          await loadSemesters();
        } else {
          alert('Failed to clear history. Please try again.');
        }
      }
    } catch {
      alert('Network error while clearing history.');
    }
  };

  // Run comprehensive cross-semester backlog and retake audit
  const auditResult = useMemo(() => {
    const defaultReg = semesters[0]?.regulationYear || semesters[0]?.regulation || '2021';
    return auditBacklogsAndRetakes(semesters, defaultReg);
  }, [semesters]);

  const cumulativeCgpa = auditResult.weightedCgpa.toFixed(2);
  const totalCredits = auditResult.totalCreditsEarned;
  const degreeTargetCredits = 160.0;
  const progressPercent = Math.min(100, Math.round((totalCredits / degreeTargetCredits) * 100));

  // Determine highest semester SGPA
  const sortedBySgpa = [...semesters].sort((a, b) => Number(b.sgpa || 0) - Number(a.sgpa || 0));
  const highestSgpa = sortedBySgpa[0]?.sgpa != null ? Number(sortedBySgpa[0].sgpa).toFixed(2) : '-';

  return (
    <div className="space-y-7">
      {/* Metrics Row */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5 sm:gap-4">
        {/* Cumulative CGPA Card */}
        <div className="bg-white p-5 rounded-3xl border border-slate-200/90 shadow-2xs">
          <div className="flex items-center justify-between mb-1.5">
            <span className="text-xs font-bold text-slate-500 uppercase tracking-wider">Cumulative CGPA</span>
            <div className="w-8 h-8 rounded-xl bg-indigo-50 text-indigo-600 flex items-center justify-center">
              <Award className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {cumulativeCgpa}
            </span>
            <span className="text-xs font-semibold text-slate-400 font-mono">/ 10.00</span>
          </div>
          <div className="flex items-center gap-1.5 mt-2 text-xs font-semibold text-emerald-600">
            <TrendingUp className="w-3.5 h-3.5" />
            <span>Weighted Degree CGPA</span>
          </div>
        </div>

        {/* Percentage Equivalent Card */}
        <div className="bg-white p-5 rounded-3xl border border-slate-200/90 shadow-2xs">
          <div className="flex items-center justify-between mb-1.5">
            <span className="text-xs font-bold text-slate-500 uppercase tracking-wider">Percentage Eqv.</span>
            <div className="w-8 h-8 rounded-xl bg-emerald-50 text-emerald-600 flex items-center justify-center">
              <Sparkles className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {auditResult.percentageEquivalent.toFixed(2)}%
            </span>
          </div>
          <p className="text-[11px] text-slate-400 mt-2 font-medium">Anna Univ Standard: CGPA × 10</p>
        </div>

        {/* Earned Credits & Degree Progress */}
        <div className="bg-white p-5 rounded-3xl border border-slate-200/90 shadow-2xs space-y-2">
          <div className="flex items-center justify-between">
            <span className="text-xs font-bold text-slate-500 uppercase tracking-wider">Degree Credits</span>
            <div className="w-8 h-8 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center">
              <BookOpen className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1.5">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {totalCredits}
            </span>
            <span className="text-xs font-semibold text-slate-400 font-mono">/ {degreeTargetCredits} Target</span>
          </div>

          <div className="w-full bg-slate-100 rounded-full h-1.5 mt-1 overflow-hidden">
            <div
              className="bg-indigo-600 h-1.5 rounded-full transition-all duration-500"
              style={{ width: `${progressPercent}%` }}
            />
          </div>
        </div>

        {/* Semesters & Standing Card */}
        <div className="bg-white p-5 rounded-3xl border border-slate-200/90 shadow-2xs">
          <div className="flex items-center justify-between mb-1.5">
            <span className="text-xs font-bold text-slate-500 uppercase tracking-wider">Academic Standing</span>
            <div className="w-8 h-8 rounded-xl bg-violet-50 text-violet-600 flex items-center justify-center">
              <Calendar className="w-4 h-4" />
            </div>
          </div>
          <div className="flex items-baseline gap-1.5">
            <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono tracking-tight">
              {semesters.length}
            </span>
            <span className="text-xs font-semibold text-slate-400">
              {semesters.length === 1 ? 'Semester' : 'Semesters'}
            </span>
          </div>
          <div className="flex items-center gap-2 mt-2 text-[11px] text-slate-500">
            <span>Peak: <strong className="text-slate-800 font-mono">{highestSgpa}</strong></span>
            <span>•</span>
            <span className={auditResult.pendingCount > 0 ? 'text-rose-600 font-bold' : 'text-emerald-600 font-semibold'}>
              {auditResult.pendingCount > 0 ? `${auditResult.pendingCount} Pending Arrears` : 'Zero Active Arrears'}
            </span>
          </div>
        </div>
      </div>

      {/* Top Action Ribbon: Report Download & Status */}
      {semesters.length > 0 && (
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 bg-slate-50 border border-slate-200/90 rounded-2xl p-4 shadow-2xs">
          <div className="flex items-center space-x-2.5">
            <div className="w-8 h-8 rounded-xl bg-white border border-slate-200 flex items-center justify-center text-indigo-600">
              <FileText className="w-4 h-4" />
            </div>
            <div>
              <p className="text-xs font-bold text-slate-800">
                Academic Performance Report Ready
              </p>
              <p className="text-[11px] text-slate-500">
                Generate an unofficial printable summary with semester-by-semester courses, grades, and backlog audit.
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={() => setShowReportModal(true)}
            className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold rounded-xl transition shadow-xs flex items-center justify-center gap-1.5"
          >
            <FileText className="w-3.5 h-3.5" />
            <span>Generate Academic Report</span>
          </button>
        </div>
      )}

      {/* Interactive SGPA Progression Chart */}
      {semesters.length > 0 && (
        <div className="bg-white rounded-3xl border border-slate-200/90 p-6 sm:p-7 shadow-xs space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 border-b border-slate-100 pb-3">
            <div className="flex items-center space-x-2.5">
              <div className="w-9 h-9 rounded-xl bg-indigo-50 border border-indigo-200/80 flex items-center justify-center text-indigo-600">
                <BarChart3 className="w-4 h-4" />
              </div>
              <div>
                <h3 className="font-bold text-slate-900 text-base sm:text-lg">
                  Semester SGPA Progression
                </h3>
                <p className="text-xs text-slate-500">
                  Performance across semesters on the Anna University 10-point scale.
                </p>
              </div>
            </div>

            <div className="flex items-center gap-3 text-xs text-slate-500">
              <span className="flex items-center gap-1.5">
                <span className="w-2.5 h-2.5 rounded-sm bg-indigo-600" /> SGPA
              </span>
              <span className="flex items-center gap-1.5">
                <span className="w-2.5 h-0.5 bg-emerald-500" /> Avg CGPA ({cumulativeCgpa})
              </span>
            </div>
          </div>

          {/* SVG Bar Chart */}
          <div className="pt-2">
            <div className="h-48 sm:h-56 flex items-end gap-3 sm:gap-6 px-2 sm:px-6 relative border-b border-slate-200">
              {/* Average reference line */}
              <div
                className="absolute left-0 right-0 border-t-2 border-dashed border-emerald-400 z-10 pointer-events-none"
                style={{ bottom: `${(Number(cumulativeCgpa) / 10) * 100}%` }}
              >
                <span className="absolute right-2 -top-5 text-[10px] font-bold text-emerald-700 bg-emerald-50 px-1.5 py-0.5 rounded border border-emerald-200 font-mono">
                  CGPA: {cumulativeCgpa}
                </span>
              </div>

              {semesters.map((sem, sIdx) => {
                const sgpaVal = Number(sem.sgpa || 0);
                const heightPercent = Math.max(5, Math.min(100, (sgpaVal / 10) * 100));
                return (
                  <div
                    key={sIdx}
                    className="flex-1 flex flex-col items-center h-full justify-end group relative"
                  >
                    {/* Tooltip on Hover */}
                    <div className="absolute -top-12 opacity-0 group-hover:opacity-100 transition-opacity bg-slate-900 text-white text-[11px] rounded-lg px-2.5 py-1 pointer-events-none whitespace-nowrap z-20 shadow-md">
                      <p className="font-bold font-mono">SGPA: {sgpaVal.toFixed(2)}</p>
                      <p className="text-[10px] text-slate-300">Credits: {sem.totalCreditsEarned}</p>
                    </div>

                    {/* Bar */}
                    <div
                      className={`w-full max-w-[48px] rounded-t-xl transition-all duration-300 relative ${
                        sem.hasArrears
                          ? 'bg-rose-400 hover:bg-rose-500'
                          : 'bg-indigo-600 hover:bg-indigo-700'
                      }`}
                      style={{ height: `${heightPercent}%` }}
                    >
                      <span className="absolute top-1 left-0 right-0 text-center text-[10px] font-mono font-bold text-white hidden sm:block">
                        {sgpaVal.toFixed(2)}
                      </span>
                    </div>

                    {/* Label */}
                    <span className="text-[11px] font-bold text-slate-600 mt-2 truncate w-full text-center">
                      Sem {sem.semesterNumber}
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}

      {/* Smart Backlog & Retake Tracker Section */}
      {semesters.length > 0 && (
        <div className="bg-white rounded-3xl border border-slate-200/90 p-6 sm:p-7 shadow-xs space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 border-b border-slate-100 pb-3">
            <div className="flex items-center space-x-2.5">
              <div className="w-9 h-9 rounded-xl bg-indigo-50 border border-indigo-200/80 flex items-center justify-center text-indigo-600">
                <ShieldCheck className="w-4 h-4" />
              </div>
              <div>
                <h3 className="font-bold text-slate-900 text-base sm:text-lg">
                  Smart Backlog & Retake Tracker
                </h3>
                <p className="text-xs text-slate-500">
                  Tracks arrear attempts, retaken courses, and clearance semesters while preserving historical attempts.
                </p>
              </div>
            </div>

            <div className="flex items-center gap-2">
              <span className={`text-xs font-bold px-3 py-1 rounded-full border ${
                auditResult.pendingCount > 0
                  ? 'bg-rose-50 text-rose-700 border-rose-200'
                  : 'bg-emerald-50 text-emerald-700 border-emerald-200'
              }`}>
                {auditResult.pendingCount} Pending
              </span>
              <span className="text-xs font-bold px-3 py-1 rounded-full bg-slate-100 text-slate-700 border border-slate-200">
                {auditResult.clearedCount} Cleared
              </span>
            </div>
          </div>

          {auditResult.allBacklogs.length === 0 ? (
            <div className="p-4 rounded-2xl bg-emerald-50/50 border border-emerald-200 text-xs text-emerald-800 flex items-center gap-2.5">
              <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
              <span className="font-medium">
                No backlogs recorded! All registered subjects passed on first attempt.
              </span>
            </div>
          ) : (
            <div className="border border-slate-200 rounded-2xl overflow-hidden shadow-2xs divide-y divide-slate-100">
              <table className="w-full text-left text-xs border-collapse">
                <thead>
                  <tr className="bg-slate-50 text-[10px] font-bold text-slate-500 uppercase tracking-wider border-b border-slate-200">
                    <th className="py-2.5 px-4">Course Details (Rule D-21)</th>
                    <th className="py-2.5 px-4 text-center">First Attempt</th>
                    <th className="py-2.5 px-4 text-center">Latest Attempt</th>
                    <th className="py-2.5 px-4 text-center">Attempts</th>
                    <th className="py-2.5 px-4 text-right">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 font-medium">
                  {auditResult.allBacklogs.map((b, idx) => (
                    <tr key={idx} className="hover:bg-slate-50/50">
                      <td className="py-3 px-4">
                        <SubjectBadge subjectCode={b.subjectCode} subjectName={b.subjectName} />
                      </td>
                      <td className="py-3 px-4 text-center font-mono">
                        Sem {b.originalSemester} ({b.originalGrade})
                      </td>
                      <td className="py-3 px-4 text-center font-mono">
                        {b.isCleared ? (
                          <span className="text-emerald-700 font-bold">
                            Sem {b.clearedSemester} ({b.latestGrade})
                          </span>
                        ) : (
                          <span className="text-rose-700 font-bold">
                            Sem {b.latestSemester} ({b.latestGrade})
                          </span>
                        )}
                      </td>
                      <td className="py-3 px-4 text-center font-mono font-bold">
                        {b.totalAttempts}
                      </td>
                      <td className="py-3 px-4 text-right">
                        {b.isCleared ? (
                          <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-emerald-100 text-emerald-800">
                            <CheckCircle2 className="w-3 h-3" /> Cleared
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-rose-100 text-rose-800">
                            <AlertTriangle className="w-3 h-3" /> Pending Arrear
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {/* Target CGPA Simulator Planner */}
      <TargetCgpaPlanner currentCgpa={parseFloat(cumulativeCgpa)} totalCreditsEarned={totalCredits} />

      {/* Semester History Table */}
      <div className="bg-white rounded-3xl border border-slate-200/90 p-6 sm:p-7 shadow-xs space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 pb-4">
          <div className="flex items-center space-x-2.5">
            <div className="w-9 h-9 rounded-xl bg-slate-100 text-slate-700 flex items-center justify-center">
              <Layers className="w-4 h-4" />
            </div>
            <div>
              <h3 className="font-bold text-slate-900 text-base sm:text-lg">
                Semester Records & Progression
              </h3>
              <p className="text-xs text-slate-500">
                Click any semester to view official course titles, grades, and Rule D-21 paired codes.
              </p>
            </div>
          </div>

          {semesters.length > 0 && (
            <div className="flex items-center gap-2">
              <span className="text-xs font-bold px-3 py-1 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200/80">
                {semesters.length} Semesters Recorded
              </span>
              <button
                type="button"
                onClick={handleClearAllHistory}
                aria-label="Delete all saved semester records"
                className="text-xs font-bold px-3 py-1 rounded-full bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 transition-colors flex items-center gap-1.5 shadow-2xs"
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Delete History</span>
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
              Upload marksheet documents or use the manual SGPA calculator to start tracking your academic journey.
            </p>
            {onNavigateToCalculator && (
              <button
                type="button"
                onClick={onNavigateToCalculator}
                className="mt-3 px-4 py-2 text-xs font-bold text-white bg-indigo-600 hover:bg-indigo-700 rounded-xl transition-colors shadow-2xs"
              >
                Open Calculator
              </button>
            )}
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
                  tabIndex={0}
                  role="button"
                  aria-expanded={expandedSem === idx}
                  aria-label={`Toggle details for Semester ${sem.semesterNumber}`}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      setExpandedSem(expandedSem === idx ? null : idx);
                    }
                  }}
                  className="p-4 sm:p-4.5 bg-slate-50/70 hover:bg-slate-100/70 cursor-pointer flex items-center justify-between transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500"
                >
                  <div className="flex flex-wrap items-center gap-3 sm:gap-4">
                    <span className="font-bold text-slate-900 text-sm sm:text-base">
                      Semester {sem.semesterNumber}
                    </span>
                    <span className="text-xs px-2.5 py-0.5 rounded-lg bg-indigo-100 text-indigo-900 font-extrabold font-mono shadow-2xs">
                      SGPA: {Number(sem.sgpa).toFixed(2)}
                    </span>
                    <span className="text-xs font-medium text-slate-500 font-mono">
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
                      aria-label={`Delete record for Semester ${sem.semesterNumber}`}
                      className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 transition-colors"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                    <span className="text-xs font-semibold text-slate-500 hidden sm:inline">
                      {expandedSem === idx ? 'Collapse' : 'View Subjects'}
                    </span>
                    {expandedSem === idx ? (
                      <ChevronUp className="w-4 h-4 text-slate-500" />
                    ) : (
                      <ChevronDown className="w-4 h-4 text-slate-500" />
                    )}
                  </div>
                </div>

                {expandedSem === idx && sem.subjects && (
                  <div className="p-4 sm:p-5 space-y-3 border-t border-slate-200/80 bg-white">
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
                      {sem.subjects.map((sub: any, sIdx: number) => (
                        <div
                          key={sIdx}
                          className="flex items-center justify-between p-2.5 rounded-xl bg-slate-50 border border-slate-100"
                        >
                          <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                          <div className="flex items-center space-x-2 text-xs font-bold shrink-0 pl-2">
                            <span className="text-slate-500 font-mono">{sub.credits} C</span>
                            <span className="px-2 py-0.5 rounded-lg bg-white border border-slate-200 font-mono text-indigo-700 shadow-2xs font-bold">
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

      {/* Academic Performance Report Modal */}
      <AcademicReportModal
        isOpen={showReportModal}
        onClose={() => setShowReportModal(false)}
        semesters={semesters}
        auditResult={auditResult}
        currentUser={currentUser}
        isGuest={isGuest}
      />
    </div>
  );
};
