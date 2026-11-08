# Phase 3 — Production Readiness Implementation Plan
## Smart CGPA Calculator & Academic Tracking Platform

**Workspace:** `D:\ALL_Projects\CGPA-security`  
**Branch:** `feature/security-hardening`  
**Baseline Commit:** `1bf56f9b2458171e9a44b93cee9cc7c58c3a07b8` (Phase 2 Security Hardened)  
**Date:** November 2026  
**Status:** **PLANNING (Inspection & Architecture Review Only — Awaiting User Approval)**

---

## 1. Executive Summary & Current Implementation Status

### 1.1 Project Overview
The Smart CGPA Calculator is a full-stack academic tracking and calculation platform built for engineering students (initially Anna University, all regulations including 2017 & 2021). It features automated marksheet OCR/vision extraction, credit verification against verified university curriculum documents, semester tracking, backlog and arrear tracking, and deterministic half-up GPA/CGPA calculations.

### 1.2 Current Phase 1 & Phase 2 Baseline
- **Phase 1 (Core Capabilities & UI):** Complete academic workflow, guest mode calculation, marksheet upload and correction review, Anna University regulation lookup, cross-stack parity calculation engine.
- **Phase 2 (Security Hardening):** 11 security controls implemented and verified:
  - Startup enforcement of 256-bit JWT secret entropy (`JwtUtils`).
  - Magic-byte content validation for file uploads (`LocalFileStorageServiceImpl`).
  - Image decompression bomb protection (`SafeImageIoUtil`) and 20-page PDF limit.
  - Multi-endpoint thread-safe LRU rate limiting (`EndpointRateLimitInterceptor`, `ClientIpRateLimiter`).
  - Hardened password reset with HMAC-SHA-256 OTP hashing, cooldowns, request quotas, and pessimistic locking.
  - Reverse proxy IP-spoofing defense via Tomcat `RemoteIpValve` with CIDR filtering.
  - Complete HTTP security headers (CSP with Google GIS, HSTS, X-Frame-Options, Permissions-Policy).
  - Actuator exposure restricted to `health,info` with `show-details: never`.
  - Student data privacy consent disclosure for external AI vision OCR.
  - Jakarta Bean Validation constraints on academic DTOs.
  - Storage directory traversal prevention and user ownership boundary enforcement (IDOR mitigation).
  - Scoped npm override for `minimatch@11.0.5` resolving 7 frontend vulnerabilities.
- **Current Quality Metrics:**
  - Backend Test Suite: **170 / 170 tests passing** across 30 test classes (0 failures, 0 errors, 0 skipped).
  - Frontend Test Suite: **40 / 40 tests passing** (10 cross-stack parity tests + 30 feature audit tests).
  - Frontend Production Build: **Passes cleanly in ~13-14s** with zero errors.

---

## 2. Identified Problems, Gaps & Production Risks

A comprehensive inspection of the workspace identified the following gaps across configurations, infrastructure, databases, and operational requirements:

### Gap 1: Database Performance & Missing Foreign Key Indexes (High Priority)
- **Problem:** Flyway migrations V1 through V6 create tables and foreign keys, but lack explicit indexes on frequently joined/queried foreign key columns:
  - `marksheet_field_extractions(upload_id)`: Missing index causes a full table scan on every marksheet extraction view.
  - `subjects(semester_id)`: Missing index degrades semester detail retrieval.
  - `marksheet_uploads(user_id)`: Missing index degrades student marksheet history queries.
  - `password_reset_tokens(token, used, expires_at)`: In migration V6, `password_reset_tokens_token_key` was dropped to support hashed OTPs, eliminating the underlying unique B-tree index. Lookups by token now perform a full table scan.
  - `academic_revision_history(semester_id)`: Missing index degrades revision history lookups.
- **Risk:** Query latency spikes and connection pool starvation under production concurrent load.

### Gap 2: Connection Pool (HikariCP) & Database Hardening (High Priority)
- **Problem:** `application.yml` relies on default HikariCP parameters without explicit configuration for pool sizing, validation timeouts, connection leak detection, or SSL verification.
- **Risk:** Under heavy marksheet upload workloads (PDFBox/OCR processing holding database connections), connection pool exhaustion or silent socket leakage can occur.

### Gap 3: Missing Containerization (Docker) & Multi-Stage Builds (High Priority)
- **Problem:** The repository has no `Dockerfile`, `.dockerignore`, or `docker-compose.yml`.
  - Backend requires Java 21, native Tesseract-OCR binaries (`tessdata`), and system fonts (for Apache PDFBox rendering).
  - Frontend requires Node build tooling compiled to static Nginx assets.
