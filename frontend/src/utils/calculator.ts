export interface SubjectCalculationItem {
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  isAuditCourse?: boolean;
}

export interface CalculationResult {
  gpa: number;
  totalCreditsRegistered: number;
  totalCreditsEarned: number;
  totalGradePoints: number;
  percentageEquivalent: number;
  arrearsCount: number;
  hasArrears: boolean;
  message?: string;
}

export function getGradePoint(regulation: string, grade: string, university?: string): number {
  if (!grade) return 0;
  const g = grade.trim().toUpperCase();
  const reg = regulation ? regulation.trim() : '2021';
  const isAnna = !university || university.toLowerCase().includes('anna');

  if (isAnna && reg === '2017') {
    switch (g) {
      case 'S': return 10;
      case 'A': return 9;
      case 'B': return 8;
      case 'C': return 7;
      case 'D': return 6;
      case 'E': return 5;
      case 'U':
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
      case 'AB':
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

  if (isAnna && reg === '2017') {
    return ['S', 'A', 'B', 'C', 'D', 'E'].includes(g);
  } else if (isAnna) {
    return ['O', 'A+', 'A', 'B+', 'B', 'C'].includes(g);
  } else {
    return [
      'O', 'S', 'OUTSTANDING',
      'A+', 'EXCELLENT',
      'A', 'VERY GOOD',
      'B+', 'GOOD',
      'B', 'ABOVE AVERAGE',
      'C', 'AVERAGE',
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

    const gp = getGradePoint(regulation, sub.grade, university);
    const pass = isPassGrade(regulation, sub.grade, university);

    totalCreditsRegistered += cred;
    if (pass) {
      totalCreditsEarned += cred;
    } else {
      arrearsCount++;
    }

    totalGradePoints += cred * gp;
  }

  const gpa = totalCreditsRegistered > 0
    ? roundHalfUp(totalGradePoints / totalCreditsRegistered, 2)
    : 0;

  const percentageEquivalent = roundHalfUp(gpa * 10, 2);

  const message = totalCreditsRegistered === 0
    ? 'Semester contains only non-credit / audit courses. GPA is not applicable (0.00).'
    : undefined;

  return {
    gpa,
    totalCreditsRegistered: roundHalfUp(totalCreditsRegistered, 2),
    totalCreditsEarned: roundHalfUp(totalCreditsEarned, 2),
    totalGradePoints: roundHalfUp(totalGradePoints, 2),
    percentageEquivalent,
    arrearsCount,
    hasArrears: arrearsCount > 0,
    message,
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
