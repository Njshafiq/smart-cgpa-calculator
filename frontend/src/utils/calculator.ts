export interface SubjectCalculationItem {
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  isAuditCourse?: boolean;
}

export interface CalculationResult {
  /** null when no subject has been passed yet — GPA is unavailable, never 0.00. */
  gpa: number | null;
  totalCreditsRegistered: number;
  totalCreditsEarned: number;
  totalGradePoints: number;
  percentageEquivalent: number | null;
  arrearsCount: number;
  hasArrears: boolean;
  message?: string;
}

/** Grade lists per Anna University regulation (manual entry / review). */
export const GRADES_BY_REGULATION: Record<string, string[]> = {
  '2025': ['S', 'A+', 'A', 'B+', 'B', 'C+', 'C', 'U', 'SA', 'WC'],
  '2021': ['O', 'A+', 'A', 'B+', 'B', 'C', 'U', 'RA', 'SA', 'WD'],
  '2017': ['O', 'A+', 'A', 'B+', 'B', 'RA', 'SA', 'W'],
};

export function getGradePoint(regulation: string, grade: string, university?: string): number {
  if (!grade) return 0;
  const g = grade.trim().toUpperCase();
  const reg = regulation ? regulation.trim() : '2021';
  const isAnna = !university || university.toLowerCase().includes('anna');

  if (isAnna && reg === '2025') {
    // Anna University Academic Regulations 2025 (B = 6.5, C+ = 6)
    switch (g) {
      case 'S': return 10;
      case 'A+': return 9;
      case 'A': return 8;
      case 'B+': return 7;
      case 'B': return 6.5;
      case 'C+': return 6;
      case 'C': return 5;
      case 'U':
      case 'SA':
      case 'WC':
      case 'AB':
        return 0;
      default: return 0;
    }
  } else if (isAnna && reg === '2017') {
    // Anna University Regulations 2017 (no C grade; S/A/B/C/D/E is R2013)
    switch (g) {
      case 'O': return 10;
      case 'A+': return 9;
      case 'A': return 8;
      case 'B+': return 7;
      case 'B': return 6;
      case 'RA':
      case 'SA':
      case 'W':
      case 'AB':
        return 0;
      default: return 0;
    }
  } else if (isAnna) {
    // Anna University 2021 Regulation (Clause 15)
    switch (g) {
      case 'O': return 10;
      case 'A+': return 9;
      case 'A': return 8;
      case 'B+': return 7;
      case 'B': return 6;
      case 'C': return 5;
      case 'RA':
      case 'SA':
      case 'W':
      case 'WD':
      case 'AB':
      case 'U':
        return 0;
      default: return 0;
    }
  } else {
    // Standard / UGC 10-point scale for other universities
    switch (g) {
      case 'O':
      case 'S':
      case 'OUTSTANDING':
        return 10;
      case 'A+':
      case 'EXCELLENT':
        return 9;
      case 'A':
      case 'VERY GOOD':
        return 8;
      case 'B+':
      case 'GOOD':
        return 7;
      case 'B':
      case 'ABOVE AVERAGE':
        return 6;
      case 'C+':
      case 'C':
      case 'AVERAGE':
        return 5;
      case 'P':
      case 'D':
      case 'E':
      case 'PASS':
        return 4;
      case 'F':
      case 'RA':
      case 'U':
      case 'SA':
      case 'W':
      case 'WD':
      case 'WC':
      case 'AB':
      case 'FAIL':
        return 0;
      default: return 0;
    }
  }
}

