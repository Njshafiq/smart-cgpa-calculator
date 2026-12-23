import { getGradePoint, isPassGrade, roundHalfUp } from './calculator';

export interface SubjectAttempt {
  semesterNumber: number;
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  gradePoints: number;
  isPass: boolean;
  attemptNumber: number;
}

export interface BacklogItem {
  subjectCode: string;
  subjectName: string;
  credits: number;
  originalSemester: number;
  originalGrade: string;
  clearedSemester: number | null;
  latestGrade: string;
  latestSemester: number;
  totalAttempts: number;
  isCleared: boolean;
  attempts: SubjectAttempt[];
}

export interface BacklogAuditResult {
  allBacklogs: BacklogItem[];
  pendingBacklogs: BacklogItem[];
  clearedBacklogs: BacklogItem[];
  retakenCourses: BacklogItem[];
  pendingCount: number;
  clearedCount: number;
  weightedCgpa: number | null;
  percentageEquivalent: number | null;
  totalCreditsEarned: number;
  totalCreditsRegistered: number;
}

/**
 * Audits all semester records chronologically to track failed subjects,
 * cleared backlogs, retakes, and computes the exact Anna University weighted CGPA.
 */
export function auditBacklogsAndRetakes(
  semesters: any[],
  defaultRegulation: string = '2021',
  university?: string
): BacklogAuditResult {
  if (!semesters || semesters.length === 0) {
    return {
      allBacklogs: [],
      pendingBacklogs: [],
      clearedBacklogs: [],
      retakenCourses: [],
      pendingCount: 0,
      clearedCount: 0,
      weightedCgpa: null,
      percentageEquivalent: null,
      totalCreditsEarned: 0,
      totalCreditsRegistered: 0,
    };
  }

  // Sort semesters chronologically by semesterNumber
  const sortedSemesters = [...semesters].sort(
    (a, b) => Number(a.semesterNumber || 0) - Number(b.semesterNumber || 0)
  );

  // Group attempts by normalized subjectCode
  const subjectHistory = new Map<string, SubjectAttempt[]>();

  for (const sem of sortedSemesters) {
    const semNum = Number(sem.semesterNumber || 1);
    const reg = sem.regulationYear || sem.regulation || defaultRegulation;
    const subjects = sem.subjects || [];

    for (const sub of subjects) {
      if (!sub || sub.isAuditCourse) continue;
      const rawCode = sub.subjectCode ? sub.subjectCode.trim().toUpperCase() : '';
      if (!rawCode) continue;

      const credits = Number(sub.credits) || 0;
      const grade = (sub.grade || '').trim().toUpperCase();
      const gp = getGradePoint(reg, grade, university);
      const pass = isPassGrade(reg, grade, university);

      const existingAttempts = subjectHistory.get(rawCode) || [];
      const attemptNum = existingAttempts.length + 1;

      const attempt: SubjectAttempt = {
        semesterNumber: semNum,
        subjectCode: rawCode,
        subjectName: sub.subjectName || rawCode,
        credits,
        grade,
        gradePoints: gp,
        isPass: pass,
        attemptNumber: attemptNum,
      };

      existingAttempts.push(attempt);
      subjectHistory.set(rawCode, existingAttempts);
    }
  }

  const allBacklogs: BacklogItem[] = [];
  const pendingBacklogs: BacklogItem[] = [];
  const clearedBacklogs: BacklogItem[] = [];
  const retakenCourses: BacklogItem[] = [];

  for (const [code, attempts] of subjectHistory.entries()) {
    const hasFailedAttempt = attempts.some((a) => !a.isPass);
    const hasMultipleAttempts = attempts.length > 1;

    const firstAttempt = attempts[0];
    const latestAttempt = attempts[attempts.length - 1];

    if (hasFailedAttempt) {
      // Find the first failing attempt
      const firstFail = attempts.find((a) => !a.isPass)!;
      // Cleared status follows the LATEST attempt (F10/F17): a pass followed
      // by a later failed attempt is pending again, not cleared.
      const firstClear = attempts.find((a) => a.isPass && a.attemptNumber > firstFail.attemptNumber);
      const isCleared = latestAttempt.isPass;

      const backlogItem: BacklogItem = {
        subjectCode: code,
        subjectName: latestAttempt.subjectName || firstAttempt.subjectName,
        credits: latestAttempt.credits || firstAttempt.credits,
        originalSemester: firstFail.semesterNumber,
        originalGrade: firstFail.grade,
        clearedSemester: isCleared && firstClear ? firstClear.semesterNumber : null,
        latestGrade: latestAttempt.grade,
        latestSemester: latestAttempt.semesterNumber,
        totalAttempts: attempts.length,
        isCleared,
        attempts,
      };

      allBacklogs.push(backlogItem);

      if (isCleared) {
        clearedBacklogs.push(backlogItem);
      } else {
        pendingBacklogs.push(backlogItem);
      }
    }

    if (hasMultipleAttempts) {
      const item: BacklogItem = {
        subjectCode: code,
        subjectName: latestAttempt.subjectName,
        credits: latestAttempt.credits,
        originalSemester: firstAttempt.semesterNumber,
        originalGrade: firstAttempt.grade,
        clearedSemester: attempts.find((a) => a.isPass && a.attemptNumber > 1)?.semesterNumber || null,
        latestGrade: latestAttempt.grade,
        latestSemester: latestAttempt.semesterNumber,
        totalAttempts: attempts.length,
        isCleared: latestAttempt.isPass,
        attempts,
      };
      retakenCourses.push(item);
    }
  }

  // CGPA rule (mirrored by backend CalculationServiceImpl.calculateCgpa
  // and AcademicRecordServiceImpl.recalculateCgpaForUser): one entry per
  // subject code — the latest attempt (semester order, then stored order
  // within a semester). Only passed/cleared latest attempts enter numerator
  // and denominator; pending arrears are excluded until cleared and
  // retaken credits are never counted twice.
  let runningTotalCredits = 0;
  let runningWeightedGradePoints = 0;
  let totalCreditsEarned = 0;

  for (const [, attempts] of subjectHistory.entries()) {
    // A zero-credit latest attempt must not erase an earlier credited attempt.
    const latestAttempt =
      [...attempts].reverse().find((a) => a.credits > 0) || attempts[attempts.length - 1];
    const courseCredits = latestAttempt.credits || 0;

    if (courseCredits <= 0) continue;

    runningTotalCredits += courseCredits;

    if (latestAttempt.isPass) {
      totalCreditsEarned += courseCredits;
      runningWeightedGradePoints += courseCredits * latestAttempt.gradePoints;
    }
    // Pending arrear: excluded from numerator and denominator.
  }

  const weightedCgpa = totalCreditsEarned > 0
    ? roundHalfUp(runningWeightedGradePoints / totalCreditsEarned, 2)
    : null;

  const percentageEquivalent = weightedCgpa === null ? null : roundHalfUp(weightedCgpa * 10, 2);

  return {
    allBacklogs,
    pendingBacklogs,
    clearedBacklogs,
    retakenCourses,
    pendingCount: pendingBacklogs.length,
    clearedCount: clearedBacklogs.length,
    weightedCgpa,
    percentageEquivalent,
    totalCreditsEarned: roundHalfUp(totalCreditsEarned, 2),
    totalCreditsRegistered: roundHalfUp(runningTotalCredits, 2),
  };
}

