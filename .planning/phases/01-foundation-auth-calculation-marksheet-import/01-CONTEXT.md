# Phase 1: Foundation — Auth, Calculation & Marksheet Import - Context

**Gathered:** 2026-10-30
**Status:** Ready for planning

<domain>
## Phase Boundary

Phase 1 delivers an end-to-end MVP: a guest or registered user can import a marksheet (PDF/image/screenshot), have subject data extracted with verified curriculum credit lookup, review and correct extracted data before saving, calculate SGPA and CGPA using verified Anna University rules, and save academic records securely. Guest users use browser localStorage (no account, no mobile number); registered users sign up/log in via Google OAuth or email/password and store records in PostgreSQL with server-side file storage.

The phase covers: Authentication (AUTH-01/02/03/05), Calculation (CALC-01/02), Academic Records (REC-01/02/03/05/06/07), Marksheet Import (IMP-01/02/03/04), and Academic Assistant deterministic calculation (ASST-03).

Scope guard: New capabilities (curriculum PDF upload, target CGPA planner, backlog clearing, record retrieval, academic assistant explanations) belong in Phases 2–4 and must not be added here.
</domain>

<decisions>
## Implementation Decisions

### Guest vs Registered Data Handling
- **D-01:** Guest data persists in browser localStorage with per-semester keys.
- **D-02:** Guest data migrates automatically to the server on successful signup/login (no prompt).
- **D-03:** If migration fails, the agent decides (recommended: continue as guest, retry on next login — do not block signup).
- **D-04:** Guest users must not be required to log in to calculate SGPA/CGPA.

### Marksheet File Storage
- **D-05:** Guests store metadata + extracted data in localStorage only; the actual file is kept by the user (base64 in localStorage is impractical due to ~5MB quota).
- **D-06:** Registered users' marksheet files use server-side file storage (not PostgreSQL BLOBs).
- **D-07:** Server files are organized in one folder per user ID.

### Calculation Location
- **D-08:** Guest users: SGPA/CGPA calculated on the React frontend for immediate results; saved in localStorage.
- **D-09:** Registered users: calculations performed on the frontend for instant previews, then recalculated and validated on the Spring Boot backend before saving as official results.
- **D-10:** Frontend and backend calculations follow the same verified university formulas, grade-point mappings, credit rules, and rounding rules.
- **D-11:** Automated tests compare frontend and backend implementations using identical inputs.
- **D-12:** The backend is authoritative for registered users' saved results.
- **D-13:** When guest data transfers to a registered account, validate and recalculate it on the backend before saving.
- **D-14:** Preserve previous results and calculation-rule versions where necessary to explain revised results.
- **D-15:** Actual university calculations use deterministic application code, not AI-generated guesses.

### Marksheet Review and Correction UI
- **D-16:** After extraction and automatic subject matching, display a dedicated review page before final calculation and saving.
- **D-17:** Users can edit individual subject fields without re-entering the entire semester.
- **D-18:** Uncertain, missing, or unmatched fields are highlighted individually with clear explanation of what needs attention.
- **D-19:** Users review all extracted/matched subject records, correct individual fields, and confirm the semester as a whole before final calculation and saving.
- **D-20:** Review page displays (whenever applicable): subject code, full subject name, credits, extracted grade/result, editable correction fields, confidence/verification status.

### Mandatory Global Requirement: Subject Name Visibility
- **D-21:** Whenever a subject code is displayed anywhere in the application, its corresponding full subject name must also be visible (format: `CS3491 — Artificial Intelligence and Machine Learning`).
- **D-22:** Applies to: subject search/selection, semester entry/calculation forms, marksheet upload/review, SGPA/CGPA result screens, semester history, academic dashboards, backlog/retake records, target CGPA planning, subject lists.
- **D-23:** Use verified subject name when available; if not matched reliably, show extracted name when available and flag for correction/confirmation; never invent a subject name.

### Automatic Marksheet Extraction
- **D-24:** Normal workflow requires upload rather than manual entry of every academic detail.
- **D-25:** Accept digital PDFs, scanned PDFs, photographs, images, and screenshots.
- **D-26:** Text extraction for digital PDFs; OCR for scanned documents and images.
- **D-27:** Extract all available info: student name, register number, college/university name, department/programme, semester/examination details, subject codes, subject names (if printed), grades/results. Do not assume all fields are present.

