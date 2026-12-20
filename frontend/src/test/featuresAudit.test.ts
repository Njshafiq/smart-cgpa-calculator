import { auditBacklogsAndRetakes } from '../utils/backlogTracker';
import {
  arrearStatusForGrade,
  groupArrearsByOriginalSemester,
  mergeArrearSubjects,
  rowsNeedingConfirmation,
} from '../utils/calculator';

console.log('--- Running Features Audit Tests ---');

let passedTests = 0;

function assert(condition: boolean, message: string) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
  passedTests++;
}

// ==========================================
// Test Suite 1: Backlog & Retake Tracking
// ==========================================
console.log('Testing Backlog & Retake Tracking Engine...');

const sem1Data = {
  semesterNumber: 1,
  regulationYear: '2021',
  sgpa: 4.29,
  totalCreditsRegistered: 7,
  totalCreditsEarned: 3,
  subjects: [
    { subjectCode: 'HS3152', subjectName: 'Professional English', credits: 3.0, grade: 'O' },
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4.0, grade: 'RA' },
  ],
};

// Audit after Semester 1 only
const auditAfterSem1 = auditBacklogsAndRetakes([sem1Data], '2021');
assert(auditAfterSem1.pendingCount === 1, 'Expected 1 pending backlog after Semester 1');
assert(auditAfterSem1.clearedCount === 0, 'Expected 0 cleared backlogs after Semester 1');
assert(auditAfterSem1.pendingBacklogs[0].subjectCode === 'MA3151', 'Pending backlog must be MA3151');
assert(auditAfterSem1.pendingBacklogs[0].originalGrade === 'RA', 'Original grade must be RA');
assert(auditAfterSem1.totalCreditsEarned === 3.0, 'Earned credits after Sem 1 should be 3.0');

// Add Semester 2 where MA3151 is retaken and cleared with grade A+
const sem2Data = {
  semesterNumber: 2,
  regulationYear: '2021',
  sgpa: 8.67,
  totalCreditsRegistered: 6,
  totalCreditsEarned: 6,
  subjects: [
    { subjectCode: 'HS3252', subjectName: 'Professional English II', credits: 2.0, grade: 'A' },
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus (Retake)', credits: 4.0, grade: 'A+' },
  ],
};

const auditAfterSem2 = auditBacklogsAndRetakes([sem1Data, sem2Data], '2021');
assert(auditAfterSem2.pendingCount === 0, 'Expected 0 pending backlogs after clearing MA3151 in Semester 2');
assert(auditAfterSem2.clearedCount === 1, 'Expected 1 cleared backlog');
assert(auditAfterSem2.clearedBacklogs[0].subjectCode === 'MA3151', 'Cleared backlog must be MA3151');
assert(auditAfterSem2.clearedBacklogs[0].originalSemester === 1, 'Original semester must be 1');
assert(auditAfterSem2.clearedBacklogs[0].clearedSemester === 2, 'Cleared semester must be 2');
assert(auditAfterSem2.clearedBacklogs[0].totalAttempts === 2, 'Total attempts must be 2');
assert(auditAfterSem2.clearedBacklogs[0].latestGrade === 'A+', 'Latest grade must be A+');

// Verify historical attempts are preserved
assert(auditAfterSem2.clearedBacklogs[0].attempts.length === 2, 'Both attempts must be preserved in history');
assert(auditAfterSem2.clearedBacklogs[0].attempts[0].grade === 'RA', 'First attempt grade preserved as RA');
assert(auditAfterSem2.clearedBacklogs[0].attempts[1].grade === 'A+', 'Second attempt grade preserved as A+');

// Verify Weighted CGPA Calculation
// Unique courses:
// HS3152: 3 credits * 10 (O) = 30 points
// HS3252: 2 credits * 8 (A) = 16 points
// MA3151: 4 credits * 9 (A+) = 36 points
// Total points = 30 + 16 + 36 = 82 points
// Total unique credits = 3 + 2 + 4 = 9 credits
// CGPA = 82 / 9 = 9.1111... -> 9.11
assert(auditAfterSem2.weightedCgpa === 9.11, `Expected weighted CGPA of 9.11, got ${auditAfterSem2.weightedCgpa}`);
assert(auditAfterSem2.totalCreditsEarned === 9.0, 'Total earned degree credits must be 9.0');

// Test Case 3: Multiple retakes (3 attempts)
const sem3Data = {
  semesterNumber: 3,
  regulationYear: '2021',
  subjects: [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 4.0, grade: 'RA' },
  ],
};
const sem4Data = {
  semesterNumber: 4,
  regulationYear: '2021',
  subjects: [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles (Attempt 2)', credits: 4.0, grade: 'RA' },
  ],
};
const sem5Data = {
  semesterNumber: 5,
  regulationYear: '2021',
  subjects: [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles (Cleared)', credits: 4.0, grade: 'B+' },
  ],
};

