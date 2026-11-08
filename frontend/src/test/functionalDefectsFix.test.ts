import { calculateSgpa } from '../utils/calculator';
import { auditBacklogsAndRetakes } from '../utils/backlogTracker';

console.log('--- Running Core Functional Defects Verification Tests ---');

let passedTests = 0;

function assert(condition: boolean, message: string) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
  passedTests++;
}

// ==========================================
// Test Suite 1: Priority 2 — Code, Name & Credit Synchronization Logic
// ==========================================
console.log('Testing Priority 2: Subject Code, Name and Credit Synchronization...');

// Simulate updateSubject logic for code correction
interface SubjectItem {
  subjectCode: string;
  subjectName: string;
  credits: number | null | undefined;
  grade: string;
  creditSource?: string;
  needsConfirmation?: boolean;
  confirmationReason?: string;
  evidence?: any;
  isArrear?: boolean;
  originalSemester?: number | null;
}

function simulateSubjectCodeCorrection(
  subject: SubjectItem,
  newCode: string,
  evidenceLookup: (code: string) => any
): SubjectItem {
  const cleanCode = newCode.trim().toUpperCase();
  const evidence = evidenceLookup(cleanCode);

  if (evidence) {
    const officialCredits = Number(evidence.credits);
    const hasValidCredits = !isNaN(officialCredits) && officialCredits > 0;
    return {
      ...subject,
      subjectCode: cleanCode,
      subjectName: evidence.subjectName || subject.subjectName,
      credits: hasValidCredits ? officialCredits : subject.credits,
      creditSource: hasValidCredits ? 'VERIFIED' : 'UNVERIFIED',
      needsConfirmation: !hasValidCredits,
      confirmationReason: hasValidCredits ? '' : 'Official credits unverified; manual confirmation required',
      evidence,
    };
  }

  return {
    ...subject,
    subjectCode: cleanCode,
    creditSource: 'UNVERIFIED',
    needsConfirmation: true,
    evidence: null,
  };
}

function simulateApplyOfficialCredits(subject: SubjectItem): SubjectItem {
  if (subject.evidence) {
    const officialCredits = Number(subject.evidence.credits);
    if (!isNaN(officialCredits) && officialCredits > 0) {
      return {
        ...subject,
        credits: officialCredits,
        creditSource: 'VERIFIED',
        needsConfirmation: false,
        confirmationReason: '',
      };
    }
  }
  return subject; // Never adopt 0 or invalid credits
}

// Case 1: User corrects OCR error CS335Z -> CS3352
const initialOcrSubject: SubjectItem = {
  subjectCode: 'CS335Z',
  subjectName: 'Foundations of Data',
  credits: null,
  grade: 'B+',
  creditSource: 'UNVERIFIED',
};

const mockEvidenceDb: Record<string, any> = {
  CS3352: {
    subjectCode: 'CS3352',
    subjectName: 'Foundations of Data Science',
    credits: 3.0,
    regulation: '2021',
    department: 'CSE',
    sourceDocument: 'r2021-syllabus.pdf',
    sourcePage: 12,
  },
  CS9999: {
    subjectCode: 'CS9999',
    subjectName: 'Special Seminar',
    credits: 0, // Zero credits in curriculum
    regulation: '2021',
    department: 'CSE',
  },
};

const corrected = simulateSubjectCodeCorrection(
  initialOcrSubject,
  'CS3352',
  (code) => mockEvidenceDb[code]
);

assert(corrected.subjectCode === 'CS3352', 'Subject code must be normalized to CS3352');
assert(corrected.subjectName === 'Foundations of Data Science', 'Official subject name must be auto-populated');
assert(corrected.credits === 3.0, 'Official credits (3.0) must be auto-populated');
assert(corrected.creditSource === 'VERIFIED', 'Credit source must be marked VERIFIED');
assert(corrected.needsConfirmation === false, 'Needs confirmation must be false when verified credits found');

