// Regression tests for the 2026-12-26 Astra live-audit findings:
// I02 arrear contradiction + adjusted SGPA, I06 branch/period in report,
// I10 auth dialog focus, I11 review labels + Confirm contrast,
// I12 blank-row state + guide labels, Sem2 cumulative duplication,
// attempts count, 429 surfacing, AI Vision default.
import { readFileSync } from 'fs';
import { fileURLToPath } from 'url';
import { dirname, join } from 'path';
import { auditBacklogsAndRetakes } from '../utils/backlogTracker';

const here = dirname(fileURLToPath(import.meta.url));
const read = (rel: string) => readFileSync(join(here, rel), 'utf8');
let passed = 0;
let failed = 0;
function check(name: string, cond: boolean) {
  if (cond) { passed++; console.log(`ok - ${name}`); }
  else { failed++; console.error(`FAIL - ${name}`); }
}

// --- Behaviour: clearance, adjusted SGPA, duplication, attempts ---
const sem1 = {
  semesterNumber: 1, regulationYear: '2021', departmentName: 'Computer Science and Engineering',
  degree: 'B.E.', examinationPeriod: 'November / December 2025',
  subjects: [
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4, grade: 'A+' },
    { subjectCode: 'HS3152', subjectName: 'Professional English - I', credits: 3, grade: 'A' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3, grade: 'U' },
  ],
};
// Sem2 record polluted with verbatim copies of Sem1 rows + clearance + new subject
const sem2Cumulative = {
  semesterNumber: 2, regulationYear: '2021',
  subjects: [
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4, grade: 'A+' },
    { subjectCode: 'HS3152', subjectName: 'Professional English - I', credits: 3, grade: 'A' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3, grade: 'U' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3, grade: 'A+' },
    { subjectCode: 'CS3251', subjectName: 'Programming in C', credits: 3, grade: 'A' },
  ],
};
const audit = auditBacklogsAndRetakes([sem1, sem2Cumulative], '2021');
check('pending 0 after clearance', audit.pendingCount === 0);
check('cleared 1', audit.clearedCount === 1);
check('attempts = 2 for U -> A+ (copy not counted)', audit.clearedBacklogs[0]?.totalAttempts === 2);
const s1 = audit.semesterSummaries.find((x) => x.semesterNumber === 1)!;
const s2 = audit.semesterSummaries.find((x) => x.semesterNumber === 2)!;
check('Sem1 historical SGPA 8.57', s1.historicalSgpa === 8.57);
check('Sem1 adjusted SGPA 8.70 after clearance', s1.adjustedSgpa === 8.7);
check('Sem2 subjects deduped (2 own rows)', s2.subjects.length === 2);
check('Sem2 credits own not cumulative (6/6)', s2.creditsEarned === 6 && s2.creditsRegistered === 6);
check('Sem1 exam period carried in summary', s1.examinationPeriod === 'November / December 2025');

// Pending contradiction source: pending with none cleared
const pendingAudit = auditBacklogsAndRetakes([sem1], '2021');
check('pending 1, cleared 0', pendingAudit.pendingCount === 1 && pendingAudit.clearedCount === 0);

// Lone same-grade retake is genuine: RA -> RA -> B+ = 3 attempts
const retake = auditBacklogsAndRetakes([
  { semesterNumber: 3, regulationYear: '2021', subjects: [{ subjectCode: 'CS3351', subjectName: 'DP', credits: 4, grade: 'RA' }] },
  { semesterNumber: 4, regulationYear: '2021', subjects: [{ subjectCode: 'CS3351', subjectName: 'DP', credits: 4, grade: 'RA' }] },
  { semesterNumber: 5, regulationYear: '2021', subjects: [{ subjectCode: 'CS3351', subjectName: 'DP', credits: 4, grade: 'B+' }] },
], '2021');
check('genuine RA->RA->B+ = 3 attempts', retake.clearedBacklogs[0]?.totalAttempts === 3);

// --- Source guards ---
const report = read('../components/dashboard/AcademicReportModal.tsx');
check('report backlog label derives from pending first', report.includes('Active backlog — clear to raise CGPA'));
check('report shows Adjusted SGPA', report.includes('Adjusted SGPA:'));
check('report metadata searched across semesters', report.includes("firstWith(['departmentName', 'department', 'branch'])"));
check('report shows exam period', report.includes('examPeriod'));

const auth = read('../components/AuthModal.tsx');
const modalHook = read('../components/common/useModalFocus.ts');
const guideModal = read('../components/common/RegulationGuideModal.tsx');
check('auth dialog traps Tab', auth.includes('useModalFocus') && modalHook.includes('modalKeyAction') && modalHook.includes('items[items.length - 1].focus()'));
check('auth dialog Escape closes', modalHook.includes("action === 'close'"));
check('auth dialog restores focus', modalHook.includes('previouslyFocusedRef.current?.focus'));
check('grading guide Escape/trap via same hook', guideModal.includes('useModalFocus'));

const review = read('../components/marksheet/ReviewCorrection.tsx');
for (const label of ['Subject code for row', 'Subject name for row', 'Credits for', 'Grade for', 'Department or branch', 'Examination period', 'Academic year']) {
  check(`review aria-label: ${label}`, review.includes(label));
}
check('Confirm button amber-800 (7.09:1) not amber-600', review.includes('bg-amber-800') && !/Confirm[\s\S]{0,200}bg-amber-600/.test(review));

const calc = read('../components/CalculatorWidget.tsx');
check('blank row shows Incomplete not All Clear', calc.includes('hasIncompleteRow') && calc.includes("'Incomplete'"));
check('calculator clears subjects after save', calc.includes('setSubjects([]);\n      if (onSemesterSaved)'));

const guide = read('../components/common/RegulationGuideModal.tsx');
check('guide A/B+ labels all regulations', !guide.includes('>R-2021 & R-2017<') && !guide.includes('>R-2021<'));

const uploader = read('../components/marksheet/MarksheetUploader.tsx');
check('AI Vision default off', uploader.includes('useState(false)') && uploader.includes('Default OFF'));
check('queue status aria-live', uploader.includes('aria-live="polite"'));

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
