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

export function getGradePoint(regulation: string, grade: string): number {
  if (!grade) return 0;
  const g = grade.trim().toUpperCase();
  const reg = regulation ? regulation.trim() : '2021';

  if (reg === '2017') {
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
  } else {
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
  }
}

export function isPassGrade(regulation: string, grade: string): boolean {
  if (!grade) return false;
  const g = grade.trim().toUpperCase();
  const reg = regulation ? regulation.trim() : '2021';

  if (reg === '2017') {
    return ['S', 'A', 'B', 'C', 'D', 'E'].includes(g);
  }
  return ['O', 'A+', 'A', 'B+', 'B', 'C'].includes(g);
}

export function roundHalfUp(num: number, decimals: number = 2): number {
  return Number(Math.round(Number(num + 'e' + decimals)) + 'e-' + decimals);
}

export function calculateSgpa(regulation: string, subjects: SubjectCalculationItem[]): CalculationResult {
  let totalCreditsRegistered = 0;
  let totalCreditsEarned = 0;
  let totalGradePoints = 0;
  let arrearsCount = 0;

  for (const sub of subjects) {
    if (!sub || sub.isAuditCourse) continue;
    const cred = sub.credits || 0;
    if (cred <= 0) continue;

    const gp = getGradePoint(regulation, sub.grade);
    const pass = isPassGrade(regulation, sub.grade);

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