- **Risk:** Deployment environment drift, missing native OCR libraries on host machines, and lack of reproducible container builds.

### Gap 4: Missing Production Reverse Proxy & Web Server Configuration (High Priority)
- **Problem:** Frontend currently relies on Vite dev-server proxy (`/api -> localhost:8080`). There is no production Nginx configuration for:
  - Serving static assets with gzip/brotli compression and long-term caching headers (`Cache-Control: public, max-age=31536000, immutable`).
  - Handling client-side SPA routing (`try_files $uri $uri/ /index.html`).
  - Reverse-proxying `/api/` to the backend container over internal network.
  - Rate limiting at the ingress layer (Nginx `limit_req_zone`).
- **Risk:** Routing errors on page refresh, performance degradation without asset caching, and exposed backend ports.

### Gap 5: Spring Boot Production Packaging & Graceful Shutdown (Medium Priority)
- **Problem:**
  - `server.shutdown: graceful` is not configured. Abrupt container termination terminates in-flight OCR jobs or calculation persistence.
  - `spring.servlet.multipart.max-file-size` (default 1MB) is not configured in `application.yml`, risking `MaxUploadSizeExceededException` for legitimate marksheet images up to 10MB.
  - Missing Kubernetes/Docker liveness and readiness probe endpoints (`/actuator/health/liveness`, `/actuator/health/readiness`).

### Gap 6: Automated CI/CD Pipeline (Medium Priority)
- **Problem:** No GitHub Actions workflow exists in `.github/workflows/`.
- **Risk:** Regressions or breaking changes in calculation logic, security headers, or tests can be merged without automated verification.

### Gap 7: Frontend Bundle Optimization (Medium Priority)
- **Problem:** Vite outputs a single monolithic JavaScript bundle (`index-*.js`, ~295 kB uncompressed). No vendor chunk splitting (`react`, `lucide-react`, etc.) is configured.
- **Risk:** Slower initial page load (FCP/LCP) on mobile and slower networks.

### Gap 8: Ephemeral File Storage Cleanup & Background Retention (Medium Priority)
- **Problem:** Guest marksheet uploads are stored in `uploads/marksheets/guest/`. While some are deleted post-extraction, failed runs or abandoned guest sessions leave orphaned files on disk.
- **Risk:** Unbounded disk storage growth over time.

### Gap 9: Documented Residual Vulnerabilities from Phase 2 (Medium / Informational)
- **Problem:**
  - `vite@5.4.21` (High, GHSA-587h-7wmj-h5pm) and `esbuild@0.21.5` (Moderate, GHSA-67mh-4wv8-2f99) exist in frontend dev dependencies.
  - OWASP Dependency-Check full NVD cache synchronization requires ~25 minutes without an enterprise API key.
- **Risk:** Dev-only impact with zero production runtime exposure, but requires ongoing tracking and isolation.

---

## 3. Recommended Solutions & Task Breakdown

### Area A: Database & Flyway Hardening (Task A1 - A3)
- **Task A1: Migration V7 for Performance & Foreign Key Indexes**
  - Add `CREATE INDEX IF NOT EXISTS idx_subjects_semester_id ON subjects(semester_id);`
  - Add `CREATE INDEX IF NOT EXISTS idx_marksheet_uploads_user_id ON marksheet_uploads(user_id);`
  - Add `CREATE INDEX IF NOT EXISTS idx_marksheet_field_extractions_upload_id ON marksheet_field_extractions(upload_id);`
  - Add `CREATE INDEX IF NOT EXISTS idx_password_reset_tokens_token ON password_reset_tokens(token);`
  - Add `CREATE INDEX IF NOT EXISTS idx_academic_revision_history_semester_id ON academic_revision_history(semester_id);`
  - Add composite index `CREATE INDEX IF NOT EXISTS idx_curriculum_subjects_code_sem ON curriculum_subjects(subject_code, semester_number);`
- **Task A2: HikariCP Production Tuning**
  - Configure pool parameters in `application.yml`:
    ```yaml
    spring.datasource.hikari:
      maximum-pool-size: ${DB_POOL_MAX_SIZE:15}
      minimum-idle: ${DB_POOL_MIN_IDLE:5}
      idle-timeout: 300000
      max-lifetime: 1800000
      connection-timeout: 20000
      leak-detection-threshold: 30000
    ```
