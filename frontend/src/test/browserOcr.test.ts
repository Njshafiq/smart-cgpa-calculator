import {
  parseBrowserOcrText,
  decideBrowserOcrRoute,
  normalizeSubjectCode,
} from '../utils/browserOcrParse';
import {
  lookupClientCurriculum,
  enrichSubjectsWithClientCurriculum,
  type ClientCurriculumEntry,
} from '../utils/clientCurriculum';

console.log('--- Running Browser OCR Parser/Routing Tests ---');
let passed = 0;
function assert(cond: boolean, msg: string) {
  if (!cond) throw new Error(`Assertion failed: ${msg}`);
  passed++;
}

// Clean Anna University result-screenshot layout: code + name + grade rows,
// status-bar/app chrome noise around the table must be ignored.
const screenshotText = [
  '9:41  5G  82%',
  'Anna University - Student Result',
  'Register No: 123456789012',
  'Semester: 5  Regulation 2021',
  'B.E. Computer Science and Engineering',
  'Subject Code  Subject Name  Grade',
  'CS3591 Computer Networks A+',
  'CS3551 Distributed Computing O',
  'CS3531 Compiler Design A',
  'CCS356 Object Oriented Software Engineering B+',
  'GE3751 Principles of Management A',
  'Total Credits  18',
].join('\n');

const parsed = parseBrowserOcrText(screenshotText, { meanConfidence: 92 });
assert(parsed.subjects.length === 5, `screenshot rows parsed (got ${parsed.subjects.length})`);
assert(parsed.subjects[0].subjectCode === 'CS3591', 'first code');
assert(parsed.subjects[0].grade === 'A+', 'first grade A+');
assert(parsed.subjects[0].subjectName === 'Computer Networks', 'name kept with code');
assert(parsed.subjects[1].grade === 'O', 'O grade parsed');
assert(parsed.subjects.every((s) => s.credits === null), 'credits never guessed');
assert(parsed.subjects.every((s) => s.creditSource === 'UNVERIFIED'), 'credits unverified until review');
assert(parsed.semesterNumber === 5, 'semester detected');
assert(parsed.regulationYear === '2021', 'regulation detected');
assert(parsed.registerNumber === '123456789012', 'register number detected');
assert(parsed.department === 'CSE', 'department detected');
assert(decideBrowserOcrRoute(parsed).route === 'browser', 'clean screenshot stays on phone, no server');

// Code + grade only layout (some portals show no subject name).
const codeGradeOnly = parseBrowserOcrText(
  ['MA3151 A', 'PH3151 B+', 'CY3151 O', 'GE3151 A+'].join('\n'),
  { meanConfidence: 88 },
);
assert(codeGradeOnly.subjects.length === 4, 'code+grade rows parsed');
assert(decideBrowserOcrRoute(codeGradeOnly).route === 'browser', 'code+grade screenshot stays on phone');

// OCR digit confusion inside codes normalises (O->0, I/l->1).
assert(normalizeSubjectCode('CS3O51') === 'CS3051', 'O normalised to 0 in code digits');
assert(normalizeSubjectCode('MA3I51') === 'MA3151', 'I normalised to 1 in code digits');

// Arrear grades are flagged, not dropped.
const arrear = parseBrowserOcrText(
  ['CS3451 Introduction to Operating Systems RA', 'CS3491 Artificial Intelligence A', 'CS3401 Algorithms O', 'CS3452 Theory of Computation B'].join('\n'),
  { meanConfidence: 90 },
);
assert(arrear.subjects[0].isBacklog === true, 'RA flagged as backlog');
assert(arrear.subjects[1].isBacklog === false, 'pass grade not backlog');

// Weak result: too few rows -> server fallback.
const fewRows = parseBrowserOcrText('CS3591 Computer Networks A+', { meanConfidence: 95 });
assert(decideBrowserOcrRoute(fewRows).route === 'server', 'single row falls back to server');

// Weak result: low mean confidence (blur/handwriting) -> server fallback.
const blurry = parseBrowserOcrText(screenshotText, { meanConfidence: 41 });
assert(decideBrowserOcrRoute(blurry).route === 'server', 'low confidence falls back to server');

// Weak result: one barely-read subject row -> server fallback.
const weakRow = parseBrowserOcrText(screenshotText, {
  meanConfidence: 90,
  words: [{ text: 'CS3591', confidence: 30 }],
});
assert(decideBrowserOcrRoute(weakRow).route === 'server', 'weak subject row falls back to server');

// Garbage / handwritten scribble with no code+grade rows -> server.
const garbage = parseBrowserOcrText('hello world\nsome handwriting here\n~~~', {
  meanConfidence: 55,
});
assert(garbage.subjects.length === 0, 'no invented subjects from garbage');
assert(decideBrowserOcrRoute(garbage).route === 'server', 'garbage falls back to server');

// Duplicate code rows keep the higher-confidence read.
const dup = parseBrowserOcrText(
  ['CS3591 Computer Networks A', 'CS3591 Computer Networks A+', 'CS3551 Distributed Computing O', 'CS3531 Compiler Design A'].join('\n'),
  { meanConfidence: 90 },
);
assert(dup.subjects.filter((s) => s.subjectCode === 'CS3591').length === 1, 'duplicate code deduped');

// Lone O grade misread as Oo still parses as O.
const ooGrade = parseBrowserOcrText(
  ['CS3551 Distributed Computing Oo', 'CS3591 Computer Networks A+', 'CS3531 Compiler Design A'].join('\n'),
  { meanConfidence: 91 },
);
assert(ooGrade.subjects.length === 3 && ooGrade.subjects[0].grade === 'O', 'Oo normalised to O grade');

// Client curriculum: official credits filled without any backend call.
const entries: ClientCurriculumEntry[] = [
  { regulation: '2021', department: 'CSE', semester: 5, subjectCode: 'CS3591', subjectName: 'Computer Networks', credits: 4 },
  { regulation: '2021', department: 'CSE', semester: 5, subjectCode: 'CS3551', subjectName: 'Distributed Computing', credits: 4 },
  { regulation: '2021', department: 'IT', semester: 5, subjectCode: 'CS3591', subjectName: 'Computer Networks', credits: 4 },
  { regulation: '2021', department: 'IT', semester: 5, subjectCode: 'IT3591', subjectName: 'Web Technology', credits: 3 },
];
assert(lookupClientCurriculum(entries, '2021', 'CSE', 'CS3591')?.credits === 4, 'dept lookup fills credits');
assert(lookupClientCurriculum(entries, '2021', null, 'CS3591')?.credits === 4, 'unknown dept, agreeing entries accepted');
assert(lookupClientCurriculum(entries, '2021', 'CSE', 'IT3591') === null, 'dept present in data never borrows another dept subject');
assert(lookupClientCurriculum(entries, '2021', 'CSE', 'XX9999') === null, 'unknown code stays unverified');
const enriched = enrichSubjectsWithClientCurriculum(parsed.subjects, entries, '2021', 'CSE');
assert(enriched[0].credits === 4 && enriched[0].creditSource === 'VERIFIED', 'enriched subject verified client-side');
assert(enriched[2].credits === null && enriched[2].creditSource === 'UNVERIFIED', 'missing subject credits not guessed');

console.log(`Browser OCR tests passed: ${passed}`);
