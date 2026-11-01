# API Contract

## Marksheet Extraction Endpoints

### 1. Upload Marksheet (Authenticated)
`POST /api/marksheet/upload`
- **Request**: `multipart/form-data` with `file: MultipartFile`
- **Response**: `200 OK` `ExtractionResultDto`
  ```json
  {
    "uploadId": "uuid",
    "registerNumber": "string",
    "studentName": "string",
    "semesterNumber": 1,
    "regulationYear": "2021",
    "overallConfidence": 1.00,
    "needsManualReview": false,
    "subjects": [
      {
        "subjectCode": "CCS341",
        "subjectName": "Data Warehousing",
        "credits": 3.0,
        "grade": "B+",
        "confidence": 1.00,
        "needsConfirmation": false,
        "confirmationReason": "",
        "isBacklog": false,
        "sourceFileName": "marksheet.pdf",
        "pageNumber": 1,
        "creditSource": "VERIFIED",
        "evidence": {
          "university": "Anna University",
          "regulation": "2021",
          "department": "Computer Science and Engineering",
          "semester": 6,
          "subjectCode": "CCS341",
          "subjectName": "Data Warehousing",
          "credits": 3.0,
          "category": "PEC",
          "sourceDocument": "R2021_CSE_Revised.pdf",
          "sourcePage": 11,
          "textExcerpt": "CCS341 Data Warehousing 3 0 0 3 PEC",
          "boundingBox": { "x": 0.1, "y": 0.45, "width": 0.8, "height": 0.05 },
          "verificationStatus": "VERIFIED_OFFICIAL"
        }
      }
    ],
    "rawText": "..."
  }
  ```

### Curriculum Evidence Object (`CurriculumEvidenceDto`)
- `university`: University name (e.g. "Anna University").
- `regulation`: Regulation year (e.g. "2021").
- `department`: Academic department.
- `semester`: Prescribed semester.
- `subjectCode`: Official course code.
- `subjectName`: Official full subject title.
- `credits`: Verified academic credits (e.g. `0.0` for `MX3089`, `3.0` for `OBT351`).
- `category`: Course classification (e.g. `MC`, `OEC`, `PCC`, `PEC`).
- `sourceDocument`: Official syllabus file in `curriculum-sources/`.
- `sourcePage`: Exact 1-based page number in the source PDF.
- `textExcerpt`: Actual table row text extracted directly from the PDF.
- `boundingBox`: Optional normalized coordinates `{ x, y, width, height }` for PDF row highlight.
- `verificationStatus`: `VERIFIED_OFFICIAL`, `UNVERIFIED`, or `DISCREPANCY_FLAGGED`.

### Vision Extraction Provider Contract (`VisionExtractionProvider`)
- **Interface**: `com.smartcgpa.service.vision.VisionExtractionProvider`
- **Implementations**: `GeminiVisionProvider` (`gemini-vision`) with fallback to OCR/manual review.
- **Circuit Breaker**: `VisionCircuitBreaker` with states `CLOSED`, `OPEN`, `HALF_OPEN`.
  - Trips `OPEN` after 3 consecutive failures (60s cooldown) or on HTTP 429 quota exhaustion (5m cooldown).
  - While `OPEN`, calls fast-fail to conventional OCR/manual pipeline without outbound API latency.
- **Observation Output (`RawVisionObservationDto`)**:
  - All extracted fields (`rawSubjectCode`, `rawSubjectName`, `rawCredits`, `rawGrade`) are **unverified observations**.
  - Provider **never** assigns `CreditSource.VERIFIED` directly.
  - Verification is deferred exclusively to `AcademicDataResolver`.

