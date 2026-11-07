import React, { useRef } from 'react';
import { SubjectBadge } from '../common/SubjectBadge';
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

  if (!isOpen) return null;

  const handlePrint = () => {
    window.print();
  };

  // Extract student and institution metadata from user profile or semester records
  const firstSem = semesters[0] || {};
  const studentName = currentUser?.fullName || 'Guest Student';
  const registerNumber = currentUser?.registerNumber || firstSem.registerNumber || 'Guest Session (Local)';
  const degree = currentUser?.degree || firstSem.degree || 'B.E. / B.Tech';
  const department = currentUser?.department || firstSem.departmentName || 'Engineering & Technology';
  const college = currentUser?.college || firstSem.institutionName || 'Anna University Affiliated / Autonomous Institution';
  const regulation = currentUser?.regulation || firstSem.regulationYear || firstSem.regulation || '2021';
  const generatedDate = new Date().toLocaleDateString('en-US', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="report-modal-title"
      className="fixed inset-0 z-50 flex items-center justify-center p-3 sm:p-6 bg-slate-900/70 backdrop-blur-sm overflow-y-auto"
    >
      <div className="bg-white rounded-3xl shadow-2xl max-w-4xl w-full max-h-[92vh] flex flex-col overflow-hidden border border-slate-200">
        {/* Top Modal Controls (Hidden in Print) */}
        <div className="px-6 py-4 border-b border-slate-100 flex items-center justify-between bg-slate-50 print:hidden">
          <div className="flex items-center space-x-2.5">
            <div className="w-9 h-9 rounded-xl bg-indigo-50 border border-indigo-200 flex items-center justify-center text-indigo-600">
              <FileText className="w-5 h-5" />
            </div>
            <div>
              <h3 id="report-modal-title" className="text-base font-bold text-slate-900">
                Academic Performance Report
              </h3>
              <p className="text-xs text-slate-500">
                Generated from verified semester records • Ready for PDF export & printing
              </p>
            </div>
          </div>

          <div className="flex items-center space-x-2">
            <button
              type="button"
              onClick={handlePrint}
              className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold rounded-xl transition shadow-xs flex items-center gap-1.5"
            >
              <Printer className="w-3.5 h-3.5" />
              <span>Print / Save as PDF</span>
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="Close report dialog"
              className="p-2 text-slate-400 hover:text-slate-600 rounded-xl hover:bg-slate-200 transition"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Report Printable Body */}
        <div ref={reportRef} className="p-6 sm:p-10 overflow-y-auto space-y-8 print:p-0 print:overflow-visible">
          {/* Header & Watermark */}
          <div className="border-b-2 border-slate-900 pb-5 space-y-3">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex items-center space-x-3">
                <div className="w-12 h-12 rounded-2xl bg-indigo-600 text-white flex items-center justify-center font-bold">
                  <GraduationCap className="w-7 h-7" />
                </div>
                <div>
                  <h1 className="text-2xl font-black text-slate-900 tracking-tight">
                    Smart CGPA <span className="text-indigo-600">Engine</span>
                  </h1>
                  <p className="text-xs font-bold text-slate-500 uppercase tracking-wider">
                    Academic Intelligence & Cumulative Progress Tracker
                  </p>
                </div>
              </div>

              <div className="text-left sm:text-right">
                <span className="inline-block text-[11px] font-extrabold uppercase px-3 py-1 rounded-full bg-slate-100 text-slate-800 border border-slate-300">
                  Unofficial Student Academic Report
                </span>
                <p className="text-[11px] text-slate-400 mt-1 font-mono">Generated: {generatedDate}</p>
              </div>
            </div>
          </div>

          {/* Student Profile Card */}
          <div className="bg-slate-50 border border-slate-200 rounded-2xl p-5 grid grid-cols-2 md:grid-cols-3 gap-4 text-xs">
            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Student Name
              </span>
              <span className="font-bold text-slate-900 text-sm">{studentName}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Register Number
              </span>
              <span className="font-mono font-bold text-slate-900 text-sm">{registerNumber}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Program & Degree
              </span>
              <span className="font-semibold text-slate-800">{degree} ({department})</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Institution / College
              </span>
              <span className="font-semibold text-slate-800">{college}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Academic Regulation
              </span>
              <span className="font-bold text-indigo-700">Anna University Regulation {regulation}</span>
            </div>

            <div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 block mb-0.5">
                Account Status
              </span>
              <span className="font-semibold text-slate-800">
                {isGuest ? 'Guest Session (Client Storage)' : 'Verified Registered Student'}
              </span>
            </div>
          </div>

          {/* Executive Performance Summary Metrics */}
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            <div className="p-4 rounded-xl border border-slate-200 bg-indigo-50/50">
              <span className="text-[10px] font-bold uppercase tracking-wider text-indigo-700 block mb-1">
                Cumulative CGPA
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-indigo-950 font-mono">
                  {auditResult.weightedCgpa.toFixed(2)}
                </span>
                <span className="text-xs text-indigo-500 font-mono">/ 10.00</span>
              </div>
              <span className="text-[10px] text-indigo-600 block mt-1 font-medium">
                Weighted Academic CGPA
              </span>
            </div>

            <div className="p-4 rounded-xl border border-slate-200 bg-emerald-50/50">
              <span className="text-[10px] font-bold uppercase tracking-wider text-emerald-700 block mb-1">
                Percentage Eqv.
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-emerald-950 font-mono">
                  {auditResult.percentageEquivalent.toFixed(2)}%
                </span>
              </div>
              <span className="text-[10px] text-emerald-600 block mt-1 font-medium">
                Standard: CGPA × 10
              </span>
            </div>

            <div className="p-4 rounded-xl border border-slate-200 bg-slate-50">
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-500 block mb-1">
                Degree Credits
              </span>
              <div className="flex items-baseline gap-1">
                <span className="text-3xl font-black text-slate-900 font-mono">
                  {auditResult.totalCreditsEarned}
                </span>
                <span className="text-xs text-slate-400 font-mono">/ {auditResult.totalCreditsRegistered} Reg.</span>
              </div>
              <span className="text-[10px] text-slate-500 block mt-1 font-medium">
                Earned Degree Credits
              </span>
            </div>

            <div
              className={`p-4 rounded-xl border ${
                auditResult.pendingCount > 0
                  ? 'border-rose-200 bg-rose-50/60 text-rose-950'
                  : 'border-emerald-200 bg-emerald-50/40 text-emerald-950'
              }`}
            >
              <span
                className={`text-[10px] font-bold uppercase tracking-wider block mb-1 ${
                  auditResult.pendingCount > 0 ? 'text-rose-700' : 'text-emerald-700'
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
                {auditResult.clearedCount > 0 ? `${auditResult.clearedCount} Arrear(s) Cleared` : 'Zero Active Arrears'}
              </span>
            </div>
          </div>

          {/* Semester-by-Semester Tables */}
          <div className="space-y-6">
            <h2 className="text-base font-bold text-slate-900 flex items-center gap-2 border-b border-slate-200 pb-2">
              <Calendar className="w-4 h-4 text-indigo-600" />
              <span>Semester Performance Breakdown</span>
            </h2>

            {semesters.map((sem, sIdx) => {
              const semSubjects = sem.subjects || [];
              const semSgpa = Number(sem.sgpa || 0).toFixed(2);
              return (
                <div key={sIdx} className="border border-slate-200 rounded-xl overflow-hidden page-break-inside-avoid">
                  {/* Semester Bar */}
                  <div className="px-4 py-3 bg-slate-100 flex flex-wrap items-center justify-between gap-2 border-b border-slate-200">
                    <div className="flex items-center gap-3">
                      <span className="font-bold text-slate-900 text-sm">
                        Semester {sem.semesterNumber}
                      </span>
                      <span className="text-xs px-2.5 py-0.5 rounded-lg bg-indigo-100 font-extrabold font-mono text-indigo-800">
                        SGPA: {semSgpa}
                      </span>
                    </div>

                    <div className="flex items-center gap-3 text-xs text-slate-600 font-mono">
                      <span>Credits Earned: {sem.totalCreditsEarned} / {sem.totalCreditsRegistered}</span>
                      <span>Regulation: R-{sem.regulationYear || regulation}</span>
                    </div>
                  </div>

                  {/* Course Records Table */}
                  <table className="w-full text-left text-xs border-collapse">
                    <thead>
                      <tr className="bg-slate-50 text-[10px] font-bold text-slate-500 uppercase tracking-wider border-b border-slate-200">
                        <th className="py-2 px-3 w-28">Course Code</th>
                        <th className="py-2 px-3">Official Course Title (Rule D-21)</th>
                        <th className="py-2 px-3 text-center w-16">Credits</th>
                        <th className="py-2 px-3 text-center w-16">Grade</th>
                        <th className="py-2 px-3 text-right w-24">Status</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 font-medium">
                      {semSubjects.map((sub: any, cIdx: number) => {
                        const isFail = ['RA', 'U', 'SA', 'W', 'AB', 'FAIL'].includes((sub.grade || '').toUpperCase());
                        return (
                          <tr key={cIdx} className="hover:bg-slate-50/50">
                            <td className="py-2 px-3 font-mono font-bold text-indigo-700">
                              {sub.subjectCode}
                            </td>
                            <td className="py-2 px-3 text-slate-800 font-medium">
                              {sub.subjectName}
                            </td>
                            <td className="py-2 px-3 text-center font-mono font-bold text-slate-700">
                              {Number(sub.credits).toFixed(1)}
                            </td>
                            <td className="py-2 px-3 text-center font-mono font-bold">
                              <span
                                className={`px-2 py-0.5 rounded text-[11px] ${
                                  isFail
                                    ? 'bg-rose-100 text-rose-800'
                                    : 'bg-slate-100 text-slate-800'
                                }`}
                              >
                                {sub.grade}
                              </span>
                            </td>
                            <td className="py-2 px-3 text-right">
                              {isFail ? (
                                <span className="text-[10px] font-bold text-rose-700">Arrear</span>
                              ) : (
                                <span className="text-[10px] font-semibold text-emerald-700">Pass</span>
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
          <div className="space-y-3 page-break-inside-avoid">
            <h2 className="text-base font-bold text-slate-900 flex items-center gap-2 border-b border-slate-200 pb-2">
              <ShieldCheck className="w-4 h-4 text-indigo-600" />
              <span>Smart Backlog & Retake Tracking Audit</span>
            </h2>

            {auditResult.allBacklogs.length === 0 ? (
              <div className="p-4 rounded-xl bg-emerald-50 border border-emerald-200 text-xs text-emerald-800 flex items-center gap-2">
                <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
                <span>Exemplary Record: Zero arrears recorded across all logged semesters.</span>
              </div>
            ) : (
              <div className="border border-slate-200 rounded-xl overflow-hidden">
                <table className="w-full text-left text-xs border-collapse">
                  <thead>
                    <tr className="bg-slate-50 text-[10px] font-bold text-slate-500 uppercase tracking-wider border-b border-slate-200">
                      <th className="py-2 px-3">Subject Code & Name</th>
                      <th className="py-2 px-3 text-center">Initial Attempt</th>
                      <th className="py-2 px-3 text-center">Latest / Clearance</th>
                      <th className="py-2 px-3 text-center">Attempts</th>
                      <th className="py-2 px-3 text-right">Standing</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 font-medium">
                    {auditResult.allBacklogs.map((b, idx) => (
                      <tr key={idx} className="hover:bg-slate-50/50">
                        <td className="py-2.5 px-3">
                          <SubjectBadge subjectCode={b.subjectCode} subjectName={b.subjectName} />
                        </td>
                        <td className="py-2.5 px-3 text-center font-mono">
                          Sem {b.originalSemester} ({b.originalGrade})
                        </td>
                        <td className="py-2.5 px-3 text-center font-mono">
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
                        <td className="py-2.5 px-3 text-center font-mono font-bold">
                          {b.totalAttempts}
                        </td>
                        <td className="py-2.5 px-3 text-right">
                          {b.isCleared ? (
                            <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-100 text-emerald-800">
                              Cleared
                            </span>
                          ) : (
                            <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-rose-100 text-rose-800">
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
          <div className="pt-4 border-t border-slate-200 text-[11px] text-slate-500 space-y-1 page-break-inside-avoid">
            <p className="font-semibold text-slate-700">
              Disclaimer & Academic Verification Notice:
            </p>
            <p>
              This report is generated deterministically by the Smart CGPA Engine from student-verified academic marksheet inputs and official Anna University Curriculum Standards (Regulation 2021 Clause 15 / Regulation 2017). This document serves academic planning, verification, and performance analysis purposes and is not an official transcript issued by the Controller of Examinations.
            </p>
          </div>
        </div>
      </div>
    </div>
  );
};