export function isPassGrade(regulation: string, grade: string, university?: string): boolean {
  if (!grade) return false;
  const g = grade.trim().toUpperCase();
  const reg = regulation ? regulation.trim() : '2021';
  const isAnna = !university || university.toLowerCase().includes('anna');

  if (isAnna && reg === '2025') {
    return ['S', 'A+', 'A', 'B+', 'B', 'C+', 'C'].includes(g);
  } else if (isAnna && reg === '2017') {
    return ['O', 'A+', 'A', 'B+', 'B'].includes(g);
  } else if (isAnna) {
    return ['O', 'A+', 'A', 'B+', 'B', 'C'].includes(g);
  } else {
    return [
      'O', 'S', 'OUTSTANDING',
      'A+', 'EXCELLENT',
      'A', 'VERY GOOD',
      'B+', 'GOOD',
      'B', 'ABOVE AVERAGE',
      'C+', 'C', 'AVERAGE',
      'P', 'D', 'E', 'PASS'
    ].includes(g);
  }
}

export function roundHalfUp(num: number, decimals: number = 2): number {
  return Number(Math.round(Number(num + 'e' + decimals)) + 'e-' + decimals);
}

export function calculateSgpa(
  regulation: string,
  subjects: SubjectCalculationItem[],
  university?: string
): CalculationResult {
  let totalCreditsRegistered = 0;
  let totalCreditsEarned = 0;
  let totalGradePoints = 0;
  let arrearsCount = 0;

  for (const sub of subjects) {
    if (!sub || sub.isAuditCourse) continue;
    const cred = sub.credits || 0;
    if (cred <= 0) continue;

    totalCreditsRegistered += cred;
    // Official Anna University rule: GPA is over passed/cleared courses
    // only. Failed/absent/withdrawn subjects are excluded from numerator
    // AND denominator; they stay in the record as arrears until cleared.
    if (isPassGrade(regulation, sub.grade, university)) {
      totalCreditsEarned += cred;
      totalGradePoints += cred * getGradePoint(regulation, sub.grade, university);
    } else {
      arrearsCount++;
    }
  }

  const gpa = totalCreditsEarned > 0
    ? roundHalfUp(totalGradePoints / totalCreditsEarned, 2)
    : null;

  return {
    gpa,
    totalCreditsRegistered: roundHalfUp(totalCreditsRegistered, 2),
    totalCreditsEarned: roundHalfUp(totalCreditsEarned, 2),
    totalGradePoints: roundHalfUp(totalGradePoints, 2),
    percentageEquivalent: gpa === null ? null : roundHalfUp(gpa * 10, 2),
    arrearsCount,
    hasArrears: arrearsCount > 0,
    message: gpa === null ? 'GPA is not applicable: no passed subjects yet.' : undefined,
  };
}


/**
 * Per-row confidence threshold for review gating (F13). The backend flags a
 * document for manual review when the *mean* row confidence is below 0.85
 * (needsManualReview); applying the same 0.85 cutoff per row is stricter —
 * one low-confidence grade cannot be averaged away by confident rows.
 */
export const REVIEW_CONFIDENCE_THRESHOLD = 0.85;

export interface ReviewableSubject {
  subjectCode: string;
  subjectName: string;
  confidence?: number | null;
  needsConfirmation?: boolean;
  confirmationReason?: string;
  isArrear?: boolean;
  originalSemester?: number | null;
}

export interface RowNeedingConfirmation {
  subjectCode: string;
  subjectName: string;
  reasons: string[];
}

/**
 * Rows that must be explicitly confirmed by the user before saving (F13):
 * extractor-flagged rows, rows below the confidence threshold, and arrear
 * rows whose original semester is unknown (saving would otherwise guess it).
 */
export function rowsNeedingConfirmation(subjects: ReviewableSubject[]): RowNeedingConfirmation[] {
  const rows: RowNeedingConfirmation[] = [];
  for (const s of subjects || []) {
    const reasons: string[] = [];
    if (s.needsConfirmation) {
      reasons.push(s.confirmationReason?.trim() || 'flagged as needing confirmation');
    }
    if (s.confidence !== null && s.confidence !== undefined && Number(s.confidence) < REVIEW_CONFIDENCE_THRESHOLD) {
      reasons.push(`low extraction confidence (${Number(s.confidence).toFixed(2)} < ${REVIEW_CONFIDENCE_THRESHOLD})`);
    }
    if (s.isArrear && !s.originalSemester) {
      reasons.push('arrear with unknown original semester');
    }
    if (reasons.length > 0) {
      rows.push({ subjectCode: s.subjectCode, subjectName: s.subjectName, reasons });
    }
  }
  return rows;
}

