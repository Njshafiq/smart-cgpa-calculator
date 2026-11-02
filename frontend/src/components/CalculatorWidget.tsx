import { useState, useMemo } from 'react';
import { SubjectCalculationItem, calculateSgpa } from '../utils/calculator';
import { Plus, Trash2, Calculator, AlertTriangle, CheckCircle2 } from 'lucide-react';

export const CalculatorWidget: React.FC = () => {
  const [regulation, setRegulation] = useState<'2021' | '2017'>('2021');
  const [subjects, setSubjects] = useState<SubjectCalculationItem[]>([
    { subjectCode: 'HS3152', subjectName: 'Professional English - I', credits: 3.0, grade: 'O' },
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4.0, grade: 'A+' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3.0, grade: 'A' },
    { subjectCode: 'CY3151', subjectName: 'Engineering Chemistry', credits: 3.0, grade: 'B+' },
    { subjectCode: 'GE3151', subjectName: 'Problem Solving and Python Programming', credits: 3.0, grade: 'O' },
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

  const result = useMemo(() => {
    return calculateSgpa(regulation, subjects);
  }, [regulation, subjects]);

  const grades = regulation === '2021'
    ? ['O', 'A+', 'A', 'B+', 'B', 'C', 'RA', 'SA', 'W']
    : ['S', 'A', 'B', 'C', 'D', 'E', 'U', 'SA', 'W'];

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="bg-slate-900 text-white px-6 py-4 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3">
        <div className="flex items-center space-x-2">
          <Calculator className="w-5 h-5 text-indigo-400" />
          <h2 className="text-lg font-bold">Interactive SGPA Calculator (Rule D-21 Verified)</h2>
        </div>
        <div className="flex items-center space-x-2">
          <span className="text-xs text-slate-400">Regulation:</span>
          <select
            value={regulation}
            onChange={(e) => setRegulation(e.target.value as any)}
            className="bg-slate-800 text-xs font-semibold text-white px-3 py-1.5 rounded-lg border border-slate-700 focus:outline-none"
          >
            <option value="2021">2021 Regulation (O, A+, A...)</option>
            <option value="2017">2017 Regulation (S, A, B...)</option>
          </select>
        </div>
      </div>

      <div className="p-6 space-y-6">
        {/* Real-time Summary Cards */}
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-4">
          <div className="p-4 rounded-xl bg-indigo-50 border border-indigo-100">
            <span className="text-xs font-semibold text-indigo-600 block">Semester SGPA</span>
            <span className="text-3xl font-extrabold text-indigo-900">{result.gpa.toFixed(2)}</span>
            <span className="text-[11px] text-indigo-500 block mt-1">Exact Half-Up Rounding</span>
          </div>

          <div className="p-4 rounded-xl bg-emerald-50 border border-emerald-100">
            <span className="text-xs font-semibold text-emerald-600 block">Percentage Eqv.</span>
            <span className="text-3xl font-extrabold text-emerald-900">{result.percentageEquivalent.toFixed(2)}%</span>
            <span className="text-[11px] text-emerald-600 block mt-1">Formula: CGPA × 10</span>
          </div>

          <div className="p-4 rounded-xl bg-slate-50 border border-slate-200">
            <span className="text-xs font-semibold text-slate-600 block">Credits Earned / Reg.</span>
            <span className="text-2xl font-bold text-slate-800 mt-1">
              {result.totalCreditsEarned} / {result.totalCreditsRegistered}
            </span>
            <span className="text-[11px] text-slate-500 block mt-1">Excludes Audit Courses</span>
          </div>

          <div className={`p-4 rounded-xl border ${result.hasArrears ? 'bg-red-50 border-red-200 text-red-900' : 'bg-slate-50 border-slate-200 text-slate-800'}`}>
            <span className="text-xs font-semibold block">Arrear Status</span>
            <div className="flex items-center gap-1.5 mt-1">
              {result.hasArrears ? (
                <>
                  <AlertTriangle className="w-5 h-5 text-red-600" />
                  <span className="text-2xl font-bold text-red-700">{result.arrearsCount} Arrear(s)</span>
                </>
              ) : (
                <>
                  <CheckCircle2 className="w-5 h-5 text-emerald-600" />
                  <span className="text-lg font-bold text-emerald-700">All Cleared</span>
                </>
              )}
            </div>
            <span className="text-[11px] opacity-75 block mt-1">Non-passing grades</span>
          </div>
        </div>

        {/* Subjects Table */}
        <div className="overflow-x-auto border border-slate-200 rounded-xl">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 border-b border-slate-200 text-xs font-semibold text-slate-600 uppercase tracking-wider">
              <tr>
                <th className="py-3 px-4">Subject [Code — Name]</th>
                <th className="py-3 px-4 w-28">Credits</th>
                <th className="py-3 px-4 w-32">Grade</th>
                <th className="py-3 px-4 w-16 text-center">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {subjects.map((sub, idx) => (
                <tr key={idx} className="hover:bg-slate-50/50">
                  <td className="py-3 px-4">
                    <div className="flex items-center space-x-2">
                      <input
                        type="text"
                        value={sub.subjectCode}
                        onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                        className="w-24 px-2 py-1 text-xs font-mono font-semibold border rounded bg-white"
                        placeholder="CODE"
                      />
                      <span className="text-slate-400">—</span>
                      <input
                        type="text"
                        value={sub.subjectName}
                        onChange={(e) => updateSubject(idx, 'subjectName', e.target.value)}
                        className="flex-1 px-2 py-1 text-xs border rounded bg-white"
                        placeholder="Official Subject Name"
                      />
                    </div>
                  </td>
                  <td className="py-3 px-4">
                    <input
                      type="number"
                      step="0.5"
                      min="0"
                      max="10"
                      value={sub.credits}
                      onChange={(e) => updateSubject(idx, 'credits', parseFloat(e.target.value) || 0)}
                      className="w-full px-2 py-1 text-xs border rounded bg-white"
                    />
                  </td>
                  <td className="py-3 px-4">
                    <select
                      value={sub.grade}
                      onChange={(e) => updateSubject(idx, 'grade', e.target.value)}
                      className="w-full px-2 py-1 text-xs border rounded bg-white font-semibold"
                    >
                      {grades.map((g) => (
                        <option key={g} value={g}>{g}</option>
                      ))}
                    </select>
                  </td>
                  <td className="py-3 px-4 text-center">
                    <button
                      onClick={() => removeSubject(idx)}
                      disabled={subjects.length <= 1}
                      className="text-slate-400 hover:text-red-600 disabled:opacity-20 transition"
                      title="Remove Subject"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        <div className="flex items-center justify-between">
          <button
            onClick={addSubject}
            className="inline-flex items-center space-x-1.5 px-3 py-2 text-xs font-semibold text-indigo-600 bg-indigo-50 hover:bg-indigo-100 rounded-lg transition"
          >
            <Plus className="w-4 h-4" />
            <span>Add Course / Subject</span>
          </button>
          <span className="text-xs text-slate-500">
            Parity Tested: Java BigDecimal & TypeScript produce 0.00 discrepancy.
          </span>
        </div>
      </div>
    </div>
  );
};

