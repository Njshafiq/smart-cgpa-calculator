# Post-Phase 6 Task History & Project Memory

This document tracks all user prompts, design decisions, architectural modifications, and bug fixes conducted **after** the completion of the initial 6 MVP phases (Plans `01-01` through `06-01`).

---

## Chronological Prompt & Task Tracking

### 1. Task 1: Discovery & Characterization (Generic Extraction Initiative)
- **User Prompt:**
  > "Task: Extend the Existing CGPA Calculator Without Rebuilding It... Evolve the Anna University-focused marksheet extractor into a flexible, document-agnostic academic data extraction system, while keeping everything that already works... Working conditions: new git branch, sample documents in `test-samples/`, anonymize fixtures, do not restart GSD planning."
- **Implemented Actions:**
  - Created and checked out git branch `feature/generic-marksheet-extraction`.
  - Added `.gitignore` protections for `test-samples/`, `uploads/`, `curriculum-sources/`, and raw fixtures.
  - Authored characterization test `AnnaUnivMarksheetCharacterizationTest.java` locking in baseline behavior.
  - Documented existing architecture in `IMPLEMENTATION_STATUS.md`.

---

### 2. Task 2: Targeted Bug Fixes, Configurable OCR & Adapter Pattern
- **User Prompt:**
  > "Approved: proceed with Task 2, with these adjustments. Step 1: Fix B+ truncation bug in SHORT_SUBJECT_PATTERN. Step 2: Remove silent credit defaults (3.0 default). Step 3: Make tessdata configurable. Step 4: Add DocumentExtractor interface and adapter. Step 5: Additive fields sourceFileName/pageNumber with Flyway V4."
- **Implemented Actions:**
  - **Bug Fix**: Modified regex in `SHORT_SUBJECT_PATTERN` so `B+` and `A+` grades are never truncated to `B` or `A`. Added `ShortSubjectPatternRegressionTest.java`.
  - **Zero Silent Assumptions**: Removed hardcoded `BigDecimal.valueOf(3.0)` fallback. Unmatched courses receive `credits: null`, `needsConfirmation: true`, and explicit explanation.
  - **Configurability**: Externalized Tesseract datapath to Spring property `app.tesseract.datapath` with fallback to environment variable `TESSDATA_PREFIX` and local Windows path default.
  - **Adapter Architecture**: Created `DocumentExtractor` interface and wrapped existing logic inside `AnnaUniversityExtractorAdapter`.
  - **Additive DB Schema**: Created Flyway migration `V4__add_source_file_and_page_to_extractions.sql` adding nullable `source_file_name` and `page_number` columns.

---

### 3. Task 3: Normalization, Layout-Agnostic Parser & Code Snapping
- **User Prompt:**
  > "Approved: proceed with Task 3 end to end... Fix A: In CalculatorController, reject only null credits, not 0. Fix B: Frontend: null credit empty & highlighted, Calculate disabled until filled. 3a: Image normalization. 3b: Layout-agnostic row parser. 3c: Code snapping."
- **Implemented Actions:**
  - **Non-Credit Course Support**: Updated `CalculatorController` and `CalculatorWidget.tsx` to support 0-credit mandatory/audit courses (`credits >= 0`). Highlighted empty credits in red with confirmation required before calculating.
  - **Image Preprocessing**: Built `ImageNormalizationUtil.java` using native Java imaging (`BufferedImage`) for auto-rotation (0° and 180° orientation scoring) and contrast/threshold enhancement without external heavy dependencies.
  - **Layout-Agnostic Extraction**: Implemented `LayoutAgnosticRowParser.java` and `GenericLayoutAgnosticExtractor.java` grouping Tesseract word-level TSV/hOCR tokens by Y coordinates, tolerating pipes, tables, and serial numbers.
  - **Curriculum Snapping**: Built `CurriculumCodeSnapper.java` with Levenshtein edit distance matching (threshold 1, or 2 for ≥6 character codes) favoring OCR confusion pairs (`S`/`5`, `O`/`0`, `I`/`1`, `B`/`8`, `G`/`C`).

---

### 4. Task 4 (Part 1): MX3089 Credit Diagnosis & Curriculum Audit
- **User Prompt:**
  > "Task 4 (diagnosis first, then fix)... Bug: I uploaded a PDF containing MX3089 (Industrial Safety). On review page credits pre-filled with wrong value, not null... Reproduce, trace credit origin, show git diff of curriculumData.json, search backend for remaining default credits, list all MX-prefix courses, run tests."
