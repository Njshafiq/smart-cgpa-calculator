# System Architecture, Database Schema & API Specifications

**Milestone:** v1.0 Production MVP  
**Framework:** Spring Boot 3.3.4 (Java 21) + React 18 (Vite, TypeScript, Tailwind) + PostgreSQL 16+

---

## 1. Relational Database Schema & ER Diagram

The PostgreSQL database schema covers curriculum versioning, source provenance, university/department details, subject attempt lifecycles, and marksheet field-level confidence scores.

```mermaid
erDiagram
    UNIVERSITIES ||--o{ DEPARTMENTS : contains
    DEPARTMENTS ||--o{ CURRICULUM_VERSIONS : establishes
    CURRICULUM_VERSIONS ||--o{ CURRICULUM_SUBJECTS : defines
    
    USERS ||--o{ MARKSHEET_UPLOADS : owns
    USERS ||--o{ SEMESTERS : tracks
    USERS ||--o{ PASSWORD_RESET_TOKENS : receives
    
    MARKSHEET_UPLOADS ||--o{ MARKSHEET_FIELD_EXTRACTIONS : extracts
    
    SEMESTERS ||--|{ SUBJECT_ATTEMPTS : includes
    SEMESTERS ||--o{ ACADEMIC_REVISION_HISTORY : logs

    UNIVERSITIES {
        uuid id PK
        varchar code UK "ANNA_UNIV"
        varchar name "Anna University Chennai"
        varchar official_portal_url
    }

    DEPARTMENTS {
        uuid id PK
        uuid university_id FK
        varchar department_code "CSE"
        varchar department_name "Computer Science & Engineering"
    }

    CURRICULUM_VERSIONS {
        uuid id PK
        uuid department_id FK
        varchar regulation_year "2021"
        varchar document_title
        varchar document_url
        varchar approval_clause "Clause 15"
        boolean is_active
        timestamp created_at
    }

    CURRICULUM_SUBJECTS {
        uuid id PK
        uuid curriculum_version_id FK
        int semester_number
        varchar subject_code
        varchar subject_name
        numeric credits
        boolean is_elective
        varchar elective_vertical
    }

    USERS {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar full_name
        varchar google_sub UK
        timestamp created_at
        timestamp updated_at
    }

    MARKSHEET_UPLOADS {
        uuid id PK
        uuid user_id FK "nullable for ephemeral guest"
        varchar original_filename
        varchar storage_path
        varchar mime_type
        bigint file_size_bytes
        varchar extraction_status
        double overall_confidence
        boolean needs_manual_review
        timestamp created_at
    }

    MARKSHEET_FIELD_EXTRACTIONS {
        uuid id PK
        uuid upload_id FK
        varchar field_name "subject_code | grade | credits"
        varchar raw_value
        varchar parsed_value
        double confidence_score
        boolean is_flagged
        varchar warning_message
    }

    SEMESTERS {
        uuid id PK
        uuid user_id FK
        int semester_number
        varchar regulation_year
        numeric sgpa
        numeric cgpa
        int total_credits_registered
        int total_credits_earned
        timestamp created_at
        timestamp updated_at
    }

    SUBJECT_ATTEMPTS {
        uuid id PK
        uuid semester_id FK
        varchar subject_code
        varchar subject_name
        numeric credits
        varchar grade
        int grade_points
        int attempt_number
        boolean is_backlog
        boolean is_cleared
        uuid cleared_in_semester_id FK
        timestamp created_at
    }

    ACADEMIC_REVISION_HISTORY {
        uuid id PK
        uuid semester_id FK
        numeric previous_sgpa
        numeric new_sgpa
        numeric previous_cgpa
        numeric new_cgpa
        varchar reason
        timestamp changed_at
    }

    PASSWORD_RESET_TOKENS {
        uuid id PK
        uuid user_id FK
        varchar token UK
        timestamp expires_at
        boolean used
        timestamp created_at
    }
```

---

## 2. Shared Calculation & Reliable Rounding Strategy

To eliminate discrepancy between Java `BigDecimal` and JavaScript IEEE-754 floating-point math:

1. **Precision Rule:** All calculations accumulate exact products as rational fractions:
   $$\text{SGPA} = \frac{\sum (C_i \times GP_i)}{\sum C_i}$$
2. **Java Backend Implementation:**
   ```java
   BigDecimal totalPoints = sum(credits.multiply(gradePoints));
   BigDecimal totalCredits = sum(credits);
   BigDecimal sgpa = totalPoints.divide(totalCredits, 2, RoundingMode.HALF_UP);
   ```
