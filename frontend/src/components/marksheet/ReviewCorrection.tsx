import React, { useState, useEffect } from 'react';
import { SubjectBadge } from '../common/SubjectBadge';
import { calculateSgpa } from '../../utils/calculator';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import {
  AlertTriangle,
  Save,
  CheckCircle2,
  FileText,
  BookOpen,
  ZoomIn,
  ZoomOut,
  HelpCircle,
  Columns
} from 'lucide-react';

interface BoundingBox {
  x: number;
  y: number;
  width: number;
  height: number;
}

interface CurriculumEvidence {
  university: string;
  regulation: string;
  department: string;
  semester?: number;
  subjectCode: string;
  subjectName: string;
  credits: number;
  category?: string;
  sourceDocument: string;
  sourcePage: number;
  textExcerpt: string;
  boundingBox?: BoundingBox;
  verificationStatus: string;
}

interface SubjectItem {
  subjectCode: string;
  subjectName: string;
  credits: number | null | undefined;
  originalCredits?: number | null;
  grade: string;
  confidence?: number;
  needsConfirmation?: boolean;
  confirmationReason?: string;
  isBacklog?: boolean;
  creditSource?: 'VERIFIED' | 'EXTRACTED' | 'MANUAL' | 'UNVERIFIED';
  evidence?: CurriculumEvidence | null;
}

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
  const [subjects, setSubjects] = useState<SubjectItem[]>(
    (extractionData.subjects || []).map((s: any) => ({
      ...s,
      originalCredits: s.credits,
      creditSource: s.creditSource || (s.credits !== null && s.credits !== undefined ? 'VERIFIED' : 'UNVERIFIED'),
    }))
  );
  const [semesterNumber, setSemesterNumber] = useState(extractionData.semesterNumber || 1);
  const [regulation] = useState(extractionData.regulationYear || '2021');
  const [selectedIndex, setSelectedIndex] = useState<number>(0);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Evidence panel states
  const [showEvidencePanel, setShowEvidencePanel] = useState(true);
  const [evidenceLoading, setEvidenceLoading] = useState(false);
  const [curriculumZoom, setCurriculumZoom] = useState(1);
  const [documentZoom, setDocumentZoom] = useState(1);
  const [leftTab, setLeftTab] = useState<'subjects' | 'document'>('subjects');

  const selectedSubject = subjects[selectedIndex] || null;

  // On selecting a subject, if evidence is missing, attempt to fetch it from backend
  useEffect(() => {
    if (!selectedSubject || selectedSubject.evidence) return;

    let isMounted = true;
    const fetchEvidence = async () => {
      setEvidenceLoading(true);
      try {
        const res = await fetch(
          `/api/curriculum/evidence?regulation=${regulation}&department=CSE&subjectCode=${encodeURIComponent(
            selectedSubject.subjectCode
          )}`
        );
        if (res.ok && isMounted) {
          const evidence: CurriculumEvidence = await res.json();
          setSubjects((prev) =>
            prev.map((s, idx) => (idx === selectedIndex ? { ...s, evidence } : s))
          );
        }
      } catch {
        // Silently tolerate if not found
      } finally {
        if (isMounted) setEvidenceLoading(false);
      }
    };

    fetchEvidence();
    return () => {
      isMounted = false;
    };
  }, [selectedIndex, selectedSubject?.subjectCode, regulation]);

  const updateSubject = (idx: number, field: keyof SubjectItem, val: any) => {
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

  const applyOfficialCredits = (idx: number) => {
    const sub = subjects[idx];
    if (sub && sub.evidence) {
      setSubjects((prev) => {
        const copy = [...prev];
        copy[idx] = {
          ...copy[idx],
          credits: sub.evidence!.credits,
          creditSource: 'VERIFIED',
          needsConfirmation: false,
          confirmationReason: '',
        };
        return copy;
      });
    }
  };

  const hasMissingCredits = subjects.some(
    (s) => s.credits === null || s.credits === undefined || isNaN(Number(s.credits))
  );

  const calculated = calculateSgpa(
    regulation,
    subjects.map((s) => ({
      subjectCode: s.subjectCode,
      subjectName: s.subjectName,
      credits: s.credits !== null && s.credits !== undefined ? Number(s.credits) : 0,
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
        creditSource: s.creditSource,
        evidence: s.evidence,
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

  const fileUrl = extractionData.fileUrl || null;
  const isPdf = extractionData.fileType === 'application/pdf';

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden space-y-6 p-6">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between pb-4 border-b border-slate-100 gap-3">
        <div>
          <div className="flex items-center space-x-2">
            <h2 className="text-xl font-bold text-slate-900">Review & Verify Academic Marksheet</h2>
            <span className="text-xs px-2.5 py-0.5 rounded-full font-bold bg-indigo-50 text-indigo-700 border border-indigo-200">
              Evidence-Based Verification
            </span>
          </div>
          <p className="text-xs text-slate-500 mt-1">
            Compare extracted grades and courses against original document and official Anna University syllabus.
          </p>
        </div>
        <div className="flex items-center space-x-3">
          <button
            onClick={() => setShowEvidencePanel(!showEvidencePanel)}
            className={`text-xs font-semibold px-3 py-1.5 rounded-lg border flex items-center space-x-1.5 transition ${
              showEvidencePanel
                ? 'bg-indigo-50 text-indigo-700 border-indigo-200'
                : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-50'
            }`}
          >
            <Columns className="w-3.5 h-3.5" />
            <span>{showEvidencePanel ? 'Hide Evidence Panel' : 'Show Evidence Panel'}</span>
          </button>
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
      </div>

      {hasUncertainty && (
        <div className="bg-amber-50 border border-amber-200 rounded-xl p-4 flex items-start gap-3 text-amber-900">
          <AlertTriangle className="w-5 h-5 text-amber-600 shrink-0 mt-0.5" />
          <div className="text-xs space-y-1">
            <span className="font-bold block">Extraction Requires Student Confirmation (Rule IMP-04)</span>
            <p className="text-amber-800">
              Some fields have discrepancies or require credit confirmation. Verify courses below against official syllabus evidence before committing.
            </p>
          </div>
        </div>
      )}

      {error && (
        <div className="p-3 bg-red-50 text-red-700 border border-red-200 rounded-lg text-sm">
          {error}
        </div>
      )}

      {/* Main Side-by-Side Review Grid */}
      <div className={`grid gap-6 ${showEvidencePanel ? 'lg:grid-cols-12' : 'grid-cols-1'}`}>
        {/* LEFT PANEL: Marksheet & Subject Table */}
        <div className={`space-y-4 ${showEvidencePanel ? 'lg:col-span-7' : 'col-span-1'}`}>
          {/* Sub-tabs for Left Panel: Subjects Table vs Marksheet Document */}
          <div className="flex items-center justify-between border-b border-slate-200 pb-2">
            <div className="flex items-center space-x-2">
              <button
                onClick={() => setLeftTab('subjects')}
                className={`text-xs font-bold px-3 py-1.5 rounded-lg transition ${
                  leftTab === 'subjects'
                    ? 'bg-indigo-600 text-white shadow-sm'
                    : 'text-slate-600 hover:bg-slate-100'
                }`}
              >
                Extracted Subjects ({subjects.length})
              </button>
              {fileUrl && (
                <button
                  onClick={() => setLeftTab('document')}
                  className={`text-xs font-bold px-3 py-1.5 rounded-lg flex items-center space-x-1.5 transition ${
                    leftTab === 'document'
                      ? 'bg-indigo-600 text-white shadow-sm'
                      : 'text-slate-600 hover:bg-slate-100'
                  }`}
                >
                  <FileText className="w-3.5 h-3.5" />
                  <span>Original Document</span>
                </button>
              )}
            </div>
            <span className="text-xs text-slate-400 font-medium">Click row to inspect curriculum</span>
          </div>

          {leftTab === 'subjects' ? (
            /* Subjects Table */
            <div className="overflow-x-auto border border-slate-200 rounded-xl">
              <table className="w-full text-left text-sm">
                <thead className="bg-slate-50 border-b border-slate-200 text-xs font-semibold text-slate-600">
                  <tr>
                    <th className="py-3 px-3">Subject [Code — Name] (Rule D-21)</th>
                    <th className="py-3 px-3 w-32">Credits</th>
                    <th className="py-3 px-3 w-20">Grade</th>
                    <th className="py-3 px-3 w-24">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {subjects.map((sub, idx) => {
                    const isSelected = selectedIndex === idx;
                    const hasConflict =
                      sub.evidence &&
                      sub.credits !== null &&
                      sub.credits !== undefined &&
                      Number(sub.credits) !== Number(sub.evidence.credits);
                    const source = sub.creditSource || 'UNVERIFIED';

                    return (
                      <tr
                        key={idx}
                        onClick={() => setSelectedIndex(idx)}
                        className={`cursor-pointer transition ${
                          isSelected
                            ? 'bg-indigo-50/80 ring-2 ring-indigo-500 ring-inset'
                            : hasConflict
                            ? 'bg-amber-50/50 hover:bg-amber-50'
                            : 'hover:bg-slate-50/70'
                        }`}
                      >
                        <td className="py-2.5 px-3 space-y-1">
                          <div className="flex items-center gap-2">
                            <input
                              type="text"
                              value={sub.subjectCode}
                              onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                              className="w-20 px-1.5 py-1 text-xs font-mono font-bold border rounded bg-white"
                              onClick={(e) => e.stopPropagation()}
                            />
                            <input
                              type="text"
                              value={sub.subjectName}
                              onChange={(e) => updateSubject(idx, 'subjectName', e.target.value)}
                              className="flex-1 px-1.5 py-1 text-xs border rounded bg-white"
                              onClick={(e) => e.stopPropagation()}
                            />
                          </div>
                          <div>
                            <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                          </div>
                        </td>
                        <td className="py-2.5 px-3 space-y-1">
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
                              className={`w-16 px-1.5 py-1 text-xs border rounded font-semibold ${
                                sub.credits === null || sub.credits === undefined
                                  ? 'border-red-400 bg-red-50 text-red-900 focus:ring-red-400 ring-2'
                                  : 'bg-white border-slate-200'
                              }`}
                              onClick={(e) => e.stopPropagation()}
                            />
                            <span
                              className={`inline-flex items-center px-1.5 py-0.5 rounded text-[9px] font-bold uppercase tracking-wider ${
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
                          {hasConflict && (
                            <p className="text-[10px] text-amber-700 font-semibold leading-tight">
                              Differs from official: {sub.evidence?.credits}
                            </p>
                          )}
                          {(sub.credits === null || sub.credits === undefined) && (
                            <p className="text-[10px] text-red-600 font-medium leading-tight">
                              Required
                            </p>
                          )}
                        </td>
                        <td className="py-2.5 px-3">
                          <input
                            type="text"
                            value={sub.grade}
                            onChange={(e) => updateSubject(idx, 'grade', e.target.value.toUpperCase())}
                            className="w-12 px-1 py-1 text-xs border rounded bg-white font-bold text-center"
                            onClick={(e) => e.stopPropagation()}
                          />
                        </td>
                        <td className="py-2.5 px-3">
                          {sub.evidence ? (
                            <span className="inline-flex items-center text-[10px] font-bold text-emerald-700 bg-emerald-50 px-2 py-0.5 rounded border border-emerald-200">
                              <CheckCircle2 className="w-3 h-3 mr-1 text-emerald-600" />
                              Official
                            </span>
                          ) : (
                            <span className="inline-flex items-center text-[10px] font-semibold text-slate-500 bg-slate-100 px-2 py-0.5 rounded">
                              <HelpCircle className="w-3 h-3 mr-1 text-slate-400" />
                              Pending
                            </span>
                          )}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          ) : (
            /* Original Document Viewer */
            <div className="border border-slate-200 rounded-xl overflow-hidden bg-slate-100 p-2 space-y-2">
              <div className="flex items-center justify-between px-2 text-xs text-slate-600">
                <span className="font-semibold">Uploaded File Preview</span>
                <div className="flex items-center space-x-1">
                  <button
                    onClick={() => setDocumentZoom((z) => Math.max(0.6, z - 0.2))}
                    className="p-1 hover:bg-slate-200 rounded"
                    title="Zoom out"
                  >
                    <ZoomOut className="w-3.5 h-3.5" />
                  </button>
                  <span className="font-mono text-[11px]">{Math.round(documentZoom * 100)}%</span>
                  <button
                    onClick={() => setDocumentZoom((z) => Math.min(2.0, z + 0.2))}
                    className="p-1 hover:bg-slate-200 rounded"
                    title="Zoom in"
                  >
                    <ZoomIn className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
              <div className="h-96 overflow-auto border border-slate-300 rounded bg-white flex items-center justify-center p-2">
                {isPdf ? (
                  <iframe
                    src={fileUrl}
                    className="w-full h-full border-0"
                    title="Original Marksheet PDF"
                  />
                ) : (
                  <img
                    src={fileUrl}
                    alt="Original Marksheet"
                    style={{ transform: `scale(${documentZoom})`, transformOrigin: 'top center' }}
                    className="transition-transform duration-150 max-w-full"
                  />
                )}
              </div>
            </div>
          )}
        </div>

        {/* RIGHT PANEL: Official Curriculum Evidence */}
        {showEvidencePanel && (
          <div className="lg:col-span-5 space-y-4 border-l border-slate-200 pl-0 lg:pl-6">
            <div className="flex items-center justify-between pb-2 border-b border-slate-200">
              <div className="flex items-center space-x-2">
                <BookOpen className="w-4 h-4 text-indigo-600" />
                <h3 className="text-xs font-bold uppercase tracking-wider text-slate-800">
                  Curriculum Evidence
                </h3>
              </div>
              {selectedSubject && (
                <span className="text-xs font-mono font-bold text-indigo-700 bg-indigo-50 px-2 py-0.5 rounded">
                  {selectedSubject.subjectCode}
                </span>
              )}
            </div>

            {selectedSubject ? (
              <div className="space-y-4">
                {/* Subject Details & Discrepancy Action */}
                <div className="bg-slate-50 border border-slate-200 rounded-xl p-3.5 space-y-2 text-xs">
                  <div className="flex items-start justify-between">
                    <div>
                      <span className="text-[10px] text-slate-400 font-bold uppercase">Official Name</span>
                      <p className="font-bold text-slate-800 text-sm">
                        {selectedSubject.evidence?.subjectName || selectedSubject.subjectName}
                      </p>
                    </div>
                    {selectedSubject.evidence && (
                      <span className="px-2 py-0.5 text-[10px] font-bold rounded bg-emerald-100 text-emerald-800">
                        {selectedSubject.evidence.category || 'Course'}
                      </span>
                    )}
                  </div>

                  <div className="grid grid-cols-2 gap-2 pt-1 border-t border-slate-200/60">
                    <div>
                      <span className="text-[10px] text-slate-400 font-semibold block">Extracted Credits</span>
                      <span className="font-bold text-slate-700">
                        {selectedSubject.credits !== null && selectedSubject.credits !== undefined
                          ? selectedSubject.credits
                          : 'None'}
                      </span>
                    </div>
                    <div>
                      <span className="text-[10px] text-slate-400 font-semibold block">Official Credits</span>
                      <span className="font-black text-indigo-700">
                        {selectedSubject.evidence ? selectedSubject.evidence.credits : 'Not Verified'}
                      </span>
                    </div>
                  </div>

                  {/* Discrepancy Resolution Banner */}
                  {selectedSubject.evidence &&
                    selectedSubject.credits !== null &&
                    selectedSubject.credits !== undefined &&
                    Number(selectedSubject.credits) !== Number(selectedSubject.evidence.credits) && (
                      <div className="bg-amber-100/70 border border-amber-300 rounded-lg p-2.5 mt-2 space-y-1.5">
                        <span className="font-bold text-amber-900 block flex items-center gap-1">
                          <AlertTriangle className="w-3.5 h-3.5 text-amber-700 inline" />
                          Credit Discrepancy Detected
                        </span>
                        <p className="text-[11px] text-amber-800">
                          Marksheet extracted <b>{selectedSubject.credits} credits</b>, but official curriculum assigns{' '}
                          <b>{selectedSubject.evidence.credits} credits</b>.
                        </p>
                        <button
                          onClick={() => applyOfficialCredits(selectedIndex)}
                          className="w-full mt-1 py-1 px-2.5 bg-indigo-600 hover:bg-indigo-700 text-white font-bold rounded text-[11px] shadow-sm transition"
                        >
                          Adopt Official Credits ({selectedSubject.evidence.credits})
                        </button>
                      </div>
                    )}
                </div>

                {/* Evidence Document Reference & Excerpt */}
                {selectedSubject.evidence ? (
                  <div className="border border-slate-200 rounded-xl overflow-hidden bg-white shadow-xs space-y-3 p-3">
                    <div className="flex items-center justify-between text-xs">
                      <div>
                        <span className="text-[10px] text-slate-400 uppercase font-semibold block">Source PDF</span>
                        <span className="font-mono font-bold text-slate-700 truncate max-w-[200px] block">
                          {selectedSubject.evidence.sourceDocument}
                        </span>
                      </div>
                      <span className="px-2 py-0.5 rounded font-bold text-xs bg-slate-100 text-slate-700">
                        Page {selectedSubject.evidence.sourcePage}
                      </span>
                    </div>

                    {/* Text Excerpt */}
                    {selectedSubject.evidence.textExcerpt && (
                      <div className="bg-slate-50 border border-slate-200 rounded-lg p-2 font-mono text-[11px] text-slate-700 leading-relaxed overflow-x-auto">
                        <span className="text-[9px] uppercase font-bold text-slate-400 block mb-0.5">
                          Extracted Curriculum Row:
                        </span>
                        {selectedSubject.evidence.textExcerpt}
                      </div>
                    )}

                    {/* Rendered PDF Page with Highlighted Bounding Box */}
                    <div className="space-y-1.5">
                      <div className="flex items-center justify-between text-xs text-slate-500">
                        <span className="font-semibold text-[11px]">Official Page Excerpt</span>
                        <div className="flex items-center space-x-1">
                          <button
                            onClick={() => setCurriculumZoom((z) => Math.max(0.8, z - 0.2))}
                            className="p-1 hover:bg-slate-100 rounded"
                            title="Zoom out"
                          >
                            <ZoomOut className="w-3.5 h-3.5" />
                          </button>
                          <span className="font-mono text-[10px]">{Math.round(curriculumZoom * 100)}%</span>
                          <button
                            onClick={() => setCurriculumZoom((z) => Math.min(2.5, z + 0.2))}
                            className="p-1 hover:bg-slate-100 rounded"
                            title="Zoom in"
                          >
                            <ZoomIn className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>

                      <div className="relative border border-slate-300 rounded-lg overflow-auto max-h-72 bg-slate-100 flex items-center justify-center">
                        <div
                          className="relative inline-block transition-transform duration-150"
                          style={{
                            transform: `scale(${curriculumZoom})`,
                            transformOrigin: 'top center',
                          }}
                        >
                          <img
                            src={`/api/curriculum/page-image?document=${encodeURIComponent(
                              selectedSubject.evidence.sourceDocument
                            )}&page=${selectedSubject.evidence.sourcePage}&dpi=150`}
                            alt={`Curriculum page ${selectedSubject.evidence.sourcePage}`}
                            className="block max-w-none w-[600px] shadow-sm"
                            loading="lazy"
                          />
                          {/* Bounding Box Highlight Overlay */}
                          {selectedSubject.evidence.boundingBox && (
                            <div
                              style={{
                                left: `${selectedSubject.evidence.boundingBox.x * 100}%`,
                                top: `${selectedSubject.evidence.boundingBox.y * 100}%`,
                                width: `${selectedSubject.evidence.boundingBox.width * 100}%`,
                                height: `${Math.max(selectedSubject.evidence.boundingBox.height * 100, 1.5)}%`,
                              }}
                              className="absolute border-2 border-indigo-600 bg-indigo-500/25 rounded-xs shadow-sm ring-2 ring-indigo-400/50 pointer-events-none"
                            />
                          )}
                        </div>
                      </div>
                    </div>
                  </div>
                ) : evidenceLoading ? (
                  <div className="border border-slate-200 rounded-xl p-8 text-center text-xs text-slate-500 space-y-2">
                    <div className="animate-spin w-5 h-5 border-2 border-indigo-600 border-t-transparent rounded-full mx-auto" />
                    <span>Searching official curriculum sources...</span>
                  </div>
                ) : (
                  <div className="border border-dashed border-slate-300 rounded-xl p-6 text-center text-xs text-slate-500 space-y-2">
                    <BookOpen className="w-8 h-8 text-slate-400 mx-auto" />
                    <p className="font-semibold text-slate-700">No Official Evidence Found</p>
                    <p className="text-[11px] text-slate-500 max-w-xs mx-auto">
                      Subject code <b>{selectedSubject.subjectCode}</b> was not found in accredited R2021 curriculum PDFs.
                      Please confirm credits manually before saving.
                    </p>
                  </div>
                )}
              </div>
            ) : (
              <div className="border border-slate-200 rounded-xl p-6 text-center text-xs text-slate-400">
                Select a subject row from the left table to inspect curriculum evidence.
              </div>
            )}
          </div>
        )}
      </div>

      {/* Verified Calculation Preview & Save Actions */}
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
