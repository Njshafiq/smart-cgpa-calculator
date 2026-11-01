import React, { useState } from 'react';
import { SubjectBadge } from '../common/SubjectBadge';
import { calculateSgpa } from '../../utils/calculator';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import { AlertTriangle, Save } from 'lucide-react';

interface ReviewCorrectionProps {
  extractionData: any;
  onSaved: () => void;
  onCancel: () => void;
  isGuest?: boolean;
}

export const ReviewCorrection: React.FC<ReviewCorrectionProps> = ({
  extractionData,
  onSaved,
  onCancel,
  isGuest = false,
}) => {
  const [subjects, setSubjects] = useState<any[]>(
    (extractionData.subjects || []).map((s: any) => ({
      ...s,
      originalCredits: s.credits,
    }))
  );
  const [semesterNumber, setSemesterNumber] = useState(extractionData.semesterNumber || 1);
  const [regulation] = useState(extractionData.regulationYear || '2021');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const updateSubject = (idx: number, field: string, val: any) => {
    setSubjects((prev) => {
      const copy = [...prev];
      const updated = { ...copy[idx], [field]: val };
      if (field === 'credits') {
        updated.creditSource = 'MANUAL';
      }
      copy[idx] = updated;
      return copy;
    });
  };

  const hasMissingCredits = subjects.some(
    (s) => s.credits === null || s.credits === undefined || s.credits === '' || isNaN(Number(s.credits))
  );

  const calculated = calculateSgpa(
    regulation,
    subjects.map((s) => ({
      subjectCode: s.subjectCode,
      subjectName: s.subjectName,
      credits: (s.credits !== null && s.credits !== undefined && s.credits !== '') ? Number(s.credits) : 0,
      grade: s.grade,
      isAuditCourse: false,
    }))
  );

  const handleSave = async () => {
    setSaving(true);
    setError(null);

    const payload = {
      semesterNumber,
      regulationYear: regulation,
      sgpa: calculated.gpa,
      totalCreditsRegistered: calculated.totalCreditsRegistered,
      totalCreditsEarned: calculated.totalCreditsEarned,
      subjects: subjects.map((s) => ({
        subjectCode: s.subjectCode,
        subjectName: s.subjectName,
        credits: Number(s.credits) || 0,
        grade: s.grade,
      })),
    };

    try {
      if (isGuest) {
        guestStorage.saveSemester({
          semesterNumber,
          regulation,
          sgpa: calculated.gpa,
          totalCreditsRegistered: calculated.totalCreditsRegistered,
          totalCreditsEarned: calculated.totalCreditsEarned,
          subjects: payload.subjects,
          createdAt: new Date().toISOString(),
        });
        onSaved();
      } else {
        const token = authService.getToken();
        if (!token) {
          guestStorage.saveSemester({
            semesterNumber,
            regulation,
            sgpa: calculated.gpa,
            totalCreditsRegistered: calculated.totalCreditsRegistered,
            totalCreditsEarned: calculated.totalCreditsEarned,
            subjects: payload.subjects,
            createdAt: new Date().toISOString(),
          });
          onSaved();
          return;
        }

        const res = await fetch('/api/records/semesters', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
          },
          body: JSON.stringify(payload),
        });

        if (!res.ok) {
          if (res.status === 401 || res.status === 403) {
            authService.clearSession();
            guestStorage.saveSemester({
              semesterNumber,
              regulation,
              sgpa: calculated.gpa,
              totalCreditsRegistered: calculated.totalCreditsRegistered,
              totalCreditsEarned: calculated.totalCreditsEarned,
              subjects: payload.subjects,
              createdAt: new Date().toISOString(),
            });
            onSaved();
            return;
          }
          const err = await res.json().catch(() => ({}));
          throw new Error(err.message || 'Failed to persist semester record');
        }
        onSaved();
      }
    } catch (err: any) {
      setError(err.message || 'Could not save record');
    } finally {
      setSaving(false);
    }
  };

  const hasUncertainty =
    extractionData.needsManualReview ||
    subjects.some((s) => s.needsConfirmation || Number(s.confidence) < 0.85);

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden space-y-6 p-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between pb-4 border-b border-slate-100 gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-900">Review & Verify Extracted Marksheet</h2>
          <p className="text-xs text-slate-500">
            Verify subject codes, full official names, and credits before committing to academic history.
          </p>
        </div>
        <div className="flex items-center space-x-2">
          <span className="text-xs text-slate-500 font-semibold">Semester:</span>
          <select
            value={semesterNumber}
            onChange={(e) => setSemesterNumber(parseInt(e.target.value))}
            className="text-xs font-bold border rounded-lg px-2.5 py-1.5 bg-white"
          >
            {[1, 2, 3, 4, 5, 6, 7, 8].map((s) => (
              <option key={s} value={s}>Semester {s}</option>
            ))}
          </select>
        </div>
      </div>

      {hasUncertainty && (
        <div className="bg-amber-50 border border-amber-200 rounded-xl p-4 flex items-start gap-3 text-amber-900">
          <AlertTriangle className="w-5 h-5 text-amber-600 shrink-0 mt-0.5" />
          <div className="text-xs space-y-1">
            <span className="font-bold block">Extraction Requires Student Confirmation (Rule IMP-04)</span>
            <p className="text-amber-800">
              Some fields have low OCR confidence or missing curriculum credits. Please review and modify any highlighted rows below.
            </p>
          </div>
        </div>
      )}

      {error && (
        <div className="p-3 bg-red-50 text-red-700 border border-red-200 rounded-lg text-sm">
          {error}
        </div>
      )}

      {/* Extracted Subjects Table */}
      <div className="overflow-x-auto border border-slate-200 rounded-xl">
        <table className="w-full text-left text-sm">
          <thead className="bg-slate-50 border-b border-slate-200 text-xs font-semibold text-slate-600">
            <tr>
              <th className="py-3 px-4">Subject [Code — Name] (Rule D-21)</th>
              <th className="py-3 px-4 w-32">Credits & Source</th>
              <th className="py-3 px-4 w-28">Grade</th>
              <th className="py-3 px-4 w-32">Confidence</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {subjects.map((sub, idx) => {
              const isWarning = sub.needsConfirmation || Number(sub.confidence) < 0.85;
              const source = sub.creditSource || (sub.credits !== null && sub.credits !== undefined ? 'VERIFIED' : 'UNVERIFIED');
              const isManualDiff = source === 'MANUAL' && sub.originalCredits !== undefined && sub.originalCredits !== null && Number(sub.credits) !== Number(sub.originalCredits);

              return (
                <tr key={idx} className={isWarning || isManualDiff ? 'bg-amber-50/40' : 'hover:bg-slate-50/50'}>
                  <td className="py-3 px-4 space-y-1">
                    <div className="flex items-center gap-2">
                      <input
                        type="text"
                        value={sub.subjectCode}
                        onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                        className="w-24 px-2 py-1 text-xs font-mono font-bold border rounded bg-white"
                      />
                      <input
                        type="text"
                        value={sub.subjectName}
                        onChange={(e) => updateSubject(idx, 'subjectName', e.target.value)}
                        className="flex-1 px-2 py-1 text-xs border rounded bg-white"
                      />
                    </div>
                    <div>
                      <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                    </div>
                  </td>
                  <td className="py-3 px-4 space-y-1">
                    <div className="flex items-center gap-1.5">
                      <input
                        type="number"
                        step="0.5"
                        min="0"
                        placeholder="Required"
                        value={sub.credits === null || sub.credits === undefined ? '' : sub.credits}
                        onChange={(e) => {
                          const val = e.target.value === '' ? null : parseFloat(e.target.value);
                          updateSubject(idx, 'credits', val);
                        }}
                        className={`w-20 px-2 py-1 text-xs border rounded font-semibold ${
                          sub.credits === null || sub.credits === undefined || sub.credits === ''
                            ? 'border-red-400 bg-red-50 text-red-900 focus:ring-red-400 ring-2'
                            : 'bg-white border-slate-200'
                        }`}
                      />
                      <span
                        className={`inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-bold uppercase tracking-wider ${
                          source === 'VERIFIED'
                            ? 'bg-blue-100 text-blue-800'
                            : source === 'EXTRACTED'
                            ? 'bg-purple-100 text-purple-800'
                            : source === 'MANUAL'
                            ? 'bg-amber-100 text-amber-800'
                            : 'bg-red-100 text-red-800'
                        }`}
                      >
                        {source}
                      </span>
                    </div>
                    {isManualDiff && (
                      <p className="text-[10px] text-amber-700 font-semibold leading-tight">
                        Warning: Manually entered credits ({sub.credits}) differ from curriculum standard ({sub.originalCredits}).
                      </p>
                    )}
                    {(sub.credits === null || sub.credits === undefined || sub.credits === '') && (
                      <p className="text-[10px] text-red-600 mt-1 font-medium leading-tight">
                        {sub.confirmationReason || 'Credits required for calculation'}
                      </p>
                    )}
                  </td>
                  <td className="py-3 px-4">
                    <input
                      type="text"
                      value={sub.grade}
                      onChange={(e) => updateSubject(idx, 'grade', e.target.value.toUpperCase())}
                      className="w-full px-2 py-1 text-xs border rounded bg-white font-bold text-center"
                    />
                  </td>
                  <td className="py-3 px-4">
                    <span
                      className={`inline-flex items-center px-2 py-0.5 rounded text-xs font-bold ${
                        isWarning
                          ? 'bg-amber-100 text-amber-800'
                          : 'bg-emerald-100 text-emerald-800'
                      }`}
                    >
                      {Math.round(Number(sub.confidence || 0.95) * 100)}%
                    </span>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {/* Verified Calculation Preview */}
      {calculated.message && (
        <div className="bg-blue-50 border border-blue-200 text-blue-800 rounded-xl p-3 text-xs flex items-center gap-2">
          <span className="font-semibold block">{calculated.message}</span>
        </div>
      )}

      <div className="bg-slate-50 p-4 rounded-xl border border-slate-200 flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center space-x-6 text-sm">
          <div>
            <span className="text-xs text-slate-500 block">Verified SGPA</span>
            <span className="text-2xl font-black text-indigo-700">{calculated.gpa.toFixed(2)}</span>
          </div>
          <div>
            <span className="text-xs text-slate-500 block">Percentage</span>
            <span className="text-lg font-bold text-slate-800">{calculated.percentageEquivalent.toFixed(2)}%</span>
          </div>
          <div>
            <span className="text-xs text-slate-500 block">Credits</span>
            <span className="text-lg font-bold text-slate-800">
              {calculated.totalCreditsEarned} / {calculated.totalCreditsRegistered}
            </span>
          </div>
        </div>

        <div className="flex items-center space-x-3">
          <button
            onClick={onCancel}
            className="px-4 py-2 text-xs font-semibold text-slate-600 hover:text-slate-800 border rounded-lg hover:bg-slate-100 transition"
          >
            Cancel
          </button>
          <button
            onClick={handleSave}
            disabled={saving || hasMissingCredits}
            className="inline-flex items-center space-x-2 px-5 py-2 text-xs font-bold text-white bg-indigo-600 hover:bg-indigo-700 rounded-lg shadow-sm transition disabled:opacity-50 disabled:cursor-not-allowed"
          >
            <Save className="w-4 h-4" />
            <span>
              {saving
                ? 'Saving...'
                : hasMissingCredits
                ? 'Provide Missing Credits to Confirm'
                : 'Confirm & Persist to History'}
            </span>
          </button>
        </div>
      </div>
    </div>
  );
};
