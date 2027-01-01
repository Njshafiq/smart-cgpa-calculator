import {
  parseBrowserOcrText,
  mergeBrowserOcrResults,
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

// Real Anna screenshot layout (measured 2027-01-01): semester column,
// code, grade, PASS/RA — with the grade-column misreads seen in the
// wild (At, Bt, Cc, 8, Le]) and arrear-clear rows keeping semester 01.
const annaSheet = parseBrowserOcrText(
  [
    'Semester Subject Code Grade Result',
    '02 BE3254 B PASS',
    '02 EC3251 Bt PASS',
    '02 EC3271 Le] PASS',
    '02 GE3251 U RA',
    '02 GE3272 At PASS',
    '01 GE3151 Cc PASS',
    '07 MA3151 8 PASS',
    '01 PH3151 B PASS',
  ].join('\n'),
  { meanConfidence: 89 },
);
assert(annaSheet.subjects.length === 8, `anna rows parsed (got ${annaSheet.subjects.length})`);
assert(annaSheet.subjects[1].grade === 'B+', 'Bt normalised to B+');
assert(annaSheet.subjects[2].grade === 'O', 'Le] before PASS normalised to O');
assert(annaSheet.subjects[4].grade === 'A+', 'At normalised to A+');
assert(annaSheet.subjects[5].grade === 'C', 'Cc normalised to C');
assert(annaSheet.subjects[6].grade === 'B', '8 normalised to B');
assert(annaSheet.subjects[3].grade === 'U' && annaSheet.subjects[3].isBacklog, 'U arrear kept');
assert(annaSheet.semesterNumber === 2, 'sheet semester is row-semester mode, not default 1');
assert(annaSheet.subjects[5].semesterNumber === 1, 'arrear clear keeps original semester');
assert(decideBrowserOcrRoute(annaSheet).route === 'browser', 'anna sheet stays on phone');

// College format: serial number is not a semester; arrear section
// prints S.No + Semester before the code.
const collegeSheet = parseBrowserOcrText(
  [
    'Current Semester Result - Semester 6',
    '1 CCS341 Data Warehousing B+ Pass',
    '2 CCS345 Ethics and AI Bt Pass',
    '3 CCS354 network Security B+ Pass',
    'Arrear Result',
    '1 3 CS3352 Foundations of Data Science B+ Pass',
    '2 5 CB3491 Cryptography and Cyber Security B+ Pass',
  ].join('\n'),
  { meanConfidence: 90 },
);
assert(collegeSheet.subjects.length === 5, 'college rows parsed');
assert(collegeSheet.semesterNumber === 6, 'college semester from heading');
assert(collegeSheet.subjects[3].semesterNumber === 3, 'college arrear semester kept');
assert(collegeSheet.subjects[4].semesterNumber === 5, 'college arrear semester 5 kept');

// Multi-pass merge: union by code, better read wins.
const passA = parseBrowserOcrText(['05 EC3561 Le] PASS', '05 EC3551 B PASS'].join('\n'), { meanConfidence: 88 });
const passB = parseBrowserOcrText(['05 EC3561 Oo PASS', '05 NM1063 0 PASS'].join('\n'), { meanConfidence: 86 });
const merged = mergeBrowserOcrResults([passA, passB]);
assert(merged.subjects.length === 3, 'merged passes union rows');
assert(merged.semesterNumber === 5, 'merged semester from rows');

// Enrich: official name replaces truncated OCR name; unique edit-1
// code correction (3E3171 -> GE3171) resolves credits.
const eceEntries: ClientCurriculumEntry[] = [
  { regulation: '2021', department: 'ECE', semester: 1, subjectCode: 'GE3171', subjectName: 'Problem Solving and Python Programming', credits: 3 },
  { regulation: '2021', department: 'ECE', semester: 4, subjectCode: 'EC3461', subjectName: 'Communication Networks', credits: 3 },
];
const garbled = parseBrowserOcrText(
  ['01 3E3171 A PASS', '04 EC3461 Le] PASS'].join('\n'),
  { meanConfidence: 87 },
);
const garbledEnriched = enrichSubjectsWithClientCurriculum(garbled.subjects, eceEntries, '2021', 'ECE');
const corrected = garbledEnriched.find((x) => x.subjectCode === 'GE3171');
assert(!!corrected && corrected.credits === 3, 'edit-1 code correction fills credits');

console.log(`Browser OCR tests passed: ${passed}`);
