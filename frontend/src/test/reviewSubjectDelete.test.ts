import {
  calculateSgpa,
  groupArrearsByOriginalSemester,
  removeSubjectAt,
  rowsNeedingConfirmation,
} from '../utils/calculator';
import { visibleExtractionWarnings } from '../utils/extractionResult';

console.log('--- Running Review Subject Delete Tests ---');

let passedTests = 0;
function assert(condition: boolean, message: string) {
  if (!condition) throw new Error(`Assertion failed: ${message}`);
  passedTests++;
}

interface Row {
  subjectCode: string;
  subjectName: string;
  credits: number | null;
  grade: string;
  confidence?: number;
  needsConfirmation?: boolean;
  confirmationReason?: string;
  isArrear?: boolean;
  originalSemester?: number | null;
}

const valid = (code: string, credits = 4, grade = 'A'): Row => ({
  subjectCode: code,
  subjectName: `Subject ${code}`,
  credits,
  grade,
  confidence: 0.98,
});

// Garbage row like the reported screenshot: no code, garbled name,
// UNVERIFIED, credits missing ("Required"), flagged for confirmation.
const garbage = (): Row => ({
  subjectCode: '',
  subjectName: 'garbled @@ row',
  credits: null,
  grade: '',
  confidence: 0.31,
  needsConfirmation: true,
  confirmationReason: 'flagged as needing confirmation',
});

// --- Basic removal: count, order, immutability ---
{
  const subjects = [valid('CS3351'), garbage(), valid('CS3352')];
  const { subjects: next } = removeSubjectAt(subjects, 1, 0);
  assert(next.length === 2, 'extracted count drops after delete');
  assert(next[0].subjectCode === 'CS3351' && next[1].subjectCode === 'CS3352', 'remaining order preserved');
  assert(subjects.length === 3, 'input array is not mutated');
}

// --- Deleting garbage unblocks save: confirmation list + missing credits ---
{
  const subjects = [valid('CS3351'), garbage(), garbage()];
  const hasMissing = (rows: Row[]) =>
    rows.some((s) => s.credits === null || s.credits === undefined || isNaN(Number(s.credits)));
  assert(hasMissing(subjects), 'garbage rows block save via missing credits before delete');
  assert(rowsNeedingConfirmation(subjects).length === 2, 'both garbage rows need confirmation before delete');

  const afterOne = removeSubjectAt(subjects, 1, 0).subjects;
  const afterBoth = removeSubjectAt(afterOne, 1, 0).subjects;
  assert(afterBoth.length === 1, 'both garbage rows removable one by one');
  assert(!hasMissing(afterBoth), 'missing-credits save block clears after deleting garbage');
  assert(rowsNeedingConfirmation(afterBoth).length === 0, 'confirmation list/banner clears after deleting garbage');
}

// --- SGPA preview + save payload derive from the remaining rows ---
{
  const subjects = [valid('CS3351', 4, 'O'), valid('XX9999', 4, 'C')];
  const sgpaOf = (rows: Row[]) =>
    calculateSgpa(
      '2021',
      rows
        .filter((s) => !s.isArrear)
        .map((s) => ({
          subjectCode: s.subjectCode,
          subjectName: s.subjectName,
          credits: s.credits ?? 0,
          grade: s.grade,
          isAuditCourse: false,
        })),
      'Anna University'
    );
  const before = sgpaOf(subjects);
  const { subjects: next } = removeSubjectAt(subjects, 1, 0);
  const after = sgpaOf(next);
  assert(before.totalCreditsRegistered === 8, 'credits include wrong row before delete');
  assert(after.totalCreditsRegistered === 4, 'SGPA preview credits drop after delete');
  assert((after.gpa ?? 0) > (before.gpa ?? 0), 'SGPA preview recomputes without the wrong row');
  assert(
    !next.map((s) => s.subjectCode).includes('XX9999'),
    'save payload subjects no longer contain the deleted row'
  );
}

// --- Arrear rows delete the same way ---
{
  const arrear: Row = {
    ...valid('MA3151', 4, 'B'),
    isArrear: true,
    originalSemester: 2,
  };
  const subjects = [valid('CS3351'), arrear];
  assert(groupArrearsByOriginalSemester(subjects.filter((s) => s.isArrear), 4).size === 1, 'arrear group exists before delete');
  const { subjects: next } = removeSubjectAt(subjects, 1, 0);
  assert(next.length === 1 && !next[0].isArrear, 'arrear row removed, current-semester row kept');
  assert(
    groupArrearsByOriginalSemester(next.filter((s) => s.isArrear), 4).size === 0,
    'no arrear group is saved after deleting the arrear row'
  );
}

// --- Evidence-panel selection adjustment ---
{
  const subjects = [valid('A1'), valid('A2'), valid('A3')];
  // Delete selected middle row -> selection lands on the next row.
  let r = removeSubjectAt(subjects, 1, 1);
  assert(r.selectedIndex === 1 && r.subjects[r.selectedIndex].subjectCode === 'A3', 'deleting selected row selects next row');
  // Delete selected last row -> selection moves to previous row.
  r = removeSubjectAt(subjects, 2, 2);
  assert(r.selectedIndex === 1 && r.subjects[r.selectedIndex].subjectCode === 'A2', 'deleting selected last row selects previous row');
  // Delete before selected -> same subject stays selected.
  r = removeSubjectAt(subjects, 0, 2);
  assert(r.selectedIndex === 1 && r.subjects[r.selectedIndex].subjectCode === 'A3', 'deleting before selected keeps same subject selected');
  // Delete after selected -> selection unchanged.
  r = removeSubjectAt(subjects, 2, 0);
  assert(r.selectedIndex === 0 && r.subjects[r.selectedIndex].subjectCode === 'A1', 'deleting after selected leaves selection unchanged');
  // Delete the only row -> empty list, selection cleared.
  r = removeSubjectAt([valid('A1')], 0, 0);
  assert(r.subjects.length === 0 && r.selectedIndex === -1, 'deleting only row clears selection');
  // Out-of-range delete is a no-op.
  r = removeSubjectAt(subjects, 5, 1);
  assert(r.subjects.length === 3 && r.selectedIndex === 1, 'out-of-range delete is a no-op');
  r = removeSubjectAt(subjects, -1, 1);
  assert(r.subjects.length === 3 && r.selectedIndex === 1, 'negative delete is a no-op');
}

// --- extractionWarnings stay visible even when subjects exist ---
{
  const visionWarning =
    'Vision check skipped because OCR used the parse time budget; please verify manually';
  const warnings = visibleExtractionWarnings({
    subjects: [{ subjectCode: 'CS3351' }],
    extractionWarnings: [visionWarning],
  });
  assert(warnings.length === 1 && warnings[0] === visionWarning, 'Vision-failure warning shows even with subjects extracted');
  assert(visibleExtractionWarnings({ subjects: [], extractionWarnings: [] }).length === 0, 'no warnings -> empty banner list');
  assert(visibleExtractionWarnings({}).length === 0, 'missing warnings field -> empty list');
  assert(visibleExtractionWarnings(null).length === 0, 'null result -> empty list');
  assert(
    visibleExtractionWarnings({
      extractionWarnings: ['', '  ', '  Real warning  '] as string[],
    }).join() === 'Real warning',
    'blank warnings dropped, real warning trimmed'
  );
}

console.log(`Review subject delete tests passed: ${passedTests}`);
