// Regulation-switch remapping, unsaved-draft preservation, modal Escape /
// focus-trap logic and friendly 429 messages (jiti style like other tests).
import {
  remapSubjectsForRegulation,
  isGradeValidForRegulation,
  canSaveCalculatorSubjects,
  serializeCalculatorDraft,
  parseCalculatorDraft,
  calculateSgpa,
  type SubjectCalculationItem,
} from '../utils/calculator';
import { modalKeyAction } from '../utils/modalFocus';
import { friendlyRateLimitMessage, retryAfterGuidance } from '../config/api';

let passed = 0;
let failed = 0;
function check(name: string, cond: boolean) {
  if (cond) {
    passed++;
    console.log(`ok - ${name}`);
  } else {
    failed++;
    console.error(`FAIL - ${name}`);
  }
}

const sub = (code: string, grade: string): SubjectCalculationItem => ({
  subjectCode: code,
  subjectName: `${code} Full Name`,
  credits: 3,
  grade,
});

// --- Regulation switch R-2021 -> R-2025 ---
{
  const { subjects, notices } = remapSubjectsForRegulation(
    [sub('CS101', 'O'), sub('CS102', 'RA'), sub('CS103', 'A'), sub('CS104', 'WD')],
    '2021',
    '2025'
  );
  check('O maps to S in R-2025', subjects[0].grade === 'S');
  check('RA maps to U in R-2025', subjects[1].grade === 'U');
  check('A stays A', subjects[2].grade === 'A');
  check('WD maps to WC in R-2025', subjects[3].grade === 'WC');
  check('every change is noticed', notices.length === 3 && notices[0].includes('CS101'));
  check('mapped fail/withdrawn still count as arrears', calculateSgpa('2025', subjects).arrearsCount === 2);
  check('save allowed after mapping complete rows', canSaveCalculatorSubjects('2025', subjects));
}

// --- Switch to R-2017: C has no equivalent, cleared with notice, save blocked ---
{
  const { subjects, notices } = remapSubjectsForRegulation(
    [sub('MA101', 'C'), sub('MA102', 'U')],
    '2021',
    '2017'
  );
  check('C cleared under R-2017 (no C grade)', subjects[0].grade === '');
  check('U maps to RA in R-2017', subjects[1].grade === 'RA');
  check('clearing is explained, not silent', notices.some((n) => n.includes('MA101') && n.includes('pick the grade again')));
  check('save blocked while a grade is cleared', !canSaveCalculatorSubjects('2017', subjects));
}

// --- R-2025 -> R-2021: S->O, C+ (6 pts) -> B (6 pts) ---
{
  const { subjects } = remapSubjectsForRegulation([sub('PH101', 'S'), sub('PH102', 'C+')], '2025', '2021');
  check('S maps back to O', subjects[0].grade === 'O');
  check('C+ maps to B', subjects[1].grade === 'B');
}

// Same regulation / empty grades are untouched and silent.
{
  const { subjects, notices } = remapSubjectsForRegulation([sub('CS101', 'O'), sub('', '')], '2021', '2021');
  check('same-regulation switch is a no-op', subjects[0].grade === 'O' && notices.length === 0);
  check('grade validity helper', isGradeValidForRegulation('2025', 'S') && !isGradeValidForRegulation('2025', 'O'));
}

// --- Unsaved draft preservation (History tab switch) ---
{
  const draft = {
    regulation: '2025' as const,
    semesterNumber: 3,
    subjects: [sub('CS301', 'S'), { subjectCode: 'CS302', subjectName: '', credits: 0, grade: '' }],
  };
  const restored = parseCalculatorDraft(serializeCalculatorDraft(draft));
  check('draft round-trips regulation/semester', restored?.regulation === '2025' && restored?.semesterNumber === 3);
  check('draft round-trips subjects incl. incomplete row',
    restored?.subjects.length === 2 && restored.subjects[0].grade === 'S' && restored.subjects[1].subjectCode === 'CS302');
  check('garbage draft is rejected', parseCalculatorDraft('not json') === null && parseCalculatorDraft(null) === null);
  const stale = parseCalculatorDraft(JSON.stringify({
    regulation: '2025', semesterNumber: 99,
    subjects: [{ subjectCode: 'X1', subjectName: 'X', credits: 99, grade: 'O' }],
  }));
  check('invalid grade for draft regulation is dropped', stale?.subjects[0].grade === '');
  check('out-of-range semester/credits are clamped', stale?.semesterNumber === 1 && stale?.subjects[0].credits === 10);
}

// --- Modal Escape / focus trap ---
check('Escape closes', modalKeyAction('Escape', false, 0, 5) === 'close');
check('Escape closes even with no focusables', modalKeyAction('Escape', false, -1, 0) === 'close');
check('Tab on last wraps to first', modalKeyAction('Tab', false, 4, 5) === 'focus-first');
check('Shift+Tab on first wraps to last', modalKeyAction('Tab', true, 0, 5) === 'focus-last');
check('Tab in middle is left alone', modalKeyAction('Tab', false, 2, 5) === 'none');
check('focus outside dialog is pulled back', modalKeyAction('Tab', false, -1, 5) === 'focus-first');
check('other keys ignored', modalKeyAction('Enter', false, 0, 5) === 'none');

// --- Friendly 429 ---
check('server message kept + retry wait added',
  friendlyRateLimitMessage('Slow down please.', 30_000) === 'Slow down please. Please wait about 30 seconds and try again.');
check('no server message -> simple words, no status code',
  !friendlyRateLimitMessage(null, null).includes('429') && friendlyRateLimitMessage(null, null).includes('try again'));
check('retry guidance minutes', retryAfterGuidance(125_000) === 'about 3 minutes');
check('retry guidance none', retryAfterGuidance(null) === null && retryAfterGuidance(0) === null);

console.log(`regulationSwitchDraft tests: ${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
