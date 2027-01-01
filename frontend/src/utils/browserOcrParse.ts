/**
 * Browser-OCR text parsing + confidence routing (hybrid extraction).
 *
 * Most students upload a clean Anna University result screenshot, not a
 * photo of a paper marksheet, and handwritten sheets are rare. So the
 * printed/screenshot path runs OCR on the student's own phone first:
 * 50 students = 50 phones doing the work, the free server sees almost
 * no load. Only a weak browser result (blur, handwriting, unreadable
 * table) falls back to the existing server parse / Gemini queue.
 *
 * This module is pure (no DOM, no Tesseract) so the parser and the
 * routing gate are unit-testable. Credits are NEVER guessed here:
 * subjects leave with credits=null and the review screen fills official
 * credits from the curriculum evidence endpoint, exactly like a server
 * result with unverified credits.
 */

export interface BrowserOcrSubject {
  subjectCode: string;
  subjectName: string;
  /** Always null from browser OCR — official credits come from review. */
  credits: null;
  grade: string;
  /** 0..1, derived from the OCR confidence of the row's words. */
  confidence: number;
  needsConfirmation: boolean;
  confirmationReason: string;
  isBacklog: boolean;
  creditSource: 'UNVERIFIED';
  status?: string;
}

export interface BrowserOcrParseResult {
  subjects: BrowserOcrSubject[];
  semesterNumber: number | null;
  regulationYear: string | null;
  registerNumber: string | null;
  department: string | null;
  /** Mean OCR word confidence 0..100 as reported by Tesseract, if known. */
  meanConfidence: number | null;
  rawText: string;
}

export type BrowserOcrRoute = 'browser' | 'server';

export interface BrowserOcrRouteDecision {
  route: BrowserOcrRoute;
  reason: string;
}

/** Grades across Anna University regulations 2017 / 2021 / 2025. */
export const OCR_GRADE_TOKENS: readonly string[] = [
  'A+', 'B+', 'C+', 'RA', 'SA', 'WD', 'WC', 'AB',
  'O', 'S', 'A', 'B', 'C', 'U', 'W',
];

const GRADE_SET = new Set(OCR_GRADE_TOKENS);
const ARREAR_GRADES = new Set(['RA', 'U', 'SA', 'WD', 'WC', 'AB', 'W']);

/**
 * Anna University subject codes: 2-4 letters + 3-4 digits, e.g. CS3451,
 * MA3151, HS3152, GE3171, IT8501, EC3351. OCR commonly confuses O/0 and
 * I/1 inside the digit part, so the digit run also accepts O/I/l and is
 * normalised back to digits.
 */
const SUBJECT_CODE_RE = /\b([A-Z]{2,4})[\s-]?([0-9OIL]{3,4})\b/g;

export function normalizeSubjectCode(raw: string): string {
  const m = raw.toUpperCase().replace(/[\s-]/g, '').match(/^([A-Z]{2,4})([0-9OIL]{3,4})$/);
  if (!m) return raw.toUpperCase().replace(/[\s-]/g, '');
  const digits = m[2].replace(/O/g, '0').replace(/[IL]/g, '1');
  return `${m[1]}${digits}`;
}

/**
 * OCR grade aliases: a lone O grade is often read as "Oo" or "0" in
 * result screenshots (measured on a synthetic Anna-style screenshot).
 * Only applied in grade position at the end of a subject row.
 */
const GRADE_ALIASES: Record<string, string> = { OO: 'O', '0': 'O' };

function isGradeToken(token: string): boolean {
  const t = token.toUpperCase().replace(/[.,:;|]$/, '');
  return GRADE_SET.has(t) || t in GRADE_ALIASES;
}

function cleanGradeToken(token: string): string {
  const t = token.toUpperCase().replace(/[.,:;|]$/, '');
  return GRADE_ALIASES[t] || t;
}

/** Words that are table furniture, never part of a subject name. */
const NAME_STOP_WORDS = new Set([
  'SUBJECT', 'CODE', 'NAME', 'GRADE', 'RESULT', 'SEMESTER', 'CREDIT',
  'CREDITS', 'MARKS', 'TOTAL', 'STATUS', 'PASS', 'FAIL', 'S.NO', 'SNO',
  'REGULATION', 'UNIVERSITY', 'ANNA', 'EXAMINATION', 'GRADE SHEET',
]);