/**
 * Remove one extracted subject row from the review list (round 3: garbage
 * rows with no code / garbled name / missing credits must be deletable
 * instead of blocking save). Pure helper so the delete behaviour — and the
 * evidence-panel selection adjustment — is unit-testable without rendering.
 *
 * Selection rules: deleting a row before the selected one shifts the
 * selection down with it (same subject stays selected); deleting the
 * selected row moves selection to the next row, or the previous row when
 * the last row was deleted; deleting the only row clears selection (-1).
 * An out-of-range index is a no-op. The input array is never mutated.
 * Everything else in review (extracted count, SGPA preview, confirmation
 * list, save payload) derives from the returned subjects array.
 */
export function removeSubjectAt<T>(
  subjects: readonly T[],
  index: number,
  selectedIndex: number
): { subjects: T[]; selectedIndex: number } {
  const clampSelection = (sel: number, length: number) =>
    length === 0 ? -1 : Math.min(Math.max(sel, 0), length - 1);

  if (!Number.isInteger(index) || index < 0 || index >= subjects.length) {
    return { subjects: [...subjects], selectedIndex: clampSelection(selectedIndex, subjects.length) };
  }

  const next = subjects.filter((_, i) => i !== index);
  if (next.length === 0) {
    return { subjects: next, selectedIndex: -1 };
  }

  let nextSelected = selectedIndex;
  if (index < selectedIndex) {
    nextSelected = selectedIndex - 1;
  } else if (index === selectedIndex) {
    nextSelected = Math.min(index, next.length - 1);
  }
  return { subjects: next, selectedIndex: clampSelection(nextSelected, next.length) };
}

/**
 * Arrear status is always derived from the new grade (F10): a failed
 * re-attempt stays PENDING, never CLEARED.
 */
export function arrearStatusForGrade(
  regulation: string,
  grade: string,
  university?: string
): 'CLEARED' | 'PENDING' {
  return isPassGrade(regulation, grade, university) ? 'CLEARED' : 'PENDING';
}

export interface SubjectAttemptRecord {
  grade: string;
  /** Semester in which this attempt was taken, when known. */
  semesterNumber?: number;
  status: 'CLEARED' | 'PENDING' | string;
}

export interface MergeableSubject {
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  status?: string;
  attemptNumber?: number;
  isBacklog?: boolean;
  isCleared?: boolean;
  attempts?: SubjectAttemptRecord[];
  [key: string]: any;
}

/**
 * Merge arrear re-attempt rows into the subject list of their original
 * semester (shared by guest and authenticated save, F1/F10).
 *
 * - Existing subjects of that semester are preserved; only the matching
 *   subject code is updated to the latest attempt's grade.
 * - Status/isBacklog/isCleared are derived from the new grade, so a failed
 *   re-attempt is PENDING, not CLEARED.
 * - Prior attempts are preserved in `attempts` (guest localStorage keeps
 *   them; the backend DTO has no attempts field, so authenticated saves
 *   carry the summary via attemptNumber/isBacklog/isCleared only).
 * - Re-applying the same attempt (e.g. retry after a partial save failure)
 *   does not duplicate the attempt record or bump attemptNumber.
 */
