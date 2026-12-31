import React, { useState, useMemo, useEffect } from 'react';
import {
  SubjectCalculationItem,
  calculateSgpa,
  GRADES_BY_REGULATION,
  remapSubjectsForRegulation,
  isCompleteCalculatorSubject,
  canSaveCalculatorSubjects,
  CALCULATOR_DRAFT_KEY,
  serializeCalculatorDraft,
  parseCalculatorDraft,
} from '../utils/calculator';
import { guestStorage } from '../services/storage/guestStorage';
import { authService } from '../services/authService';
import { apiUrl } from '../config/api';
import {
  Plus,
  Trash2,
  Calculator,
  AlertTriangle,
  CheckCircle2,
  RotateCcw,
  BookOpen,
  Award,
  TrendingUp,
  Save,
  Check,
} from 'lucide-react';

interface CalculatorWidgetProps {
  initialOpen?: boolean;
  onSemesterSaved?: () => void;
}

export const CalculatorWidget: React.FC<CalculatorWidgetProps> = ({
  onSemesterSaved,
}) => {
  // Restore the unsaved draft (sessionStorage) so switching to History and
  // back — which unmounts this widget — never loses in-progress subjects.
  const [initialDraft] = useState(() => {
    try {
      return parseCalculatorDraft(window.sessionStorage.getItem(CALCULATOR_DRAFT_KEY));
    } catch {
      return null;
    }
  });
  const [regulation, setRegulation] = useState<'2025' | '2021' | '2017'>(initialDraft?.regulation ?? '2021');
  const [semesterNumber, setSemesterNumber] = useState<number>(initialDraft?.semesterNumber ?? 1);
  const [saveStatus, setSaveStatus] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [regulationNotice, setRegulationNotice] = useState<string | null>(null);

  // Start empty: no dummy/sample subjects. The student adds their own subjects.
  const [subjects, setSubjects] = useState<SubjectCalculationItem[]>(initialDraft?.subjects ?? []);

  // Keep the draft in step with every edit; saving/clearing empties it too.
  useEffect(() => {
    try {
      window.sessionStorage.setItem(
        CALCULATOR_DRAFT_KEY,
        serializeCalculatorDraft({ regulation, semesterNumber, subjects })
      );
    } catch {
      // Storage unavailable (private mode): entry still works in-page.
    }
  }, [regulation, semesterNumber, subjects]);

  const handleRegulationChange = (next: '2025' | '2021' | '2017') => {
    if (next === regulation) return;
    const { subjects: remapped, notices } = remapSubjectsForRegulation(subjects, regulation, next);
    setSubjects(remapped);
    setRegulation(next);
    setRegulationNotice(
      notices.length > 0
        ? `Switched to R-${next}. ${notices.join(' ')}`
        : null
    );
  };

  const addSubject = () => {
    setSubjects((prev) => [
      ...prev,
      {
        subjectCode: '',
        subjectName: '',
        credits: 0,
        grade: '',
      },
    ]);
  };

  const removeSubject = (idx: number) => {
    setSubjects((prev) => prev.filter((_, i) => i !== idx));
  };

  const updateSubject = (idx: number, field: keyof SubjectCalculationItem, val: any) => {
    setSubjects((prev) => {
      const copy = [...prev];
      copy[idx] = { ...copy[idx], [field]: val };
      return copy;
    });
  };

  const adjustCredits = (idx: number, delta: number) => {
    setSubjects((prev) => {
      const copy = [...prev];
      const current = copy[idx].credits || 0;
      const next = Math.max(0, Math.min(10, current + delta));
      copy[idx] = { ...copy[idx], credits: next };
      return copy;
    });
  };

  const handleReset = () => {
    setSubjects([]);
    setSaveStatus(null);
    setRegulationNotice(null);
  };

  // Only complete rows count: an incomplete row (no/invalid grade) must not
  // be counted as an arrear or inflate registered credits.
  const result = useMemo(() => {
    return calculateSgpa(
      regulation,
      subjects.filter((sub) => isCompleteCalculatorSubject(regulation, sub))
    );
  }, [regulation, subjects]);

  const grades = GRADES_BY_REGULATION[regulation];

  const getGradeColor = (g: string) => {
    switch (g) {
      case 'O':
      case 'S':
        return 'bg-emerald-50 dark:bg-emerald-950/50 text-emerald-700 dark:text-emerald-300 border-emerald-200 dark:border-emerald-800';
      case 'A+':
        return 'bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border-amber-200 dark:border-amber-800';
      case 'A':
        return 'bg-blue-50 dark:bg-blue-950/50 text-blue-700 dark:text-blue-300 border-blue-200 dark:border-blue-800';
      case 'B+':
        return 'bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border-amber-200 dark:border-amber-800';
      case 'B':
        return 'bg-violet-50 dark:bg-violet-950/50 text-violet-700 dark:text-violet-300 border-violet-200 dark:border-violet-800';
      case 'C':
      case 'D':
      case 'E':
        return 'bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border-amber-200 dark:border-amber-800';
      case 'RA':
      case 'U':
      case 'SA':
      case 'W':
        return 'bg-rose-50 dark:bg-rose-950/50 text-rose-700 dark:text-rose-300 border-rose-200 dark:border-rose-800';
      default:
        return 'bg-slate-50 dark:bg-slate-800/70 text-slate-700 dark:text-slate-300 border-slate-200 dark:border-slate-700';
    }
  };

  const validSubjects = subjects.filter((s) => isCompleteCalculatorSubject(regulation, s));
  const hasIncompleteRow = subjects.length > 0 && validSubjects.length < subjects.length;
  const canSave = canSaveCalculatorSubjects(regulation, subjects);

  const handleSaveToHistory = async () => {
    if (!canSave) {
      setSaveStatus('Add at least one subject with code, full name, credits and grade');
      return;
    }
    setIsSaving(true);
    setSaveStatus(null);

    const token = authService.getToken();
    const payload = {
      semesterNumber,
      regulationYear: regulation,
      regulation,
      sgpa: result.gpa,
      totalCreditsRegistered: result.totalCreditsRegistered,
      totalCreditsEarned: result.totalCreditsEarned,
      subjects: validSubjects.map((s) => ({
        subjectCode: s.subjectCode,
        subjectName: s.subjectName,
        credits: s.credits,
        grade: s.grade,
        creditSource: 'MANUAL',
      })),
      createdAt: new Date().toISOString(),
    };

    try {
      if (!token) {
        // Guest mode persistence
        guestStorage.saveSemester(payload as any);
        setSaveStatus(`Saved to Semester ${semesterNumber} (Local)`);
      } else {
        // Authenticated user persistence
        const res = await fetch(apiUrl('/api/records/semesters'), {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
          },
          body: JSON.stringify(payload),
        });

        if (res.ok) {
          setSaveStatus(`Saved to Semester ${semesterNumber} in Cloud`);
        } else {
          // Fallback to guest storage if token expired
          guestStorage.saveSemester(payload as any);
          setSaveStatus(`Saved to Semester ${semesterNumber} (Local)`);
        }
      }

      // Clear the form so saving the next semester cannot copy this
      // semester's subjects into it (cumulative duplication).
      setSubjects([]);
      if (onSemesterSaved) {
        onSemesterSaved();
      }
    } catch {
      guestStorage.saveSemester(payload as any);
      setSaveStatus(`Saved to Semester ${semesterNumber} (Local)`);
      if (onSemesterSaved) onSemesterSaved();
    } finally {
      setIsSaving(false);
      setTimeout(() => setSaveStatus(null), 4000);
    }
  };

  return (
    <div className="bg-white dark:bg-slate-900 rounded-3xl border border-slate-200/90 dark:border-slate-700 shadow-xs overflow-hidden">
      {/* Header Bar */}
      <div className="px-6 sm:px-8 py-5 border-b border-slate-100 dark:border-slate-800 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4 bg-slate-50/50 dark:bg-slate-800/50">
        <div className="flex items-center space-x-3.5">
          <div className="w-10 h-10 rounded-2xl bg-amber-50 dark:bg-amber-950/50 border border-amber-200/70 dark:border-amber-800 flex items-center justify-center text-amber-600 dark:text-amber-400">
            <Calculator className="w-5 h-5" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-lg sm:text-xl font-bold tracking-tight text-slate-900 dark:text-slate-100">
                Manual SGPA Calculator
              </h2>
              {regulation === '2021' && (
                <span className="hidden sm:inline-flex items-center gap-1 text-[11px] font-semibold px-2 py-0.5 rounded-full bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-300 border border-slate-200 dark:border-slate-700">
                  Rule D-21 Verified
                </span>
              )}
            </div>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              Enter subject codes, full subject names, credits, and grades for instant deterministic SGPA calculation.
            </p>
          </div>
        </div>

        {/* Controls: Regulation & Semester Switchers */}
        <div className="flex flex-wrap items-center gap-2.5 self-stretch sm:self-auto justify-between sm:justify-end">
          {/* Semester Selector */}
          <div className="flex items-center gap-1.5 text-xs font-semibold text-slate-600 dark:text-slate-400">
            <span>Sem:</span>
            <select
              value={semesterNumber}
              onChange={(e) => setSemesterNumber(Number(e.target.value))}
              aria-label="Select Semester Number"
              className="px-2.5 py-2 min-h-[40px] rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-xs font-bold text-slate-800 dark:text-slate-200 shadow-2xs focus:outline-none focus:ring-2 focus:ring-amber-500"
            >
              {[1, 2, 3, 4, 5, 6, 7, 8].map((num) => (
                <option key={num} value={num}>
                  Semester {num}
                </option>
              ))}
            </select>
          </div>

          {/* Regulation Toggle */}
          <div role="group" aria-label="Regulation" className="inline-flex rounded-xl bg-slate-200/80 dark:bg-slate-700/80 p-0.5 text-xs font-bold text-slate-600 dark:text-slate-400">
            <button
              type="button"
              onClick={() => handleRegulationChange('2025')}
              aria-pressed={regulation === '2025'}
              className={`px-3 py-2 min-h-[40px] rounded-lg transition-all ${
                regulation === '2025'
                  ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs font-extrabold'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              R-2025
            </button>
<button
              type="button"
              onClick={() => handleRegulationChange('2021')}
              aria-pressed={regulation === '2021'}
              className={`px-3 py-2 min-h-[40px] rounded-lg transition-all ${
                regulation === '2021'
                  ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs font-extrabold'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              R-2021
            </button>
            <button
              type="button"
              onClick={() => handleRegulationChange('2017')}
              aria-pressed={regulation === '2017'}
              className={`px-3 py-2 min-h-[40px] rounded-lg transition-all ${
                regulation === '2017'
                  ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs font-extrabold'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
              }`}
            >
              R-2017
            </button>
          </div>
        </div>
      </div>

      <div className="p-6 sm:p-8 space-y-7">
        {regulationNotice && (
          <div
            role="status"
            className="flex items-start gap-2.5 p-3.5 rounded-2xl bg-amber-50/80 dark:bg-amber-950/50 border border-amber-200 dark:border-amber-800 text-xs sm:text-sm font-medium text-amber-900 dark:text-amber-200"
          >
            <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5 text-amber-600 dark:text-amber-400" />
            <span className="flex-1">{regulationNotice}</span>
            <button
              type="button"
              onClick={() => setRegulationNotice(null)}
              aria-label="Dismiss regulation change notice"
              className="shrink-0 w-10 h-10 -my-2 -mr-2 rounded-xl flex items-center justify-center font-bold hover:bg-amber-100 dark:hover:bg-amber-900/50 transition"
            >
              ✕
            </button>
          </div>
        )}
        {/* Real-time Summary Metric Cards */}
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5 sm:gap-4">
          {/* SGPA Metric Card */}
          <div className="p-4 sm:p-5 rounded-2xl bg-amber-50/60 dark:bg-amber-950/50 border border-amber-200/80 dark:border-amber-800 shadow-2xs">
            <div className="flex items-center justify-between mb-1.5">
              <span className="text-xs font-bold uppercase tracking-wider text-amber-700 dark:text-amber-300">Semester SGPA</span>
              <Award className="w-4 h-4 text-amber-500 dark:text-amber-400" />
            </div>
            <div className="flex items-baseline gap-1">
              <span className="text-3xl sm:text-4xl font-extrabold text-amber-950 dark:text-amber-200 tracking-tight font-mono">
                {result.gpa !== null ? result.gpa.toFixed(2) : '—'}
              </span>
              <span className="text-xs text-amber-500 dark:text-amber-400 font-semibold font-mono">/ 10.00</span>
            </div>
            <span className="text-[11px] font-medium text-amber-600 dark:text-amber-400 block mt-1.5">
              Exact Half-Up Rounding
            </span>
          </div>

          {/* Percentage Equivalent Card */}
          <div className="p-4 sm:p-5 rounded-2xl bg-emerald-50/60 dark:bg-emerald-950/50 border border-emerald-200/80 dark:border-emerald-800 shadow-2xs">
            <div className="flex items-center justify-between mb-1.5">
              <span className="text-xs font-bold uppercase tracking-wider text-emerald-700 dark:text-emerald-300">Percentage Eqv.</span>
              <TrendingUp className="w-4 h-4 text-emerald-600 dark:text-emerald-400" />
            </div>
            <div className="flex items-baseline gap-1">
              <span className="text-3xl sm:text-4xl font-extrabold text-emerald-950 dark:text-emerald-200 tracking-tight font-mono">
                {result.percentageEquivalent !== null ? `${result.percentageEquivalent.toFixed(2)}%` : '—'}
              </span>
            </div>
            <span className="text-[11px] font-medium text-emerald-600 dark:text-emerald-400 block mt-1.5">
              Formula: SGPA × 10
            </span>
          </div>

          {/* Credits Summary Card */}
          <div className="p-4 sm:p-5 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700 shadow-2xs">
            <div className="flex items-center justify-between mb-1.5">
              <span className="text-xs font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">Credits Earned</span>
              <BookOpen className="w-4 h-4 text-slate-400 dark:text-slate-500" />
            </div>
            <div className="flex items-baseline gap-1.5">
              <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 dark:text-slate-100 font-mono">
                {result.totalCreditsEarned}
              </span>
              <span className="text-xs font-semibold text-slate-500 dark:text-slate-400">of {result.totalCreditsRegistered} registered credits</span>
            </div>
            <span className="text-[11px] font-medium text-slate-500 dark:text-slate-400 block mt-1.5">
              Excludes non-credit subjects
            </span>
          </div>

          {/* Arrear Status Card */}
          <div
            className={`p-4 sm:p-5 rounded-2xl border shadow-2xs transition-all ${
              result.hasArrears
                ? 'bg-rose-50/80 dark:bg-rose-950/50 border-rose-200 dark:border-rose-800 text-rose-950 dark:text-rose-200'
                : 'bg-slate-50 dark:bg-slate-800/70 border-slate-200/80 dark:border-slate-700 text-slate-900 dark:text-slate-100'
            }`}
          >
            <div className="flex items-center justify-between mb-1.5">
              <span
                className={`text-xs font-bold uppercase tracking-wider ${
                  result.hasArrears ? 'text-rose-700 dark:text-rose-300' : 'text-slate-500 dark:text-slate-400'
                }`}
              >
                Arrear Status
              </span>
              {result.hasArrears ? (
                <AlertTriangle className="w-4 h-4 text-rose-600 dark:text-rose-400" />
              ) : (
                <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400" />
              )}
            </div>

            <div className="flex items-baseline gap-1">
              <span
                className={`text-2xl sm:text-3xl font-extrabold tracking-tight font-mono ${
                  result.hasArrears ? 'text-rose-700 dark:text-rose-300' : 'text-emerald-700 dark:text-emerald-300'
                }`}
              >
                {subjects.length === 0 ? 'No subjects yet' : hasIncompleteRow ? 'Incomplete' : result.hasArrears ? `Only ${result.arrearsCount} remaining` : 'All Clear! Semma da 🎉'}
              </span>
            </div>

            <span
              className={`text-[11px] font-medium block mt-1.5 ${
                result.hasArrears ? 'text-rose-600 dark:text-rose-400' : 'text-emerald-600 dark:text-emerald-400'
              }`}
            >
              {subjects.length === 0 ? 'Add your subjects below' : hasIncompleteRow ? 'Fill code, name, credits and grade for every subject' : result.hasArrears ? 'You can do it 💪' : 'Every subject cleared. You got it!'}
            </span>
          </div>
        </div>

        {/* Subjects Interactive List */}
        <div className="space-y-3.5">
          <div className="flex items-center justify-between">
            <h3 className="font-bold text-slate-900 dark:text-slate-100 text-sm sm:text-base flex items-center gap-2">
              <span>Subjects ({subjects.length})</span>
            </h3>

            <button
              type="button"
              onClick={handleReset}
              className="text-xs font-semibold text-slate-600 dark:text-slate-400 hover:text-amber-700 dark:hover:text-amber-300 transition flex items-center gap-1 min-h-[40px] px-2 rounded-xl"
            >
              <RotateCcw className="w-3.5 h-3.5" /> Clear all
            </button>
          </div>

          {subjects.length === 0 ? (
            <div className="border-2 border-dashed border-amber-300/70 dark:border-amber-800 rounded-3xl p-8 text-center space-y-2 bg-amber-50/40 dark:bg-amber-950/20">
              <BookOpen className="w-8 h-8 mx-auto text-amber-600 dark:text-amber-400" />
              <p className="font-bold text-slate-800 dark:text-slate-200">No subjects added yet</p>
              <p className="text-xs text-slate-500 dark:text-slate-400 max-w-sm mx-auto">
                Upload your marksheet above, or tap “Add your first subject” and enter your own subject code, full name, credits and grade.
              </p>
            </div>
          ) : (
          <div className="border border-slate-200/90 dark:border-slate-700 rounded-2xl overflow-hidden divide-y divide-slate-100 dark:divide-slate-800 shadow-2xs">
            {subjects.map((sub, idx) => (
              <div
                key={idx}
                className="p-3.5 sm:p-4 flex flex-col md:flex-row md:items-center justify-between gap-3 hover:bg-slate-50/60 dark:hover:bg-slate-800/70 transition-colors"
              >
                {/* Subject Code & Name Input (Rule D-21 Standard) */}
                <div className="flex-1 flex flex-col sm:flex-row sm:items-center gap-2 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-bold text-slate-400 dark:text-slate-500 w-5 text-right">{idx + 1}.</span>
                    <input
                      type="text"
                      value={sub.subjectCode}
                      onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                      aria-label={`Subject code for row ${idx + 1}`}
                      className="w-28 px-2.5 py-2 min-h-[40px] text-xs font-mono font-bold uppercase rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 focus:outline-none focus:ring-2 focus:ring-amber-500 text-amber-700 dark:text-amber-300 shadow-2xs"
                      placeholder="CODE"
                    />
                  </div>

                  <span className="hidden sm:inline text-slate-300 dark:text-slate-600 font-bold">—</span>

                  <input
                    type="text"
                    value={sub.subjectName}
                    onChange={(e) => updateSubject(idx, 'subjectName', e.target.value)}
                    aria-label={`Subject full name for row ${idx + 1}`}
                    className="flex-1 px-3 py-2 min-h-[40px] text-xs sm:text-sm font-medium rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 focus:outline-none focus:ring-2 focus:ring-amber-500 text-slate-800 dark:text-slate-200 shadow-2xs placeholder:text-slate-400"
                    placeholder="Full Subject Title (Rule D-21 required)"
                  />
                </div>

                {/* Right Controls: Stepper Credits & Grade Picker */}
                <div className="flex items-center justify-between md:justify-end gap-3 shrink-0 pt-2 md:pt-0 border-t md:border-t-0 border-slate-100 dark:border-slate-800">
                  {/* Credit Stepper */}
                  <div className="flex items-center gap-1 bg-slate-50 dark:bg-slate-800/70 p-1 rounded-xl border border-slate-200 dark:border-slate-700">
                    <button
                      type="button"
                      onClick={() => adjustCredits(idx, -0.5)}
                      aria-label={`Decrease credits for ${sub.subjectCode}`}
                      className="w-10 h-10 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 font-bold text-xs flex items-center justify-center transition"
                    >
                      -
                    </button>
                    <span className="w-10 text-center font-mono font-bold text-xs sm:text-sm text-slate-800 dark:text-slate-200">
                      {(sub.credits || 0).toFixed(1)}
                    </span>
                    <button
                      type="button"
                      onClick={() => adjustCredits(idx, 0.5)}
                      aria-label={`Increase credits for ${sub.subjectCode}`}
                      className="w-10 h-10 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 font-bold text-xs flex items-center justify-center transition"
                    >
                      +
                    </button>
                  </div>

                  {/* Grade Dropdown Pill */}
                  <select
                    value={sub.grade}
                    onChange={(e) => updateSubject(idx, 'grade', e.target.value)}
                    aria-label={`Grade for ${sub.subjectCode}`}
                    className={`px-3 py-2 min-h-[40px] rounded-xl border text-xs sm:text-sm font-bold shadow-2xs cursor-pointer focus:outline-none focus:ring-2 focus:ring-amber-500 transition ${getGradeColor(
                      sub.grade
                    )}`}
                  >
                    <option value="" className="bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200 font-semibold">
                      Select grade
                    </option>
                    {grades.map((g) => (
                      <option key={g} value={g} className="bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200 font-semibold">
                        Grade {g}
                      </option>
                    ))}
                  </select>

                  {/* Delete Course Button */}
                  <button
                    type="button"
                    onClick={() => removeSubject(idx)}
                    aria-label={`Remove subject ${sub.subjectCode}`}
                    className="w-10 h-10 shrink-0 flex items-center justify-center text-slate-500 dark:text-slate-400 hover:text-rose-600 dark:hover:text-rose-400 rounded-xl hover:bg-rose-50 dark:hover:bg-rose-950/50 transition"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>
          )}
        </div>

        {/* Bottom Actions: Add Subject & Save to History */}
        <div className="flex flex-col sm:flex-row items-center justify-between gap-3 pt-2">
          <button
            type="button"
            onClick={addSubject}
            className="w-full sm:w-auto px-4 py-2.5 min-h-[44px] text-xs sm:text-sm font-bold text-slate-700 dark:text-slate-300 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200/80 dark:hover:bg-slate-700/80 rounded-xl transition flex items-center justify-center gap-1.5"
          >
            <Plus className="w-4 h-4" /> {subjects.length === 0 ? 'Add your first subject' : 'Add another subject'}
          </button>

          <div className="flex items-center gap-3 w-full sm:w-auto justify-end">
            {saveStatus && (
              <span className="text-xs font-semibold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 px-3 py-1.5 rounded-xl border border-emerald-200 dark:border-emerald-800 flex items-center gap-1.5 animate-fadeIn">
                <Check className="w-3.5 h-3.5" />
                {saveStatus}
              </span>
            )}

            {!canSave && subjects.length > 0 && (
              <span id="calculator-save-hint" className="text-xs font-medium text-slate-600 dark:text-slate-400">
                Fill code, name, credits and grade for every subject to save.
              </span>
            )}
            <button
              type="button"
              onClick={handleSaveToHistory}
              disabled={isSaving || !canSave}
              aria-disabled={isSaving || !canSave}
              aria-describedby={!canSave && subjects.length > 0 ? 'calculator-save-hint' : undefined}
              className="w-full sm:w-auto px-5 py-2.5 min-h-[44px] text-xs sm:text-sm font-bold text-white bg-amber-600 hover:bg-amber-700 rounded-xl shadow-xs transition flex items-center justify-center gap-2 hover:shadow-amber-200 disabled:opacity-45 disabled:cursor-not-allowed"
            >
              <Save className="w-4 h-4" />
              <span>{isSaving ? 'Saving...' : `Save Semester ${semesterNumber} to History`}</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