function cleanSubjectName(raw: string): string {
  return raw
    .replace(/[|_~^]+/g, ' ')
    .replace(/\s+/g, ' ')
    .replace(/^[-–—:.\s]+|[-–—:.\s]+$/g, '')
    .trim();
}

function looksLikeSubjectName(name: string): boolean {
  if (name.length < 3) return false;
  const upper = name.toUpperCase();
  if (NAME_STOP_WORDS.has(upper)) return false;
  // Needs at least two letters; pure numbers/symbols are table noise.
  return (name.match(/[A-Za-z]/g) || []).length >= 2;
}

/**
 * Parse one OCR line that contains a subject code. Result screenshots
 * are usually `CODE  Subject Name  GRADE` or `CODE  GRADE` (some portals
 * show only code + grade), sometimes with credits/marks numbers between.
 * The grade is the LAST grade-shaped token on the line; the name is the
 * text between the code and that grade, minus stray numbers.
 */
function parseSubjectLine(
  line: string,
  lineConfidence: number,
): BrowserOcrSubject | null {
  SUBJECT_CODE_RE.lastIndex = 0;
  const codeMatch = SUBJECT_CODE_RE.exec(line.toUpperCase());
  if (!codeMatch) return null;
  const subjectCode = normalizeSubjectCode(codeMatch[0]);
  // A code whose digit part has no real digit is probably a word.
  if (!/\d/.test(subjectCode)) return null;

  const rest = line.slice(codeMatch.index + codeMatch[0].length);
  const tokens = rest.split(/\s+/).filter(Boolean);

  let grade = '';
  let gradeTokenIndex = -1;
  for (let i = tokens.length - 1; i >= 0; i--) {
    if (isGradeToken(tokens[i])) {
      grade = cleanGradeToken(tokens[i]);
      gradeTokenIndex = i;
      break;
    }
  }
  if (!grade) return null;

  const nameTokens = tokens
    .slice(0, gradeTokenIndex)
    .filter((t) => !/^\d+(\.\d+)?$/.test(t)) // drop credits/marks numbers
    .filter((t) => !isGradeToken(t));
  const subjectName = cleanSubjectName(nameTokens.join(' '));

  return {
    subjectCode,
    subjectName: looksLikeSubjectName(subjectName) ? subjectName : '',
    credits: null,
    grade,
    confidence: Math.max(0, Math.min(1, lineConfidence / 100)),
    needsConfirmation: true,
    confirmationReason: 'Read on your phone (browser OCR) — please check this subject before saving.',
    isBacklog: ARREAR_GRADES.has(grade),
    creditSource: 'UNVERIFIED',
    status: ARREAR_GRADES.has(grade) ? 'ARREAR' : undefined,
  };
}

const SEMESTER_WORDS: Record<string, number> = {
  FIRST: 1, SECOND: 2, THIRD: 3, FOURTH: 4,
  FIFTH: 5, SIXTH: 6, SEVENTH: 7, EIGHTH: 8,
};

function detectSemester(text: string): number | null {
  const upper = text.toUpperCase();
  const numeric = upper.match(/\bSEM(?:ESTER)?\.?\s*[:-]?\s*([1-8])\b/);
  if (numeric) return Number(numeric[1]);
  const word = upper.match(/\b(FIRST|SECOND|THIRD|FOURTH|FIFTH|SIXTH|SEVENTH|EIGHTH)\s+SEMESTER\b/);
  if (word) return SEMESTER_WORDS[word[1]];
  return null;
}

function detectRegulation(text: string): string | null {
  const m = text.toUpperCase().match(/\bREGULATION\s*[:-]?\s*(2017|2021|2025)\b/);
  return m ? m[1] : null;
}

function detectRegisterNumber(text: string): string | null {
  const m = text.match(/\b(?:register|reg\.?)\s*(?:no\.?|number)?\s*[:-]?\s*(\d{10,13})\b/i);
  return m ? m[1] : null;
}

const DEPARTMENT_PATTERNS: Array<[RegExp, string]> = [
  [/computer science and engineering/i, 'CSE'],
  [/information technology/i, 'IT'],
  [/electronics and communication/i, 'ECE'],
  [/electrical and electronics/i, 'EEE'],
  [/mechanical engineering/i, 'MECH'],
  [/civil engineering/i, 'CIVIL'],
  [/artificial intelligence and machine learning/i, 'AIML'],
];

