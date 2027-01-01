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
 * Honest coverage note: on this branch's base the bundled data is the
 * pre-PR-#12 set (R2021 CSE 48 + IT 3, R2017 CSE 4 = 55 subjects).
 * After PR #12 (all-department curriculum, 1,509 rows) merges, re-run
 * the sync script; the file grows to roughly 300 KB minified, still
 * lazy + CDN-cached, and can be split per department then if needed.
 * A subject not found here keeps credits=null and the review screen
 * falls back to the backend evidence endpoint — never a guessed credit.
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
    // Known department but code not in it: do not borrow another
    // department's subject.
    const deptKnown = entries.some(
      (e) => e.department.toUpperCase() === department.toUpperCase() && e.regulation === reg,
    );
    if (deptKnown) return null;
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

/** Fill official name/credits from the static curriculum, client-side. */
export function enrichSubjectsWithClientCurriculum(
  subjects: BrowserOcrSubject[],
  entries: ClientCurriculumEntry[],
  regulation: string | null,
  department: string | null,
): EnrichedBrowserSubject[] {
  return subjects.map((s) => {
    const hit = lookupClientCurriculum(entries, regulation, department, s.subjectCode);
    if (!hit) return { ...s, credits: null, creditSource: 'UNVERIFIED' as const };
    return {
      ...s,
      subjectName: s.subjectName && s.subjectName.length >= 4 ? s.subjectName : hit.subjectName,
      credits: hit.credits,
      creditSource: 'VERIFIED' as const,
    };
  });
}
