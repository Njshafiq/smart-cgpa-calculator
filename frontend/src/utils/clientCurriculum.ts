/**
 * Client-side curriculum lookup for the browser-OCR guest flow.
 *
 * Result-day spike design: thousands of students may arrive at once,
 * so a clean result screenshot must need ZERO backend calls. OCR runs
 * on the phone, calculation/review already run client-side, and this
 * module fills official subject names/credits from a static JSON file
 * served by the CDN (frontend/public/curriculum/curriculum.json,
 * generated from the backend's curriculumData.json by
 * scripts/sync-client-curriculum.mjs). The JSON is fetched lazily —
 * only after a successful phone OCR — and then HTTP-cached, so first
 * load pays nothing for it.
 *
 * Coverage: synced 2027-01-01 from the all-regulations curriculum
 * (2,289 rows: R2017 540, R2021 1,505, R2025 sem 1-4 coded 244;
 * 7 departments, AIML absent in R2017). Minified JSON is ~380 KB
 * (~60 KB gzipped), still lazy + CDN-cached. A subject not found
 * here (e.g. college-specific Naan Mudhalvan codes) keeps
 * credits=null and the review screen falls back to the backend
 * evidence endpoint — never a guessed credit.
 */
import type { BrowserOcrSubject } from './browserOcrParse';

export interface ClientCurriculumEntry {
  regulation: string;
  department: string;
  semester: number;
  subjectCode: string;
  subjectName: string;
  credits: number;
}

export const CLIENT_CURRICULUM_URL = '/curriculum/curriculum.json';

let entriesPromise: Promise<ClientCurriculumEntry[]> | null = null;

export function loadClientCurriculum(
  fetchImpl: typeof fetch = fetch,
): Promise<ClientCurriculumEntry[]> {
  if (!entriesPromise) {
    entriesPromise = fetchImpl(CLIENT_CURRICULUM_URL)
      .then((res) => {
        if (!res.ok) throw new Error(`curriculum ${res.status}`);
        return res.json();
      })
      .then((data) => (Array.isArray(data) ? (data as ClientCurriculumEntry[]) : []));
    // A failed lazy fetch must not poison later attempts.
    entriesPromise.catch(() => {
      entriesPromise = null;
    });
  }
  return entriesPromise;
}

/**
 * Lookup by regulation + department + code. Department may be unknown
 * from the screenshot; then a code is accepted only when every bundled
 * entry for it agrees on name and credits (same rule as the backend's
 * unknown-department handling) — never another department's guess.
 */
export function lookupClientCurriculum(
  entries: ClientCurriculumEntry[],
  regulation: string | null,
  department: string | null,
  subjectCode: string,
): ClientCurriculumEntry | null {
  const code = subjectCode.toUpperCase();
  const reg = regulation || '2021';
  const sameCode = entries.filter(
    (e) => e.subjectCode.toUpperCase() === code && e.regulation === reg,
  );
  if (sameCode.length === 0) return null;
  if (department) {
    const deptMatch = sameCode.find(
      (e) => e.department.toUpperCase() === department.toUpperCase(),
    );
    if (deptMatch) return deptMatch;
    // Known department but code not listed for it: common subjects
    // (GE3252 Tamils and Technology is only listed under CSE in the
    // source data, yet ECE students take it) may borrow only when
    // every entry for the code agrees on name and credits — the
    // agree-check below enforces that, so a department-specific
    // subject with differing credits is never borrowed. Only common
    // subject prefixes may borrow; department codes (EC/CS/IT...)
    // never do.
    if (!/^(GE|HS|MA|PH|BS|NM|MX|BE|CY)/.test(code)) return null;
  }
  const first = sameCode[0];
  const allAgree = sameCode.every(
    (e) => e.subjectName === first.subjectName && e.credits === first.credits,
  );
  return allAgree ? first : null;
}

export interface EnrichedBrowserSubject extends Omit<BrowserOcrSubject, 'credits' | 'creditSource'> {
  credits: number | null;
  creditSource: 'VERIFIED' | 'UNVERIFIED';
}

