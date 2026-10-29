# Roadmap: Smart CGPA Calculator & Academic Tracking Platform

**Project Mode:** mvp (Vertical MVP — each phase delivers an end-to-end user capability)
**Granularity:** coarse
**Execution:** parallel

---

### Phase 1: Foundation — Auth, Calculation & Marksheet Import
**Goal:** An end-to-end MVP: a guest or registered user can import a marksheet, review/correct extracted data, calculate SGPA and CGPA, and save records securely — with nothing silently overwritten.
**Mode:** mvp
**Success Criteria:**
1. Guest user can use the app with browser-local storage (no account, no mobile number)
2. Registered user can sign up/log in via Google OAuth or email/password and recover password via email
3. User can upload a marksheet (digital PDF, scanned PDF, image, photo, or screenshot)
4. System extracts subject codes, subject names, grades, and academic details from the upload
5. User can review and correct extracted information before saving
6. System flags uncertain or incomplete extraction and requires user confirmation (no silent acceptance of incorrect data)
7. User can calculate SGPA for a semester and CGPA cumulatively using verified Anna University regulations
8. User can save semester-wise subjects, grades, credits, SGPA, and CGPA; records persist and are never silently overwritten
9. Grade calculations are performed deterministically in application code using verified rules
10. User data is isolated by account (authentication + authorization)
11. When a backlog is cleared, affected results are recalculated per verified university rules
12. System preserves history of revised results and explains why a result changed

Requirements: AUTH-01, AUTH-02, AUTH-03, AUTH-05, CALC-01, CALC-02, REC-01, REC-02, REC-03, REC-05, REC-06, REC-07, IMP-01, IMP-02, IMP-03, IMP-04, ASST-03

---

### Phase 2: Credit Lookup, Curriculum & CGPA Planning
**Goal:** User can look up verified subject credits, select/manage their Anna University curriculum, and plan a target CGPA.
**Mode:** mvp
**Success Criteria:**
1. User can calculate CGPA cumulatively across all saved semesters
2. User can plan a target CGPA and estimate grades required in remaining semesters
3. System retrieves subject credits from a verified curriculum matched by university, department, regulation, admission year, and subject code
4. User can manually enter credits when no verified match exists; system never guesses credits or rules
5. User can select from available verified Anna University curricula
6. System clearly identifies when a regulation or curriculum is unsupported or missing
7. User can track backlogs and retakes

Requirements: CALC-03, CRED-01, CRED-02, CRED-03, CURR-01, CURR-05, REC-04

---

### Phase 3: Curriculum Upload & Record Retrieval
**Goal:** User can upload a curriculum PDF when their regulation/programme is unavailable, and registered users can retrieve saved records and marksheets.
**Mode:** mvp
**Success Criteria:**
1. User can upload a curriculum PDF; system extracts semester-wise subjects, subject codes, and credits for review before use
2. User can review extracted curriculum data before it is used for calculations
3. Registered user can retrieve saved academic records and uploaded marksheets

Requirements: CURR-02, CURR-03, CURR-04, AUTH-04

---

### Phase 4: Academic Assistant
**Goal:** The app explains calculations and result changes in plain language and tells the user when confirmation is required.
**Mode:** mvp
**Success Criteria:**
1. System explains calculations and academic result changes in understandable language
2. System explains when missing information or user confirmation is required

Requirements: ASST-01, ASST-02

---

## Traceability (Requirements → Phase)

| Requirement | Phase |
|-------------|-------|
| AUTH-01 | Phase 1 |
| AUTH-02 | Phase 1 |
| AUTH-03 | Phase 1 |
| AUTH-04 | Phase 3 |
| AUTH-05 | Phase 1 |
| CALC-01 | Phase 1 |
| CALC-02 | Phase 1 |
| CALC-03 | Phase 2 |
| CRED-01 | Phase 2 |
| CRED-02 | Phase 2 |
| CRED-03 | Phase 2 |
| CURR-01 | Phase 2 |
| CURR-02 | Phase 3 |
| CURR-03 | Phase 3 |
| CURR-04 | Phase 3 |
| CURR-05 | Phase 2 |
| IMP-01 | Phase 1 |
| IMP-02 | Phase 1 |
| IMP-03 | Phase 1 |
| IMP-04 | Phase 1 |
| REC-01 | Phase 1 |
| REC-02 | Phase 1 |
| REC-03 | Phase 1 |
| REC-04 | Phase 2 |
| REC-05 | Phase 1 |
| REC-06 | Phase 1 |
| REC-07 | Phase 1 |
| ASST-01 | Phase 4 |
| ASST-02 | Phase 4 |
| ASST-03 | Phase 1 |

**Coverage:** 30/30 v1 requirements mapped ✓