- **Implemented Actions:**
  - Identified that `MX3089` was incorrectly listed with 3 credits in `curriculumData.json` from a previous unverified commit.
  - Audited backend code for any lingering credit fallbacks.
  - Reported all `MX*` mandatory non-credit courses and proposed official syllabus verification.

---

### 5. Task 4 (Part 2): Official Anna University Curriculum Download
- **User Prompt:**
  > "Download the official R2021 curriculum PDFs for your department(s) from Anna University’s site. Put them in d:/ALL_Projects/CGPA/curriculum-sources/... Spot-check about 10 courses against the PDFs, including MX3089."
- **Implemented Actions:**
  - Downloaded official R2021 syllabus documents directly from Anna University Centre for Academic Courses (`cac.annauniv.edu`) into `curriculum-sources/`.
  - Verified against official PDF:
    - **`MX3089` (Industrial Safety)**: Category `MC` (Mandatory Course II), Semester 6, **0 credits**.
    - **`OBT351` (Food, Nutrition and Health)**: Category `OEC` (Open Elective I), **3 credits**.

---

### 6. Task 4 (Part 3): Official Curriculum Verification & Credit Source Architecture
- **User Prompt:**
  > "Proceed with Task 4 using the official Anna University R2021 CSE Revised PDF findings: 1. MX3089 to 0 credits, MC, VERIFIED. 2. Preserve OBT351 with 3 credits. 3. Remove unverified guess entries. 4. Explicit extracted 0-credit never overwritten. 5. Flag extracted vs curriculum discrepancies. 6. Unknown codes get null credits, UNVERIFIED, needsConfirmation. 7. CreditSource enum. 8. Badge & warning in ReviewCorrection.tsx. 9. Handle 0-credit semesters. 10. Add tests."
- **Implemented Actions:**
  - Created `CreditSource` enum: `VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`.
  - Added `creditSource` to `ExtractedSubjectDto`.
  - Prevented curriculum lookup from overwriting explicitly extracted 0-credit values.
  - Added discrepancy detection: if extracted credits differ from verified curriculum credits, extracted value is preserved and marked for student review.
  - Updated `ReviewCorrection.tsx`: added color-coded credit source badges (`VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`) and discrepancy warning banner.
  - Handled 0-credit semesters gracefully without division by zero (`0.00` SGPA with informative note).
  - Authored comprehensive test suite `Task4CurriculumVerificationTest.java`.

---

### 7. Task 5: Resolving HTTP 403 Forbidden on Marksheet Upload
- **User Prompt:**
  > "Failed to extract marksheet / Request URL: http://localhost:5173/api/marksheet/upload / Request method: POST / Status code: 403 Forbidden"
- **Implemented Actions:**
  - **Root Cause**: Unauthenticated or expired browser sessions routed marksheet uploads to the protected endpoint `/api/marksheet/upload` without valid JWT credentials, causing Spring Security to return HTTP 403.
  - **Fix in `authService.ts`**: Added JWT expiration checking (`exp` claim); corrupted or expired tokens are immediately cleared so `getUser()` returns `null`.
  - **Fix in `MarksheetUploader.tsx`**:
    - Unauthenticated uploads dynamically route to public `/api/marksheet/parse-guest`.
    - If an authenticated request returns 401 or 403, it automatically falls back to `/api/marksheet/parse-guest`, ensuring the student is never blocked from extracting their marksheet.
  - **Data Preservation in `ReviewCorrection.tsx` & `AcademicDashboard.tsx`**: Failed authenticated saves/fetches fall back to local `guestStorage` so student marks and calculations are never lost.

---

### 8. Task 6: AI Vision Architecture + Curriculum Intelligence + Evidence-Based Review
- **User Prompt:**
  > "TASK 6 — AI Model Architecture + Curriculum Intelligence + Evidence-Based Review... Implement incrementally: 1. Architecture and DTO design. 2. Vision provider interface and Gemini adapter. 3. AcademicDataResolver. 4. Curriculum evidence retrieval. 5. Evidence persistence. 6. Side-by-side review UI. 7. End-to-end testing... First report the proposed class structure and identify which existing classes can be reused. Then implement the first logical component and stop."
