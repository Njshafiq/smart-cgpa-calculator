# Plan 01-01: Architecture Foundation, Database Schema, Student Profile & Authentication Engine Summary

## Overview
Successfully implemented and verified Phase 1 of the Smart CGPA Calculator platform. Phase 1 provides the modular monolithic Spring Boot foundation, PostgreSQL Flyway migrations (covering universities, departments, curriculum hierarchy, users, student academic details, marksheets, field extractions, semesters, subject attempts, and revision history), Spring Security with stateless JWT and Google OAuth2 exchange, self-service password recovery, and verified row-level tenant data isolation.

## Tasks Completed

1. **Build Systems & Flyway Database Migrations**:
   - Implemented `backend/pom.xml` with Spring Boot 3.3.4, Spring Data JPA, PostgreSQL driver, Flyway, Spring Security, jjwt, PDFBox, and Tess4J.
   - Configured `application.yml` (production PostgreSQL with Flyway) and `application-test.yml` (isolated H2 runtime for tests).
   - Created migrations:
     - `V1__initial_schema.sql`: Base tables for users, marksheets, semesters, subjects, revision history.
     - `V2__password_reset_tokens.sql`: Password reset tokens table.
     - `V3__curriculum_and_attempts_hierarchy.sql`: Tables for universities, departments, curriculum versions, curriculum subjects, marksheet field extractions, and academic profile columns on users.
   - Created all JPA entities and Spring Data JPA repositories:
     - `UserEntity`, `PasswordResetTokenEntity`, `MarksheetUploadEntity`, `SemesterEntity`, `SubjectEntity`, `AcademicRevisionHistoryEntity`, `UniversityEntity`, `DepartmentEntity`, `CurriculumVersionEntity`, `CurriculumSubjectEntity`, `MarksheetFieldExtractionEntity`.
     - Verified via `RepositoryIntegrationTest`.

2. **Spring Security, JWT & User Registration/Login with Academic Details**:
   - Implemented `JwtUtils` generating and validating HS256 JWT tokens with User UUID claim and 24-hour expiration.
   - Configured `JwtAuthFilter` and `SecurityConfig` with stateless session management.
   - Implemented `AuthService` and `AuthServiceImpl` with duplicate email check, BCrypt password hashing, and Google OAuth2 token exchange (`/api/auth/google`).
   - Registration captures student academic details (university, college, department, regulation, admission year, register number) with **zero mobile phone requirement** (`AUTH-02`).
   - Handled duplicate email registrations via `GlobalExceptionHandler` returning RFC 7807 `409 Conflict`.
   - Verified via `AuthControllerTest`.

3. **Self-Service Password Recovery Workflow**:
   - Implemented `PasswordResetService` and `PasswordResetServiceImpl` generating a secure cryptographic token with strict 15-minute expiration (`AUTH-03`).
   - Token verification updates the BCrypt password hash and invalidates the token.
   - Verified via `PasswordResetServiceTest`.

4. **Row-Level Tenant Data Isolation Security Checks**:
   - Implemented `SecurityUtils.getCurrentUserId()` extracting the student UUID from the Spring Security context.
   - Implemented `AcademicRecordController` with `SemesterResponseDto` serialization:
     - `GET /api/records/semesters`: Returns only the authenticated student's semesters.
     - `GET /api/records/semesters/{id}`: Enforces row-level ownership. If User B attempts to access User A's record, returns **HTTP 403 Forbidden** (`AUTH-05`).
   - Verified via `DataIsolationSecurityTest`.

## Verification Evidence
Execution command:
```powershell
mvn -f backend/pom.xml test -Dtest=AuthControllerTest,PasswordResetServiceTest,DataIsolationSecurityTest,RepositoryIntegrationTest
```
**Results:** `BUILD SUCCESS` — 8 tests run, 0 failures, 0 errors, 0 skipped.
- `AuthControllerTest` (3 tests passed)
- `PasswordResetServiceTest` (1 test passed)
- `DataIsolationSecurityTest` (2 tests passed: blocks User B with 403, allows User A with 200)
- `RepositoryIntegrationTest` (2 tests passed: user entity and university entity persistence)

## Status Update
- Phase 1: Completed & Verified.
- Implementation Progress: 1/6 Phases (16.7%).

