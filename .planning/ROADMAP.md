# Complete Implementation Roadmap: Smart CGPA Platform

**Milestone:** v1.0 Production MVP  
**Workflow Mode:** Interactive (Human Review Gate at each phase transition)  
**Granularity:** Fine (6 Discrete, Dependency-Aware Execution Phases)  
**Validation Standard:** Nyquist Test Validation against real execution evidence.

---

```mermaid
graph TD
    P1["Phase 1: Architecture, PostgreSQL Schema & Auth Engine"] --> P2["Phase 2: Verified Calculation Engine & Curriculum Reference Parity"]
    P2 --> P3["Phase 3: Marksheet Ingestion, Document Processing & Confidence Scoring"]
    P3 --> P4["Phase 4: Frontend UI, Guest Mode & Marksheet Review Workflow"]
    P4 --> P5["Phase 5: Academic Persistence, Arrear Recalculation & Audit Trail"]
    P5 --> P6["Phase 6: Student Dashboard, Progress Analytics & E2E Verification"]
```

---

## Detailed Phase Breakdown

### Phase 1: Architecture, PostgreSQL Schema & Auth Engine
* **Goal:** Build the secure, robust foundation with production PostgreSQL migrations, Spring Security with JWT/OAuth2, and row-level tenant data isolation.
* **Dependencies:** None.
* **Key Deliverables:**
  1. Monolithic Spring Boot 3.3 project structure with Flyway database migration runner.
  2. Database migration `V1__initial_schema.sql` creating `users`, `marksheet_uploads`, `semesters`, `subjects`, and `academic_revision_history`.
  3. Migration `V2__password_reset_tokens.sql` for password recovery.
  4. Spring Security configuration: BCrypt password hashing, stateless JWT issuance (`JwtUtils`), Google OAuth2 token exchange (`/api/auth/google`).
  5. Password reset workflow service (`PasswordResetService`) with 15-minute token expiry.
  6. Row-level tenant isolation checks: requests for another user's records return HTTP 403 Forbidden.
* **Requirements Covered:** `AUTH-01`, `AUTH-02`, `AUTH-03`, `AUTH-05`, `REC-01`
* **Acceptance Criteria:**
  - Registered user can sign up, log in, and receive a signed JWT token without providing a phone number.
  - Password reset token is issued, verified, and safely invalidated after update.
  - User B attempting to read User A's semester record is blocked with HTTP 403.
* **Verification Tests:**
  - `mvn -f backend/pom.xml test -Dtest=AuthControllerTest,PasswordResetServiceTest,DataIsolationSecurityTest,RepositoryIntegrationTest`

---

### Phase 2: Verified Calculation Engine & Curriculum Reference Parity
* **Goal:** Implement 100% deterministic calculation engines in backend Java and frontend TypeScript with 0.00 discrepancy, seeded with official Anna University curriculum reference data.
* **Dependencies:** Phase 1.
* **Key Deliverables:**
  1. `CalculationServiceImpl.java` implementing exact Anna University 2017 & 2021 grade-point rules using `BigDecimal` with `HALF_UP` rounding to 2 decimal places.
  2. `calculator.ts` implementing identical mathematical formulas in frontend TypeScript.
  3. Shared test vector suite `calculation-test-vectors.json` covering 10 edge cases (arrears, audit 0-credits, mixed attempts, boundary grade points).
  4. Cross-stack parity verification tests (`ParityCalculationTest.java` and `parityCalculation.test.ts`).
  5. Seeded core Anna University curriculum reference dataset (`anna_univ_curriculum_2021_cse.json`) ensuring subject codes are mapped to official titles and credits.
* **Requirements Covered:** `CALC-01`, `CALC-02`, `CALC-04`, `CALC-05`, `CRED-01`, `CRED-03`, `CURR-01`, `ASST-03`
* **Acceptance Criteria:**
  - SGPA and CGPA match official Anna University formulas exactly.
  - 10 test vectors produce identical 2-decimal outputs across Java and TypeScript (0.00 discrepancy).
  - Subject code lookups return verified credits and full subject names.
* **Verification Tests:**
  - `mvn -f backend/pom.xml test -Dtest=ParityCalculationTest,CalculationServiceTest`
  - `npm --prefix frontend test -- src/test/parityCalculation.test.ts`

---

### Phase 3: Marksheet Ingestion, Document Processing & Confidence Scoring
* **Goal:** Implement multi-format file upload, Apache PDFBox digital parsing, OCR fallback, and confidence scoring to catch extraction errors before persistence.
* **Dependencies:** Phase 1, Phase 2.
* **Key Deliverables:**
  1. Multi-format upload controller (`/api/marksheet/upload` for users, `/api/marksheet/parse-guest` for guests) supporting PDF, PNG, JPG (10MB limit).
  2. Tenant-partitioned file storage service (`LocalFileStorageService`) storing user uploads under `uploads/marksheets/{userId}/`.
  3. Digital PDF text extraction service using Apache PDFBox with tabular Anna University regex parsers.
  4. OCR fallback adapter using Tess4J for scanned marksheets and photos.
  5. Confidence evaluator service (`ConfidenceEvaluator`):
     - Scores extraction based on subject code syntax, valid Anna University grades, and credit availability.
     - Flags fields with confidence < 85% or missing credits with `needsConfirmation = true`.
* **Requirements Covered:** `IMP-01`, `IMP-02`, `IMP-04`
* **Acceptance Criteria:**
  - Uploading a sample digital Anna University PDF successfully extracts register number, semester, subjects, grades, and credits.
  - Partial or blurry rows are flagged as `needsConfirmation = true` with descriptive reason tokens.
  - Invalid file types (e.g., .exe) and files > 10MB are rejected with HTTP 415 and 413.
