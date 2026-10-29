# Phase 1: Foundation — Auth, Calculation & Marksheet Import - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-10-30
**Phase:** 01-foundation-auth-calculation-marksheet-import
**Areas discussed:** Guest vs registered data handling, Marksheet file storage for guests, Calculation location, Marksheet review and correction UI (with global mandatory requirements)

---

## Guest vs registered data handling

| Option | Description | Selected |
|--------|-------------|----------|
| localStorage only | Everything in browser localStorage, no server needed for guests | |
| localStorage + migrate on signup | Guest data in localStorage, migrates to server when user registers | ✓ |
| Let the agent decide | Agent picks based on simplicity | |

**User's choice:** localStorage + migrate on signup

**Follow-up Q2:** What triggers migration from guest to registered?
- Automatic on signup ✓
- Prompt before migrating
- Let the agent decide

**User's choice:** Automatic on signup

**Follow-up Q3:** How is guest data structured for migration?
- Single JSON blob
- Per-semester keys ✓
- Let the agent decide

**User's choice:** Per-semester keys

**Follow-up Q4:** What happens if migration to server fails?
- Continue as guest, retry later
- Block until migration succeeds
- Let the agent decide ✓

**User's choice:** Let the agent decide (recommended: continue as guest, retry on next login; do not block signup)

**Notes:** None.

---

## Marksheet file storage for guests

| Option | Description | Selected |
|--------|-------------|----------|
| Base64 in localStorage | Base64-encode file and store in localStorage (~5MB quota limit) | |
| Metadata + extracted data only | Store metadata + extracted data in localStorage; user keeps actual file | ✓ (agent-decided) |
| Let the agent decide | Agent picks based on simplicity | ✓ |

**User's choice:** Let the agent decide → Agent selected: Metadata + extracted data only for guests

**Follow-up Q2:** Where do uploaded marksheet files go for registered users?
- Server file storage ✓
- Database BLOBs
- Let the agent decide

**User's choice:** Server file storage (after BLOB concept was explained)

**Follow-up Q3:** How are marksheet files organized on the server?
- By user ID ✓
- By user + semester
- Flat structure
- Let the agent decide

**User's choice:** By user ID (reconfirmed after rollback)

**Notes:** Q1 was agent-decided because base64 in localStorage is impractical due to ~5MB browser quota. Q2 was clarified: BLOB = Binary Large Object (storing file bytes directly in a PostgreSQL column). User chose server file storage over BLOBs.

---

## Calculation location

This area was answered via confirmed requirements message rather than interactive questions.

| Decision | Description |
|----------|-------------|
| D-08 | Guest users: SGPA/CGPA calculated on React frontend; saved in localStorage |
| D-09 | Registered users: frontend for instant previews, Spring Boot backend recalculates/validates before saving as official results |
| D-10 | Frontend and backend use same verified formulas, grade-point mappings, credit rules, rounding rules |
| D-11 | Automated tests compare frontend and backend with identical inputs |
| D-12 | Backend is authoritative for registered users' saved results |
| D-13 | Guest→registered transfer: validate and recalculate on backend before saving |
| D-14 | Preserve previous results and calculation-rule versions to explain revised results |
| D-15 | Deterministic application code for university calculations, not AI guesses |

**User's choice:** Confirmed via requirements message.

**Notes:** This covers guest frontend-only, registered frontend+backend, shared logic consistency, backend source of truth, and migration validation.

---

## Marksheet review and correction UI

This area was answered via confirmed requirements message rather than interactive questions.

| Decision | Description |
|----------|-------------|
| D-16 | Dedicated review page after extraction and automatic subject matching, before final calculation and saving |
| D-17 | Edit individual subject fields without re-entering entire semester |
| D-18 | Highlight uncertain/missing/unmatched fields individually with clear explanation |
| D-19 | Review all records, correct individual fields, confirm semester as a whole |
| D-20 | Review displays: subject code, full subject name, credits, extracted grade, editable corrections, confidence/verification status |

**User's choice:** Confirmed via requirements message.

**Notes:** Plus global mandatory requirements: Subject Name Visibility (D-21 to D-23), Automatic Marksheet Extraction (D-24 to D-27), Subject Name Resolution (D-28 to D-30), Automatic Credit Retrieval (D-31 to D-33), Automatic Curriculum Identification (D-34 to D-36), Accuracy and Verification (D-37 to D-41), Backlog and Retake Consistency (D-42 to D-46).

---

## the agent's Discretion

- Guest migration failure handling (D-03): recommended continue-as-guest-and-retry, implementation approach is agent's choice.
- Specific OCR/library selection for PDF/image extraction — research needed.
- Specific verified curriculum dataset source — research needed; do not invent data.

---

## Deferred Ideas

None — discussion stayed within Phase 1 scope.
