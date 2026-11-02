# Project Charter & Architectural Foundation: Smart CGPA Calculator

**Milestone:** v1.0 Production MVP  
**University Target:** Anna University (Regulation 2021 & 2017)  
**Status:** Planning Gate Complete (0% Implementation Progress)

---

## 1. Project Vision & Problem Statement

Engineering students at Anna University and affiliated engineering colleges face critical challenges:
1. **Manual, Error-Prone GPA Calculations:** Manual calculations frequently miscalculate credit-weighted ratios, fail to properly exclude non-credit audit courses, and struggle with multi-attempt arrear recalculation rules.
2. **Marksheet Data Fragmentation:** Official physical and digital grade sheets often report subject codes and letter grades without printing full subject titles or course credits.
3. **Arrear & Retake Discrepancies:** Tracking failed attempts (`RA` or `U`) and propagating recalculated GPAs across past semesters when arrears are cleared is difficult and error-prone.
4. **Forced Registration Barriers:** Most existing academic calculators mandate email or phone number registration merely to compute an instant GPA.

**The Solution:** A dependable, production-quality academic tracking platform featuring:
- **Instant Guest Mode:** Full calculations, marksheet previews, and local storage (IndexedDB/localStorage) without forced registration or phone number collection.
- **Intelligent Marksheet Ingestion:** OCR and PDF parsing of digital PDFs, scanned images, and camera captures.
- **Verified Curriculum Provenance:** Seeded core Anna University curriculum data (B.E. CSE R-2021/2017) ensuring subject titles and credits are never guessed.
- **Reliable Guest-to-Account Migration:** Idempotent, safe migration of guest data upon registration/login.
- **Accurate Arrear Recalculation:** Historical SGPA recalculation and forward CGPA propagation with full revision audit trails.
- **Target CGPA Simulation:** Basic forward estimation of required future grades to reach a target CGPA.

---

## 2. Mandatory Architectural Constraints

1. **Deterministic Calculation (ASST-03):** All GPA formulas are strictly implemented in application code using exact decimal arithmetic (`BigDecimal` in Java, rational integer-scaled math in TypeScript). Zero LLM estimation.
2. **Subject Visibility (Rule D-21):** Every view displaying a subject code must render its full subject title: `[subject_code] — [subject_name]`.
3. **No Silent Overwrites / Zero Silent Errors (REC-06, IMP-04):** No academic record is silently overwritten (HTTP 409 Conflict without explicit student confirmation). Unverified extraction (< 85% confidence or missing credits) flags `needsConfirmation = true`.
4. **Tenant Isolation (AUTH-05):** Student records are strictly partitioned by authenticated user ID; cross-tenant access returns HTTP 403 Forbidden.
5. **Private Document Storage:** Uploaded marksheet files are stored outside the database on the server filesystem (`uploads/marksheets/{userId}/`), never exposed via public URLs.

---

## 3. Technology Stack Selection

* **Frontend:** React 18, TypeScript, Vite, Tailwind CSS, React Router, Lucide Icons, Vitest, React Testing Library.
* **Backend:** Java 21, Spring Boot 3.3.4, Spring Security, Spring Data JPA, Flyway, Apache PDFBox, Tess4J OCR, JUnit 5, Mockito.
* **Database:** PostgreSQL 16+ (Production), H2 (In-memory testing).
* **Architecture:** Modular monolith with strict DTO separation from JPA entities.

---

## 4. Supporting Specification Artifacts
- **Architecture & System Workflows:** [`docs/ARCHITECTURE_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/ARCHITECTURE_SPEC.md)
- **Database Schema & Constraints:** [`docs/DATABASE_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/DATABASE_SPEC.md)
- **Official University Calculation Standards:** [`docs/CALCULATION_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/CALCULATION_SPEC.md)
- **Curriculum Provenance & Coverage:** [`docs/CURRICULUM_COVERAGE.md`](file:///d:/ALL_Projects/CGPA/docs/CURRICULUM_COVERAGE.md)
- **Document Processing & OCR Architecture:** [`docs/OCR_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/OCR_SPEC.md)
- **REST API Specifications:** [`docs/API_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/API_SPEC.md)
- **Complete UI/UX Screen Specifications:** [`docs/UI_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/UI_SPEC.md)
- **Security & Privacy Framework:** [`docs/SECURITY_SPEC.md`](file:///d:/ALL_Projects/CGPA/docs/SECURITY_SPEC.md)
- **Requirements Traceability Matrix:** [`docs/REQUIREMENTS_TRACEABILITY.md`](file:///d:/ALL_Projects/CGPA/docs/REQUIREMENTS_TRACEABILITY.md)
- **Final Planning Validation Report:** [`docs/FINAL_PLANNING_VALIDATION_REPORT.md`](file:///d:/ALL_Projects/CGPA/docs/FINAL_PLANNING_VALIDATION_REPORT.md)