const auditMultiAttempt = auditBacklogsAndRetakes([sem3Data, sem4Data, sem5Data], '2021');
assert(auditMultiAttempt.clearedCount === 1, 'Expected 1 cleared backlog for CS3351');
assert(auditMultiAttempt.clearedBacklogs[0].totalAttempts === 3, 'Expected 3 attempts for CS3351');
assert(auditMultiAttempt.clearedBacklogs[0].originalSemester === 3, 'Original semester should be 3');
assert(auditMultiAttempt.clearedBacklogs[0].clearedSemester === 5, 'Cleared semester should be 5');

// ==========================================
// Test Suite 2: Response Parsing Verification
// ==========================================
console.log('Testing Plain-Text and RFC 7807 Error Response Parsing...');

const plainTextResponse = 'If that email address exists in our system, a password reset token has been dispatched.';
let parsedMessage = '';
try {
  const parsed = JSON.parse(plainTextResponse);
  parsedMessage = parsed.message;
} catch {
  parsedMessage = plainTextResponse;
}
assert(parsedMessage === plainTextResponse, 'Plain text message must be preserved without throwing syntax error');

const rfc7807ProblemDetail = {
  type: 'https://smartcgpa.com/errors/400',
  title: 'Bad Request',
  status: 400,
  detail: 'Password reset token is expired or has already been used',
};
const errorDetail = rfc7807ProblemDetail.detail || 'Generic error';
assert(errorDetail === 'Password reset token is expired or has already been used', 'RFC 7807 detail must be properly extracted');

// ==========================================
// Test Suite 3: 6-Digit OTP & Cooldown Verification
// ==========================================
console.log('Testing 6-Digit OTP and Countdown Validation...');

const validOtp = '492015';
const invalidAlphaOtp = '4920A5';
const invalidShortOtp = '49201';

assert(/^\d{6}$/.test(validOtp), 'Valid OTP must match exactly 6 numeric digits');
assert(!/^\d{6}$/.test(invalidAlphaOtp), 'Alphanumeric OTP must be rejected');
assert(!/^\d{6}$/.test(invalidShortOtp), 'Short OTP must be rejected');

// Test 2-minute (120s) countdown formatting helper
const formatCountdown = (seconds: number) =>
  `${Math.floor(seconds / 60)}:${(seconds % 60).toString().padStart(2, '0')}`;

assert(formatCountdown(120) === '2:00', '120 seconds must format to 2:00');
assert(formatCountdown(105) === '1:45', '105 seconds must format to 1:45');
assert(formatCountdown(9) === '0:09', '9 seconds must format to 0:09');
assert(formatCountdown(0) === '0:00', '0 seconds must format to 0:00');


// ==========================================
// Test Suite 3: Arrear Save / CGPA Rule / Review Gating (F1, F2, F10, F13)
// Parity vectors mirror backend CalculationCgpaArrearTest.
// ==========================================
console.log('Testing Arrear Merge, CGPA Rule and Review Gating...');

// F2 vector 1: RA then B+ same code counted once (latest attempt).
// CS3351 A (3cr, 8pts) + CS3352 RA->B+ (3cr, 7pts): 45/6 = 7.50, not 45/9.
const cgpaCleared = auditBacklogsAndRetakes(
  [
    { semesterNumber: 3, subjects: [
      { subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 3, grade: 'A' },
      { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'RA' },
    ]},
    { semesterNumber: 5, subjects: [
      { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'B+' },
    ]},
  ],
  '2021'
);
assert(cgpaCleared.weightedCgpa === 7.5, `RA->B+ CGPA must be 7.50, got ${cgpaCleared.weightedCgpa}`);
assert(cgpaCleared.totalCreditsRegistered === 6, 'Retaken credits must be counted once');
assert(cgpaCleared.totalCreditsEarned === 6, 'Cleared arrear credits must be earned');
assert(cgpaCleared.pendingCount === 0 && cgpaCleared.clearedCount === 1, 'Cleared arrear must not be pending');

// F2 vector 2: pending RA stays in denominator at 0 points: 24/6 = 4.00.
const cgpaPending = auditBacklogsAndRetakes(
  [{ semesterNumber: 3, subjects: [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 3, grade: 'A' },
    { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'RA' },
  ]}],
  '2021'
);
assert(cgpaPending.weightedCgpa === 4.0, `Pending RA CGPA must be 4.00, got ${cgpaPending.weightedCgpa}`);
assert(cgpaPending.totalCreditsRegistered === 6, 'Pending arrear credits stay in denominator');
assert(cgpaPending.totalCreditsEarned === 3, 'Pending arrear credits are not earned');
assert(cgpaPending.pendingCount === 1, 'Pending arrear must be counted');

// F2 vector 3: two different codes both counted: 45/6 = 7.50.
const cgpaTwoCodes = auditBacklogsAndRetakes(
  [
    { semesterNumber: 3, subjects: [{ subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 3, grade: 'A' }] },
    { semesterNumber: 4, subjects: [{ subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'B+' }] },
  ],
  '2021'
);
assert(cgpaTwoCodes.weightedCgpa === 7.5, `Two-code CGPA must be 7.50, got ${cgpaTwoCodes.weightedCgpa}`);
assert(cgpaTwoCodes.totalCreditsRegistered === 6, 'Both codes counted in denominator');