* **Verification Tests:**
  - `mvn -f backend/pom.xml test -Dtest=FileUploadControllerTest,MarksheetExtractionServiceTest,ConfidenceEvaluatorTest`

---

### Phase 4: Frontend UI, Guest Mode & Marksheet Review Workflow
* **Goal:** Build the responsive React 18 interface with guest localStorage, drag-and-drop uploader, inline marksheet review/correction table, and Rule D-21 enforcement.
* **Dependencies:** Phase 2, Phase 3.
* **Key Deliverables:**
  1. Guest `localStorage` state management service (`guestStorage.ts`) storing semesters, subjects, and calculations locally without login.
  2. Instant GPA Calculator screen (`CalculatorPage.tsx`) with real-time reactivity and Regulation 2021/2017 toggles.
  3. Auth components: `LoginForm`, `RegisterForm`, `ForgotPasswordModal`, and `GuestMigrationPrompt`.
  4. Marksheet uploader component (`MarksheetUploader.tsx`) with drag-and-drop file upload.
  5. Review & Correction screen (`ReviewCorrectionPage.tsx`) with editable subject rows (`SubjectRowEditor.tsx`) and uncertainty banner (`UncertaintyBanner.tsx`).
  6. Strict enforcement of Rule D-21: every subject code displayed includes its full subject name (`[code] — [name]`).
* **Requirements Covered:** `AUTH-01`, `AUTH-04`, `IMP-03`, `IMP-04`, `CRED-01`, `CRED-02`, `REC-03`, `ASST-02`
* **Acceptance Criteria:**
  - Guest students can compute SGPA and view marksheets without signing in or providing phone numbers.
  - Extracted subjects render in an editable table where low-confidence rows are highlighted in amber.
  - Rule D-21 is satisfied across all tables and cards.
  - One-click migration prompt appears on login to migrate guest data into account.
* **Verification Tests:**
  - `npm --prefix frontend test -- src/test/guestStorage.test.ts src/test/ReviewCorrection.test.tsx src/test/SubjectBadge.test.tsx`
  - `npm --prefix frontend run build`

---

### Phase 5: Academic Persistence, Arrear Recalculation & Audit Trail
* **Goal:** Persist verified semesters into PostgreSQL, prevent silent overwrites, automatically recalculate historical results when arrears clear, and log detailed revision audits.
* **Dependencies:** Phase 1, Phase 2, Phase 4.
* **Key Deliverables:**
  1. Academic records REST controller (`AcademicRecordController`) providing `GET /api/records/semesters`, `POST /api/records/semesters`, and `POST /api/records/migrate`.
  2. Overwrite safeguard: returns HTTP 409 Conflict if saving a semester that already exists unless `forceOverwrite=true` is submitted.
  3. Backlog & arrear recalculation engine (`BacklogRecalculationService`):
     - When an arrear is cleared in a future semester, updates original semester SGPA and propagates updated cumulative CGPA.
     - Preserves attempt history on `subjects` (`attempt_number`, `is_cleared = true`).
  4. Audit history logging service (`AuditHistoryService`): records previous and new GPAs with change reason in `academic_revision_history`.
* **Requirements Covered:** `REC-01`, `REC-04`, `REC-05`, `REC-06`, `CALC-03`
* **Acceptance Criteria:**
  - Saving a duplicate semester without `forceOverwrite=true` is rejected with 409 Conflict.
  - Clearing an arrear recalculates historical SGPA and cumulative CGPA correctly.
  - Every GPA adjustment has an audit log entry in PostgreSQL.
* **Verification Tests:**
  - `mvn -f backend/pom.xml test -Dtest=AcademicRecordControllerTest,AcademicRecordIntegrityTest,BacklogRecalculationServiceTest,AuditHistoryServiceTest`

---

### Phase 6: Student Dashboard, Progress Analytics & E2E Verification
* **Goal:** Complete the student dashboard, semester progression visualizer, and verify the entire end-to-end student journey across integrated frontend, backend, and PostgreSQL.
* **Dependencies:** Phases 1 through 5.
* **Key Deliverables:**
  1. Student dashboard (`DashboardPage.tsx`) with summary cards: Cumulative CGPA, Equivalent Percentage, Credits Earned, Active Arrears.
  2. Semester progression chart visualizing GPA trends across completed semesters.
  3. Semester history accordion displaying attempt histories and revision modals.
  4. End-to-end integration tests (`FullUserJourneyTest.java` and `e2eUserJourney.test.tsx`) simulating:
     - Guest calculate ➔ upload marksheet ➔ correct uncertain fields ➔ sign up ➔ migrate records ➔ persist to PostgreSQL ➔ clear arrear ➔ verify recalculated CGPA.
  5. Unified test runner script (`scripts/run-all-tests.ps1`) executing all backend tests and frontend tests.
* **Requirements Covered:** `REC-02`, `REC-03`, `ASST-01`, `ASST-02`, Full MVP System Integration
* **Acceptance Criteria:**
  - Full user journey passes end-to-end against live PostgreSQL.
  - Zero TypeScript errors, zero Maven test failures, production build succeeds.
  - All 22 v1 requirements verified with passing automated test evidence.
* **Verification Tests:**
  - `mvn -f backend/pom.xml test`
  - `npm --prefix frontend test -- --run`
  - `npm --prefix frontend run build`

---

## Post-MVP Enhancements (v2 Milestone)

Tracked for subsequent releases:
* **Phase 7:** Custom student curriculum PDF syllabus parser (`CURR-02`, `CURR-03`, `CURR-04`).
* **Phase 8:** Target CGPA reverse estimator (`CALC-05`).
* **Phase 9:** Conversational AI academic assistant.
