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
        "creditSource": "VERIFIED"
      }
    ],
    "rawText": "..."
  }
  ```

### Credit Source Values:
- `VERIFIED`: Populated directly from official curriculum standards (e.g. `MX3089: 0.0`, `OBT351: 3.0`).
- `EXTRACTED`: Parsed directly from the marksheet document. If this value contradicts verified curriculum standards, the extracted value is preserved and flagged with `needsConfirmation: true`.
- `MANUAL`: Student edited credit value on the review page.
- `UNVERIFIED`: Subject code was not found in the verified university curriculum table. Defaults to `null` credits with `needsConfirmation: true`.

### 2. Parse Marksheet (Guest Mode)
`POST /api/marksheet/parse-guest`
- **Request**: `multipart/form-data` with `file: MultipartFile`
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