function editDistance(a: string, b: string): number {
  const dp = Array.from({ length: a.length + 1 }, (_, i) => [i, ...Array(b.length).fill(0)]);
  for (let j = 0; j <= b.length; j++) dp[0][j] = j;
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) {
      dp[i][j] = Math.min(
        dp[i - 1][j] + 1,
        dp[i][j - 1] + 1,
        dp[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1),
      );
    }
  }
  return dp[a.length][b.length];
}

/**
 * OCR code correction against the curriculum dictionary: real
 * screenshots read GE3171 as "3E3171" and GE3172 as "33172". Accept a
 * correction only when exactly one curriculum code (same regulation,
 * same department when known) is within edit distance 1 — ambiguous
 * corrections stay unverified for the student to check.
 */
export function correctSubjectCode(
  entries: ClientCurriculumEntry[],
  regulation: string | null,
  department: string | null,
  subjectCode: string,
): string | null {
  const code = subjectCode.toUpperCase();
  const reg = regulation || '2021';
  const candidates = new Set<string>();
  for (const e of entries) {
    if (e.regulation !== reg) continue;
    if (department && e.department.toUpperCase() !== department.toUpperCase()) continue;
    const entryCode = e.subjectCode.toUpperCase();
    if (Math.abs(entryCode.length - code.length) <= 1 && editDistance(code, entryCode) === 1) {
      candidates.add(entryCode);
    }
    // EC3492 read as 03492: letters lost entirely but digit suffix
    // intact and unique in the department.
    const codeDigits = code.replace(/[^0-9]/g, '');
    if (
      codeDigits.length >= 4 &&
      entryCode.replace(/[^0-9]/g, '') === codeDigits &&
      editDistance(code, entryCode) <= 2
    ) {
      candidates.add(entryCode);
    }
  }
  return candidates.size === 1 ? [...candidates][0] : null;
}

/** Fill official name/credits from the static curriculum, client-side. */
export function enrichSubjectsWithClientCurriculum(
  subjects: BrowserOcrSubject[],
  entries: ClientCurriculumEntry[],
  regulation: string | null,
  department: string | null,
): EnrichedBrowserSubject[] {
  const enriched = subjects.map((s) => {
    let hit = lookupClientCurriculum(entries, regulation, department, s.subjectCode);
    let subjectCode = s.subjectCode;
    if (!hit) {
      const corrected = correctSubjectCode(entries, regulation, department, s.subjectCode);
      if (corrected) {
        hit = lookupClientCurriculum(entries, regulation, department, corrected);
        if (hit) subjectCode = corrected;
      }
    }
    if (!hit) return { ...s, credits: null, creditSource: 'UNVERIFIED' as const };
    return {
      ...s,
      subjectCode,
      // Official name always wins: OCR names truncate ("work Security"
      // for "network Security") and Rule D-21 wants the full name.
      subjectName: hit.subjectName,
      credits: hit.credits,
      creditSource: 'VERIFIED' as const,
      // Row semester wins when plausible; a far-off read (01 read as
      // 07) falls back to the curriculum semester.
      // Electives are listed under a curriculum semester but taken in
      // another, so a missing row semester stays missing (sheet
      // semester applies); only a far-off OCR read is corrected.
      semesterNumber:
        s.semesterNumber && Math.abs(s.semesterNumber - hit.semester) >= 3
          ? hit.semester
          : s.semesterNumber,
    };
  });
  // Code correction can collide with a correctly read row of the same
  // subject; keep one.
  const byCode = new Map<string, EnrichedBrowserSubject>();
  for (const s of enriched) {
    const existing = byCode.get(s.subjectCode);
    if (!existing || s.confidence > existing.confidence) byCode.set(s.subjectCode, s);
  }
  const deduped = Array.from(byCode.values());
  // A garbled duplicate (03492 beside a verified EC3492, same grade)
  // is the same row read twice; drop the unverified garble.
  return deduped.filter((s) => {
    if (s.creditSource === 'VERIFIED') return true;
    const digits = s.subjectCode.replace(/[^0-9]/g, '');
    return !deduped.some(
      (other) =>
        other !== s &&
        other.creditSource === 'VERIFIED' &&
        other.grade === s.grade &&
        (digits.endsWith(other.subjectCode.replace(/[^0-9]/g, '')) ||
          other.subjectCode.replace(/[^0-9]/g, '').endsWith(digits)),
    );
  });
}
