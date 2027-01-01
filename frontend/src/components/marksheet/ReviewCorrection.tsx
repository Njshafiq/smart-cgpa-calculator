import React, { useState, useEffect, useRef, useCallback } from 'react';
import { SubjectBadge } from '../common/SubjectBadge';
import {
  calculateSgpa,
  groupArrearsByOriginalSemester,
  mergeArrearSubjects,
  removeSubjectAt,
  rowsNeedingConfirmation,
} from '../../utils/calculator';
import { visibleExtractionWarnings } from '../../utils/extractionResult';
import { guestStorage } from '../../services/storage/guestStorage';
import { authService } from '../../services/authService';
import { apiUrl } from '../../config/api';
import {
  AlertTriangle,
  Save,
  CheckCircle2,
  FileText,
  BookOpen,
  ZoomIn,
  ZoomOut,
  HelpCircle,
  Columns,
  Building2,
  ChevronDown,
  ChevronUp,
  Target,
  Trash2,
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
  status?: string;
  internalMarks?: number | null;
  externalMarks?: number | null;
  totalMarks?: number | null;
  creditSource?: 'VERIFIED' | 'EXTRACTED' | 'AI_SUGGESTED' | 'MANUAL' | 'UNVERIFIED';
  evidence?: CurriculumEvidence | null;
  originalSemester?: number | null;
  isArrear?: boolean;
}

interface SubjectSearchResult {
  subjectCode: string;
  subjectName: string;
  credits: number;
  category?: string;
  semester?: number;
  department?: string;
  isVerified?: boolean;
}

interface ReviewCorrectionProps {
  extractionData: any;
  onSaved: () => void;
  onCancel: () => void;
  isGuest?: boolean;
  onDataChange?: (updatedData: any) => void;
}

const STANDARD_UNIVERSITIES = [
  'Anna University',
  'Visvesvaraya Technological University (VTU)',
  'Jawaharlal Nehru Technological University (JNTU)',
  'Other / Autonomous Institution',
];