// Case 2: Evidence with 0 or missing credits must NEVER set credits to 0
const subjectWithZeroOfficial: SubjectItem = {
  subjectCode: 'CS9999',
  subjectName: 'Special Seminar',
  credits: 2.0, // Extracted or manual credit
  grade: 'A',
  creditSource: 'EXTRACTED',
};

const correctedZero = simulateSubjectCodeCorrection(
  subjectWithZeroOfficial,
  'CS9999',
  (code) => mockEvidenceDb[code]
);

assert(correctedZero.credits === 2.0, 'Must NOT overwrite existing credits with 0');
assert(correctedZero.creditSource === 'UNVERIFIED', 'Must flag as UNVERIFIED if official credits are <= 0');
assert(correctedZero.needsConfirmation === true, 'Must require confirmation when official credits <= 0');

// Case 3: applyOfficialCredits must NEVER adopt 0 credits
const attemptAdoptZero = simulateApplyOfficialCredits(correctedZero);
assert(attemptAdoptZero.credits === 2.0, 'applyOfficialCredits must never adopt 0 credits');

// ==========================================
// Test Suite 2: Priority 3 — Subject Name Autocomplete Selection Logic
// ==========================================
console.log('Testing Priority 3: Autocomplete Selection...');

interface SubjectSearchResult {
  subjectCode: string;
  subjectName: string;
  credits: number;
  category?: string;
  semester?: number;
}

function simulateAutocompleteSelect(
  current: SubjectItem,
  suggestion: SubjectSearchResult
): SubjectItem {
  const validCredits = Number(suggestion.credits) > 0 ? Number(suggestion.credits) : current.credits;
  return {
    ...current,
    subjectCode: suggestion.subjectCode,
    subjectName: suggestion.subjectName,
    credits: validCredits,
    creditSource: Number(suggestion.credits) > 0 ? 'VERIFIED' : current.creditSource,
    needsConfirmation: Number(suggestion.credits) <= 0,
    confirmationReason: '',
  };
}

const unverifiedRow: SubjectItem = {
  subjectCode: 'UNKN',
  subjectName: 'Dist',
  credits: null,
  grade: 'A',
};

const selectedSug: SubjectSearchResult = {
  subjectCode: 'CS3551',
  subjectName: 'Distributed Computing',
  credits: 3.0,
  category: 'PCC',
  semester: 5,
};

const autocompleted = simulateAutocompleteSelect(unverifiedRow, selectedSug);
assert(autocompleted.subjectCode === 'CS3551', 'Autocomplete must populate subjectCode');
assert(autocompleted.subjectName === 'Distributed Computing', 'Autocomplete must populate subjectName');
assert(autocompleted.credits === 3.0, 'Autocomplete must populate credits');
assert(autocompleted.creditSource === 'VERIFIED', 'Credit source must be marked VERIFIED');

// ==========================================
// Test Suite 3: Priority 4 — Arrear Result Extraction & SGPA Isolation
// ==========================================
console.log('Testing Priority 4: Arrear Result SGPA Isolation and Backlog Clearing...');

// Marksheet Sem 5 contains:
// Regular Sem 5 courses:
// - CB3491 (3 cr, grade B = 6.0 GP)
// - CS3551 (3 cr, grade A = 8.0 GP)
// Arrear Sem 3 course:
// - CS3352 (3 cr, grade B+ = 7.0 GP)
const semester5ExtractedSubjects: SubjectItem[] = [
  { subjectCode: 'CB3491', subjectName: 'Cryptography and Cyber Security', credits: 3.0, grade: 'B', isArrear: false, originalSemester: 5 },
  { subjectCode: 'CS3551', subjectName: 'Distributed Computing', credits: 3.0, grade: 'A', isArrear: false, originalSemester: 5 },
  { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3.0, grade: 'B+', isArrear: true, originalSemester: 3 },
];

// 1. Current semester SGPA must ONLY include non-arrear subjects
const regularSubjects = semester5ExtractedSubjects.filter(s => !s.isArrear);
assert(regularSubjects.length === 2, 'Only 2 regular subjects in Sem 5');

