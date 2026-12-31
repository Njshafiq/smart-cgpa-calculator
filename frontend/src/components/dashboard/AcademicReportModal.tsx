import React, { useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { SubjectBadge } from '../common/SubjectBadge';
import { useModalFocus } from '../common/useModalFocus';
import { BacklogAuditResult } from '../../utils/backlogTracker';
import {
  Printer,
  X,
  GraduationCap,
  Calendar,
  CheckCircle2,
  ShieldCheck,
  FileText,
} from 'lucide-react';

interface AcademicReportModalProps {
  isOpen: boolean;
  onClose: () => void;
  semesters: any[];
  auditResult: BacklogAuditResult;
  currentUser?: any;
  isGuest?: boolean;
}

export const AcademicReportModal: React.FC<AcademicReportModalProps> = ({
  isOpen,
  onClose,
  semesters,
  auditResult,
  currentUser,
  isGuest = false,
}) => {
  const reportRef = useRef<HTMLDivElement>(null);
  const dialogRef = useModalFocus<HTMLDivElement>(isOpen, onClose);

  // Print isolation: while the report is open, mark <body> so print CSS can
  // display:none the whole app (the report itself is portalled to <body>).
  // The old visibility:hidden trick left the hidden app occupying layout
  // height, which paginated into blank pages, and ancestors with
  // backdrop-filter/overflow could offset or clip the absolute report.
  useEffect(() => {
    if (!isOpen) return;
    document.body.classList.add('academic-report-open');
    return () => document.body.classList.remove('academic-report-open');
  }, [isOpen]);

  if (!isOpen) return null;

  const handlePrint = () => {
    window.print();
  };

  // Extract student and institution metadata from user profile or semester records
  // Metadata may live on any semester record (extraction saves branch /
  // degree / period per semester), not only the first.
  const firstWith = (keys: string[]) => {
    for (const sem of semesters) {
      for (const k of keys) {
        if (sem?.[k]) return sem[k];
      }
    }
    return undefined;
  };
  const studentName = currentUser?.fullName || firstWith(['studentName']) || 'Guest Student';
  const registerNumber = currentUser?.registerNumber || firstWith(['registerNumber']) || 'Guest Session (Local)';
  const degree = currentUser?.degree || firstWith(['degree']) || 'B.E. / B.Tech';
  const department = currentUser?.department || firstWith(['departmentName', 'department', 'branch']) || 'Engineering & Technology';
  const college = currentUser?.college || firstWith(['institutionName', 'college']) || 'Anna University Affiliated / Autonomous Institution';
  const regulation = currentUser?.regulation || firstWith(['regulationYear', 'regulation']) || '2021';
  const summaries = auditResult.semesterSummaries || [];
  const generatedDate = new Date().toLocaleDateString('en-US', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });

  return createPortal(
    <div
      ref={dialogRef}
      role="dialog"
      aria-modal="true"
      aria-labelledby="report-modal-title"
      id="academic-report-print-root"
      className="fixed inset-0 z-50 flex items-center justify-center p-3 sm:p-6 bg-slate-900/70 backdrop-blur-sm overflow-y-auto"
    >
      <div className="academic-report-card modal-glass rounded-3xl shadow-2xl max-w-4xl w-full max-h-[92vh] flex flex-col overflow-hidden border border-slate-200 dark:border-slate-700">
        {/* Top Modal Controls (Hidden in Print) */}
        <div className="px-6 py-4 border-b border-slate-100 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/70 print:hidden">
          <div className="flex items-center space-x-2.5">
            <div className="w-9 h-9 rounded-xl bg-amber-50 dark:bg-amber-950/50 border border-amber-200 dark:border-amber-800 flex items-center justify-center text-amber-600 dark:text-amber-400">
              <FileText className="w-5 h-5" />
            </div>
            <div>
              <h3 id="report-modal-title" className="text-base font-bold text-slate-900 dark:text-slate-100">
                Academic Performance Report
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Generated from verified semester records • Ready for PDF export & printing
              </p>
            </div>
          </div>

          <div className="flex items-center space-x-2">
            <button
              type="button"
              onClick={handlePrint}
              className="px-4 py-2.5 min-h-[44px] bg-amber-600 hover:bg-amber-700 text-white text-xs font-bold rounded-xl transition shadow-xs flex items-center gap-1.5"
            >
              <Printer className="w-3.5 h-3.5" />
              <span>Print / Save as PDF</span>
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="Close report dialog"
              className="w-10 h-10 shrink-0 flex items-center justify-center text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white rounded-xl hover:bg-slate-200 dark:hover:bg-slate-700 transition"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Report Printable Body */}
        <div ref={reportRef} className="academic-report-body p-6 sm:p-10 overflow-y-auto space-y-8 print:p-0 print:overflow-visible">
          {/* Header & Watermark */}
          <div className="border-b-2 border-slate-900 pb-5 space-y-3">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex items-center space-x-3">
                <div className="academic-report-logo w-12 h-12 rounded-2xl bg-amber-600 text-white flex items-center justify-center font-bold shrink-0">
                  <GraduationCap className="w-7 h-7" />
                </div>
                <div>
                  <h1 className="text-2xl font-black text-slate-900 dark:text-slate-100 tracking-tight">
                    Smart CGPA <span className="text-amber-600 dark:text-amber-400">Engine</span>
                  </h1>
                  <p className="text-xs font-bold text-slate-500 dark:text-slate-400 uppercase tracking-wider">
                    Academic Intelligence & Cumulative Progress Tracker
                  </p>
                </div>
              </div>

              <div className="text-left sm:text-right">
                <span className="inline-block text-[11px] font-extrabold uppercase px-3 py-1 rounded-full bg-slate-100 dark:bg-slate-800 text-slate-800 dark:text-slate-200 border border-slate-300 dark:border-slate-600">
                  Unofficial Student Academic Report
                </span>
                <p className="text-[11px] text-slate-400 dark:text-slate-500 mt-1 font-mono">Generated: {generatedDate}</p>
              </div>
            </div>
          </div>

          {/* Student Profile Card */}
          <div className="academic-report-profile bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 rounded-2xl p-5 grid grid-cols-2 md:grid-cols-3 gap-4 text-xs">
            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Student Name
              </span>
              <span className="font-bold text-slate-900 dark:text-slate-100 text-sm">{studentName}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Register Number
              </span>
              <span className="font-mono font-bold text-slate-900 dark:text-slate-100 text-sm">{registerNumber}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Program & Degree
              </span>
              <span className="font-semibold text-slate-800 dark:text-slate-200">{degree} ({department})</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Institution / College
              </span>
              <span className="font-semibold text-slate-800 dark:text-slate-200">{college}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Academic Regulation
              </span>
              <span className="font-bold text-amber-700 dark:text-amber-300">Anna University Regulation {regulation}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500 block mb-0.5">
                Account Status
              </span>
              <span className="font-semibold text-slate-800 dark:text-slate-200">
                {isGuest ? 'Guest Session (Client Storage)' : 'Verified Registered Student'}
              </span>
            </div>
          </div>

          {/* Executive Performance Summary Metrics */}
          <div className="academic-report-metrics grid grid-cols-2 sm:grid-cols-4 gap-3">
            <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-700 bg-amber-50/50 dark:bg-amber-950/40">
              <span className="text-[10px] font-bold uppercase tracking-wider text-amber-700 dark:text-amber-300 block mb-1">
                Cumulative CGPA
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-amber-950 dark:text-amber-200 font-mono">
                  {auditResult.weightedCgpa !== null ? auditResult.weightedCgpa.toFixed(2) : '—'}
                </span>
                <span className="text-xs text-amber-500 dark:text-amber-400 font-mono">/ 10.00</span>
              </div>
              <span className="text-[10px] text-amber-600 dark:text-amber-400 block mt-1 font-medium">
                Weighted Academic CGPA
              </span>
            </div>

            <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-700 bg-emerald-50/50 dark:bg-emerald-950/40">
              <span className="text-[10px] font-bold uppercase tracking-wider text-emerald-700 dark:text-emerald-300 block mb-1">
                Percentage Eqv.
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-emerald-950 dark:text-emerald-200 font-mono">
                  {auditResult.percentageEquivalent !== null ? `${auditResult.percentageEquivalent.toFixed(2)}%` : '—'}
                </span>
              </div>
              <span className="text-[10px] text-emerald-600 dark:text-emerald-400 block mt-1 font-medium">
                Standard: CGPA × 10
              </span>
            </div>

            <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/70">
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400 block mb-1">
                Degree Credits
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-slate-900 dark:text-slate-100 font-mono">
                  {auditResult.totalCreditsEarned}
                </span>
                <span className="text-xs font-semibold text-slate-600 dark:text-slate-400">of {auditResult.totalCreditsRegistered} registered credits</span>
              </div>
              <span className="text-[10px] text-slate-500 dark:text-slate-400 block mt-1 font-medium">
                Earned Degree Credits
              </span>
            </div>

            <div
              className={`p-4 rounded-xl border ${
                auditResult.pendingCount > 0
                  ? 'border-rose-200 dark:border-rose-800 bg-rose-50/60 dark:bg-rose-950/50 text-rose-950 dark:text-rose-200'
                  : 'border-emerald-200 dark:border-emerald-800 bg-emerald-50/40 dark:bg-emerald-950/50 text-emerald-950 dark:text-emerald-200'
              }`}
            >
              <span
                className={`text-[10px] font-bold uppercase tracking-wider block mb-1 ${
                  auditResult.pendingCount > 0 ? 'text-rose-700 dark:text-rose-300' : 'text-emerald-700 dark:text-emerald-300'
                }`}
              >
                Backlog Standing
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-2xl font-black font-mono">
                  {auditResult.pendingCount > 0 ? `${auditResult.pendingCount} Pending` : 'All Cleared'}
                </span>
              </div>
              <span className="text-[10px] block mt-1">
                {auditResult.pendingCount > 0
                  ? auditResult.clearedCount > 0
                    ? `${auditResult.clearedCount} Arrear(s) Cleared`
                    : 'Active backlog — clear to raise CGPA'
                  : auditResult.clearedCount > 0
                    ? `${auditResult.clearedCount} Arrear(s) Cleared`
                    : 'Zero Active Arrears'}
              </span>
            </div>
          </div>

          {/* Semester-by-Semester Tables */}
          <div className="space-y-6">
            <h2 className="text-base font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2 border-b border-slate-200 dark:border-slate-700 pb-2">
              <Calendar className="w-4 h-4 text-amber-600 dark:text-amber-400" />
              <span>Semester Performance Breakdown</span>
            </h2>

            {semesters.map((sem, sIdx) => {
              const summary = summaries.find((x) => x.semesterNumber === Number(sem.semesterNumber));
              const semSubjects = summary ? summary.subjects : sem.subjects || [];
              const semSgpa = summary?.historicalSgpa != null ? summary.historicalSgpa.toFixed(2) : sem.sgpa != null ? Number(sem.sgpa).toFixed(2) : '—';
              const adjustedSgpa = summary?.adjustedSgpa;
              const examPeriod = summary?.examinationPeriod || sem.examinationPeriod;
              return (
                <div key={sIdx} className="academic-report-semester border border-slate-200 dark:border-slate-700 rounded-xl overflow-hidden">
                  {/* Semester Bar */}
                  <div className="academic-report-semester-head px-4 py-3 bg-slate-100 dark:bg-slate-800 flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 dark:border-slate-700">
                    <div className="flex items-center gap-3">
                      <span className="font-bold text-slate-900 dark:text-slate-100 text-sm">
                        Semester {sem.semesterNumber}
                      </span>
                      <span className="text-xs px-2.5 py-0.5 rounded-lg bg-amber-100 dark:bg-amber-900/50 font-extrabold font-mono text-amber-800 dark:text-amber-300">
                        SGPA: {semSgpa}
                      </span>
                      {adjustedSgpa != null && adjustedSgpa.toFixed(2) !== semSgpa && (
                        <span className="text-xs px-2.5 py-0.5 rounded-lg bg-emerald-100 dark:bg-emerald-900/50 font-extrabold font-mono text-emerald-800 dark:text-emerald-300">
                          Adjusted SGPA: {adjustedSgpa.toFixed(2)}
                        </span>
                      )}
                      {examPeriod && (
                        <span className="text-xs text-slate-500 dark:text-slate-400">{examPeriod}</span>
                      )}
                    </div>

                    <div className="flex items-center gap-3 text-xs text-slate-600 dark:text-slate-400 font-mono">
                      <span>Credits Earned: {summary ? summary.creditsEarned : sem.totalCreditsEarned} / {summary ? summary.creditsRegistered : sem.totalCreditsRegistered}</span>
                      <span>Regulation: R-{sem.regulationYear || regulation}</span>
                    </div>
                  </div>

                  {/* Course Records Table */}
                  <table className="academic-report-table w-full text-left text-xs border-collapse">
                    <thead>
                      <tr className="bg-slate-50 dark:bg-slate-800/70 text-[10px] font-bold text-slate-500 dark:text-slate-400 uppercase tracking-wider border-b border-slate-200 dark:border-slate-700">
                        <th className="py-2 px-3 w-28">Subject Code</th>
                        <th className="py-2 px-3">Official Subject Title (Rule D-21)</th>
                        <th className="py-2 px-2 text-center w-[76px]">Credits</th>
                        <th className="py-2 px-3 text-center w-16">Grade</th>
                        <th className="py-2 px-3 text-right w-[84px]">Status</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800 font-medium">
                      {semSubjects.length === 0 && (
                        <tr>
                          <td colSpan={5} className="py-3 px-3 text-slate-500 dark:text-slate-400">
                            No subjects recorded for this semester.
                          </td>
                        </tr>
                      )}
                      {semSubjects.map((sub: any, cIdx: number) => {
                        const isFail = ['RA', 'U', 'SA', 'W', 'WD', 'WC', 'AB', 'FAIL'].includes((sub.grade || '').toUpperCase());
                        return (
                          <tr key={cIdx} className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                            <td className="py-2 px-3 font-mono font-bold text-amber-700 dark:text-amber-300">
                              {sub.subjectCode}
                            </td>
                            <td className="py-2 px-3 text-slate-800 dark:text-slate-200 font-medium">
                              {sub.subjectName || sub.subjectCode || '—'}
                            </td>
                            <td className="py-2 px-3 text-center font-mono font-bold text-slate-700 dark:text-slate-300">
                              {Number.isFinite(Number(sub.credits)) ? Number(sub.credits).toFixed(1) : '—'}
                            </td>
                            <td className="py-2 px-3 text-center font-mono font-bold">
                              <span
                                className={`academic-report-pill ${isFail ? 'academic-report-pill-fail' : ''} px-2 py-0.5 rounded text-[11px] ${
                                  isFail
                                    ? 'bg-rose-100 dark:bg-rose-900/50 text-rose-800 dark:text-rose-300'
                                    : 'bg-slate-100 dark:bg-slate-800 text-slate-800 dark:text-slate-200'
                                }`}
                              >
                                {sub.grade}
                              </span>
                            </td>
                            <td className="py-2 px-3 text-right">
                              {isFail ? (
                                <span className="text-[10px] font-bold text-rose-700 dark:text-rose-300">Arrear</span>
                              ) : (
                                <span className="text-[10px] font-semibold text-emerald-700 dark:text-emerald-300">Pass</span>
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              );
            })}
          </div>

          {/* Backlog & Retake Audit Section */}
          <div className="academic-report-backlog space-y-3">
            <h2 className="text-base font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2 border-b border-slate-200 dark:border-slate-700 pb-2">
              <ShieldCheck className="w-4 h-4 text-amber-600 dark:text-amber-400" />
              <span>Smart Backlog & Retake Tracking Audit</span>
            </h2>

            {auditResult.allBacklogs.length === 0 ? (
              <div className="p-4 rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 text-xs text-emerald-800 dark:text-emerald-300 flex items-center gap-2">
                <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0" />
                <span>Exemplary Record: Zero arrears recorded across all logged semesters.</span>
              </div>
            ) : (
              <div className="academic-report-semester border border-slate-200 dark:border-slate-700 rounded-xl overflow-hidden">
                <table className="academic-report-table w-full text-left text-xs border-collapse">
                  <thead>
                    <tr className="bg-slate-50 dark:bg-slate-800/70 text-[10px] font-bold text-slate-500 dark:text-slate-400 uppercase tracking-wider border-b border-slate-200 dark:border-slate-700">
                      <th className="py-2 px-3 w-[36%]">Subject Code & Name</th>
                      <th className="py-2 px-3 text-center w-[16%]">Initial Attempt</th>
                      <th className="py-2 px-3 text-center w-[18%]">Latest / Clearance</th>
                      <th className="py-2 px-3 text-center w-[12%]">Attempts</th>
                      <th className="py-2 px-3 text-right w-[18%]">Standing</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800 font-medium">
                    {auditResult.allBacklogs.map((b, idx) => (
                      <tr key={idx} className="hover:bg-slate-50/50 dark:hover:bg-slate-800/50">
                        <td className="py-2.5 px-3">
                          <SubjectBadge subjectCode={b.subjectCode} subjectName={b.subjectName} />
                        </td>
                        <td className="py-2.5 px-3 text-center font-mono">
                          Sem {b.originalSemester} ({b.originalGrade})
                        </td>
                        <td className="py-2.5 px-3 text-center font-mono">
                          {b.isCleared ? (
                            <span className="text-emerald-700 dark:text-emerald-300 font-bold">
                              Sem {b.clearedSemester} ({b.latestGrade})
                            </span>
                          ) : (
                            <span className="text-rose-700 dark:text-rose-300 font-bold">
                              Sem {b.latestSemester} ({b.latestGrade})
                            </span>
                          )}
                        </td>
                        <td className="py-2.5 px-3 text-center font-mono font-bold">
                          {b.totalAttempts}
                        </td>
                        <td className="py-2.5 px-3 text-right">
                          {b.isCleared ? (
                            <span className="academic-report-pill academic-report-pill-ok px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-100 dark:bg-emerald-900/50 text-emerald-800 dark:text-emerald-300 whitespace-nowrap">
                              Cleared
                            </span>
                          ) : (
                            <span className="academic-report-pill academic-report-pill-fail px-2 py-0.5 rounded-full text-[10px] font-bold bg-rose-100 dark:bg-rose-900/50 text-rose-800 dark:text-rose-300 whitespace-nowrap">
                              Active Backlog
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

          {/* Disclaimer & Legal Note */}
          <div className="pt-4 border-t border-slate-200 dark:border-slate-700 text-[11px] text-slate-500 dark:text-slate-400 space-y-1 page-break-inside-avoid">
            <p className="font-semibold text-slate-700 dark:text-slate-300">
              Disclaimer & Academic Verification Notice:
            </p>
            <p>
              This report is generated deterministically by the Smart CGPA Engine from student-verified academic marksheet inputs and official Anna University Curriculum Standards (Regulation 2021 Clause 15 / Regulation 2017). This document serves academic planning, verification, and performance analysis purposes and is not an official transcript issued by the Controller of Examinations.
            </p>
          </div>
        </div>
      </div>
    </div>,
    document.body
  );
};
