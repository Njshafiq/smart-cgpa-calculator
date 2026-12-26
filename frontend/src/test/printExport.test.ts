// Regression tests for the 2026-12-26 reported bugs:
//  1. Generated report PDF missing details (print captured the glass app /
//     one screenful of the modal; tall semesters clipped).
//  2. Mobile review page clipped with Confirm partly off-screen.
//  3. Re-selecting the same file after a consent block silently did nothing.
// Source-level assertions (same style as other frontend tests) guard the
// exact mechanisms; behaviour is verified by generating a real PDF.
import { readFileSync } from 'fs';
import { fileURLToPath } from 'url';
import { dirname, join } from 'path';

const here = dirname(fileURLToPath(import.meta.url));
const read = (rel: string) => readFileSync(join(here, rel), 'utf8');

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

const modal = read('../components/dashboard/AcademicReportModal.tsx');
const css = read('../index.css');
const uploader = read('../components/marksheet/MarksheetUploader.tsx');
const review = read('../components/marksheet/ReviewCorrection.tsx');

// --- PDF: portal + body marker + display:none isolation (not visibility) ---
check('report modal is portalled to document.body', modal.includes('createPortal(') && modal.includes('document.body'));
check('report modal marks body while open', modal.includes("classList.add('academic-report-open')"));
check('print hides everything except the report', css.includes('body.academic-report-open > *:not(#academic-report-print-root)'));
check('print isolation uses display:none', /body\.academic-report-open[^{]*\{[^}]*display: none/.test(css));
check('print does not use visibility isolation', !css.includes('visibility: hidden'));
check('print root is static flowing layout', /#academic-report-print-root \{[^}]*position: static/.test(css));
check('print card has no height cap', /\.academic-report-card \{[^}]*max-height: none/.test(css));

// --- PDF: tables split across pages, headers repeat, names un-truncated ---
check('semester tables are not break-inside:avoid', !modal.includes('overflow-hidden page-break-inside-avoid'));
check('print tables may break across pages', css.includes('.academic-report-table') && css.includes('table-layout: fixed'));
check('print thead repeats on each page', css.includes('display: table-header-group'));
check('print un-truncates subject names', /#academic-report-print-root \.truncate \{[^}]*white-space: normal/.test(css));
check('print forces light text', css.includes('color: #0f172a !important'));
check('empty semester still prints a row', modal.includes('No subjects recorded for this semester.'));

// --- Re-upload: same file can be selected again after a consent block ---
check('file input value is reset on change', uploader.includes("e.target.value = '';"));

// --- Mobile review: no page-wide overflow, Confirm reachable ---
check('review grid is single-column with min-w-0 on mobile', review.includes('grid grid-cols-1 gap-5 min-w-0'));
check('subjects table scrolls inside its wrapper', review.includes('overflow-x-auto max-w-full') && review.includes('min-w-[560px]'));
check('review footer stacks on mobile', review.includes('flex-col sm:flex-row'));
check('confirm button is full-width on mobile', review.includes('flex-1 sm:flex-none items-center justify-center'));
check('metadata grid is single-column on phones', review.includes('grid grid-cols-1 sm:grid-cols-2 md:grid-cols-4'));

console.log(`printExport tests: ${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
