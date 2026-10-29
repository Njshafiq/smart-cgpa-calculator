# Requirements: Smart CGPA Calculator & Academic Tracking Platform

**Defined:** 2026-10-29
**Core Value:** Accurate, trustworthy SGPA/CGPA calculation using verified Anna University regulations and curriculum data — never guessing credits or calculation rules, and always requiring user confirmation when extraction or subject matching is uncertain.

## v1 Requirements

Requirements for initial release. Each maps to roadmap phases.

### Calculation

- [ ] **CALC-01**: User can calculate SGPA for a semester from subject grades, grade points, and credits using verified Anna University regulations
- [ ] **CALC-02**: User can calculate CGPA cumulatively across all saved semesters
- [ ] **CALC-03**: User can plan a target CGPA and estimate the grades required in remaining semesters to achieve it

### Marksheet Import

- [ ] **IMP-01**: User can upload a marksheet (digital PDF, scanned PDF, image, photo, or screenshot)
- [ ] **IMP-02**: System extracts subject codes, subject names, grades, and other academic details from the uploaded marksheet
- [ ] **IMP-03**: User can review and correct extracted information before saving it
- [ ] **IMP-04**: System flags uncertain or incomplete extraction and requires user confirmation rather than silently accepting incorrect data

### Credit Lookup

- [ ] **CRED-01**: System retrieves subject credits from a verified Anna University curriculum matched by university, department/programme, regulation, admission year, and subject code
- [ ] **CRED-02**: User can manually enter credits when no verified curriculum match is available
- [ ] **CRED-03**: System never guesses subject credits or university calculation rules

### Curriculum Management

- [ ] **CURR-01**: System provides available, verified Anna University curricula for selection
- [ ] **CURR-02**: User can upload a curriculum PDF when their regulation or programme is unavailable
- [ ] **CURR-03**: System extracts semester-wise subjects, subject codes, and credits from an uploaded curriculum PDF
- [ ] **CURR-04**: User can review extracted curriculum data before it is used for calculations
- [ ] **CURR-05**: System clearly identifies when a regulation or curriculum is unsupported or missing

### Academic Records

- [ ] **REC-01**: User can save semester-wise subjects, grades, credits, SGPA, and CGPA
- [ ] **REC-02**: User can view academic progress over time
- [ ] **REC-03**: System preserves previous attempts and result history
- [ ] **REC-04**: User can track backlogs and retakes
- [ ] **REC-05**: When a backlog is cleared, system recalculates affected results per applicable verified university rules
- [ ] **REC-06**: System preserves history of revised results and explains why a result changed
- [ ] **REC-07**: System never silently overwrites previous academic results

### Authentication

- [ ] **AUTH-01**: Guest user can use the app with automatic browser-local storage; no account or mobile number required
- [ ] **AUTH-02**: Registered user can sign up and log in via Google OAuth or email/password
- [ ] **AUTH-03**: Registered user can recover password via email
- [ ] **AUTH-04**: Registered user can retrieve saved academic records and uploaded marksheets
- [ ] **AUTH-05**: Student records are protected with authentication, authorization, and data isolation

### Academic Assistant

- [ ] **ASST-01**: System explains calculations and academic result changes in understandable language
- [ ] **ASST-02**: System explains when missing information or user confirmation is required
- [ ] **ASST-03**: Grade calculations are performed deterministically in application code using verified rules, not AI-generated guesses

## v2 Requirements

(None yet — deferred features tracked here as they emerge)

### Deferred

- Study notes and subject-wise project generation (explicitly out of scope for v1)
- Real-time chat, video posts, social features
- Mobile app (web-first for v1)
- Microservices, Redis, Kafka, or other infrastructure without demonstrated need

## Out of Scope

| Feature | Reason |
|---------|--------|
| Study notes and subject-wise project generation | Not core to academic calculation and tracking; explicitly excluded to keep v1 focused |
| Real-time chat | Not core to academic value |
| Video posts | Storage/bandwidth costs; defer to v2+ |
| Mobile app | Web-first for v1; mobile later |
| Microservices / Redis / Kafka | No demonstrated need; backend stays monolithic initially |

## Traceability

Which phases cover which requirements. Updated during roadmap creation.

| Requirement | Phase | Status |
|-------------|-------|--------|
| CALC-01 | Phase 1 | Pending |
| CALC-02 | Phase 1 | Pending |
| CALC-03 | Phase 2 | Pending |
| IMP-01 | Phase 3 | Pending |
| IMP-02 | Phase 3 | Pending |
| IMP-03 | Phase 3 | Pending |
| IMP-04 | Phase 3 | Pending |
| CRED-01 | Phase 2 | Pending |
| CRED-02 | Phase 2 | Pending |
| CRED-03 | Phase 2 | Pending |
| CURR-01 | Phase 2 | Pending |
| CURR-02 | Phase 3 | Pending |
| CURR-03 | Phase 3 | Pending |
| CURR-04 | Phase 3 | Pending |
| CURR-05 | Phase 2 | Pending |
| REC-01 | Phase 1 | Pending |
| REC-02 | Phase 1 | Pending |
| REC-03 | Phase 1 | Pending |
| REC-04 | Phase 2 | Pending |
| REC-05 | Phase 3 | Pending |
| REC-06 | Phase 3 | Pending |
| REC-07 | Phase 1 | Pending |
| AUTH-01 | Phase 1 | Pending |
| AUTH-02 | Phase 1 | Pending |
| AUTH-03 | Phase 1 | Pending |
| AUTH-04 | Phase 2 | Pending |
| AUTH-05 | Phase 1 | Pending |
| ASST-01 | Phase 4 | Pending |
| ASST-02 | Phase 4 | Pending |
| ASST-03 | Phase 1 | Pending |

**Coverage:**
- v1 requirements: 30 total
- Mapped to phases: 30
- Unmapped: 0 ✓

---
*Requirements defined: 2026-10-29*
*Last updated: 2026-10-29 after initial definition*
