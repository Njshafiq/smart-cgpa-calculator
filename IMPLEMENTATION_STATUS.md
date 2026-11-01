# Implementation Status

## Current Status: Task 6 (AI Architecture & Evidence-Based Verification) — Step 1 Complete

### Completed Features & Enhancements
- **Branch**: `feature/generic-marksheet-extraction`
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