export const ReviewCorrection: React.FC<ReviewCorrectionProps> = ({
  extractionData,
  onSaved,
  onCancel,
  isGuest = false,
  onDataChange,
}) => {
  // University identification state
  const initialUniv = extractionData.universityName || 'Anna University';
  const isKnownUniv = STANDARD_UNIVERSITIES.slice(0, 3).includes(initialUniv);
  const [selectedUniversity, setSelectedUniversity] = useState<string>(
    isKnownUniv ? initialUniv : 'Other / Autonomous Institution'
  );
  const [customUniversity, setCustomUniversity] = useState<string>(
    isKnownUniv ? '' : initialUniv || ''
  );

  const effectiveUniversity =
    selectedUniversity === 'Other / Autonomous Institution'
      ? customUniversity.trim() || 'Other Institution'
      : selectedUniversity;

  const isAnnaUniv = effectiveUniversity.toLowerCase().includes('anna');

  // Metadata states
  const [showMetadata, setShowMetadata] = useState(true);
  const [studentName, setStudentName] = useState(extractionData.studentName || '');
  const [registerNumber, setRegisterNumber] = useState(extractionData.registerNumber || '');
  const [institutionName, setInstitutionName] = useState(extractionData.institutionName || '');
  const [department, setDepartment] = useState(extractionData.department || '');
  const [degree, setDegree] = useState(extractionData.degree || 'B.E.');
  const [academicYear, setAcademicYear] = useState(extractionData.academicYear || '');
  const [examinationPeriod, setExaminationPeriod] = useState(extractionData.examinationPeriod || '');
  const [semesterNumber, setSemesterNumber] = useState(extractionData.semesterNumber || 1);
  const [regulation, setRegulation] = useState(extractionData.regulationYear || (isAnnaUniv ? '2021' : 'Standard'));

  // Subjects state
  const [subjects, setSubjects] = useState<SubjectItem[]>(
    (extractionData.subjects || []).map((s: any) => ({
      ...s,
      originalCredits: s.credits,
      creditSource:
        s.creditSource ||
        (s.credits !== null && s.credits !== undefined ? (isAnnaUniv ? 'VERIFIED' : 'EXTRACTED') : 'UNVERIFIED'),
    }))
  );

  const [selectedIndex, setSelectedIndex] = useState<number>(extractionData.selectedIndex || 0);
  // Bumped on every row deletion so an evidence fetch started before the
  // deletion cannot resurrect the deleted row (or write evidence onto the
  // row that shifted into its index) when it resolves afterwards.
  const deletionVersionRef = useRef(0);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Synchronize internal state if extractionData identity changes while component stays mounted
  const prevDocIdRef = useRef<string | undefined>(extractionData?.id || extractionData?.uploadId);
  useEffect(() => {
    const currentDocId = extractionData?.id || extractionData?.uploadId;
    if (currentDocId && currentDocId !== prevDocIdRef.current) {
      prevDocIdRef.current = currentDocId;
      const newUniv = extractionData.universityName || 'Anna University';
      const isKnown = STANDARD_UNIVERSITIES.slice(0, 3).includes(newUniv);
      setSelectedUniversity(isKnown ? newUniv : 'Other / Autonomous Institution');
      setCustomUniversity(isKnown ? '' : newUniv || '');
      setStudentName(extractionData.studentName || '');
      setRegisterNumber(extractionData.registerNumber || '');
      setInstitutionName(extractionData.institutionName || '');
      setDepartment(extractionData.department || '');
      setDegree(extractionData.degree || 'B.E.');
      setAcademicYear(extractionData.academicYear || '');
      setExaminationPeriod(extractionData.examinationPeriod || '');
      setSemesterNumber(extractionData.semesterNumber || 1);
      setRegulation(extractionData.regulationYear || (newUniv.toLowerCase().includes('anna') ? '2021' : 'Standard'));
      setSubjects(
        (extractionData.subjects || []).map((s: any) => ({
          ...s,
          originalCredits: s.credits,
          creditSource:
            s.creditSource ||
            (s.credits !== null && s.credits !== undefined && !isNaN(Number(s.credits))
              ? (newUniv.toLowerCase().includes('anna') ? 'VERIFIED' : 'EXTRACTED')
              : 'UNVERIFIED'),
        }))
      );
      setSelectedIndex(extractionData.selectedIndex || 0);
    }
  }, [extractionData]);

  // Continuously notify parent of any modifications so batch document state stays perfectly synchronized
  useEffect(() => {
    if (!onDataChange) return;
    onDataChange({
      ...extractionData,
      universityName: effectiveUniversity,
      customUniversity,
      institutionName,
      studentName,
      registerNumber,
      department,
      degree,
      academicYear,
      examinationPeriod,
      semesterNumber,
      regulationYear: regulation,
      subjects,
      selectedIndex,
    });
  }, [
    onDataChange,
    effectiveUniversity,
    customUniversity,
    institutionName,
    studentName,
    registerNumber,
    department,
    degree,
    academicYear,
    examinationPeriod,
    semesterNumber,
    regulation,
    subjects,
    selectedIndex,
  ]);

  // Evidence panel states
  const [showEvidencePanel, setShowEvidencePanel] = useState(true);
  const [evidenceLoading, setEvidenceLoading] = useState(false);
  const [curriculumZoom, setCurriculumZoom] = useState(1);
  const [documentZoom, setDocumentZoom] = useState(1);

  const evidenceContainerRef = useRef<HTMLDivElement | null>(null);
  const highlightBoxRef = useRef<HTMLDivElement | null>(null);

  const selectedSubject = subjects[selectedIndex] || null;

  const scrollToEvidenceHighlight = useCallback(() => {
    if (highlightBoxRef.current) {
      highlightBoxRef.current.scrollIntoView({
        behavior: 'smooth',
        block: 'center',
        inline: 'center',
      });
    }
  }, []);

  useEffect(() => {
    const timer = setTimeout(scrollToEvidenceHighlight, 250);
    return () => clearTimeout(timer);
  }, [selectedIndex, selectedSubject?.evidence, curriculumZoom, scrollToEvidenceHighlight]);

  // Autocomplete state for curriculum-backed subject search
  const [autocompleteQuery, setAutocompleteQuery] = useState<string>('');
  const [autocompleteIndex, setAutocompleteIndex] = useState<number | null>(null);
  const [autocompleteResults, setAutocompleteResults] = useState<SubjectSearchResult[]>([]);
  const [autocompleteLoading, setAutocompleteLoading] = useState(false);
  const [showAutocomplete, setShowAutocomplete] = useState(false);
  const autocompleteContainerRef = useRef<HTMLDivElement | null>(null);

  // Debounced search for subject name autocomplete (250ms)
  useEffect(() => {
    if (!showAutocomplete || autocompleteIndex === null || autocompleteQuery.trim().length < 2) {
      setAutocompleteResults([]);
      setAutocompleteLoading(false);
      return;
    }

    let active = true;
    setAutocompleteLoading(true);
    const timer = setTimeout(async () => {
      try {
        const res = await fetch(
          apiUrl(`/api/curriculum/search?query=${encodeURIComponent(autocompleteQuery.trim())}&regulation=${encodeURIComponent(
            regulation || '2021'
          )}&department=${encodeURIComponent(department || 'CSE')}`)
        );
        if (res.ok && active) {
          const data: SubjectSearchResult[] = await res.json();
          setAutocompleteResults(data);
        }
      } catch {
        if (active) setAutocompleteResults([]);
      } finally {
        if (active) setAutocompleteLoading(false);
      }
    }, 250);

    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [autocompleteQuery, showAutocomplete, autocompleteIndex, regulation, department]);

  // Close autocomplete on click outside
  useEffect(() => {
    const handleClickOutside = (e: MouseEvent) => {
      if (autocompleteContainerRef.current && !autocompleteContainerRef.current.contains(e.target as Node)) {
        setShowAutocomplete(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  // On university, regulation, or department change, or on load: auto-fetch curriculum evidence & fill credits for Anna Univ
  useEffect(() => {
    if (!isAnnaUniv) return;

    let isMounted = true;
    const deletionVersionAtStart = deletionVersionRef.current;
    const fetchAllEvidenceAndFillCredits = async () => {
      setEvidenceLoading(true);
      try {
        const updated = await Promise.all(
          subjects.map(async (s) => {
            if (!s.subjectCode) return s;
            // If already verified and has evidence with credits, preserve.
            // Browser-OCR subjects enriched from the static client
            // curriculum arrive VERIFIED with official credits and no
            // backend evidence object — skip the evidence call for them
            // too, so a clean guest screenshot flow stays zero-backend.
            if (
              s.credits !== null && s.credits !== undefined && !isNaN(Number(s.credits)) &&
              (s.evidence || s.creditSource === 'VERIFIED')
            ) {
              return s;
            }

            try {
              const res = await fetch(
                apiUrl(`/api/curriculum/evidence?regulation=${encodeURIComponent(
                  regulation || '2021'
                )}&department=${encodeURIComponent(department || 'CSE')}&subjectCode=${encodeURIComponent(
                  s.subjectCode
                )}`)
              );
              if (res.ok) {
                const evidence: CurriculumEvidence = await res.json();
                const officialCredits = evidence.credits;
                const shouldAutoFill =
                  s.credits === null ||
                  s.credits === undefined ||
                  isNaN(Number(s.credits)) ||
                  s.creditSource === 'UNVERIFIED';

                return {
                  ...s,
                  evidence,
                  subjectName:
                    s.subjectName && !s.subjectName.startsWith('Subject ')
                      ? s.subjectName
                      : evidence.subjectName || s.subjectName,
                  credits: shouldAutoFill ? officialCredits : s.credits,
                  creditSource: shouldAutoFill
                    ? ('VERIFIED' as const)
                    : s.creditSource || ('VERIFIED' as const),
                  needsConfirmation: shouldAutoFill ? false : s.needsConfirmation,
                };
              }
            } catch {
              // Silently ignore per subject
            }
            return s;
          })
        );

        // Skip if a row was deleted while fetching: `updated` was built
        // from the pre-deletion list and would bring the deleted row back.
        if (isMounted && deletionVersionRef.current === deletionVersionAtStart) {
          setSubjects(updated);
        }
      } catch {
        // Silently tolerate
      } finally {
        if (isMounted) setEvidenceLoading(false);
      }
    };

    fetchAllEvidenceAndFillCredits();
    return () => {
      isMounted = false;
    };
  }, [selectedUniversity, customUniversity, regulation, department, isAnnaUniv]);

  // On selecting a single subject, ensure evidence is fetched if missing
  useEffect(() => {
    if (!isAnnaUniv || !selectedSubject || selectedSubject.evidence) return;

    let isMounted = true;
    const fetchEvidence = async () => {
      setEvidenceLoading(true);
      try {
        const res = await fetch(
          apiUrl(`/api/curriculum/evidence?regulation=${regulation || '2021'}&department=${encodeURIComponent(
            department || 'CSE'
          )}&subjectCode=${encodeURIComponent(selectedSubject.subjectCode)}`)
        );
        if (res.ok && isMounted) {
          const evidence: CurriculumEvidence = await res.json();
          setSubjects((prev) =>
            prev.map((s, idx) => {
              if (idx !== selectedIndex) return s;
              const shouldAutoFill =
                s.credits === null ||
                s.credits === undefined ||
                isNaN(Number(s.credits)) ||
                s.creditSource === 'UNVERIFIED';

              return {
                ...s,
                evidence,
                subjectName:
                  s.subjectName && !s.subjectName.startsWith('Subject ')
                    ? s.subjectName
                    : evidence.subjectName || s.subjectName,
                credits: shouldAutoFill ? evidence.credits : s.credits,
                creditSource: shouldAutoFill ? 'VERIFIED' : s.creditSource,
                needsConfirmation: shouldAutoFill ? false : s.needsConfirmation,
              };
            })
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
  }, [selectedIndex, selectedSubject?.subjectCode, regulation, department, isAnnaUniv]);

  // Fetch evidence for an individual subject on user correction or autocomplete selection
  const fetchSubjectEvidence = async (idx: number, code: string) => {
    if (!isAnnaUniv || !code || code.trim().length < 4) return;
    const cleanCode = code.trim().toUpperCase();
    const deletionVersionAtStart = deletionVersionRef.current;
    setEvidenceLoading(true);
    try {
      const res = await fetch(
        apiUrl(`/api/curriculum/evidence?regulation=${encodeURIComponent(
          regulation || '2021'
        )}&department=${encodeURIComponent(department || 'CSE')}&subjectCode=${encodeURIComponent(cleanCode)}`)
      );
      // A deletion since this fetch started shifted row indexes; applying
      // by the old index would overwrite the wrong subject.
      if (res.ok && deletionVersionRef.current === deletionVersionAtStart) {
        const evidence: CurriculumEvidence = await res.json();
        setSubjects((prev) => {
          const copy = [...prev];
          if (!copy[idx]) return prev;
          const officialCredits = Number(evidence.credits);
          const hasValidCredits = !isNaN(officialCredits) && officialCredits > 0;
          copy[idx] = {
            ...copy[idx],
            evidence,
            subjectCode: cleanCode,
            subjectName: evidence.subjectName || copy[idx].subjectName,
            credits: hasValidCredits ? officialCredits : copy[idx].credits,
            creditSource: hasValidCredits ? 'VERIFIED' : 'UNVERIFIED',
            needsConfirmation: !hasValidCredits,
            confirmationReason: hasValidCredits ? '' : 'Official credits unverified; manual confirmation required',
          };
          return copy;
        });
      }
    } catch {
      // Tolerate fetch errors
    } finally {
      setEvidenceLoading(false);
    }
  };

  const selectAutocompleteSuggestion = (idx: number, suggestion: SubjectSearchResult) => {
    setShowAutocomplete(false);
    setAutocompleteIndex(null);
    setSubjects((prev) => {
      const copy = [...prev];
      const validCredits = Number(suggestion.credits) > 0 ? Number(suggestion.credits) : copy[idx].credits;
      copy[idx] = {
        ...copy[idx],
        subjectCode: suggestion.subjectCode,
        subjectName: suggestion.subjectName,
        credits: validCredits,
        creditSource: Number(suggestion.credits) > 0 ? 'VERIFIED' : copy[idx].creditSource,
        needsConfirmation: Number(suggestion.credits) <= 0,
        confirmationReason: '',
        evidence: null,
      };
      return copy;
    });

    fetchSubjectEvidence(idx, suggestion.subjectCode);
  };

  const updateSubject = (idx: number, field: keyof SubjectItem, val: any) => {
    setSubjects((prev) => {
      const copy = [...prev];
      const updated = { ...copy[idx], [field]: val };
      if (field === 'credits') {
        updated.creditSource = 'MANUAL';
      } else if (field === 'subjectCode') {
        const clean = typeof val === 'string' ? val.trim().toUpperCase() : val;
        updated.subjectCode = clean;
        updated.evidence = null;
        updated.creditSource = 'UNVERIFIED';
      }
      copy[idx] = updated;
      return copy;
    });

    if (field === 'subjectCode' && typeof val === 'string' && val.trim().length >= 4) {
      fetchSubjectEvidence(idx, val.trim().toUpperCase());
    }
  };

  const applyOfficialCredits = (idx: number) => {
    const sub = subjects[idx];
    if (sub && sub.evidence) {
      const officialCredits = Number(sub.evidence.credits);
      if (!isNaN(officialCredits) && officialCredits > 0) {
        setSubjects((prev) => {
          const copy = [...prev];
          copy[idx] = {
            ...copy[idx],
            credits: officialCredits,
            creditSource: 'VERIFIED',
            needsConfirmation: false,
            confirmationReason: '',
          };
          return copy;
        });
      }
    }
  };

  // Remove a wrongly extracted subject row (current-semester or arrear).
  // No confirm dialog: removal is immediate, and everything derived from
  // `subjects` — extracted count, SGPA preview, confirmation list/banner,
  // missing-credits save block, save payload, parent batch sync — updates
  // with it. Selection moves per removeSubjectAt's rules.
  const deleteSubject = (idx: number) => {
    deletionVersionRef.current += 1;
    const next = removeSubjectAt(subjects, idx, selectedIndex);
    setSubjects(next.subjects);
    setSelectedIndex(next.selectedIndex);
    setShowAutocomplete(false);
    setAutocompleteIndex(null);
  };

  const hasMissingCredits = subjects.some(
    (s) => s.credits === null || s.credits === undefined || isNaN(Number(s.credits))
  );

  // SGPA is calculated ONLY for current semester subjects (arrear subjects excluded per Anna University regulations)
  const currentSemesterSubjects = subjects.filter((s) => !s.isArrear);
  const arrearSubjects = subjects.filter((s) => !!s.isArrear);

  const calculated = calculateSgpa(
    regulation,
    currentSemesterSubjects.map((s) => ({
      subjectCode: s.subjectCode,
      subjectName: s.subjectName,
      credits: s.credits !== null && s.credits !== undefined ? Number(s.credits) : 0,
      grade: s.grade,
      isAuditCourse: false,
    })),
    effectiveUniversity
  );

  // Rows that need explicit user confirmation before saving (F13):
  // needsConfirmation flag, confidence below 0.85, or arrear rows whose
  // original semester is unknown (saving would otherwise guess it).
  const confirmationRows = rowsNeedingConfirmation(subjects);

  const handleSave = async () => {
    // F13 gating: never save flagged/low-confidence rows silently.
    if (confirmationRows.length > 0) {
      const listing = confirmationRows
        .map((r) => `- ${r.subjectCode} \u2014 ${r.subjectName}: ${r.reasons.join('; ')}`)
        .join('\n');
      const confirmed = window.confirm(
        `The following ${confirmationRows.length} subject(s) need your attention before saving:\n\n${listing}\n\nI have checked these rows against my marksheet and want to save them as shown.`
      );
      if (!confirmed) return;
    }

    setSaving(true);
    setError(null);

    const toSaveSubject = (s: SubjectItem) => ({
      subjectCode: s.subjectCode,
      subjectName: s.subjectName,
      credits: Number(s.credits) || 0,
      grade: s.grade,
      status: s.status,
      internalMarks: s.internalMarks,
      externalMarks: s.externalMarks,
      totalMarks: s.totalMarks,
      creditSource: s.creditSource,
      evidence: s.evidence,
    });

    // Arrears whose original semester is the current semester merge into the
    // current payload; the rest are grouped by original semester (F1).
    const arrearGroups = groupArrearsByOriginalSemester(arrearSubjects, semesterNumber);
    const sameSemesterArrears = arrearGroups.get(semesterNumber) || [];
    arrearGroups.delete(semesterNumber);
    const currentSubjects = mergeArrearSubjects(
      currentSemesterSubjects.map(toSaveSubject) as any[],
      sameSemesterArrears.map(toSaveSubject) as any[],
      { regulation, university: effectiveUniversity, attemptedInSemester: semesterNumber, originalSemester: semesterNumber }
    );

    const payload = {
      semesterNumber,
      regulationYear: regulation,
      sgpa: calculated.gpa,
      totalCreditsRegistered: calculated.totalCreditsRegistered,
      totalCreditsEarned: calculated.totalCreditsEarned,
      forceOverwrite: true,
      subjects: currentSubjects,
    };

    // Guest save (also the auth-expired fallback): current semester plus
    // arrear rows merged into their original semester records (F1/F10).
    // Status is derived from the new grade, so a failed re-attempt stays
    // PENDING, and prior attempts are preserved in `attempts`.
    const saveAsGuest = () => {
      guestStorage.saveSemester({
        semesterNumber,
        regulation,
        sgpa: calculated.gpa,
        totalCreditsRegistered: calculated.totalCreditsRegistered,
        totalCreditsEarned: calculated.totalCreditsEarned,
        universityName: effectiveUniversity,
        institutionName,
        studentName,
        registerNumber,
        departmentName: department,
        degree,
        academicYear,
        examinationPeriod,
        subjects: currentSubjects as any,
        createdAt: new Date().toISOString(),
      });

      for (const [origSem, arrList] of arrearGroups.entries()) {
        const targetSem = guestStorage.getSemesters().find((s) => s.semesterNumber === origSem);
        const mergedSubjects = mergeArrearSubjects(
          (targetSem?.subjects || []) as any[],
          arrList.map(toSaveSubject) as any[],
          { regulation, university: effectiveUniversity, attemptedInSemester: semesterNumber, originalSemester: origSem }
        );
        const mergedCalc = calculateSgpa(
          targetSem?.regulation || regulation,
          mergedSubjects.map((s) => ({
            subjectCode: s.subjectCode,
            subjectName: s.subjectName,
            credits: s.credits,
            grade: s.grade,
            isAuditCourse: false,
          })),
          effectiveUniversity
        );
        guestStorage.saveSemester({
          ...(targetSem || {
            semesterNumber: origSem,
            regulation,
            universityName: effectiveUniversity,
            createdAt: new Date().toISOString(),
          }),
          subjects: mergedSubjects as any,
          sgpa: mergedCalc.gpa,
          totalCreditsRegistered: mergedCalc.totalCreditsRegistered,
          totalCreditsEarned: mergedCalc.totalCreditsEarned,
        });
      }
    };

    try {
      if (isGuest) {
        saveAsGuest();
        onSaved();
        return;
      }

      const token = authService.getToken();
      if (!token) {
        saveAsGuest();
        onSaved();
        return;
      }

      const authHeaders = {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
      };
      const postSemester = async (body: any) => {
        const res = await fetch(apiUrl('/api/records/semesters'), {
          method: 'POST',
          headers: authHeaders,
          body: JSON.stringify(body),
        });
        if (!res.ok) {
          const err = await res.json().catch(() => ({}));
          const failure: any = new Error(err.message || `Failed to persist semester ${body.semesterNumber}`);
          failure.status = res.status;
          throw failure;
        }
      };

      // F1: authenticated save must send arrear subjects too, grouped by
      // original semester and merged into that semester's existing record
      // (fetched first so its other subjects are preserved). The existing
      // POST /api/records/semesters endpoint already supports this; the API
      // contract is unchanged. If existing records cannot be fetched, abort
      // rather than silently dropping the arrears.
      let existingSemesters: any[] = [];
      if (arrearGroups.size > 0) {
        const listRes = await fetch(apiUrl('/api/records/semesters'), { headers: authHeaders });
        if (listRes.status === 401 || listRes.status === 403) {
          authService.clearSession();
          saveAsGuest();
          onSaved();
          return;
        }
        if (!listRes.ok) {
          throw new Error(
            'Could not load your existing semester records, so arrear subjects were not saved. Nothing was changed; please retry.'
          );
        }
        existingSemesters = await listRes.json();
      }

      const failures: string[] = [];
      const succeeded: number[] = [];

      for (const [origSem, arrList] of arrearGroups.entries()) {
        const existing = existingSemesters.find((s: any) => s.semesterNumber === origSem);
        const mergedSubjects = mergeArrearSubjects(
          existing?.subjects || [],
          arrList.map(toSaveSubject) as any[],
          { regulation, university: effectiveUniversity, attemptedInSemester: semesterNumber, originalSemester: origSem }
        );
        const mergedCalc = calculateSgpa(
          existing?.regulationYear || regulation,
          mergedSubjects.map((s) => ({
            subjectCode: s.subjectCode,
            subjectName: s.subjectName,
            credits: s.credits,
            grade: s.grade,
            isAuditCourse: false,
          })),
          effectiveUniversity
        );
        try {
          await postSemester({
            semesterNumber: origSem,
            regulationYear: existing?.regulationYear || regulation,
            sgpa: mergedCalc.gpa,
            // Backend DTO totals are integers; fractional-credit totals are
            // rounded here (pre-existing F11 limitation).
            totalCreditsRegistered: Math.round(mergedCalc.totalCreditsRegistered),
            totalCreditsEarned: Math.round(mergedCalc.totalCreditsEarned),
            forceOverwrite: true,
            subjects: mergedSubjects.map((s) => ({
              subjectCode: s.subjectCode,
              subjectName: s.subjectName,
              credits: Number(s.credits) || 0,
              grade: s.grade,
              attemptNumber: s.attemptNumber ?? 1,
              isBacklog: s.isBacklog ?? false,
              isCleared: s.isCleared ?? false,
            })),
          });
          succeeded.push(origSem);
        } catch (err: any) {
          if (err.status === 401 || err.status === 403) throw err;
          failures.push(`Semester ${origSem} arrears (${arrList.map((a) => a.subjectCode).join(', ')}): ${err.message}`);
        }
      }

      try {
        await postSemester(payload);
        succeeded.push(semesterNumber);
      } catch (err: any) {
        if (err.status === 401 || err.status === 403) throw err;
        failures.push(`Semester ${semesterNumber}: ${err.message}`);
      }

      if (failures.length > 0) {
        // Surface partial failure instead of reporting success (F1). Saved
        // groups stay saved; retrying re-merges the same attempts safely.
        setError(
          `Some records could not be saved. Saved: ${succeeded.length ? succeeded.map((s) => `Semester ${s}`).join(', ') : 'none'}. ` +
            `Failed: ${failures.join(' | ')}. Please retry saving to complete the rest.`
        );
        return;
      }
      onSaved();
    } catch (err: any) {
      if (err.status === 401 || err.status === 403) {
        authService.clearSession();
        saveAsGuest();
        onSaved();
        return;
      }
      setError(err.message || 'Could not save record');
    } finally {
      setSaving(false);
    }
  };

  // Shown in the banner below whenever the backend sent warnings, even
  // when subjects were extracted (e.g. Vision failed but OCR rows exist).
  const extractionWarnings: string[] = visibleExtractionWarnings(extractionData);
  const hasUncertainty =
    extractionData.needsManualReview ||
    extractionData.timedOut ||
    extractionWarnings.length > 0 ||
    confirmationRows.length > 0;

  const fileUrl = extractionData.fileUrl || null;
  const isPdf = extractionData.fileType === 'application/pdf';

  return (
    <div className="bg-white dark:bg-slate-900 rounded-2xl border border-slate-200 dark:border-slate-700 shadow-sm overflow-hidden space-y-6 p-3 sm:p-6 w-full max-w-full min-w-0">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between pb-4 border-b border-slate-100 dark:border-slate-800 gap-3">
        <div>
          <div className="flex items-center space-x-2">
            <h2 className="text-xl font-bold text-slate-900 dark:text-slate-100">Review & Verify Academic Marksheet</h2>
            <span className="text-xs px-2.5 py-0.5 rounded-full font-bold bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border border-amber-200 dark:border-amber-800">
              University-Agnostic
            </span>
          </div>
          <p className="text-xs text-slate-500 dark:text-slate-400 mt-1">
            Extract academic information first, verify university and curriculum second, and calculate GPA deterministically.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2 sm:gap-3 min-w-0">
          <button
            onClick={() => setShowEvidencePanel(!showEvidencePanel)}
            className={`text-xs font-semibold px-3 py-1.5 rounded-lg border flex items-center space-x-1.5 transition ${
              showEvidencePanel
                ? 'bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border-amber-200 dark:border-amber-800'
                : 'bg-white dark:bg-slate-900 text-slate-600 dark:text-slate-400 border-slate-200 dark:border-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800/70'
            }`}
          >
            <Columns className="w-3.5 h-3.5" />
            <span>{showEvidencePanel ? 'Hide Evidence Panel' : 'Show Evidence Panel'}</span>
          </button>
          <div className="flex items-center space-x-2">
            <span className="text-xs text-slate-500 dark:text-slate-400 font-semibold">Semester:</span>
            <select
              aria-label="Semester number"
              value={semesterNumber}
              onChange={(e) => setSemesterNumber(parseInt(e.target.value))}
              className="text-xs font-bold border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
            >
              {[1, 2, 3, 4, 5, 6, 7, 8].map((s) => (
                <option key={s} value={s}>
                  Semester {s}
                </option>
              ))}
            </select>
          </div>
        </div>
      </div>

      {/* University Identification & Academic Context Section */}
      <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 rounded-xl p-4 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center space-x-2">
            <Building2 className="w-4 h-4 text-amber-600 dark:text-amber-400" />
            <span className="text-xs font-bold uppercase tracking-wider text-slate-800 dark:text-slate-200">
              University & Institution Identification
            </span>
          </div>
          <button
            onClick={() => setShowMetadata(!showMetadata)}
            className="text-xs text-amber-600 dark:text-amber-400 hover:text-amber-800 dark:hover:text-amber-300 font-semibold flex items-center gap-1"
          >
            <span>{showMetadata ? 'Collapse Details' : 'Edit Document Details'}</span>
            {showMetadata ? <ChevronUp className="w-3.5 h-3.5" /> : <ChevronDown className="w-3.5 h-3.5" />}
          </button>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-3 pt-1">
          <div>
            <label className="text-[11px] font-semibold text-slate-600 dark:text-slate-400 block mb-1">
              University
            </label>
            <select
              aria-label="University"
              value={selectedUniversity}
              onChange={(e) => {
                setSelectedUniversity(e.target.value);
                if (e.target.value.toLowerCase().includes('anna')) {
                  setRegulation('2021');
                }
              }}
              className="w-full text-xs font-bold border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
            >
              {STANDARD_UNIVERSITIES.map((u) => (
                <option key={u} value={u}>
                  {u}
                </option>
              ))}
            </select>
            {selectedUniversity === 'Other / Autonomous Institution' && (
              <input
                type="text"
                aria-label="Custom university or institution name"
                placeholder="Enter university or institution name"
                value={customUniversity}
                onChange={(e) => setCustomUniversity(e.target.value)}
                className="w-full mt-2 text-xs border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
              />
            )}
          </div>

          <div>
            <label className="text-[11px] font-semibold text-slate-600 dark:text-slate-400 block mb-1">
              College / Institution
            </label>
            <input
              type="text"
              aria-label="College or institution"
              placeholder="e.g. College of Engineering"
              value={institutionName}
              onChange={(e) => setInstitutionName(e.target.value)}
              className="w-full text-xs border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
            />
          </div>

          <div>
            <label className="text-[11px] font-semibold text-slate-600 dark:text-slate-400 block mb-1">
              Regulation / Grading Scale
            </label>
            {isAnnaUniv ? (
              <select
                aria-label="Regulation or grading scale"
                value={regulation}
                onChange={(e) => setRegulation(e.target.value)}
                className="w-full text-xs font-bold border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
              >
                <option value="2025">Anna Univ Regulation 2025 (S, A+, A, B 6.5, C+...)</option>
                <option value="2021">Anna Univ Regulation 2021 (O, A+, A...)</option>
                <option value="2017">Anna Univ Regulation 2017 (O, A+, A...)</option>
              </select>
            ) : (
              <input
                type="text"
                aria-label="Regulation or grading scale"
                placeholder="e.g. Standard 10-Point Scale"
                value={regulation}
                onChange={(e) => setRegulation(e.target.value)}
                className="w-full text-xs font-semibold border rounded-lg px-2.5 py-1.5 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
              />
            )}
          </div>
        </div>

        {showMetadata && (
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-4 gap-3 pt-3 border-t border-slate-200/70 dark:border-slate-700">
            <div>
              <label className="text-[10px] uppercase font-semibold text-slate-500 dark:text-slate-400 block">Student Name</label>
              <input
                type="text"
                aria-label="Student name"
                value={studentName}
                placeholder="Optional"
                onChange={(e) => setStudentName(e.target.value)}
                className="w-full mt-0.5 text-xs border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
              />
            </div>
            <div>
              <label className="text-[10px] uppercase font-semibold text-slate-500 dark:text-slate-400 block">Register / Roll No</label>
              <input
                type="text"
                aria-label="Register or roll number"
                value={registerNumber}
                placeholder="Optional"
                onChange={(e) => setRegisterNumber(e.target.value)}
                className="w-full mt-0.5 text-xs font-mono border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
              />
            </div>
            <div>
              <label className="text-[10px] uppercase font-semibold text-slate-500 dark:text-slate-400 block">Degree & Branch</label>
              <div className="flex gap-1 mt-0.5">
                <input
                  type="text"
                  aria-label="Degree"
                  value={degree}
                  placeholder="Degree"
                  onChange={(e) => setDegree(e.target.value)}
                  className="w-16 text-xs border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                />
                <input
                  type="text"
                  aria-label="Department or branch"
                  value={department}
                  placeholder="Department / Branch"
                  onChange={(e) => setDepartment(e.target.value)}
                  className="flex-1 min-w-0 text-xs border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                />
              </div>
            </div>
            <div>
              <label className="text-[10px] uppercase font-semibold text-slate-500 dark:text-slate-400 block">Exam Period / Year</label>
              <div className="flex gap-1 mt-0.5">
                <input
                  type="text"
                  aria-label="Examination period"
                  value={examinationPeriod}
                  placeholder="Period"
                  onChange={(e) => setExaminationPeriod(e.target.value)}
                  className="flex-1 min-w-0 text-xs border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                />
                <input
                  type="text"
                  aria-label="Academic year"
                  value={academicYear}
                  placeholder="Year"
                  onChange={(e) => setAcademicYear(e.target.value)}
                  className="w-20 shrink-0 text-xs border rounded px-2 py-1 bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                />
              </div>
            </div>
          </div>
        )}
      </div>

      {hasUncertainty && (
        <div className="bg-amber-50 dark:bg-amber-950/50 border border-amber-200 dark:border-amber-800 rounded-xl p-4 flex items-start gap-3 text-amber-900 dark:text-amber-200">
          <AlertTriangle className="w-5 h-5 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5" />
          <div className="text-xs space-y-1">
            <span className="font-bold block">Extraction Requires Student Confirmation</span>
            <p className="text-amber-800 dark:text-amber-300">
              Some fields have missing credits or require verification. Confirm or edit subjects below before saving.
              Saving will ask you to explicitly confirm the rows listed here.
            </p>
            {extractionWarnings.length > 0 && (
              <ul className="list-disc list-inside text-amber-800 dark:text-amber-300">
                {extractionWarnings.map((warning, i) => (
                  <li key={i}>{warning}</li>
                ))}
              </ul>
            )}
            {confirmationRows.length > 0 && (
              <ul className="list-disc list-inside text-amber-800 dark:text-amber-300">
                {confirmationRows.map((r, i) => (
                  <li key={`${r.subjectCode}-${i}`}>
                    {r.subjectCode} \u2014 {r.subjectName}: {r.reasons.join('; ')}
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}

      {error && (
        <div className="p-3 bg-red-50 dark:bg-red-950/50 text-red-700 dark:text-red-300 border border-red-200 dark:border-red-800 rounded-lg text-sm">
          {error}
        </div>
      )}

      {/* Main 3-Column Review Grid (Left: Original Document, Center: Extracted Subjects, Right: Curriculum Evidence) */}
      <div className={`grid grid-cols-1 gap-5 min-w-0 ${fileUrl && showEvidencePanel ? 'lg:grid-cols-12' : showEvidencePanel ? 'lg:grid-cols-12' : ''}`}>

        {/* PANEL 1 (LEFT): Original Uploaded Document Preview */}
        {fileUrl && (
          <div className="lg:col-span-4 space-y-2 flex flex-col min-w-0 bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 rounded-2xl p-3 shadow-xs">
            <div className="flex items-center justify-between px-1 pb-1 border-b border-slate-200 dark:border-slate-700 text-xs text-slate-700 dark:text-slate-300">
              <div className="flex items-center space-x-1.5 font-bold">
                <FileText className="w-3.5 h-3.5 text-amber-600 dark:text-amber-400" />
                <span>Original Marksheet</span>
              </div>
              <div className="flex items-center space-x-1">
                <button
                  type="button"
                  onClick={() => setDocumentZoom((z) => Math.max(0.6, z - 0.2))}
                  className="p-1 hover:bg-slate-200 dark:hover:bg-slate-700 rounded transition"
                  title="Zoom out"
                >
                  <ZoomOut className="w-3.5 h-3.5 text-slate-600 dark:text-slate-400" />
                </button>
                <span className="font-mono text-[10px] text-slate-600 dark:text-slate-400 font-semibold">{Math.round(documentZoom * 100)}%</span>
                <button
                  type="button"
                  onClick={() => setDocumentZoom((z) => Math.min(2.5, z + 0.2))}
                  className="p-1 hover:bg-slate-200 dark:hover:bg-slate-700 rounded transition"
                  title="Zoom in"
                >
                  <ZoomIn className="w-3.5 h-3.5 text-slate-600 dark:text-slate-400" />
                </button>
              </div>
            </div>

            <div className="flex-1 min-h-[480px] max-h-[640px] overflow-auto border border-slate-200 dark:border-slate-700 rounded-xl bg-white dark:bg-slate-900 flex items-start justify-center p-2">
              {isPdf ? (
                <iframe
                  src={fileUrl}
                  className="w-full h-full min-h-[460px] border-0 rounded-lg"
                  title="Original Marksheet PDF"
                />
              ) : (
                <img
                  src={fileUrl}
                  alt="Original Marksheet"
                  style={{ transform: `scale(${documentZoom})`, transformOrigin: 'top center' }}
                  className="transition-transform duration-150 max-w-full rounded-sm"
                />
              )}
            </div>
          </div>
        )}

        {/* PANEL 2 (CENTER): Extracted Subjects Table */}
        <div className={`space-y-3 flex flex-col min-w-0 ${fileUrl && showEvidencePanel ? 'lg:col-span-5' : fileUrl ? 'lg:col-span-8' : showEvidencePanel ? 'lg:col-span-7' : 'col-span-1'}`}>
          <div className="flex items-center justify-between pb-1 border-b border-slate-200 dark:border-slate-700">
            <div className="flex items-center space-x-2">
              <span className="text-xs font-bold text-slate-800 dark:text-slate-200 uppercase tracking-wide">
                Extracted Subjects ({subjects.length})
              </span>
              <span className="text-[10px] bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 px-2 py-0.5 rounded-full font-bold border border-amber-200 dark:border-amber-800">
                Rule D-21 Verified
              </span>
            </div>
            <span className="text-[11px] text-slate-400 dark:text-slate-500 font-medium">Click row to inspect evidence</span>
          </div>

          <div className="overflow-x-auto max-w-full border border-slate-200 dark:border-slate-700 rounded-xl shadow-xs bg-white dark:bg-slate-900">
            <table className="w-full min-w-[560px] text-left text-sm">
              <thead className="bg-slate-50/80 dark:bg-slate-800/70 border-b border-slate-200 dark:border-slate-700 text-xs font-semibold text-slate-600 dark:text-slate-400">
                <tr>
                  {/* Delete first so it is visible on mobile without
                      horizontally scrolling the wide table. */}
                  <th className="py-2.5 px-1 w-12">
                    <span className="sr-only">Remove subject</span>
                  </th>
                  <th className="py-2.5 px-3">Subject [Code — Name]</th>
                  <th className="py-2.5 px-2.5 w-28">Credits</th>
                  <th className="py-2.5 px-2 w-16">Grade</th>
                  <th className="py-2.5 px-2.5 w-24">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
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
                          ? 'bg-amber-50/90 dark:bg-amber-950/50 ring-2 ring-amber-500 ring-inset'
                          : hasConflict
                          ? 'bg-amber-50/50 dark:bg-amber-950/40 hover:bg-amber-50 dark:hover:bg-amber-950/50'
                          : 'hover:bg-slate-50/80 dark:hover:bg-slate-800/70'
                      }`}
                    >
                      <td className="py-1 px-1 align-middle">
                        <button
                          type="button"
                          aria-label={`Remove subject ${sub.subjectCode || sub.subjectName || idx + 1}${sub.subjectCode && sub.subjectName ? ` — ${sub.subjectName}` : ''}`}
                          title="Remove this subject"
                          onClick={(e) => {
                            e.stopPropagation();
                            deleteSubject(idx);
                          }}
                          className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-lg text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/50 active:bg-red-100 dark:active:bg-red-900/50 focus:outline-none focus:ring-2 focus:ring-red-400 transition"
                        >
                          <Trash2 className="w-5 h-5" aria-hidden="true" />
                        </button>
                      </td>
                      <td className="py-2.5 px-3 space-y-1">
                        <div
                          className="relative flex items-center gap-1.5"
                          ref={autocompleteIndex === idx ? autocompleteContainerRef : undefined}
                        >
                          <input
                            type="text"
                            aria-label={`Subject code for row ${idx + 1}${sub.subjectName ? ` — ${sub.subjectName}` : ''}`}
                            value={sub.subjectCode}
                            onChange={(e) => updateSubject(idx, 'subjectCode', e.target.value)}
                            className="w-20 px-1.5 py-1 text-xs font-mono font-bold border rounded bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                            onClick={(e) => {
                              e.stopPropagation();
                              setSelectedIndex(idx);
                            }}
                          />
                          <div className="relative flex-1">
                            <input
                              type="text"
                              aria-label={`Subject name for row ${idx + 1}${sub.subjectCode ? ` (${sub.subjectCode})` : ''}`}
                              value={sub.subjectName}
                              onChange={(e) => {
                                const val = e.target.value;
                                updateSubject(idx, 'subjectName', val);
                                setAutocompleteQuery(val);
                                setAutocompleteIndex(idx);
                                setShowAutocomplete(true);
                              }}
                              onFocus={() => {
                                setSelectedIndex(idx);
                                if (sub.subjectName && sub.subjectName.length >= 2) {
                                  setAutocompleteQuery(sub.subjectName);
                                  setAutocompleteIndex(idx);
                                  setShowAutocomplete(true);
                                }
                              }}
                              className="w-full px-1.5 py-1 text-xs border rounded bg-white dark:bg-slate-900 text-slate-800 dark:text-slate-200"
                              onClick={(e) => e.stopPropagation()}
                            />
                            {/* Autocomplete Suggestions Dropdown */}
                            {showAutocomplete && autocompleteIndex === idx && (
                              <div className="absolute left-0 top-full mt-1 w-[min(20rem,80vw)] max-h-56 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl shadow-xl z-50 overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800">
                                {autocompleteLoading ? (
                                  <div className="p-3 text-center text-xs text-slate-500 dark:text-slate-400 flex items-center justify-center gap-2">
                                    <div className="animate-spin w-3.5 h-3.5 border-2 border-amber-600 border-t-transparent rounded-full" />
                                    <span>Searching curriculum...</span>
                                  </div>
                                ) : autocompleteResults.length > 0 ? (
                                  autocompleteResults.map((sug) => (
                                    <button
                                      key={`${sug.subjectCode}-${sug.subjectName}`}
                                      type="button"
                                      onClick={(e) => {
                                        e.stopPropagation();
                                        selectAutocompleteSuggestion(idx, sug);
                                      }}
                                      className="w-full text-left px-3 py-2 hover:bg-amber-50/70 dark:hover:bg-amber-950/50 transition flex items-start justify-between gap-2 text-xs"
                                    >
                                      <div>
                                        <div className="flex items-center gap-1.5">
                                          <span className="font-mono font-bold text-amber-700 dark:text-amber-300 text-[11px] bg-amber-50 dark:bg-amber-950/50 px-1.5 py-0.5 rounded">
                                            {sug.subjectCode}
                                          </span>
                                          {sug.category && (
                                            <span className="text-[9px] font-semibold text-slate-500 dark:text-slate-400 bg-slate-100 dark:bg-slate-800 px-1 rounded">
                                              {sug.category}
                                            </span>
                                          )}
                                        </div>
                                        <p className="font-medium text-slate-800 dark:text-slate-200 text-xs mt-0.5 line-clamp-1">
                                          {sug.subjectName}
                                        </p>
                                      </div>
                                      <span className="shrink-0 text-[10px] font-bold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-1.5 py-0.5 rounded">
                                        {sug.credits} cr
                                      </span>
                                    </button>
                                  ))
                                ) : (
                                  <div className="p-3 text-center text-[11px] text-slate-500 dark:text-slate-400">
                                    No official subjects found matching "{autocompleteQuery}". Manual entry preserved.
                                  </div>
                                )}
                              </div>
                            )}
                          </div>
                        </div>
                        <div className="flex items-center gap-1.5 flex-wrap">
                          <SubjectBadge subjectCode={sub.subjectCode} subjectName={sub.subjectName} />
                          {sub.isArrear && (
                            <span className="inline-flex items-center gap-1 text-[9px] font-bold px-1.5 py-0.5 rounded bg-amber-100 dark:bg-amber-900/50 text-amber-800 dark:text-amber-300 border border-amber-300 dark:border-amber-700">
                              Arrear (Sem {sub.originalSemester || '?'})
                            </span>
                          )}
                        </div>
                      </td>
                      <td className="py-2.5 px-2.5 space-y-1">
                        <div className="flex items-center gap-1">
                          <input
                            aria-label={`Credits for ${sub.subjectCode || `row ${idx + 1}`}${sub.subjectName ? ` — ${sub.subjectName}` : ''}`}
                            type="number"
                            step="0.5"
                            min="0"
                            placeholder="Req"
                            value={sub.credits === null || sub.credits === undefined ? '' : sub.credits}
                            onChange={(e) => {
                              const val = e.target.value === '' ? null : parseFloat(e.target.value);
                              updateSubject(idx, 'credits', val);
                            }}
                            className={`w-14 px-1.5 py-1 text-xs border rounded font-bold text-center ${
                              sub.credits === null || sub.credits === undefined
                                ? 'border-red-400 bg-red-50 dark:bg-red-950/50 text-red-900 dark:text-red-200 focus:ring-red-400 ring-2'
                                : 'bg-white dark:bg-slate-900 border-slate-200 dark:border-slate-700 text-slate-800 dark:text-slate-200'
                            }`}
                            onClick={(e) => e.stopPropagation()}
                          />
                          <span
                            className={`inline-flex items-center px-1.5 py-0.5 rounded text-[8px] font-bold uppercase tracking-wider ${
                              source === 'VERIFIED'
                                ? 'bg-emerald-100 dark:bg-emerald-900/50 text-emerald-800 dark:text-emerald-300'
                                : source === 'AI_SUGGESTED'
                                ? 'bg-purple-100 dark:bg-purple-900/50 text-purple-800 dark:text-purple-300'
                                : source === 'EXTRACTED'
                                ? 'bg-blue-100 dark:bg-blue-900/50 text-blue-800 dark:text-blue-300'
                                : source === 'MANUAL'
                                ? 'bg-amber-100 dark:bg-amber-900/50 text-amber-800 dark:text-amber-300'
                                : 'bg-red-100 dark:bg-red-900/50 text-red-800 dark:text-red-300'
                            }`}
                          >
                            {source}
                          </span>
                        </div>
                        {hasConflict && (
                          <p className="text-[9px] text-amber-700 dark:text-amber-300 font-semibold leading-tight">
                            Official: {sub.evidence?.credits}
                          </p>
                        )}
                        {(sub.credits === null || sub.credits === undefined) && (
                          <p className="text-[9px] text-red-600 dark:text-red-400 font-bold leading-tight">
                            Required
                          </p>
                        )}
                      </td>
                      <td className="py-2.5 px-2">
                        <input
                          type="text"
                          aria-label={`Grade for ${sub.subjectCode || `row ${idx + 1}`}${sub.subjectName ? ` — ${sub.subjectName}` : ''}`}
                          value={sub.grade}
                          onChange={(e) => updateSubject(idx, 'grade', e.target.value.toUpperCase())}
                          className="w-11 px-1 py-1 text-xs border rounded bg-white dark:bg-slate-900 font-black text-center text-slate-800 dark:text-slate-200"
                          onClick={(e) => e.stopPropagation()}
                        />
                      </td>
                      <td className="py-2.5 px-2.5 space-y-1">
                        {sub.totalMarks !== null && sub.totalMarks !== undefined ? (
                          <span className="text-xs font-mono font-bold text-slate-700 dark:text-slate-300 block">
                            {sub.totalMarks}
                          </span>
                        ) : sub.status ? (
                          <span className={`text-[10px] font-bold px-1.5 py-0.5 rounded ${
                            sub.status.toUpperCase() === 'PASS' || sub.status.toUpperCase() === 'CLEARED'
                              ? 'bg-emerald-50 dark:bg-emerald-950/50 text-emerald-700 dark:text-emerald-300'
                              : 'bg-rose-50 dark:bg-rose-950/50 text-rose-700 dark:text-rose-300'
                          }`}>
                            {sub.status}
                          </span>
                        ) : sub.evidence ? (
                          <span className="inline-flex items-center text-[10px] font-bold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 px-2 py-0.5 rounded border border-emerald-200 dark:border-emerald-800">
                            <CheckCircle2 className="w-3 h-3 mr-1 text-emerald-600 dark:text-emerald-400" />
                            Official
                          </span>
                        ) : (
                          <span className="inline-flex items-center text-[10px] font-semibold text-slate-500 dark:text-slate-400 bg-slate-100 dark:bg-slate-800 px-2 py-0.5 rounded">
                            <HelpCircle className="w-3 h-3 mr-1 text-slate-400 dark:text-slate-500" />
                            Pending
                          </span>
                        )}
                      </td>
                    </tr>
                  );
                })}
                {subjects.length === 0 && (
                  <tr>
                    <td colSpan={5} className="py-6 px-3 text-center text-xs text-slate-500 dark:text-slate-400">
                      No subjects left to review. Cancel and re-upload the marksheet to extract again.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* PANEL 3 (RIGHT): Official Curriculum Evidence */}
        {showEvidencePanel && (
          <div className={`space-y-3 flex flex-col min-w-0 ${fileUrl ? 'lg:col-span-3' : 'lg:col-span-5'} lg:border-l border-slate-200 dark:border-slate-700 pl-0 lg:pl-4`}>
            <div className="flex items-center justify-between pb-1 border-b border-slate-200 dark:border-slate-700">
              <div className="flex items-center space-x-1.5">
                <BookOpen className="w-4 h-4 text-amber-600 dark:text-amber-400" />
                <h3 className="text-xs font-bold uppercase tracking-wider text-slate-800 dark:text-slate-200">
                  Curriculum Evidence
                </h3>
              </div>
              {selectedSubject && (
                <span className="text-xs font-mono font-bold text-amber-700 dark:text-amber-300 bg-amber-50 dark:bg-amber-950/50 px-2 py-0.5 rounded border border-amber-200 dark:border-amber-800">
                  {selectedSubject.subjectCode}
                </span>
              )}
            </div>

            {!isAnnaUniv ? (
              <div className="border border-slate-200 dark:border-slate-700 rounded-xl p-4 text-center text-xs text-slate-600 dark:text-slate-400 space-y-2 bg-slate-50 dark:bg-slate-800/70">
                <Building2 className="w-7 h-7 text-amber-500 dark:text-amber-400 mx-auto" />
                <p className="font-bold text-slate-800 dark:text-slate-200 text-sm">
                  {effectiveUniversity}
                </p>
                <p className="text-[11px] text-slate-500 dark:text-slate-400 leading-relaxed">
                  Automated curriculum verification is active for Anna University. For other institutions, verify credits against your official syllabus.
                </p>
              </div>
            ) : selectedSubject ? (
              <div className="space-y-3">
                {/* Subject Details & Discrepancy Action */}
                <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 rounded-xl p-3 space-y-2 text-xs">
                  <div className="flex items-start justify-between">
                    <div>
                      <span className="text-[10px] text-slate-400 dark:text-slate-500 font-bold uppercase">Official Name</span>
                      <p className="font-bold text-slate-800 dark:text-slate-200 text-xs">
                        {selectedSubject.evidence?.subjectName || selectedSubject.subjectName}
                      </p>
                    </div>
                    {selectedSubject.evidence && (
                      <span className="px-1.5 py-0.5 text-[9px] font-bold rounded bg-emerald-100 dark:bg-emerald-900/50 text-emerald-800 dark:text-emerald-300">
                        {selectedSubject.evidence.category || 'Subject'}
                      </span>
                    )}
                  </div>

                  <div className="grid grid-cols-2 gap-2 pt-1 border-t border-slate-200/60 dark:border-slate-700">
                    <div>
                      <span className="text-[9px] text-slate-400 dark:text-slate-500 font-semibold block">Extracted</span>
                      <span className="font-bold text-slate-700 dark:text-slate-300 text-xs">
                        {selectedSubject.credits !== null && selectedSubject.credits !== undefined
                          ? selectedSubject.credits
                          : 'None'}
                      </span>
                    </div>
                    <div>
                      <span className="text-[9px] text-slate-400 dark:text-slate-500 font-semibold block">Official</span>
                      <span className="font-black text-amber-700 dark:text-amber-300 text-xs">
                        {selectedSubject.evidence && Number(selectedSubject.evidence.credits) > 0
                          ? `${selectedSubject.evidence.credits} cr`
                          : 'Not Verified'}
                      </span>
                    </div>
                  </div>

                  {/* Discrepancy Resolution Banner */}
                  {selectedSubject.evidence &&
                    selectedSubject.credits !== null &&
                    selectedSubject.credits !== undefined &&
                    Number(selectedSubject.evidence.credits) > 0 &&
                    Number(selectedSubject.credits) !== Number(selectedSubject.evidence.credits) && (
                      <div className="bg-amber-100/70 dark:bg-amber-900/50 border border-amber-300 dark:border-amber-700 rounded-lg p-2 mt-1 space-y-1">
                        <span className="font-bold text-amber-900 dark:text-amber-200 block flex items-center gap-1 text-[11px]">
                          <AlertTriangle className="w-3 h-3 text-amber-700 dark:text-amber-300 inline" />
                          Credit Discrepancy
                        </span>
                        <p className="text-[10px] text-amber-800 dark:text-amber-300">
                          Extracted {selectedSubject.credits} cr, official assigns {selectedSubject.evidence.credits} cr.
                        </p>
                        <button
                          type="button"
                          onClick={() => applyOfficialCredits(selectedIndex)}
                          className="w-full mt-1 py-1 px-2 bg-amber-600 hover:bg-amber-700 text-white font-bold rounded text-[10px] shadow-sm transition"
                        >
                          Adopt Official ({selectedSubject.evidence.credits})
                        </button>
                      </div>
                    )}
                </div>

                {/* Evidence Document Reference & Excerpt */}
                {selectedSubject.evidence ? (
                  <div className="border border-slate-200 dark:border-slate-700 rounded-xl overflow-hidden bg-white dark:bg-slate-900 shadow-xs space-y-2.5 p-2.5">
                    <div className="flex items-center justify-between text-xs">
                      <div>
                        <span className="text-[9px] text-slate-400 dark:text-slate-500 uppercase font-semibold block">Source PDF</span>
                        <span className="font-mono font-bold text-slate-700 dark:text-slate-300 truncate max-w-[150px] block text-[11px]">
                          {selectedSubject.evidence.sourceDocument}
                        </span>
                      </div>
                      <span className="px-2 py-0.5 rounded font-bold text-[10px] bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-300">
                        Page {selectedSubject.evidence.sourcePage}
                      </span>
                    </div>

                    {/* Text Excerpt */}
                    {selectedSubject.evidence.textExcerpt && (
                      <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200 dark:border-slate-700 rounded-lg p-2 font-mono text-[10px] text-slate-700 dark:text-slate-300 leading-snug overflow-x-auto">
                        <span className="text-[8px] uppercase font-bold text-slate-400 dark:text-slate-500 block mb-0.5">
                          Extracted Curriculum Row:
                        </span>
                        {selectedSubject.evidence.textExcerpt}
                      </div>
                    )}

                    {/* Rendered PDF Page with Highlighted Bounding Box */}
                    <div className="space-y-1">
                      <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
                        <span className="font-semibold text-[10px] flex items-center gap-1">
                          <span>Page Excerpt</span>
                          <button
                            type="button"
                            onClick={scrollToEvidenceHighlight}
                            className="text-[9px] font-bold text-amber-700 dark:text-amber-300 bg-amber-50 dark:bg-amber-950/50 hover:bg-amber-100 dark:hover:bg-amber-900/50 px-1.5 py-0.5 rounded border border-amber-200 dark:border-amber-800 transition inline-flex items-center gap-0.5"
                            title="Scroll and center on highlighted syllabus row"
                          >
                            <Target className="w-2.5 h-2.5" />
                            <span>Locate</span>
                          </button>
                        </span>
                        <div className="flex items-center space-x-1">
                          <button
                            type="button"
                            onClick={() => setCurriculumZoom((z) => Math.max(0.8, z - 0.2))}
                            className="p-1 hover:bg-slate-100 dark:hover:bg-slate-800 rounded"
                            title="Zoom out"
                          >
                            <ZoomOut className="w-3 h-3" />
                          </button>
                          <span className="font-mono text-[9px]">{Math.round(curriculumZoom * 100)}%</span>
                          <button
                            type="button"
                            onClick={() => setCurriculumZoom((z) => Math.min(2.5, z + 0.2))}
                            className="p-1 hover:bg-slate-100 dark:hover:bg-slate-800 rounded"
                            title="Zoom in"
                          >
                            <ZoomIn className="w-3 h-3" />
                          </button>
                        </div>
                      </div>

                      <div
                        ref={evidenceContainerRef}
                        className="relative border border-slate-300 dark:border-slate-600 rounded-lg overflow-auto max-h-72 bg-slate-100 dark:bg-slate-800 p-1 text-center"
                      >
                        <div
                          className="relative inline-block transition-transform duration-150 mx-auto"
                          style={{
                            transform: `scale(${curriculumZoom})`,
                            transformOrigin: 'top center',
                          }}
                        >
                          <img
                            src={apiUrl(`/api/curriculum/page-image?document=${encodeURIComponent(
                              selectedSubject.evidence.sourceDocument
                            )}&page=${selectedSubject.evidence.sourcePage}&dpi=150`)}
                            alt={`Curriculum page ${selectedSubject.evidence.sourcePage}`}
                            className="block max-w-none w-[520px] shadow-sm"
                            loading="lazy"
                            onLoad={scrollToEvidenceHighlight}
                          />
                          {/* Bounding Box Highlight Overlay */}
                          {selectedSubject.evidence.boundingBox && (
                            <div
                              ref={highlightBoxRef}
                              style={{
                                left: `${selectedSubject.evidence.boundingBox.x * 100}%`,
                                top: `${selectedSubject.evidence.boundingBox.y * 100}%`,
                                width: `${selectedSubject.evidence.boundingBox.width * 100}%`,
                                height: `${Math.max(selectedSubject.evidence.boundingBox.height * 100, 1.8)}%`,
                              }}
                              className="absolute border-2 border-amber-600 bg-amber-500/30 rounded-xs shadow-md ring-4 ring-amber-400/60 pointer-events-none transition-all duration-300"
                            />
                          )}
                        </div>
                      </div>
                    </div>
                  </div>
                ) : evidenceLoading ? (
                  <div className="border border-slate-200 dark:border-slate-700 rounded-xl p-6 text-center text-xs text-slate-500 dark:text-slate-400 space-y-2">
                    <div className="animate-spin w-5 h-5 border-2 border-amber-600 border-t-transparent rounded-full mx-auto" />
                    <span>Searching official curriculum sources...</span>
                  </div>
                ) : (
                  <div className="border border-dashed border-slate-300 dark:border-slate-600 rounded-xl p-5 text-center text-xs text-slate-500 dark:text-slate-400 space-y-1.5">
                    <BookOpen className="w-7 h-7 text-slate-400 dark:text-slate-500 mx-auto" />
                    <p className="font-semibold text-slate-700 dark:text-slate-300 text-xs">No Official Evidence Found</p>
                    <p className="text-[10px] text-slate-500 dark:text-slate-400 max-w-xs mx-auto leading-relaxed">
                      Subject code <b>{selectedSubject.subjectCode}</b> was not found in accredited R2021 curriculum PDFs.
                      Please confirm credits manually before saving.
                    </p>
                  </div>
                )}
              </div>
            ) : (
              <div className="border border-slate-200 dark:border-slate-700 rounded-xl p-6 text-center text-xs text-slate-400 dark:text-slate-500">
                Select a subject row from the center table to inspect curriculum evidence.
              </div>
            )}
          </div>
        )}
      </div>

      {/* Verified Calculation Preview & Save Actions */}
      {calculated.message && (
        <div className="bg-blue-50 dark:bg-blue-950/50 border border-blue-200 dark:border-blue-800 text-blue-800 dark:text-blue-300 rounded-xl p-3 text-xs flex items-center gap-2">
          <span className="font-semibold block">{calculated.message}</span>
        </div>
      )}

      <div className="bg-slate-50 dark:bg-slate-800/70 p-4 rounded-xl border border-slate-200 dark:border-slate-700 flex flex-col sm:flex-row sm:flex-wrap sm:items-center sm:justify-between gap-4 min-w-0">
        <div className="flex flex-wrap items-center gap-x-6 gap-y-3 text-sm min-w-0">
          <div>
            <span className="text-xs text-slate-500 dark:text-slate-400 block">Calculated SGPA</span>
            <span className="text-2xl font-black text-amber-700 dark:text-amber-300">{calculated.gpa !== null ? calculated.gpa.toFixed(2) : '—'}</span>
          </div>
          <div>
            <span className="text-xs text-slate-500 dark:text-slate-400 block">Percentage</span>
            <span className="text-lg font-bold text-slate-800 dark:text-slate-200">{calculated.percentageEquivalent !== null ? `${calculated.percentageEquivalent.toFixed(2)}%` : '—'}</span>
          </div>
          <div>
            <span className="text-xs text-slate-500 dark:text-slate-400 block">Credits</span>
            <span className="text-lg font-bold text-slate-800 dark:text-slate-200">
              {calculated.totalCreditsEarned} / {calculated.totalCreditsRegistered}
            </span>
          </div>
          <div>
            <span className="text-xs text-slate-500 dark:text-slate-400 block">Grading Scale</span>
            <span className="text-xs font-bold text-slate-700 dark:text-slate-300 bg-white dark:bg-slate-900 px-2 py-1 rounded border border-slate-200 dark:border-slate-700">
              {isAnnaUniv ? `Anna Univ R${regulation}` : '10-Point Scale'}
            </span>
          </div>
        </div>

        <div className="flex items-center gap-3 w-full sm:w-auto">
          <button
            onClick={onCancel}
            className="px-4 py-2.5 text-xs font-semibold text-slate-600 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200 border rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition shrink-0"
          >
            Cancel
          </button>
          <button
            onClick={handleSave}
            disabled={saving || hasMissingCredits}
            className="inline-flex flex-1 sm:flex-none items-center justify-center space-x-2 px-5 py-2.5 text-xs font-bold text-white bg-amber-800 hover:bg-amber-900 dark:bg-amber-800 dark:hover:bg-amber-700 rounded-lg shadow-sm transition disabled:opacity-50 disabled:cursor-not-allowed min-w-0"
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