const sem5Sgpa = calculateSgpa(
  '2021',
  regularSubjects.map(s => ({
    subjectCode: s.subjectCode,
    subjectName: s.subjectName,
    credits: Number(s.credits),
    grade: s.grade,
  })),
  'Anna University'
);

// Calculation: CB3491 (3 * 6 = 18) + CS3551 (3 * 8 = 24) = 42 points / 6 credits = 7.00 SGPA
assert(sem5Sgpa.gpa === 7.00, `Expected Sem 5 SGPA to be exactly 7.00, got ${sem5Sgpa.gpa}`);
assert(sem5Sgpa.totalCreditsRegistered === 6.0, `Expected Sem 5 registered credits to be 6.0, got ${sem5Sgpa.totalCreditsRegistered}`);
assert(sem5Sgpa.totalCreditsEarned === 6.0, `Expected Sem 5 earned credits to be 6.0, got ${sem5Sgpa.totalCreditsEarned}`);

// Verify that if CS3352 were incorrectly included in Sem 5 SGPA:
// (18 + 24 + 21) = 63 / 9 = 7.00 (or different for different grades), but registered credits would be distorted to 9!
assert(sem5Sgpa.totalCreditsRegistered !== 9.0, 'Arrear course must NOT inflate current semester registered credits');

// 2. Verify that arrear clearance updates historical records in auditBacklogsAndRetakes
const historicalSem3 = {
  semesterNumber: 3,
  regulationYear: '2021',
  sgpa: 6.00,
  totalCreditsRegistered: 6,
  totalCreditsEarned: 3,
  subjects: [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 3.0, grade: 'A' },
    { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3.0, grade: 'RA' }, // Failed in Sem 3
  ],
};

const historicalSem4 = {
  semesterNumber: 4,
  regulationYear: '2021',
  sgpa: 8.00,
  totalCreditsRegistered: 3,
  totalCreditsEarned: 3,
  subjects: [
    { subjectCode: 'CS3451', subjectName: 'Operating Systems', credits: 3.0, grade: 'A' },
  ],
};

// Before clearing in Sem 5:
const auditBeforeClear = auditBacklogsAndRetakes([historicalSem3, historicalSem4], '2021');
assert(auditBeforeClear.pendingCount === 1, 'Expected 1 pending backlog before Sem 5');
assert(auditBeforeClear.pendingBacklogs[0].subjectCode === 'CS3352', 'Pending backlog should be CS3352');
assert(auditBeforeClear.clearedCount === 0, 'No cleared backlogs yet');

// Now in Sem 5, the arrear is cleared with grade B+
const historicalSem5 = {
  semesterNumber: 5,
  regulationYear: '2021',
  sgpa: sem5Sgpa.gpa,
  totalCreditsRegistered: sem5Sgpa.totalCreditsRegistered,
  totalCreditsEarned: sem5Sgpa.totalCreditsEarned,
  subjects: [
    ...regularSubjects.map(s => ({ subjectCode: s.subjectCode, subjectName: s.subjectName, credits: Number(s.credits), grade: s.grade })),
    // Arrear clearance attempt recorded
    { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3.0, grade: 'B+' },
  ],
};

const auditAfterClear = auditBacklogsAndRetakes([historicalSem3, historicalSem4, historicalSem5], '2021');
assert(auditAfterClear.pendingCount === 0, 'Expected 0 pending backlogs after Sem 5 clearance');
assert(auditAfterClear.clearedCount === 1, 'Expected 1 cleared backlog after Sem 5 clearance');
assert(auditAfterClear.clearedBacklogs[0].subjectCode === 'CS3352', 'Cleared backlog must be CS3352');
assert(auditAfterClear.clearedBacklogs[0].originalSemester === 3, 'Original semester of cleared backlog must be 3');
assert(auditAfterClear.clearedBacklogs[0].latestGrade === 'B+', 'Latest grade of cleared backlog must be B+');

console.log(`\nAll ${passedTests} functional defects verification tests passed successfully!`);