### Subject Name Resolution
- **D-28:** If subject name present on marksheet, extract it. If absent, look it up using subject code + verified curriculum.
- **D-29:** Non-autonomous Anna University results use applicable official Anna University curriculum. Autonomous college results use applicable official autonomous-college curriculum where available.
- **D-30:** Check extracted name against verified curriculum when possible; flag discrepancies rather than silently replacing either value.

### Automatic Credit Retrieval
- **D-31:** Credits may not appear on marksheet; retrieve from verified curriculum.
- **D-32:** Match using university/autonomous college, department/programme, regulation, admission year, semester, subject code.
- **D-33:** Do not guess credits or require manual entry when a reliable match exists.

### Automatic Curriculum Identification
- **D-34:** Identify applicable curriculum automatically using extracted info + verified records; do not force students to select university/department/regulation/semester when reliably identifiable.
- **D-35:** Prefer preloaded verified curriculum dataset where available. Support official curriculum documents as additional source when required.
- **D-36:** If several plausible matches remain, ask only minimum clarification. If no reliable match, identify unresolved fields and allow correction/confirmation.

### Accuracy and Verification
- **D-37:** Official university/autonomous-college documents and verified datasets are source of truth.
- **D-38:** Preserve curriculum versions, applicable regulations, and source references.
- **D-39:** Validate extracted subject codes, names, credits, semester associations against source documents.
- **D-40:** Distinguish verified records from uncertain/incomplete data.
- **D-41:** Never claim all Anna University departments/regulations/autonomous colleges are supported until coverage validated.

### Backlog and Retake Consistency
- **D-42:** Preserve subject-attempt history.
- **D-43:** When a backlog is cleared, automatically recalculate every affected result when required by applicable verified university regulations.
- **D-44:** Do not assume every backlog clearance changes previous SGPA/CGPA; apply actual regulation rules.
- **D-45:** Preserve historical results; record revised results when recalculation required; explain why result changed.
- **D-46:** Do not allow AI to invent recalculation rules.

### the agent's Discretion
- Guest migration failure handling (D-03): recommended continue-as-guest-and-retry, but implementation approach is agent's choice.
- Specific OCR/library selection for PDF/image extraction (not yet decided — research needed).
- Specific verified curriculum dataset source (not yet decided — research needed; do not invent data).
</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project Planning
- `.planning/PROJECT.md` — project context, core value, constraints, key decisions
- `.planning/REQUIREMENTS.md` — v1 requirements with REQ-IDs (AUTH, CALC, REC, IMP, CRED, CURR, ASST categories)
- `.planning/STATE.md` — phase and requirement tracking status
- `.planning/ROADMAP.md` — Phase 1 goal, success criteria, and phase structure
- `.planning/config.json` — workflow preferences (YOLO mode, coarse granularity, parallel execution)

**No external specs/ADRs exist yet.** Requirements fully captured in decisions above. Curriculum data sources and OCR library selection are open research items — downstream researcher must identify official Anna University curriculum data sources and suitable PDF/OCR extraction libraries without inventing or claiming verification of any data.
</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- None — greenfield project, no existing codebase.

### Established Patterns
- None — greenfield project.

### Integration Points
- None — greenfield project. Phase 1 establishes the initial codebase structure (React/TS frontend, Java/Spring Boot backend, PostgreSQL database).
</code_context>

<specifics>
## Specific Ideas

- Subject name format: `CS3491 — Artificial Intelligence and Machine Learning` (code — full name, em dash separator)
- Guest data migration structure: per-semester keys in localStorage, automatic upload on signup
- Backend recalculation validates frontend previews for registered users before saving
- Dedicated review page (not inline editing) after OCR extraction
- Minimum clarification only when multiple curriculum matches plausible
</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within Phase 1 scope. Curriculum PDF upload (CURR-02/03/04), target CGPA planner (CALC-03), backlog clearing recalculation (REC-05), record retrieval (AUTH-04), and academic assistant explanations (ASST-01/02) are scheduled for Phases 2–4 per ROADMAP.md.
</deferred>

---

*Phase: 01-foundation-auth-calculation-marksheet-import*
*Context gathered: 2026-10-30*