export function mergeArrearSubjects(
  existingSubjects: MergeableSubject[],
  arrearRows: MergeableSubject[],
  context: { regulation: string; university?: string; attemptedInSemester: number; originalSemester: number }
): MergeableSubject[] {
  const merged = (existingSubjects || []).map((s) => ({ ...s }));

  for (const arr of arrearRows || []) {
    const code = (arr.subjectCode || '').trim().toUpperCase();
    const pass = isPassGrade(context.regulation, arr.grade, context.university);
    const status = arrearStatusForGrade(context.regulation, arr.grade, context.university);
    const idx = merged.findIndex((s) => (s.subjectCode || '').trim().toUpperCase() === code);

    if (idx < 0) {
      merged.push({
        ...arr,
        subjectCode: code,
        credits: Number(arr.credits) || 0,
        status,
        attemptNumber: arr.attemptNumber ?? 1,
        isBacklog: !pass,
        isCleared: pass,
        attempts: [{ grade: arr.grade, semesterNumber: context.attemptedInSemester, status }],
      });
      continue;
    }

    const existing = merged[idx];
    const priorAttempts: SubjectAttemptRecord[] =
      existing.attempts && existing.attempts.length > 0
        ? [...existing.attempts]
        : [
            {
              grade: existing.grade,
              semesterNumber: context.originalSemester,
              status: arrearStatusForGrade(context.regulation, existing.grade, context.university),
            },
          ];
    const lastAttempt = priorAttempts[priorAttempts.length - 1];
    const alreadyApplied =
      lastAttempt.grade === arr.grade && lastAttempt.semesterNumber === context.attemptedInSemester;
    // Backend records have no attempts list; if the stored grade already
    // equals the arrear grade with a consistent cleared/backlog flag, treat
    // a retry as already applied instead of inventing another attempt.
    const alreadyAppliedOnServer =
      !existing.attempts &&
      existing.grade === arr.grade &&
      existing.isCleared === pass &&
      existing.isBacklog === !pass &&
      (existing.attemptNumber ?? 1) > 1;

    const attempts = alreadyApplied
      ? priorAttempts
      : [...priorAttempts, { grade: arr.grade, semesterNumber: context.attemptedInSemester, status }];
    const hadPriorFail = priorAttempts.some(
      (a) => !isPassGrade(context.regulation, a.grade, context.university)
    );

    merged[idx] = {
      ...existing,
      subjectName: arr.subjectName || existing.subjectName,
      credits: Number(arr.credits) || existing.credits,
      grade: arr.grade,
      status,
      attempts,
      attemptNumber: alreadyApplied || alreadyAppliedOnServer
        ? existing.attemptNumber ?? attempts.length
        : Math.max(attempts.length, (existing.attemptNumber ?? 1) + 1),
      isBacklog: !pass,
      isCleared: pass && hadPriorFail,
    };
  }

  return merged;
}

/** Group arrear rows by original semester; unknown origin falls back to the previous semester. */
export function groupArrearsByOriginalSemester<T extends { originalSemester?: number | null }>(
  arrearRows: T[],
  currentSemesterNumber: number
): Map<number, T[]> {
  const byOrigSem = new Map<number, T[]>();
  for (const arrSub of arrearRows || []) {
    const semKey = arrSub.originalSemester || (currentSemesterNumber > 1 ? currentSemesterNumber - 1 : 1);
    const list = byOrigSem.get(semKey) || [];
    list.push(arrSub);
    byOrigSem.set(semKey, list);
  }
  return byOrigSem;
}

/** True when `grade` is a real grade letter under `regulation`. */
export function isGradeValidForRegulation(regulation: string, grade: string): boolean {
  if (!grade) return false;
  return (GRADES_BY_REGULATION[regulation] || []).includes(grade.trim().toUpperCase());
}

/**
 * Grade-letter equivalents when the student switches regulation mid-entry.
 * Only unambiguous renames are mapped (same meaning/points): the top grade
 * O<->S, the fail grade RA<->U, withdrawn W/WD<->WC, and R-2025 C+ (6 pts)
 * to B (6 pts in R-2021/R-2017). Anything else with no equivalent (e.g. C
 * under R-2017, which has no C) is cleared so the student picks again —
 * never silently kept, because an invalid letter would be counted as an
 * arrear while the grade dropdown shows blank.
 */
const GRADE_EQUIVALENTS: Record<string, Record<string, string>> = {
  '2025': { O: 'S', RA: 'U', W: 'WC', WD: 'WC' },
  '2021': { S: 'O', 'C+': 'B', W: 'WD', WC: 'WD' },
  '2017': { S: 'O', 'C+': 'B', U: 'RA', WD: 'W', WC: 'W' },
};

