# Implementation Status

## Current Status: Phase 2 / Task 3 Complete

### Completed Features & Enhancements
- **Branch**: `feature/generic-marksheet-extraction`
- **Core GPA Engine**:
  - Deterministic calculation with exact `HALF_UP` 2-decimal-place rounding.
  - Anna University grade point mapping ($O=10, A+=9, A=8, B+=7, B=6, C=5, RA/SA/W/U=0$).
  - **Zero-Credit Audit / Mandatory Course Support (Fix A)**: `CalculatorController` rejects only `null` or negative credits (`credits.compareTo(BigDecimal.ZERO) < 0`), permitting non-credit mandatory courses with `0` credits.
- **Frontend Verification UX (Fix B)**:
  - In `ReviewCorrection.tsx`, subjects with missing (`null`) credits render with empty inputs highlighted with explicit student guidance warning.
  - "Calculate / Confirm" CTA remains disabled until every subject has explicit credit values entered.
- **Image Preprocessing & Normalization (Step 3a)**:
  - Pure Java-based image normalization (`ImageNormalizationUtil`) avoiding external C/Python dependencies.
  - Automatic orientation correction: Evaluates OCR confidence at 0° and 180° rotations (and 90°/270°), selecting the orientation with superior text density.
  - Adaptive contrast enhancement and grayscale conversion for low-contrast smartphone photos and camera scans.
- **Layout-Agnostic Row Parser (Step 3b)**:
  - Added `LayoutAgnosticRowParser` & `GenericLayoutAgnosticExtractor`.
  - Parses marksheets without column rigidity, tolerating pipe characters (`|`), serial numbers (`1 | CCS341`), and status tokens (`Pass`, `Failed`).
  - Integrated as a resilient fallback in `MarksheetExtractionServiceImpl` when fixed-column Anna University patterns find 0 rows.
- **Curriculum Code Snapper (Step 3c)**:
  - Added `CurriculumCodeSnapper` with edit distance tolerances (distance 1, distance 2 for 6+ characters) and OCR confusion pairs (`S/5`, `0/O`, `1/I`, `8/B`, `C/G`).
  - Corrects OCR inaccuracies (e.g. `CCS34I` -> `CCS341`, `MA325I` -> `MA3251`) while never guessing or snapping grades or credits.
  - Marks corrected entries with `needsConfirmation = true` and `confirmationReason = "Code corrected from OCR text; please confirm"`.
- **Accuracy & Zero Guesswork**:
  - Fixed `SHORT_SUBJECT_PATTERN` boundary bug where `B+` and `A+` were truncated to `B` and `A`.
  - Removed silent `BigDecimal.valueOf(3.0)` defaulting for unknown subjects.
  - Subjects missing in curriculum are populated with `credits: null`, flagged with `needsConfirmation: true`, and assigned confirmation reason: `"Credits not found in curriculum; student verification required"`.
- **Additive Data Enhancements**:
  - Added `sourceFileName` and `pageNumber` to `ExtractedSubjectDto`.
  - Added additive Flyway migration `V4__add_source_file_and_page_to_extractions.sql` (`source_file_name`, `page_number`).
- **Privacy & Security**:
  - Configured `.gitignore` to protect raw sample images (`test-samples/`), uploaded media, and OCR outputs from git history.
  - Confirmed via `git ls-files` that zero raw sample files or PII are committed.