- **Task A3: Automated Backup & Recovery Script**
  - Provide a standalone POSIX/PowerShell backup script utilizing `pg_dump` with custom compressed format (`-Fc`) and retention pruning (keep last 14 days).

### Area B: Server, Network & Containerization (Task B1 - B4)
- **Task B1: Multi-Stage Backend Dockerfile**
  - Stage 1: Build using Maven and Eclipse Temurin 21.
  - Stage 2: Runtime using Eclipse Temurin 21 JRE, installing `tesseract-ocr`, `tesseract-ocr-eng`, `fontconfig`, and standard font packages (`msttcorefonts` or `fonts-dejavu`) for PDFBox font support.
  - Security: Run as dedicated non-root user `appuser:appgroup`.
  - Healthcheck: Curl `/actuator/health/liveness`.
- **Task B2: Multi-Stage Frontend Dockerfile & Production Nginx Config**
  - Stage 1: Build using Node 20/22 alpine (`npm run build`).
  - Stage 2: Runtime using Nginx alpine.
  - Include custom `nginx.conf`:
    - Gzip compression for html, css, js, json.
    - Security headers (X-Content-Type-Options, X-Frame-Options, Referrer-Policy, CSP).
    - Cache-Control: `no-cache` on `index.html`; `max-age=31536000, immutable` on `/assets/*`.
    - SPA client routing fallback: `try_files $uri $uri/ /index.html;`.
    - Proxy `/api/` to backend service with `X-Forwarded-For` and `X-Forwarded-Proto` forwarding.
- **Task B3: Orchestrated Production Docker Compose (`docker-compose.prod.yml`)**
  - Services: `frontend` (Nginx, port 80/443), `backend` (Spring Boot, internal port 8080), `database` (PostgreSQL 16 alpine, private volume), and optional `redis` (for distributed rate limiting if enabled).
  - Health dependencies: Backend waits for database healthy status (`service_healthy`).
  - Dedicated private network: Backend and database are not exposed on host interfaces; only Nginx port 80/443 is published.
- **Task B4: Ingress Rate Limiting at Nginx Level**
  - Implement Nginx `limit_req_zone` for `/api/auth/` and `/api/marksheet/` to provide gateway-level protection matching the single-instance backend rate limiter.

### Area C: Application Configuration & Observability (Task C1 - C3)
- **Task C1: Spring Boot Production Hardening in `application.yml`**
  - Enable graceful shutdown:
    ```yaml
    server:
      shutdown: graceful
    spring:
      lifecycle:
        timeout-per-shutdown-phase: 20s
      servlet:
        multipart:
          max-file-size: 10MB
          max-request-size: 15MB
    ```
  - Enable Actuator Health Probes:
    ```yaml
    management:
      endpoint:
        health:
          probes:
            enabled: true
      health:
        livenessstate:
          enabled: true
        readinessstate:
          enabled: true
    ```
- **Task C2: Scheduled Orphan File Cleanup Task**
  - Add a lightweight Spring `@Scheduled` or startup task that purges files in `uploads/marksheets/guest/` older than 24 hours to prevent storage exhaustion.
- **Task C3: Structured Logging & Monitoring Support**
  - Configure production log format with timestamps, thread IDs, client IP audit trails, and correlation IDs for request tracking.

### Area D: Frontend Optimization & Build Hardening (Task D1 - D2)
- **Task D1: Rollup Vendor Chunking in `vite.config.ts`**
  - Configure `manualChunks` to split large third-party dependencies:
    ```typescript
    build: {
      rollupOptions: {
        output: {
          manualChunks: {
            'vendor-react': ['react', 'react-dom'],
            'vendor-icons': ['lucide-react'],
          },
        },
      },
    }
    ```
  - Verify build produces smaller, parallelizable chunks with zero breaking changes.
- **Task D2: Production Environment Profile (`.env.production`)**
  - Provide production frontend build environment template.

### Area E: GitHub Actions CI/CD Pipeline (Task E1)
- **Task E1: Comprehensive Multi-Job Workflow (`.github/workflows/ci.yml`)**
  - **Job 1 (Backend Verification):** Java 21 setup, Maven dependency caching, `mvn test` execution (170 tests), surefire test reporting.
  - **Job 2 (Frontend Verification):** Node 20 setup, npm cache, `npm test` (40 parity & feature tests), `npm run build`.
  - **Job 3 (Calculation Parity & Integrity Guard):** Cross-check cross-stack parity vectors; fail pipeline if discrepancies occur.
  - **Job 4 (Security Audit & Linting):** Run `npm audit`, dependency scan, and Dockerfile linting (Hadolint).