- **Implemented Actions (Step 1 - Architecture & DTO Design)**:
  - Designed the provider-independent AI vision architecture (`VisionExtractionProvider`) and fallback pipeline (PDFBox ➔ Tesseract OCR ➔ Layout-Agnostic Parser ➔ Vision AI ➔ Student Review).
  - Designed `AcademicDataResolver` mapping unverified AI/OCR observations to official curriculum standards, protecting facts (`MX3089 = 0.0 MC`, `OBT351 = 3.0 OEC`).
  - Implemented core DTOs:
    - `BoundingBoxDto`: Normalized bounding box coordinates (`x`, `y`, `width`, `height`).
    - `CurriculumEvidenceDto`: Encapsulates university, regulation, department, semester, verified credits/name, exact source PDF filename, page number, text excerpt, and verification status.
    - `VisionSubjectObservationDto`: Unverified raw observations extracted by AI vision models.
    - `RawVisionObservationDto`: Structured document-level vision output matching the ingestion pipeline.
    - `ExtractedSubjectDto`: Extended with nullable `CurriculumEvidenceDto evidence` via backward-compatible constructors.
  - Verified that all 23 backend tests pass and frontend builds cleanly with zero errors.
- **Implemented Actions (Step 2 - Vision Provider Interface & Gemini Adapter)**:
  - Created `VisionExtractionProvider` interface returning unverified `RawVisionObservationDto`.
  - Implemented `VisionCircuitBreaker` with 3-failure threshold, 60s standard cooldown, and immediate 5-minute cooldown on HTTP 429 quota exhaustion.
  - Implemented `GeminiVisionProvider` calling the Gemini REST API with structured JSON output, markdown fence stripping, configurable model and timeouts, and decoupled HTTP transport.
  - Externalized configuration properties: `app.vision.gemini.api-key` (`GEMINI_API_KEY`), `app.vision.gemini.model` (`GEMINI_MODEL`), and `app.vision.gemini.timeout-seconds` (`GEMINI_TIMEOUT`).
  - Authored comprehensive test suite `GeminiVisionProviderTest` covering 18 test cases (success, quota exhaustion, auth failure, server error, timeouts, circuit breaker states, unverified observation assertions).
  - Verified all 41 backend tests pass and frontend builds with 0 errors.
- **Implemented Actions (Task 1 - Academic Data Resolver)**:
  - Implemented `AcademicDataResolver` interface and `AcademicDataResolverImpl` service.
  - Guaranteed exact code matching priority against official curriculum catalog.
  - Enforced all 13 mandatory resolution rules:
    - Protected facts: `R2021 CSE MX3089 = 0.0 MC` (`VERIFIED`), `OBT351 = 3.0 OEC` (`VERIFIED`).
    - Preserved extracted values, including explicit zero credits.
    - Missing credits remain null; distinguished from legitimate 0-credit subjects.
    - Conflicting extracted and curriculum credits flagged for student review, preserving extracted value with `CreditSource.EXTRACTED`.
    - Unknown codes remain `CreditSource.UNVERIFIED`.
    - Ambiguous fuzzy matches never silently replace codes.
    - Vision observations (Gemini) strictly unverified until independently matched against curriculum.
    - Isolated from GPA calculation engine.
  - Added 13 automated tests in `AcademicDataResolverTest`.
  - Verified all 54 backend tests pass and frontend builds with 0 errors.

---

### 9. Task 2: Curriculum Evidence Extraction Engine
- **User Prompt:**
  > "Implement an actual curriculum evidence extraction engine using Apache PDFBox 3.0.3. Retrieve evidence from official Anna University curriculum PDFs... Requirements: CurriculumEvidenceRepository, PdfBoxCurriculumEvidenceRepository, search correct PDF, identify matching row, extract text and coordinates, normalize bounding boxes 0-1, render PDF page on demand, close resources, path traversal prevention, API endpoints, comprehensive tests."
