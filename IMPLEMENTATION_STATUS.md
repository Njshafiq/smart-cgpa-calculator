# Implementation Status

## Current Status: Tasks 2, 3, and 4 Complete (Curriculum Evidence, Side-by-Side Review UI, Complete Workflow)

### Completed Features & Enhancements
- **Branch**: `feature/generic-marksheet-extraction`
- **Curriculum Evidence Extraction Engine (Task 2)**:
  - Created `CurriculumEvidenceRepository` interface and `PdfBoxCurriculumEvidenceRepository` implementation.
  - Apache PDFBox 3.0.3 extracts curriculum table rows, exact 1-based page numbers, and text excerpts from official Anna University syllabus PDFs (`R2021_CSE_Revised.pdf`, `R2021_IT.pdf`, `R2021_CSE_Original.pdf`).
  - Computes top-down normalized bounding boxes (`x`, `y`, `width`, `height` in 0.0–1.0 coordinate space) for visual row highlighting.
  - On-demand PDF page rendering via `PDFRenderer` (`/api/curriculum/page-image`) to PNG bytes with proper resource closing and caching headers (`max-age=86400`).
  - Security: Directory traversal defense prohibiting path separators (`..`, `/`, `\`) outside `curriculum-sources/`.
  - Added REST endpoint: `GET /api/curriculum/evidence` and `GET /api/curriculum/page-image` (permitted for public access in `SecurityConfig`).
  - Added unit and controller tests: `PdfBoxCurriculumEvidenceRepositoryTest` and `CurriculumEvidenceControllerTest` (12/12 tests passing).
- **Side-by-Side Marksheet & Curriculum Review UI (Task 3)**:
  - Completely redesigned `ReviewCorrection.tsx` into a responsive side-by-side inspection studio.
  - **Left Panel**:
    - Extracted subjects table with Rule D-21 (`[Code — Name]`), credit source badges (`VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`), grade, and status.
    - Tab to view original uploaded document (PDF via iframe or image via zoomable canvas) with zoom in/out controls.
  - **Right Panel (Curriculum Evidence)**:
    - Interactive row selection: clicking any subject row updates the evidence panel immediately.
    - Displays official source PDF filename, page number, course category (`MC`, `OEC`, `PEC`, `PCC`), and text excerpt.
    - Live PDF page excerpt rendering with animated SVG/HTML bounding box highlight positioned precisely over the matching row.
    - Credit discrepancy resolution banner: allows student to adopt official credits or keep extracted values.
    - Collapsible evidence panel toggle.
  - **Confirmation & Non-Credit Support**:
    - Validates that non-credit courses (e.g. `MX3089 = 0.0`) are valid and permitted.
    - Blocks submission only when credits are missing (`null`) with helpful visual alerts.
- **Complete Marksheet Extraction Workflow Integration (Task 4)**:
  - Full end-to-end extraction pipeline:
    1. Digital PDF text extraction via PDFBox.
    2. Scanned PDF and image extraction via Tesseract OCR + `ImageNormalizationUtil`.
    3. Layout-agnostic parser fallback (`GenericLayoutAgnosticExtractor`).
    4. Optional Gemini Vision fallback (`VisionExtractionProvider` + `VisionCircuitBreaker`) when conventional extraction yields 0 rows.
    5. Complete resolution via `AcademicDataResolverImpl`: matches against official curriculum catalog, protects facts (`MX3089 = 0.0 MC`, `OBT351 = 3.0 OEC`), flags discrepancies, and attaches verified `CurriculumEvidenceDto`.
    6. Side-by-side student review and discrepancy resolution.
    7. Explicit confirmation and validation.
    8. Deterministic Java `BigDecimal` GPA calculation engine with half-up rounding (2 decimal places).
    9. Persistence: Authenticated users save to PostgreSQL with duplicate overwrite protection; guests persist to browser `localStorage`.
  - Comprehensive end-to-end integration test suite: `WorkflowIntegrationTest` (covering all 20 workflow requirements).
  - Test suite status: **73/73 backend tests passing**; frontend build **0 errors** (`tsc -b && vite build`).
- **Academic Data Resolver (Task 1)**:
  - Created `AcademicDataResolver` interface and `AcademicDataResolverImpl` service.
  - Multi-regulation resolution (`ResolutionContext`: university, regulation, department, semester).
  - Strict exact subject-code priority matching against official curriculum standards.
  - Mandatory Facts Protected: `MX3089 = 0.0 MC` (`VERIFIED`), `OBT351 = 3.0 OEC` (`VERIFIED`).
  - Explicit extracted zero credits preserved without false penalties.
  - Distinguishes missing credits (`null`) from legitimate zero-credit mandatory/audit courses (`0.0`).
  - Discrepancy detection: preserves extracted credit values when contradicting curriculum, setting `CreditSource.EXTRACTED` and flagging with detailed explanation.
  - Unknown subject codes remain `CreditSource.UNVERIFIED` and missing credits remain `null`.
  - Ambiguous codes (multiple fuzzy candidates) are never silently replaced; original code is preserved and flagged.
  - Single OCR typos suggest candidates with `CreditSource.UNVERIFIED` and student confirmation required.
  - Gemini Vision observations (`VisionSubjectObservationDto`) are independently resolved; unverified AI outputs never directly assign `VERIFIED` status without curriculum validation.
  - GPA calculation engine remains strictly untouched and decoupled.
  - Added 13 comprehensive unit tests in `AcademicDataResolverTest` (54/54 backend tests passing).
- **Task 6 Step 2 (Vision Provider Interface & Gemini Adapter)**:
  - Created provider-independent `VisionExtractionProvider` interface returning `RawVisionObservationDto`.
  - Implemented `VisionCircuitBreaker` tracking consecutive failures, cooldown windows, and immediate trip on HTTP 429 quota exhaustion.
  - Implemented `GeminiVisionProvider` calling the Gemini `generateContent` REST API with structured JSON output prompt, configurable model (`gemini-2.0-flash`), configurable timeout (default 30s), and decoupled HTTP transport.
  - Added comprehensive unit test suite `GeminiVisionProviderTest` with 18 automated test cases covering:
    - Successful extraction with multiple subjects and grades
    - Markdown code fence stripping (```json ... ```)
    - Null and missing field tolerance
    - Malformed JSON responses and missing candidate handling
    - HTTP 429 quota exhaustion immediate circuit opening
    - Fast-fail when circuit breaker is OPEN
    - HTTP 401/403 authentication failures
    - HTTP 500/503 server errors
    - Request timeout recording
    - Unavailable state when API key is missing
    - Circuit breaker reset on success and transition to HALF_OPEN after cooldown
    - Guarantee that vision output never sets verified credits
  - Preserved backward compatibility: all 41 backend tests pass (`BUILD SUCCESS`).
- **Task 6 Step 1 (Architecture & DTO Design)**:
  - Formulated provider-agnostic vision extraction architecture (`VisionExtractionProvider`) supporting GeminiVision and open-weight models with timeouts, quota handling, and OCR fallback.
  - Formulated `AcademicDataResolver` for deterministic curriculum resolution protecting `MX3089 = 0.0` and `OBT351 = 3.0`.
  - Implemented core DTO contracts:
    - `CurriculumEvidenceDto`: Official PDF source document, exact page, text excerpt, and verification status.
    - `BoundingBoxDto`: Normalized coordinates for visual curriculum row highlighting.
    - `RawVisionObservationDto`: Structured observation model for vision extraction providers.
    - `VisionSubjectObservationDto`: Unverified subject observations (code, name, credits, grade, status).
    - `ExtractedSubjectDto`: Extended with optional `CurriculumEvidenceDto evidence` via backward-compatible constructors.
  - Preserved backward compatibility across all 23 backend tests and frontend production build.
- **Official Curriculum Verification (Task 4)**:
  - Downloaded official Anna University Regulation 2021 curriculum PDFs directly from the Centre for Academic Courses portal (`cac.annauniv.edu`) into `curriculum-sources/`.
  - Audited all curriculum entries against official university syllabi:
    - **`MX3089` (Industrial Safety)**: Verified as Category `MC` (Mandatory Course II), **0 credits (Non-credit course)** in official PDF (page 9). Set to `0.0` credits with `VERIFIED` credit source.
    - **`OBT351` (Food, Nutrition and Health)**: Verified as Category `OEC` (Open Elective I), **3 credits** in official PDF (page 14).
    - Preserved verified core, professional elective, and practical courses (`HS3152`, `MA3151`, `PH3151`, `CY3151`, `GE3151`, `HS3252`, `MA3251`, `CS3251`, `GE3251`, `GE3252`, `CCS341`, `CCS345`, `CCS354`, `CCS355`, `CCS356`, `CCW331`, `IT3681`, `CCS372`, `CS3691`, `CS3352`, `CB3491`, `CS3551`).
- **Credit Source Architecture**:
  - Introduced `CreditSource` enum: `VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`.
  - Added `creditSource` to `ExtractedSubjectDto` (with backward-compatible constructors).
  - Explicit extracted 0-credit values from documents are preserved and never overwritten by curriculum lookup.
  - If extracted credits differ from verified curriculum credits, the extracted value is preserved and flagged with `needsConfirmation = true` and explanation.
  - Unknown subject codes extract with `credits: null`, `CreditSource.UNVERIFIED`, and `needsConfirmation: true`.
- **Review Page Verification & UX (`ReviewCorrection.tsx`)**:
  - Each subject row displays its credit value along with a color-coded source badge (`VERIFIED`, `EXTRACTED`, `MANUAL`, `UNVERIFIED`).
  - Added discrepancy warning banner if a student manually modifies a subject's credits to differ from the verified curriculum value.
  - Semesters containing only non-credit / audit courses display a clear informative notification: `"Semester contains only non-credit / audit courses. GPA is not applicable (0.00)."` without division-by-zero errors.
- **Core GPA Engine**:
  - Deterministic calculation with exact `HALF_UP` 2-decimal-place rounding.
  - Anna University grade point mapping ($O=10, A+=9, A=8, B+=7, B=6, C=5, RA/SA/W/U=0$).
  - Zero-credit audit/mandatory course support without division-by-zero errors.
- **Image Preprocessing & Normalization (Task 3)**:
  - Built-in Java image normalization (`ImageNormalizationUtil`) with auto-rotation (0°/180°) and contrast enhancement.
  - Layout-agnostic row parser (`LayoutAgnosticRowParser`, `GenericLayoutAgnosticExtractor`) and curriculum code snapper (`CurriculumCodeSnapper`).
- **Privacy & Security**:
  - `curriculum-sources/` and raw sample uploads/PDFs are kept strictly out of git history.
  - Verified with `git ls-files` that zero raw sample files or PII are committed.

