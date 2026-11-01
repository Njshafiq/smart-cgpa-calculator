import React, { useState, useEffect } from 'react';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import { SubjectBadge } from '../common/SubjectBadge';
import { TargetCgpaPlanner } from './TargetCgpaPlanner';
import { Award, BookOpen, TrendingUp, Calendar, ChevronDown, ChevronUp } from 'lucide-react';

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

  const cumulativeCgpa = semesters.length > 0
    ? (semesters.reduce((acc, s) => acc + Number(s.sgpa || 0), 0) / semesters.length).toFixed(2)
    : '0.00';

  const totalCredits = semesters.reduce((acc, s) => acc + (Number(s.totalCreditsEarned) || 0), 0);

  return (
    <div className="space-y-6">
      {/* Metrics Row */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm space-y-1">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-500 uppercase tracking-wider">Cumulative CGPA</span>
            <Award className="w-5 h-5 text-indigo-600" />
          </div>
          <span className="text-3xl font-black text-slate-900 block">{cumulativeCgpa}</span>
          <span className="text-xs font-semibold text-emerald-600 flex items-center gap-1">
            <TrendingUp className="w-3.5 h-3.5" /> Out of 10.00
          </span>
        </div>

        <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm space-y-1">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-500 uppercase tracking-wider">Percentage Eqv.</span>
            <Award className="w-5 h-5 text-emerald-600" />
          </div>
          <span className="text-3xl font-black text-slate-900 block">
            {(Number(cumulativeCgpa) * 10).toFixed(2)}%
          </span>
          <span className="text-xs text-slate-400">Formula: CGPA × 10</span>
        </div>

        <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm space-y-1">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-500 uppercase tracking-wider">Earned Credits</span>
            <BookOpen className="w-5 h-5 text-blue-600" />
          </div>
          <span className="text-3xl font-black text-slate-900 block">{totalCredits}</span>
          <span className="text-xs text-slate-400">Degree Target: 160.0</span>
        </div>

        <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm space-y-1">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-500 uppercase tracking-wider">Semesters Saved</span>
            <Calendar className="w-5 h-5 text-purple-600" />
          </div>
          <span className="text-3xl font-black text-slate-900 block">{semesters.length}</span>
          <span className="text-xs text-slate-400">Anna University History</span>
        </div>
      </div>

      {/* Target CGPA Simulator */}
      <TargetCgpaPlanner
        currentCgpa={parseFloat(cumulativeCgpa)}
        totalCreditsEarned={totalCredits}
      />

      {/* Semester History Table */}
      <div className="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-4">
        <h3 className="font-bold text-slate-800 text-lg">Semester-by-Semester Progression</h3>

        {semesters.length === 0 ? (
          <div className="text-center py-8 text-slate-400 text-sm">
            No semester records saved yet. Calculate an SGPA or upload a marksheet to begin tracking.
          </div>
        ) : (
          <div className="space-y-3">
            {semesters.map((sem, idx) => (
              <div key={idx} className="border border-slate-200 rounded-xl overflow-hidden">
                <div
                  onClick={() => setExpandedSem(expandedSem === idx ? null : idx)}
                  className="p-4 bg-slate-50 hover:bg-slate-100/70 cursor-pointer flex items-center justify-between transition"
                >
                  <div className="flex items-center space-x-4">
                    <span className="font-bold text-slate-800 text-sm">
                      Semester {sem.semesterNumber}
                    </span>
                    <span className="text-xs px-2.5 py-0.5 rounded bg-indigo-100 text-indigo-800 font-bold">
                      SGPA: {Number(sem.sgpa).toFixed(2)}
                    </span>
                    <span className="text-xs text-slate-500">
                      Credits: {sem.totalCreditsEarned} / {sem.totalCreditsRegistered}
                    </span>
                  </div>
                  <div>
                    {expandedSem === idx ? (
                      <ChevronUp className="w-4 h-4 text-slate-500" />
                    ) : (
                      <ChevronDown className="w-4 h-4 text-slate-500" />
                    )}
                  </div>
                </div>

                {expandedSem === idx && sem.subjects && (
                  <div className="p-4 space-y-2 border-t border-slate-200 bg-white">
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                      {sem.subjects.map((sub: any, sIdx: number) => (
                        <div key={sIdx} className="flex items-center justify-between p-2 rounded-lg bg-slate-50 border border-slate-100">
                          <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                          <div className="flex items-center space-x-2 text-xs font-bold">
                            <span className="text-slate-500">{sub.credits} Cred</span>
                            <span className="px-2 py-0.5 rounded bg-white border text-indigo-700">{sub.grade}</span>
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