- **Implemented Actions:**
  - Created `CurriculumEvidenceRepository` interface and `PdfBoxCurriculumEvidenceRepository` implementation.
  - PDFBox 3.0.3 scans official curriculum PDFs (`R2021_CSE_Revised.pdf`, `R2021_IT.pdf`, `R2021_CSE_Original.pdf`) indexing 249+ curriculum table rows.
  - Extracts 1-based page numbers, line text excerpts, categories (`MC`, `OEC`, `PEC`, `PCC`), verified credits, and normalized bounding boxes (`x`, `y`, `width`, `height` in 0.0–1.0 top-down coordinate space).
  - Implemented on-demand PDF page rendering to PNG image bytes using `org.apache.pdfbox.rendering.PDFRenderer` with proper resource closing.
  - Secured against path traversal: prohibits `..`, `/`, `\` outside `curriculum-sources/`.
  - Created `CurriculumEvidenceController` with endpoints `GET /api/curriculum/evidence` and `GET /api/curriculum/page-image` (permitted for public access in `SecurityConfig`).
  - Authored test suites `PdfBoxCurriculumEvidenceRepositoryTest` and `CurriculumEvidenceControllerTest` (12 tests passing).

---

### 10. Task 3: Side-by-Side Marksheet & Curriculum Review UI
- **User Prompt:**
  > "Build a reliable student review interface that displays: 1. The original uploaded marksheet. 2. Extracted subject information. 3. Matching official Anna University curriculum evidence. Responsive side-by-side review experience..."
- **Implemented Actions:**
  - Redesigned `ReviewCorrection.tsx` into a responsive 2-column inspection studio (`lg:grid-cols-12`).
  - **Left Panel (7 cols)**:
    - Interactive subjects table with Rule D-21 badges (`[Code — Name]`), credit source tags (`VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`), grade editing, and row selection.
    - Tabbed original document viewer supporting PDF iframe or zoomable image preview with zoom in/out controls.
  - **Right Panel (5 cols)**:
    - Official curriculum evidence card for selected subject.
    - Displays official source PDF, page number, category, and text excerpt.
    - Rendered official curriculum page image with animated, normalized bounding box overlay highlight.
    - Discrepancy resolution card: allows student to adopt official credits or keep extracted credits.
    - Collapsible panel toggle.
  - **Validation & Non-Credit Support**:
    - Supports legitimate 0-credit mandatory/audit courses (`MX3089 = 0.0 MC`).
    - Disables confirm button and highlights row in red only when credits are missing (`null`).
  - Updated `MarksheetUploader.tsx` to pass `fileUrl` and `fileType` via blob object URLs.
  - Frontend compiled cleanly with zero TypeScript errors (`tsc -b && vite build`).

---

### 11. Task 4: Complete Marksheet Extraction Workflow Integration
- **User Prompt:**
  > "Connect all existing extraction, verification, evidence and student review components into one complete working workflow for both guest and registered students... Conventional first: PDFBox -> Tesseract -> Generic parser -> ConfidenceEvaluator -> Optional Gemini fallback -> AcademicDataResolver + CurriculumEvidence -> ReviewCorrection -> Confirmation -> Deterministic GPA calculation & persistence."
- **Implemented Actions:**
  - Integrated `AcademicDataResolver` and `VisionExtractionProvider` into `MarksheetExtractionServiceImpl`.
  - Configured fallback priority: conventional extraction first (PDFBox, Tesseract with normalization, generic parser).
  - If 0 rows are yielded and `visionProvider.isAvailable()`, invokes Gemini Vision fallback respecting the circuit breaker and resolves unverified observations through `AcademicDataResolver`.
  - All observations pass through `AcademicDataResolver`, which queries official curriculum records, attaches official PDF evidence from `CurriculumEvidenceRepository`, and flags discrepancies while preserving original extracted values.
  - GPA calculation remains 100% deterministic using Java `BigDecimal` / TypeScript equivalents with half-up rounding.
  - Authored comprehensive integration test suite `WorkflowIntegrationTest` covering all 20 required scenarios (digital PDF, scanned, generic parser, Gemini fallback, Gemini unavailable, zero credits, missing credits, discrepancy flagging, evidence retrieval, deterministic calculation, guest ephemeral isolation).
  - All 73 backend tests pass (`BUILD SUCCESS`). Frontend builds with 0 errors.

---

---

## Key Invariants & Rules Preserved Across All Tasks

1. **Deterministic Calculation**: All GPA calculations use Java `BigDecimal` / TypeScript equivalents with `HALF_UP` rounding to 2 decimal places.
2. **Rule D-21**: Every subject code display must include the full official subject name (`[code] — [name]`).
3. **Zero Silent Guessing**: If credits or grades cannot be determined with certainty, they are never silently defaulted; they require student confirmation.
4. **Tenant Isolation & Guest Mode**: Authenticated data is isolated by user UUID; guest students can calculate and parse marksheets locally in `localStorage` without forced login or phone number requirement.
5. **No PII in Git**: Sample documents, raw OCR outputs, and unanonymized student data are strictly excluded via `.gitignore`.

