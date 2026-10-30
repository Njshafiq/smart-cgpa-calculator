# Implementation Status

## Current Status: Phase 2 / Task 2 Complete

### Completed Features & Enhancements
- **Branch**: `feature/generic-marksheet-extraction`
- **Core GPA Engine**:
  - Deterministic calculation with exact `HALF_UP` 2-decimal-place rounding.
  - Anna University grade point mapping ($O=10, A+=9, A=8, B+=7, B=6, C=5, RA/SA/W/U=0$).
- **Document Extraction Architecture**:
  - `DocumentExtractor` interface introduced (`getExtractorId()`, `canHandle()`, `extract()`, `extractEphemeral()`).
  - `AnnaUniversityExtractorAdapter` added to wrap existing extraction behavior without altering downstream contracts.
  - Tesseract tessdata path externalized to `app.tesseract.datapath` with fallback to `TESSDATA_PREFIX` environment variable.
  - Apache PDFBox 3.0.3 rendering fallback at 300 DPI for scanned/rasterized PDF files.
- **Accuracy & Zero Guesswork**:
  - Fixed `SHORT_SUBJECT_PATTERN` boundary bug where `B+` and `A+` were truncated to `B` and `A`.
  - Removed silent `BigDecimal.valueOf(3.0)` defaulting for unknown subjects.
  - Subjects missing in curriculum are populated with `credits: null`, flagged with `needsConfirmation: true`, and assigned confirmation reason: `"Credits not found in curriculum; student verification required"`.
  - `CalculatorController` enforces that no calculation proceeds with `null` or non-positive credits.
- **Additive Data Enhancements**:
  - Added `sourceFileName` and `pageNumber` to `ExtractedSubjectDto` (with backward-compatible constructor).
  - Added additive Flyway migration `V4__add_source_file_and_page_to_extractions.sql` (`source_file_name`, `page_number`).
- **Privacy & Security**:
  - Configured `.gitignore` to protect raw sample images (`test-samples/`), uploaded media, and OCR outputs from git history.
  - Confirmed via `git ls-files` that zero raw sample files or PII are committed.
