# Smart CGPA Calculator & Academic Tracking Platform

## What This Is

A web application for college students (initially Anna University, all departments and regulations) that eliminates manual SGPA/CGPA calculation. Students can import marksheets (PDF, scanned PDFs, images, screenshots), have subject codes/names/grades extracted with verified Anna University curriculum credit lookup, review and correct extracted data before saving, and track semester-wise academic history including backlogs and retakes. Supports guest usage via browser local storage and registered accounts via Google OAuth or email/password.

## Core Value

Accurate, trustworthy SGPA/CGPA calculation using verified Anna University regulations and curriculum data — never guessing credits or calculation rules, and always requiring user confirmation when extraction or subject matching is uncertain.

## Requirements

### Validated

(None yet — ship to validate)

### Active

- [ ] User can calculate SGPA for a semester from subject grades, grade points, and credits
- [ ] User can calculate CGPA cumulatively across semesters
- [ ] User can import a marksheet (PDF, image, screenshot) and review/correct extracted subject data before saving
- [ ] User can look up subject credits from a verified Anna University curriculum (university, department, regulation, admission year, subject code)
- [ ] User can manually enter credits when no verified curriculum match exists
- [ ] User can save semester-wise subjects, grades, credits, SGPA, and CGPA
- [ ] User can view academic progress over time
- [ ] User can track backlogs and retakes; cleared backlogs trigger recalculation of affected results per verified rules
- [ ] User can view history of revised results with an explanation of why a result changed
- [ ] Guest user can use the app with automatic browser-local storage (no account required)
- [ ] Registered user can sign up/log in via Google OAuth or email/password and recover password via email
- [ ] Registered user can retrieve saved academic records and uploaded marksheets
- [ ] No mobile number is required for registration
- [ ] Student records are protected with authentication, authorization, and data isolation
- [ ] App explains calculations and result changes in understandable language (AI-assisted explanations)
- [ ] Grade calculations are performed deterministically in application code using verified rules (not AI guesses)

### Out of Scope

- Study notes and subject-wise project generation — explicitly excluded to keep initial scope focused on academic calculation and tracking
- Real-time chat, video posts, social features — not core to academic value
- Mobile app (v1) — web-first
- Microservices, Redis, Kafka, or other infrastructure without demonstrated need — backend stays monolithic initially

## Context

- Target users: college students, initially Anna University across all departments and admission-year regulations
- User is a final-year CSE student building to learn software engineering, system design, database design, APIs, security, testing, and deployment
- Build incrementally: understand requirements → research verified rules → design architecture → DB schema → API contracts → plan milestones → implement one milestone at a time
- For each major design decision, explain purpose, rationale, and alternatives
- Anna University regulations and curriculum data must be verified (not invented or claimed validated without evidence)

## Constraints

- **Accuracy**: Accuracy is more important than automatically filling every field — verified university regulations and curriculum data only
- **No silent errors**: Never silently overwrite previous academic results; never silently accept incorrect extraction; unclear matches require user confirmation
- **Unsupported regulations**: Clearly identify when a regulation or curriculum is unsupported or missing
- **Deterministic calculation**: Actual grade calculations done in code, not AI-generated guesses
- **Scope**: Initial scope limited to academic calculation and tracking; study notes/project generation explicitly excluded
- **Tech direction (proposed, not final)**: React + TypeScript frontend; Java + Spring Boot monolithic backend; PostgreSQL database; REST JSON APIs; Spring Security with Google OAuth 2.0/OIDC and email/password auth; PDF text extraction + OCR for document processing; browser localStorage for guest data; server-side file storage for registered users' marksheets; Git/GitHub version control

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| v1 scope: all departments, all Anna University regulations | User wants broad coverage from the start | — Pending (strategic; coverage must be validated per regulation before claiming support) |
| Marksheet import: automatic extraction + review/correction | Minimizes manual input; user confirms uncertain extraction before saving | Confirmed — Phase 1 (D-16 to D-33) |
| Tech stack: React/TS + Spring Boot monolith + PostgreSQL | User's proposed stack; supports full learning journey | Confirmed — Phase 1 |
| Guest vs registered data handling | Guest = localStorage; registered = PostgreSQL; auto-migrate on signup | Confirmed — Phase 1 (D-01 to D-04) |
| Calculation location | Frontend for guests (immediate); frontend+backend for registered (backend authoritative) | Confirmed — Phase 1 (D-08 to D-15) |
| Subject name visibility | Subject code always shown with full subject name | Confirmed — Mandatory global (D-21 to D-23) |

## Evolution

This document evolves at phase transitions and milestone boundaries.

**After each phase transition** (via `/gsd-transition`):
1. Requirements invalidated? → Move to Out of Scope with reason
2. Requirements validated? → Move to Validated with phase reference
3. New requirements emerged? → Add to Active
4. Decisions to log? → Add to Key Decisions
5. "What This Is" still accurate? → Update if drifted

**After each milestone** (via `/gsd-complete-milestone`):
1. Full review of all sections
2. Core Value check — still the right priority?
3. Audit Out of Scope — reasons still valid?
4. Update Context with current state

---
*Last updated: 2026-10-29 after initialization*