### Academic Data Resolver Contract (`AcademicDataResolver`)
- **Interface**: `com.smartcgpa.service.resolver.AcademicDataResolver`
- **Implementation**: `com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl`
- **Resolution Pipeline**:
  1. Exact subject-code lookup against official curriculum (highest priority).
  2. Multi-regulation support (R2021, R2017, etc.) with department and semester context.
  3. Preserves explicit zero-credits (`0.0` for `MX3089`) with `CreditSource.VERIFIED`.
  4. Preserves extracted credits when conflicting with official curriculum, flagging discrepancies with `CreditSource.EXTRACTED` and `needsConfirmation: true`.
  5. Missing credits remain `null` with `CreditSource.UNVERIFIED` and `needsConfirmation: true`.
  6. Ambiguous codes (multiple fuzzy candidates) are **never silently replaced**; original code is preserved and flagged.
  7. Single fuzzy OCR typos suggest candidates with `needsConfirmation: true` and `CreditSource.UNVERIFIED` (never establishes VERIFIED status without student confirmation).
  8. AI vision observations (`VisionSubjectObservationDto`) are strictly treated as unverified until independently resolved against verified curriculum records.
  9. Deterministic GPA calculation engine is completely isolated; resolver never calculates SGPA or CGPA.

### Credit Source Values:
- `VERIFIED`: Populated directly from official curriculum standards (e.g. `MX3089: 0.0`, `OBT351: 3.0`).
- `EXTRACTED`: Parsed directly from the marksheet document. If this value contradicts verified curriculum standards, the extracted value is preserved and flagged with `needsConfirmation: true`.
- `MANUAL`: Student edited credit value on the review page.
- `UNVERIFIED`: Subject code was not found in the verified university curriculum table. Defaults to `null` credits with `needsConfirmation: true`.

### 2. Parse Marksheet (Guest Mode)
`POST /api/marksheet/parse-guest`
- **Request**: `multipart/form-data` with `file: MultipartFile`
- **Response**: `200 OK` `ExtractionResultDto` (identical format to authenticated extraction, ephemeral storage without DB record).

### 3. Curriculum Evidence Endpoints

#### Retrieve Subject Evidence
`GET /api/curriculum/evidence`
- **Parameters**:
  - `university` (optional, default `"Anna University"`)
  - `regulation` (optional, default `"2021"`)
  - `department` (optional, default `"CSE"`)
  - `subjectCode` (required, e.g. `"MX3089"`, `"OBT351"`)
  - `semester` (optional, e.g. `6`)
- **Response**: `200 OK` `CurriculumEvidenceDto` or `404 Not Found`

#### Render Curriculum PDF Page Image
`GET /api/curriculum/page-image`
- **Parameters**:
  - `document` (required, e.g. `"R2021_CSE_Revised.pdf"`)
  - `page` (required, 1-based page number)
  - `dpi` (optional, default `150`)
- **Security**: Strict path traversal validation (rejects `..`, `/`, `\` outside `curriculum-sources/`).
- **Response**: `200 OK` `image/png` with `Cache-Control: public, max-age=86400`.

- **Response**: `200 OK` `ExtractionResultDto` (ephemeral processing, no DB storage required).

## GPA Calculation Endpoints

### 1. Calculate SGPA
`POST /api/calculator/sgpa`
- **Request**:
  ```json
  {
    "regulation": "2021",
    "subjects": [
      {
        "subjectCode": "CCS341",
        "subjectName": "Data Warehousing",
        "credits": 3.0,
        "grade": "B+",
        "isAuditCourse": false
      }
    ]
  }
  ```
- **Validation**: Rejects calculation with `400 Bad Request` if any credit is `null` or negative (`< 0`). Non-credit mandatory courses with `0` credits are explicitly permitted.
- **Response**: `200 OK` `CalculationResultDto` (`sgpa`, `totalCreditsEarned`, `totalCreditsRegistered`).

### 2. Calculate CGPA
`POST /api/calculator/cgpa`
- **Request**:
  ```json
  {
    "regulation": "2021",
    "semesters": [
      [
        {
          "subjectCode": "CCS341",
          "subjectName": "Data Warehousing",
          "credits": 3.0,
          "grade": "B+",
          "isAuditCourse": false
        }
      ]
    ]
  }
  ```
- **Validation**: Rejects calculation with `400 Bad Request` if any subject credits are unconfirmed/null.
- **Response**: `200 OK` `CalculationResultDto` (`cgpa`, `totalCreditsEarned`, `totalCreditsRegistered`).