---

## 4. Task Prioritization Matrix

| Task ID | Task Description | Priority | Risk if Omitted | Est. Effort |
|---|---|---|---|---|
| **A1** | Flyway Migration V7 (Missing FK Indexes) | **Critical** | DB table scans on every marksheet/subject query under load | Small |
| **A2** | HikariCP Connection Pool Configuration | **High** | Connection leaks and pool exhaustion during OCR spikes | Small |
| **B1** | Multi-Stage Backend Dockerfile (Temurin 21 + Tesseract + Fonts) | **Critical** | Cannot run or deploy backend in standardized container | Medium |
| **B2** | Multi-Stage Frontend Dockerfile & Production Nginx Config | **Critical** | SPA routing broken on refresh; no static asset caching | Medium |
| **B3** | Production Docker Compose (`docker-compose.prod.yml`) | **High** | Manual, error-prone deployment and uncoordinated services | Medium |
| **B4** | Nginx Ingress Rate Limiting | **High** | Distributed DoS bypassing single-instance rate limits | Small |
| **C1** | Graceful Shutdown & Multipart Limits in `application.yml` | **High** | Abrupt job termination; 1MB file upload failure on large scans | Small |
| **C2** | Scheduled Orphan Guest File Purge Task | **Medium** | Unbounded disk storage growth from abandoned uploads | Small |
| **C3** | Production Logging & Actuator Liveness/Readiness Probes | **Medium** | Container orchestrator cannot detect stuck instances | Small |
| **D1** | Vite Bundle Optimization & Vendor Chunking | **Medium** | Monolithic bundle slow to load on mobile connections | Small |
| **E1** | GitHub Actions CI/CD Workflow (`ci.yml`) | **High** | Regressions undetected before deployment | Medium |
| **A3** | PostgreSQL Automated Backup & Recovery Script | **Medium** | Data loss risk in event of container volume failure | Small |

---

## 5. Implementation Sequence & Task Dependencies

```
[Phase 2 Baseline Verified]
        │
        ├──> [Stage 1: Database & Configuration Hardening]
        │         ├── Task A1: Flyway Migration V7 (Indexes)
        │         ├── Task A2: HikariCP Configuration
        │         └── Task C1: Graceful Shutdown & Multipart Limits
        │
        ├──> [Stage 2: Containerization & Web Server Architecture]
        │         ├── Task B1: Backend Multi-Stage Dockerfile (JRE + Tesseract + Fonts)
        │         ├── Task B2: Frontend Multi-Stage Dockerfile (Nginx + Cache Headers + SPA Routing)
        │         ├── Task B3: Production Docker Compose (`docker-compose.prod.yml`)
        │         └── Task B4: Nginx Gateway Rate Limiting Configuration
        │
        ├──> [Stage 3: Performance, Observability & Cleanup]
        │         ├── Task D1: Vite Rollup Manual Chunks
        │         ├── Task C2: Scheduled Orphan File Cleanup Task
        │         ├── Task C3: Actuator Liveness/Readiness Probes & Structured Logging
        │         └── Task A3: PostgreSQL Backup & Recovery Script
        │
        └──> [Stage 4: CI/CD Automation & Final Verification]
                  ├── Task E1: GitHub Actions CI Pipeline (`ci.yml`)
                  └── Final Regression Verification (Backend 170/170, Frontend 40/40, Parity 10/10)
```

---

## 6. Testing & Acceptance Criteria

Every Phase 3 deliverable must pass strict acceptance gates:

1. **Academic Calculation Zero-Regression Gate:**
   - All 10 cross-stack calculation parity vectors in `shared/test-vectors/cross_stack_parity.json` must continue passing with **0.00 discrepancy**.
   - Anna University 2017 & 2021 regulation rules, grade point tables, and credit formulas must remain unchanged.
2. **Backend Test Gate:**
   - All **170 existing backend tests** must pass without modifications to test assertions.
   - Any new tests added for migration V7, orphan cleanup, or health probes must pass cleanly.
3. **Frontend Test & Build Gate:**
   - All **40 frontend tests** must pass (`npm test`).
   - `npm run build` must succeed without warnings or errors.
   - Chunked assets (`vendor-react`, `vendor-icons`, `index`) must properly load and render the UI.