export interface RegulationSwitchResult {
  subjects: SubjectCalculationItem[];
  /** Plain-language notes about every grade that changed or was cleared. */
  notices: string[];
}

export function remapSubjectsForRegulation(
  subjects: SubjectCalculationItem[],
  fromRegulation: string,
  toRegulation: string
): RegulationSwitchResult {
  if (fromRegulation === toRegulation) return { subjects: [...subjects], notices: [] };
  const notices: string[] = [];
  const mapped = subjects.map((sub) => {
    const grade = (sub.grade || '').trim().toUpperCase();
    if (!grade || isGradeValidForRegulation(toRegulation, grade)) return { ...sub };
    const label = sub.subjectCode.trim() || sub.subjectName.trim() || 'a subject';
    const equivalent = GRADE_EQUIVALENTS[toRegulation]?.[grade];
    if (equivalent) {
      notices.push(`${label}: grade ${grade} is called ${equivalent} in R-${toRegulation}, so it was changed to ${equivalent}.`);
      return { ...sub, grade: equivalent };
    }
    notices.push(`${label}: grade ${grade} is not used in R-${toRegulation}, so it was cleared — please pick the grade again.`);
    return { ...sub, grade: '' };
  });
  return { subjects: mapped, notices };
}

/** A calculator row is complete only with code, full name, credits and a grade valid for the regulation. */
export function isCompleteCalculatorSubject(regulation: string, sub: SubjectCalculationItem): boolean {
  return Boolean(
    sub.subjectCode.trim() &&
    sub.subjectName.trim() &&
    sub.credits > 0 &&
    isGradeValidForRegulation(regulation, sub.grade)
  );
}

export function canSaveCalculatorSubjects(regulation: string, subjects: SubjectCalculationItem[]): boolean {
  return subjects.length > 0 && subjects.every((s) => isCompleteCalculatorSubject(regulation, s));
}

/**
 * Unsaved calculator draft (sessionStorage): switching to History and back
 * unmounts the calculator, so the in-progress entry is kept as a draft and
 * restored on return. Pure serialize/parse helpers, injectable for tests.
 */
export const CALCULATOR_DRAFT_KEY = 'smart-cgpa-calculator-draft-v1';

export interface CalculatorDraft {
  regulation: '2025' | '2021' | '2017';
  semesterNumber: number;
  subjects: SubjectCalculationItem[];
}

export function serializeCalculatorDraft(draft: CalculatorDraft): string {
  return JSON.stringify(draft);
}

export function parseCalculatorDraft(raw: string | null | undefined): CalculatorDraft | null {
  if (!raw) return null;
  try {
    const data = JSON.parse(raw);
    if (!data || typeof data !== 'object') return null;
    const regulation = ['2025', '2021', '2017'].includes(data.regulation) ? data.regulation : '2021';
    const semesterNumber =
      Number.isInteger(data.semesterNumber) && data.semesterNumber >= 1 && data.semesterNumber <= 8
        ? data.semesterNumber
        : 1;
    if (!Array.isArray(data.subjects)) return null;
    const subjects = (data.subjects as unknown[])
      .filter((s): s is Record<string, unknown> => Boolean(s) && typeof s === 'object')
      .map((s) => ({
        subjectCode: typeof s.subjectCode === 'string' ? s.subjectCode : '',
        subjectName: typeof s.subjectName === 'string' ? s.subjectName : '',
        credits: Number.isFinite(Number(s.credits)) ? Math.max(0, Math.min(10, Number(s.credits))) : 0,
        // Drop a grade that is not valid for the draft regulation instead of
        // restoring a blank-looking dropdown that counts as an arrear.
        grade: typeof s.grade === 'string' && isGradeValidForRegulation(regulation, s.grade) ? s.grade : '',
      }));
    return { regulation, semesterNumber, subjects };
  } catch {
    return null;
  }
}