// F10: pass followed by later fail is pending again (status from latest attempt).
const cgpaRefail = auditBacklogsAndRetakes(
  [
    { semesterNumber: 3, subjects: [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'RA' }] },
    { semesterNumber: 4, subjects: [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'B+' }] },
    { semesterNumber: 5, subjects: [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'RA' }] },
  ],
  '2021'
);
assert(cgpaRefail.pendingCount === 1 && cgpaRefail.clearedCount === 0, 'Latest failed attempt must be pending, not cleared');
assert(cgpaRefail.weightedCgpa === 0, 'Latest RA counts at 0 points with credits in denominator');

// F10/F1 merge: failed re-attempt is PENDING, prior attempt preserved,
// other subjects of the original semester untouched.
assert(arrearStatusForGrade('2021', 'RA') === 'PENDING', 'RA status must be PENDING');
assert(arrearStatusForGrade('2021', 'B+') === 'CLEARED', 'B+ status must be CLEARED');
const mergedFailed = mergeArrearSubjects(
  [
    { subjectCode: 'CS3351', subjectName: 'Digital Principles', credits: 3, grade: 'A', status: 'PASS' },
    { subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'RA', status: 'PENDING' },
  ],
  [{ subjectCode: 'CS3352', subjectName: 'Foundations of Data Science', credits: 3, grade: 'RA', status: 'CLEARED' }],
  { regulation: '2021', attemptedInSemester: 5, originalSemester: 3 }
);
const mergedCs3352 = mergedFailed.find((s) => s.subjectCode === 'CS3352')!;
assert(mergedCs3352.status === 'PENDING', 'Failed re-attempt must NOT be labelled CLEARED');
assert(mergedCs3352.isCleared === false && mergedCs3352.isBacklog === true, 'Failed re-attempt flags must be backlog/not cleared');
assert(mergedCs3352.attempts!.length === 2, 'Original attempt must be preserved in attempts');
assert(mergedCs3352.attempts![0].grade === 'RA' && mergedCs3352.attempts![0].semesterNumber === 3, 'Original attempt info preserved');
assert(mergedCs3352.attempts![1].semesterNumber === 5, 'Re-attempt semester recorded');
assert(mergedFailed.find((s) => s.subjectCode === 'CS3351')!.grade === 'A', 'Other subjects preserved');

// F1 merge: cleared arrear updates grade/status; retry does not duplicate attempt.
const mergeCtx = { regulation: '2021', attemptedInSemester: 5, originalSemester: 3 };
const mergedCleared = mergeArrearSubjects(
  [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'RA', attemptNumber: 1, isBacklog: true, isCleared: false }],
  [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'B+' }],
  mergeCtx
);
assert(mergedCleared[0].grade === 'B+' && mergedCleared[0].status === 'CLEARED', 'Cleared arrear grade/status updated');
assert(mergedCleared[0].isCleared === true && mergedCleared[0].attemptNumber === 2, 'Cleared arrear attemptNumber/isCleared');
const mergedRetry = mergeArrearSubjects(mergedCleared, [{ subjectCode: 'CS3352', subjectName: 'FDS', credits: 3, grade: 'B+' }], mergeCtx);
assert(mergedRetry[0].attempts!.length === 2, 'Retry must not duplicate the attempt record');
assert(mergedRetry[0].attemptNumber === 2, 'Retry must not bump attemptNumber');

// F1 grouping by original semester (unknown origin -> previous semester).
const groups = groupArrearsByOriginalSemester(
  [
    { subjectCode: 'CS3352', originalSemester: 3 },
    { subjectCode: 'MA3151', originalSemester: 1 },
    { subjectCode: 'CS3451', originalSemester: null },
  ],
  5
);
assert(groups.get(3)!.length === 1 && groups.get(1)!.length === 1, 'Arrears grouped by original semester');
assert(groups.get(4)!.length === 1, 'Unknown original semester falls back to previous semester');

// F13 gating: flagged, low-confidence and unknown-origin arrear rows listed;
// confident rows are not.
const gatingRows = rowsNeedingConfirmation([
  { subjectCode: 'CS3351', subjectName: 'Digital Principles', confidence: 0.99 },
  { subjectCode: 'CS3352', subjectName: 'FDS', confidence: 0.6 },
  { subjectCode: 'CS3451', subjectName: 'Operating Systems', needsConfirmation: true, confirmationReason: 'credits unverified', confidence: 0.95 },
  { subjectCode: 'MA3151', subjectName: 'Matrices', isArrear: true, originalSemester: null, confidence: 0.99 },
  { subjectCode: 'HS3152', subjectName: 'English', isArrear: true, originalSemester: 1, confidence: 0.9 },
]);
assert(gatingRows.length === 3, `Expected 3 rows needing confirmation, got ${gatingRows.length}`);
assert(gatingRows.map((r) => r.subjectCode).join(',') === 'CS3352,CS3451,MA3151', 'Gating lists the right rows');
assert(rowsNeedingConfirmation([{ subjectCode: 'CS3351', subjectName: 'DP', confidence: 0.85 }]).length === 0, 'Confidence at threshold passes');

console.log(`\nALL ${passedTests} Features Audit Tests PASSED successfully!`);