function detectDepartment(text: string): string | null {
  for (const [re, code] of DEPARTMENT_PATTERNS) {
    if (re.test(text)) return code;
  }
  return null;
}

export interface OcrWordLike {
  text: string;
  confidence: number;
}

/**
 * Parse Tesseract output into review-ready subjects.
 *
 * `words` (optional) carries per-word confidence; a subject row inherits
 * the lowest confidence among its code/grade words when they can be
 * matched, else the mean confidence. Duplicate codes keep the
 * higher-confidence row.
 */
export function parseBrowserOcrText(
  text: string,
  options: { meanConfidence?: number | null; words?: OcrWordLike[] } = {},
): BrowserOcrParseResult {
  const meanConfidence =
    options.meanConfidence !== undefined && options.meanConfidence !== null
      ? options.meanConfidence
      : null;
  const fallbackConfidence = meanConfidence ?? 70;

  const wordConfidence = new Map<string, number>();
  for (const w of options.words || []) {
    const key = w.text.toUpperCase().replace(/[^A-Z0-9+]/g, '');
    if (!key) continue;
    const prev = wordConfidence.get(key);
    if (prev === undefined || w.confidence < prev) wordConfidence.set(key, w.confidence);
  }

  const byCode = new Map<string, BrowserOcrSubject>();
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const subject = parseSubjectLine(line, fallbackConfidence);
    if (!subject) continue;
    const codeConf = wordConfidence.get(subject.subjectCode);
    const gradeConf = wordConfidence.get(subject.grade);
    const rowConf = Math.min(
      codeConf ?? fallbackConfidence,
      gradeConf ?? fallbackConfidence,
    );
    subject.confidence = Math.max(0, Math.min(1, rowConf / 100));
    const existing = byCode.get(subject.subjectCode);
    if (!existing || subject.confidence > existing.confidence) {
      byCode.set(subject.subjectCode, subject);
    }
  }

  return {
    subjects: Array.from(byCode.values()),
    semesterNumber: detectSemester(text),
    regulationYear: detectRegulation(text),
    registerNumber: detectRegisterNumber(text),
    department: detectDepartment(text),
    meanConfidence,
    rawText: text,
  };
}

/** Minimum subjects for a browser result to be trusted without the server. */
export const BROWSER_OCR_MIN_SUBJECTS = 3;
/** Mean OCR confidence (0..100) below which the server takes over. */
export const BROWSER_OCR_MIN_MEAN_CONFIDENCE = 65;
/** Any single subject below this confidence (0..1) sends it to the server. */
export const BROWSER_OCR_MIN_SUBJECT_CONFIDENCE = 0.45;

/**
 * Confidence gate. A clean result screenshot yields several code+grade
 * rows at high confidence and never touches the server. Anything weak —
 * few rows, low confidence, a row the OCR barely read (handwriting,
 * blur, tilted photo) — falls back to the existing server parse queue,
 * which can also use Gemini for handwriting when the student consented.
 */
export function decideBrowserOcrRoute(
  result: BrowserOcrParseResult,
): BrowserOcrRouteDecision {
  if (result.subjects.length < BROWSER_OCR_MIN_SUBJECTS) {
    return {
      route: 'server',
      reason: `Only ${result.subjects.length} subject row(s) read on the phone — server check needed.`,
    };
  }
  if (
    result.meanConfidence !== null &&
    result.meanConfidence < BROWSER_OCR_MIN_MEAN_CONFIDENCE
  ) {
    return {
      route: 'server',
      reason: `Phone OCR confidence ${Math.round(result.meanConfidence)}% is low — server check needed.`,
    };
  }
  const weak = result.subjects.find(
    (s) => s.confidence < BROWSER_OCR_MIN_SUBJECT_CONFIDENCE,
  );
  if (weak) {
    return {
      route: 'server',
      reason: `Subject ${weak.subjectCode} was read weakly on the phone — server check needed.`,
    };
  }
  return {
    route: 'browser',
    reason: `${result.subjects.length} subjects read clearly on the phone — no server needed.`,
  };
}