3. **TypeScript Frontend Implementation (Discrepancy Proof):**
   ```typescript
   export function calculateSGPA(subjects: SubjectItem[]): number {
     const totalPoints = subjects.reduce((sum, s) => sum + (s.credits * s.gradePoints), 0);
     const totalCredits = subjects.reduce((sum, s) => sum + s.credits, 0);
     if (totalCredits === 0) return 0.00;
     // Exact Half-Up Rounding avoiding IEEE-754 precision issues (e.g. 1.005 rounding incorrectly)
     const quotient = totalPoints / totalCredits;
     return Number((Math.round(Number(quotient + "e+2")) + "e-2"));
   }
   ```
4. **Automated Cross-Stack Parity Gate:** `ParityCalculationTest.java` and `parityCalculation.test.ts` load the exact same 10 test vectors from `shared/test-vectors/calculation-test-vectors.json` asserting 0.00 discrepancy on all 10 vectors.

---

## 3. Ephemeral Guest Marksheet Workflow & Refresh Recovery

```mermaid
sequenceDiagram
    autonumber
    actor Guest as Guest Student
    participant Browser as Browser LocalStorage
    participant API as MarksheetUploadController
    participant Parser as Extraction Engine
    participant Auth as Auth & Migration API

    Guest->>Browser: Selects Marksheet (PDF / PNG / JPG)
    Browser->>API: POST /api/marksheet/parse-guest
    API->>Parser: Extract text (PDFBox / Tess4J)
    Parser-->>API: Extracted subjects + field confidences
    API-->>Browser: JSON payload (ephemeral, no disk file saved)
    Browser->>Browser: Save to localStorage (smartcgpa:guest:staged_marksheet)
    Note over Guest,Browser: Refresh Recovery: On browser reload, app reads staged_marksheet<br/>so student never loses their review state
    Browser->>Guest: Displays Review & Correction Table
    Guest->>Browser: Edits unverified credits & confirms
    Browser->>Browser: Commits to localStorage (smartcgpa:guest:semesters)
    Guest->>Auth: Decides to Register / Log In
    Auth-->>Browser: Issues JWT
    Browser->>Browser: Detects guest semesters in localStorage
    Browser->>Guest: Displays Migration Prompt Modal
    Guest->>Browser: Approves "Migrate to Account"
    Browser->>Auth: POST /api/records/migrate (Atomic Batch Sync)
    Auth-->>Browser: 200 OK (Persisted to PostgreSQL)
    Browser->>Browser: Clears smartcgpa:guest:* keys
```

---

## 4. API Error Contracts & Backlog Attempt Specifications

### 4.1 Standardized API Error Contract
All error responses adhere to RFC 7807 `ProblemDetails`:
```json
{
  "timestamp": "2026-10-30T17:30:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Semester 3 already exists for this account. Set forceOverwrite=true to replace.",
  "path": "/api/records/semesters",
  "errorCode": "SEMESTER_DUPLICATE_CONFLICT"
}
```

* Error Codes:
  * `400 Bad Request`: `VALIDATION_FAILED`, `INVALID_TOKEN`, `UNRECOGNIZED_GRADE`
  * `401 Unauthorized`: `BAD_CREDENTIALS`, `EXPIRED_JWT`
  * `403 Forbidden`: `TENANT_ACCESS_DENIED`
  * `409 Conflict`: `SEMESTER_DUPLICATE_CONFLICT`, `EMAIL_ALREADY_REGISTERED`
  * `413 Payload Too Large`: `FILE_SIZE_LIMIT_EXCEEDED` (> 10MB)
  * `415 Unsupported Media Type`: `UNSUPPORTED_MIME_TYPE` (Only PDF, PNG, JPG allowed)

### 4.2 Backlog Attempt State Machine
1. **Initial Failed Attempt:**
   - Saved with `attempt_number = 1`, `grade = "RA"`, `grade_points = 0`, `is_backlog = true`, `is_cleared = false`.
   - Semester SGPA includes the credits in denominator and 0 in numerator.
2. **Subsequent Arrear Clearance:**
   - Student submits semester with course passed (`attempt_number = 2`, `grade = "B+"`, `grade_points = 7`).
   - `BacklogRecalculationService`:
     - Updates attempt 1: `is_cleared = true`, `cleared_in_semester_id = newSemesterId`.
     - Recalculates historical SGPA for original semester using grade point 7.
     - Logs revision in `academic_revision_history` with reason: *"Arrear cleared in CS3351: Grade point changed from 0 to 7"*.
     - Propagates cumulative CGPA recalculation to all subsequent semesters.
