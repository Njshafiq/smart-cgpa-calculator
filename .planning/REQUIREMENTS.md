# Requirements: Smart CGPA Calculator & Academic Tracking Platform

**Defined:** 2026-10-30  
**Core Value:** Accurate, trustworthy SGPA/CGPA calculation using verified Anna University regulations and curriculum data — never guessing credits or calculation rules, and always requiring user confirmation when extraction or subject matching is uncertain.

---

## v1 Requirements (All 29 Official Project Requirements)

### 1. Calculation (CALC)
- [ ] **CALC-01**: User can calculate SGPA for a semester from subject grades, grade points, and credits using verified Anna University regulations.
- [ ] **CALC-02**: User can calculate CGPA cumulatively across all saved semesters.
- [ ] **CALC-03**: User can plan a target CGPA and estimate the grades required in remaining semesters to achieve it.

### 2. Marksheet Import (IMP)
- [ ] **IMP-01**: User can upload a marksheet (digital PDF, scanned PDF, image, photo, or screenshot).
- [ ] **IMP-02**: System extracts subject codes, subject names, grades, and other academic details from the uploaded marksheet.
- [ ] **IMP-03**: User can review and correct extracted information before saving it.
- [ ] **IMP-04**: System flags uncertain or incomplete extraction and requires user confirmation rather than silently accepting incorrect data.

### 3. Credit Lookup (CRED)
- [ ] **CRED-01**: System retrieves subject credits from a verified Anna University curriculum matched by university, department/programme, regulation, admission year, and subject code.
- [ ] **CRED-02**: User can manually enter credits when no verified curriculum match is available.
- [ ] **CRED-03**: System never guesses subject credits or university calculation rules.

### 4. Curriculum Management (CURR)
- [ ] **CURR-01**: System provides available, verified Anna University curricula for selection.
- [ ] **CURR-02**: User can upload a curriculum PDF when their regulation or programme is unavailable.
- [ ] **CURR-03**: System extracts semester-wise subjects, subject codes, and credits from an uploaded curriculum PDF.
- [ ] **CURR-04**: User can review extracted curriculum data before it is used for calculations.
- [ ] **CURR-05**: System clearly identifies when a regulation or curriculum is unsupported or missing.

### 5. Academic Records (REC)
- [ ] **REC-01**: User can save semester-wise subjects, grades, credits, SGPA, and CGPA.
- [ ] **REC-02**: User can view academic progress over time.
- [ ] **REC-03**: System preserves previous attempts and result history.
- [ ] **REC-04**: User can track backlogs and retakes.
- [ ] **REC-05**: When a backlog is cleared, system recalculates affected results per applicable verified university rules.
- [ ] **REC-06**: System preserves history of revised results and explains why a result changed.
- [ ] **REC-07**: System never silently overwrites previous academic results.

### 6. Authentication (AUTH)
- [ ] **AUTH-01**: Guest user can use the app with automatic browser-local storage; no account or mobile number required.
- [ ] **AUTH-02**: Registered user can sign up and log in via Google OAuth or email/password.
- [ ] **AUTH-03**: Registered user can recover password via email.
- [ ] **AUTH-04**: Registered user can retrieve saved academic records and uploaded marksheets.
- [ ] **AUTH-05**: Student records are protected with authentication, authorization, and data isolation.

### 7. Academic Assistant (ASST)
- [ ] **ASST-01**: System explains calculations and academic result changes in understandable language.
- [ ] **ASST-02**: System explains when missing information or user confirmation is required.
- [ ] **ASST-03**: Grade calculations are performed deterministically in application code using verified rules, not AI-generated guesses.

---

## Out of Scope / Deferred (v2)
- Study notes and project generation
- Real-time chat & social features
- Native mobile applications (iOS/Android)
- Microservices, Redis, Kafka
