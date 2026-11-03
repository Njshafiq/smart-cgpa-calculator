import React, { useState, useMemo } from 'react';
import { SubjectCalculationItem, calculateSgpa } from '../utils/calculator';
import {
  Plus,
  Trash2,
  Calculator,
  AlertTriangle,
  CheckCircle2,
  Sparkles,
  RotateCcw,
  BookOpen,
  Award,
  TrendingUp,
  ChevronDown,
  ChevronUp,
  PenTool,
} from 'lucide-react';

interface CalculatorWidgetProps {
  initialOpen?: boolean;
}

export const CalculatorWidget: React.FC<CalculatorWidgetProps> = ({ initialOpen = false }) => {
  const [isOpen, setIsOpen] = useState(initialOpen);
  const [regulation, setRegulation] = useState<'2021' | '2017'>('2021');
  const [subjects, setSubjects] = useState<SubjectCalculationItem[]>([
    { subjectCode: 'HS3152', subjectName: 'Professional English - I', credits: 3.0, grade: 'O' },
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4.0, grade: 'A+' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3.0, grade: 'A' },
    { subjectCode: 'CY3151', subjectName: 'Engineering Chemistry', credits: 3.0, grade: 'B+' },
    { subjectCode: 'GE3151', subjectName: 'Problem Solving and Python Programming', credits: 3.0, grade: 'O' },
    { subjectCode: 'GE3152', subjectName: 'Heritage of Tamils', credits: 1.0, grade: 'A+' },
    { subjectCode: 'BS3171', subjectName: 'Physics and Chemistry Laboratory', credits: 2.0, grade: 'A+' },
  ]);

  const addSubject = () => {
    setSubjects((prev) => [
      ...prev,
      {
        subjectCode: `SUB${prev.length + 1}`,
        subjectName: `Elective Course ${prev.length + 1}`,
        credits: 3.0,
        grade: regulation === '2021' ? 'A' : 'B',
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
    setSubjects([
      { subjectCode: 'HS3152', subjectName: 'Professional English - I', credits: 3.0, grade: 'O' },
      { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4.0, grade: 'A+' },
      { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3.0, grade: 'A' },
      { subjectCode: 'CY3151', subjectName: 'Engineering Chemistry', credits: 3.0, grade: 'B+' },
      { subjectCode: 'GE3151', subjectName: 'Problem Solving and Python Programming', credits: 3.0, grade: 'O' },
    ]);
  };

  const result = useMemo(() => {
    return calculateSgpa(regulation, subjects);
  }, [regulation, subjects]);

  const grades = regulation === '2021'
    ? ['O', 'A+', 'A', 'B+', 'B', 'C', 'RA', 'SA', 'W']
    : ['S', 'A', 'B', 'C', 'D', 'E', 'U', 'SA', 'W'];

  const getGradeColor = (g: string) => {
    switch (g) {
      case 'O':
      case 'S':
        return 'bg-emerald-50 text-emerald-700 border-emerald-200/80';
      case 'A+':
        return 'bg-teal-50 text-teal-700 border-teal-200/80';
      case 'A':
        return 'bg-blue-50 text-blue-700 border-blue-200/80';
      case 'B+':
        return 'bg-indigo-50 text-indigo-700 border-indigo-200/80';
      case 'B':
        return 'bg-violet-50 text-violet-700 border-violet-200/80';
      case 'C':
      case 'D':
      case 'E':
        return 'bg-amber-50 text-amber-700 border-amber-200/80';
      case 'RA':
      case 'U':
      case 'SA':
      case 'W':
        return 'bg-rose-50 text-rose-700 border-rose-200/80';
      default:
        return 'bg-slate-50 text-slate-700 border-slate-200/80';
    }
  };

  return (
    <div className="bg-white rounded-3xl border border-slate-200/90 shadow-sm overflow-hidden transition-all">
      {/* Top Header Bar / Toggle Option */}
      <div className="bg-gradient-to-r from-slate-900 via-slate-800 to-indigo-950 text-white px-6 sm:px-8 py-5 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4">
        <div className="flex items-center space-x-3.5">
          <div className="w-10 h-10 rounded-2xl bg-indigo-500/20 border border-indigo-400/30 flex items-center justify-center text-indigo-300 shadow-inner">
            <Calculator className="w-5 h-5" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-lg sm:text-xl font-bold tracking-tight">Manual SGPA Calculator</h2>
              <span className="hidden sm:inline-flex items-center gap-1 text-[11px] font-semibold px-2 py-0.5 rounded-full bg-indigo-500/20 text-indigo-300 border border-indigo-400/20">
                Rule D-21 Verified
              </span>
            </div>
            <p className="text-xs text-slate-400 mt-0.5">
              Need to enter subjects manually instead of uploading a marksheet? Expand below.
            </p>
          </div>
        </div>

        {/* Manual Entry Toggle & Regulation Switcher */}
        <div className="flex items-center gap-3 self-stretch sm:self-auto justify-between sm:justify-end">
          {isOpen && (
            <div className="inline-flex rounded-xl bg-slate-800/90 p-1 border border-slate-700/80 text-xs font-semibold">
              <button
                type="button"
                onClick={() => setRegulation('2021')}
                className={`px-3 py-1 rounded-lg transition-all ${
                  regulation === '2021'
                    ? 'bg-indigo-600 text-white shadow-xs'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                R-2021
              </button>
              <button
                type="button"
                onClick={() => setRegulation('2017')}
                className={`px-3 py-1 rounded-lg transition-all ${
                  regulation === '2017'
                    ? 'bg-indigo-600 text-white shadow-xs'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                R-2017
              </button>
            </div>
          )}

          <button
            type="button"
            onClick={() => setIsOpen((prev) => !prev)}
            className={`px-4 py-2 text-xs font-bold rounded-xl transition-all flex items-center gap-2 shadow-xs ${
              isOpen
                ? 'bg-slate-800 text-slate-200 hover:bg-slate-700 border border-slate-700'
                : 'bg-indigo-600 hover:bg-indigo-500 text-white shadow-indigo-500/20'
            }`}
          >
            <PenTool className="w-3.5 h-3.5" />
            <span>{isOpen ? 'Hide Manual Table' : 'Enter Manually'}</span>
            {isOpen ? <ChevronUp className="w-3.5 h-3.5" /> : <ChevronDown className="w-3.5 h-3.5" />}
          </button>
        </div>
      </div>

      {isOpen && (
        <div className="p-6 sm:p-8 space-y-8 animate-fadeIn">
        {/* Real-time Summary Cards */}
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
          {/* SGPA Metric Card */}
          <div className="p-5 rounded-2xl bg-gradient-to-br from-indigo-50/70 to-indigo-100/40 border border-indigo-200/70 shadow-xs relative overflow-hidden group">
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-bold uppercase tracking-wider text-indigo-700">Semester SGPA</span>
              <Award className="w-4 h-4 text-indigo-500" />
            </div>
            <div className="flex items-baseline gap-1">
              <span className="text-3xl sm:text-4xl font-extrabold text-indigo-950 tracking-tight font-mono">
                {result.gpa.toFixed(2)}
              </span>
              <span className="text-xs text-indigo-500 font-semibold">/ 10.00</span>
            </div>
            <span className="text-[11px] font-medium text-indigo-600 block mt-2 flex items-center gap-1">
              <Sparkles className="w-3 h-3 text-indigo-500" /> Half-Up Exact (2 decimals)
            </span>
          </div>

          {/* Percentage Equivalent Card */}
          <div className="p-5 rounded-2xl bg-gradient-to-br from-emerald-50/70 to-emerald-100/40 border border-emerald-200/70 shadow-xs">
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-bold uppercase tracking-wider text-emerald-700">Percentage Eqv.</span>
              <TrendingUp className="w-4 h-4 text-emerald-500" />
            </div>
            <div className="flex items-baseline gap-1">
              <span className="text-3xl sm:text-4xl font-extrabold text-emerald-950 tracking-tight font-mono">
                {result.percentageEquivalent.toFixed(2)}%
              </span>
            </div>
            <span className="text-[11px] font-medium text-emerald-600 block mt-2">
              Official Formula: SGPA × 10
            </span>
          </div>

          {/* Credits Summary Card */}
          <div className="p-5 rounded-2xl bg-slate-50 border border-slate-200/80 shadow-xs">
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-bold uppercase tracking-wider text-slate-500">Credits Earned</span>
              <BookOpen className="w-4 h-4 text-slate-400" />
            </div>
            <div className="flex items-baseline gap-1.5">
              <span className="text-3xl sm:text-4xl font-extrabold text-slate-900 font-mono">
                {result.totalCreditsEarned}
              </span>
              <span className="text-xs font-semibold text-slate-400">/ {result.totalCreditsRegistered} Reg.</span>
            </div>
            <span className="text-[11px] font-medium text-slate-500 block mt-2">
              Excludes non-credit audit courses
            </span>
          </div>

          {/* Arrear Status Card */}
          <div
            className={`p-5 rounded-2xl border shadow-xs transition-all ${
              result.hasArrears
                ? 'bg-rose-50/80 border-rose-200 text-rose-950'
                : 'bg-emerald-50/50 border-emerald-200/80 text-emerald-950'
            }`}
          >
            <div className="flex items-center justify-between mb-2">
              <span
                className={`text-xs font-bold uppercase tracking-wider ${
                  result.hasArrears ? 'text-rose-700' : 'text-emerald-700'
                }`}
              >
                Arrear Status
              </span>
              {result.hasArrears ? (
                <AlertTriangle className="w-4 h-4 text-rose-600" />
              ) : (
                <CheckCircle2 className="w-4 h-4 text-emerald-600" />
              )}
            </div>

            <div className="flex items-baseline gap-1">
              <span
                className={`text-2xl sm:text-3xl font-extrabold tracking-tight ${
                  result.hasArrears ? 'text-rose-700' : 'text-emerald-800'
                }`}
              >
                {result.hasArrears ? `${result.arrearsCount} Backlog(s)` : 'All Cleared'}
              </span>
            </div>

            <span
              className={`text-[11px] font-medium block mt-2 ${
                result.hasArrears ? 'text-rose-600' : 'text-emerald-600'
              }`}
            >
              {result.hasArrears ? 'Grade U / RA recorded' : 'Zero active arrears in semester'}
            </span>
          </div>
        </div>

        {/* Subjects Interactive List */}
        <div className="space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="font-bold text-slate-900 text-base sm:text-lg flex items-center gap-2">
              <span>Semester Courses</span>
              <span className="text-xs font-semibold px-2 py-0.5 rounded-full bg-slate-100 text-slate-600">
                {subjects.length} subjects
              </span>
            </h3>

            <button
              type="button"
              onClick={handleReset}
              className="text-xs font-semibold text-slate-400 hover:text-indigo-600 transition flex items-center gap-1"
            >
              <RotateCcw className="w-3.5 h-3.5" /> Reset Standard Sem 1
            </button>
          </div>

          <div className="overflow-hidden border border-slate-200/90 rounded-2xl shadow-xs divide-y divide-slate-100">
            {subjects.map((sub, idx) => (
              <div
                key={idx}
                className="p-4 sm:p-5 flex flex-col md:flex-row md:items-center justify-between gap-4 hover:bg-slate-50/70 transition-colors"
              >
                {/* Course Code & Name Input (Rule D-21) */}
                <div className="flex-1 flex flex-col sm:flex-row sm:items-center gap-2 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-bold text-slate-400 w-5">{idx + 1}.</span>
                    <input
                      type="text"
                      value={sub.subjectCode}
                      onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                      className="w-28 px-2.5 py-1.5 text-xs font-mono font-bold uppercase rounded-xl border border-slate-200 bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500 text-indigo-700 shadow-xs"
                      placeholder="CODE"
                    />
                  </div>

                  <span className="hidden sm:inline text-slate-300 font-bold">—</span>

                  <input
                    type="text"
                    value={sub.subjectName}
                    onChange={(e) => updateSubject(idx, 'subjectName', e.target.value)}
                    className="flex-1 px-3 py-1.5 text-xs sm:text-sm font-medium rounded-xl border border-slate-200 bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500 text-slate-800 shadow-xs placeholder:text-slate-400"
                    placeholder="Official Course Title (Rule D-21 required)"
                  />
                </div>

                {/* Right Controls: Stepper Credits & Grade Picker */}
                <div className="flex items-center justify-between md:justify-end gap-3 shrink-0 pt-2 md:pt-0 border-t md:border-t-0 border-slate-100">
                  {/* Credit Stepper */}
                  <div className="flex items-center gap-1.5 bg-slate-50 p-1 rounded-xl border border-slate-200">
                    <button
                      type="button"
                      onClick={() => adjustCredits(idx, -0.5)}
                      className="w-7 h-7 rounded-lg bg-white border border-slate-200 text-slate-600 hover:bg-slate-100 font-bold text-xs flex items-center justify-center transition"
                    >
                      -
                    </button>
                    <span className="w-10 text-center font-mono font-bold text-xs sm:text-sm text-slate-800">
                      {(sub.credits || 0).toFixed(1)}
                    </span>
                    <button
                      type="button"
                      onClick={() => adjustCredits(idx, 0.5)}
                      className="w-7 h-7 rounded-lg bg-white border border-slate-200 text-slate-600 hover:bg-slate-100 font-bold text-xs flex items-center justify-center transition"
                    >
                      +
                    </button>
                  </div>

                  {/* Grade Dropdown Pill */}
                  <select
                    value={sub.grade}
                    onChange={(e) => updateSubject(idx, 'grade', e.target.value)}
                    className={`px-3 py-1.5 rounded-xl border text-xs sm:text-sm font-bold shadow-xs cursor-pointer focus:outline-none focus:ring-2 focus:ring-indigo-500 transition ${getGradeColor(
                      sub.grade
                    )}`}
                  >
                    {grades.map((g) => (
                      <option key={g} value={g} className="bg-white text-slate-800 font-semibold">
                        Grade {g}
                      </option>
                    ))}
                  </select>

                  {/* Delete Course Button */}
                  <button
                    type="button"
                    onClick={() => removeSubject(idx)}
                    disabled={subjects.length <= 1}
                    className="p-2 text-slate-300 hover:text-rose-600 rounded-xl hover:bg-rose-50 disabled:opacity-20 transition"
                    title="Remove Course"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>

        {/* Bottom Actions */}
        <div className="flex flex-col sm:flex-row items-center justify-between gap-4 pt-2">
          <button
            type="button"
            onClick={addSubject}
            className="w-full sm:w-auto px-5 py-2.5 text-xs sm:text-sm font-bold text-indigo-700 bg-indigo-50/80 hover:bg-indigo-100/80 border border-indigo-200/80 rounded-2xl transition flex items-center justify-center gap-2 shadow-xs"
          >
            <Plus className="w-4 h-4" /> Add Another Course
          </button>

          <p className="text-[11px] text-slate-400 text-center sm:text-right">
            Verified with Anna University curriculum standards • Grade Points: O (10), A+ (9), A (8), B+ (7), B (6), C (5), RA/U (0)
          </p>
        </div>
      </div>
      )}
    </div>
  );
};
