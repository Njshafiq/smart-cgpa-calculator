# Phase 1 Research: Foundation — Auth, Calculation & Marksheet Import

**Gathered:** 2026-10-30
**Phase:** 01 — Foundation — Auth, Calculation & Marksheet Import
**Research type:** Inline (gsd-phase-researcher agent not installed — orchestrator conducted research)

## Objective

Identify what needs to be known to PLAN Phase 1 well: OCR/PDF extraction approach, verified Anna University curriculum data sources, authentication architecture, and calculation validation strategy.

---

## 1. Marksheet Extraction — OCR / PDF Text Extraction

### Requirement
Accept digital PDFs, scanned PDFs, photographs, images, and screenshots. Extract subject codes, subject names, grades, student name, register number, department, semester.

### Options Evaluated

| Library | Type | Best For | Notes |
|---------|------|----------|-------|
| Apache PDFBox | Java | Digital PDF text extraction | Mature, Java-native, good for Spring Boot backend |
| Apache Tika | Java | Multi-format document parsing | Extracts text + metadata from PDF, images via OCR integration |
| Tesseract OCR | Native (via wrapper) | Scanned PDFs, images, screenshots | Industry standard OCR; needs language data; Java wrapper available (Tess4J) |
| pdfbox + Tesseract | Combined | Digital PDFs + scanned images | Recommended: PDFBox for digital PDFs, Tesseract for scanned/image-based |

### Recommendation
**Backend (Java):** Apache PDFBox for digital PDF text extraction + Tess4J (Tesseract Java wrapper) for scanned PDFs and images. Keep extraction logic in Spring Boot service so both guest metadata and registered file storage use the same pipeline.

**Frontend (React):** Optional client-side preview using pdf.js for digital PDF viewing; OCR should remain server-side for accuracy.

### Decision Needed
Confirm library choices before planner creates tasks. Planner should not invent extraction libraries.

---

## 2. Verified Anna University Curriculum Data

### Requirement
Retrieve subject credits matched by university, department/programme, regulation, admission year, subject code. Never guess credits.

### Current Status
No verified curriculum dataset exists in the project. This is a **blocking research gap** — no plan can be created for credit lookup (CRED-01 to CRED-03) or curriculum identification (D-34 to D-36) without knowing where curriculum data comes from.

### Potential Sources (UNVERIFIED — must be confirmed)
- Anna University official regulation curriculum documents (PDFs on au.edu.in or affiliated college portals)
- Department-specific syllabus PDFs
- Autonomous college curriculum documents

### Blocking Issue
CONTEXT.md decision D-41: "Never claim all Anna University departments/regulations/autonomous colleges are supported until coverage validated." No coverage has been validated yet.

### Recommendation
Researcher/planner must identify at least one verified curriculum data source (e.g., CSE 2021 regulation) before credit lookup tasks can be planned. If no verified source is available, mark CRED-01/CRED-02 as blocked pending curriculum data, and plan manual credit entry (CRED-02) as the fallback for Phase 1.

---

## 3. Authentication Architecture

### Requirement
Guest: localStorage, no account, no mobile number. Registered: Google OAuth 2.0/OIDC + email/password, password recovery via email, data isolation.

### Options

| Approach | Guest Support | Registered Support | Complexity |
|----------|--------------|-------------------|------------|
| Spring Security + Google OAuth + email/password | localStorage (frontend only) | Spring Security sessions/JWT + PostgreSQL | High (matches proposed stack) |
| Spring Security + Spring Session | localStorage | Server-side sessions | Medium |
| Stateless JWT + refresh tokens | localStorage | JWT access + refresh tokens | Medium |

### Recommendation
Spring Security with Google OAuth 2.0/OIDC + email/password (as proposed in PROJECT.md constraints). Guest mode is frontend-only localStorage with no backend involvement. Registered users use Spring Security sessions or stateless JWT.

### Decision Needed
Session strategy (server-side sessions vs stateless JWT) — affects how frontend previews and backend validation interact (D-09).

---

## 4. Calculation — Frontend + Backend

### Requirement
Guest: frontend calculation only. Registered: frontend instant preview + backend recalculation/validation before saving. Same formulas on both sides. Automated tests comparing both.

### Architecture Decision (from CONTEXT.md D-08 to D-15)
- Frontend (React/TS): SGPA/CGPA calculation for immediate previews
- Backend (Spring Boot): Recalculation and validation as source of truth for saved results
- Shared: Same verified Anna University formulas, grade-point mappings, credit rules, rounding rules
- Testing: Automated comparison tests with identical inputs

### Decision Needed
Where does calculation logic live to avoid duplication? Options:
1. Duplicate logic in TS (frontend) and Java (backend) with tests ensuring parity
2. Backend-only calculation with frontend calling API for previews (slower for guests)
3. Shared logic via a calculation spec document both implementations follow

Recommendation: Option 1 with a calculation specification doc that both implementations must match, verified by automated comparison tests.

---

## 5. Database Schema — Academic Records

### Requirement
Save semester-wise subjects, grades, credits, SGPA, CGPA. Preserve attempt history. Backlog/retake tracking. Data isolation by user.

### Key Entities
- `users` (id, email, password_hash, google_oauth_id, created_at, ...)
- `semesters` (id, user_id, semester_number, sgpa, cgpa, created_at)
- `subjects` (id, semester_id, subject_code, subject_name, credits, grade, grade_points, attempt_number, is_backlog, is_cleared)
- `marksheet_uploads` (id, user_id, file_path, upload_date, status)

### Decision Needed
ORM choice (Hibernate/JPA with Spring Boot is default for the proposed stack). Migration strategy (Flyway or manual SQL).

---

## 6. Subject Name Visibility (Mandatory Global)

### Requirement
Whenever a subject code is displayed, the full subject name must also be visible. Format: `CS3491 — Artificial Intelligence and Machine Learning`.

### Impact
- All frontend components displaying subject codes must also display subject names
- Backend API responses must include subject_name alongside subject_code
- Database subjects table must store subject_name (not just code)

---

## Open Questions for Planner

1. **Curriculum data source:** Where does verified Anna University curriculum data come from? If none available, which requirements are blocked?
2. **OCR library:** Confirm PDFBox + Tess4J, or alternative?
3. **Auth session strategy:** Server-side sessions or stateless JWT?
4. **Calculation logic:** Duplicated (TS+Java) with parity tests, or another approach?