4. **Containerization & Deployment Gate:**
   - Backend container must start up cleanly without network access to external package registries.
   - Tesseract OCR must successfully initialize using local tessdata (`tessdata/eng.traineddata`).
   - PDFBox must build font cache without missing font errors.
   - Non-root user permissions must be verified inside the containers (`id -u` != 0).
   - Nginx must correctly serve static files, gzip compress text/js/css, return `index.html` for deep SPA routes (e.g. `/dashboard`), and forward `/api/` calls to the backend.
5. **Database Migration Gate:**
   - Flyway migration V7 must apply cleanly to PostgreSQL without locking table writes or dropping existing data.
   - Index existence must be verified via `pg_indexes`.
6. **Security & Secrets Gate:**
   - Zero secrets, API keys, or database credentials hardcoded into Dockerfiles or repository files.
   - `.dockerignore` and `.gitignore` must exclude all `.env`, `node_modules`, `target`, `dist`, and credentials.

---

## 7. Deployment Recommendations & Topologies

### Recommended Deployment: Multi-Container Docker Compose with Nginx Reverse Proxy
For standard production deployment on a single cloud VM (e.g. AWS EC2, DigitalOcean Droplet, Hetzner, or GCP Compute Engine):

```
             ┌────────────────────────────────────────────────────────┐
             │                     Public Internet                    │
             └───────────────────────────┬────────────────────────────┘
                                         │ HTTPS (Port 443) / HTTP (Port 80)
                                         ▼
             ┌────────────────────────────────────────────────────────┐
             │                   Nginx Reverse Proxy                  │
             │  - TLS Termination (Let's Encrypt / Certbot)           │
             │  - Ingress Rate Limiting (limit_req)                   │
             │  - Static Asset Delivery (Cache-Control: immutable)    │
             │  - Gzip / Brotli Compression                           │
             │  - SPA Deep Routing (try_files -> index.html)          │
             └───────────┬────────────────────────────────┬───────────┘
                         │                                │
            Static Files │                        Proxy   │ http://backend:8080/api/
           (Volume Mount)│                                │
                         ▼                                ▼
             ┌───────────────────────┐        ┌───────────────────────┐
             │   frontend container  │        │   backend container   │
             │      (Nginx alpine)   │        │ (Temurin 21 JRE headless│
             └───────────────────────┘        │  + Tesseract OCR)     │
                                              └───────────┬───────────┘
                                                          │ PostgreSQL JDBC
                                                          │ (Internal Docker Network)
                                                          ▼
                                              ┌───────────────────────┐
                                              │   database container  │
                                              │ (PostgreSQL 16 alpine)│
                                              │  Volume: pgdata       │
                                              └───────────────────────┘
```

### Alternative Managed Cloud Target (Cloud Run / AWS ECS)
- Frontend deployed to Cloud Storage / S3 + CloudFront CDN.
- Backend container deployed to Cloud Run / AWS ECS Fargate with CPU auto-scaling.
- Database on Cloud SQL / AWS RDS PostgreSQL with automated daily snapshots.

---

## 8. Summary of Documented Residual Risks from Phase 2

1. **Frontend Dev Tooling Advisories:**
   - `vite <=6.4.3` (GHSA-587h-7wmj-h5pm) & `esbuild <=0.24.2` (GHSA-67mh-4wv8-2f99) are dev-dependency advisories affecting the local development server only. They have zero production runtime impact because Vite compiles static assets (`dist/`), where neither Vite's dev server nor `launch-editor` runs.
2. **Backend Scanners & Air-Gapped Environments:**
   - OWASP Dependency-Check requires either an enterprise NVD API key or pre-seeded database to avoid rate limits. In CI, Google's OSV batch API or Trivy container scanning provides instantaneous vulnerability scanning without 25-minute NVD downloads.
3. **Single-Instance Rate Limiting:**
   - Single-instance protection via `ClientIpRateLimiter` is active and verified. Gateway-level rate limiting in Nginx (`limit_req_zone`) is planned in Phase 3 Task B4 to enforce rate limits prior to any horizontal scaling.

---

## 9. Next Steps & Approval Gate

The implementation plan is documented in [`PHASE-3-PLAN.md`](file:///d:/ALL_Projects/CGPA-security/PHASE-3-PLAN.md). 
No production code or configurations have been altered. 

Please review the plan and indicate when you are ready to approve beginning implementation of Stage 1.

