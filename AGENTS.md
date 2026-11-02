<!-- GSD:project-start source:PROJECT.md -->
## Project

**Smart CGPA Calculator & Academic Tracking Platform**

A full-stack, dependable web platform tailored for engineering college students (initially Anna University, all regulations including 2017 & 2021) that eliminates manual, error-prone SGPA/CGPA calculation.

Students can import marksheets (digital PDFs, scanned images, photos), have subject codes, full subject names, and grades extracted with automated credit verification, review and modify extracted data prior to persistence, and maintain a complete semester-by-semester academic history including backlogs, arrear clearance, and retakes.

**Core Value:** Accurate, trustworthy SGPA/CGPA calculations using verified university curriculum standards — never guessing credits or calculation formulas, and requiring clear user confirmation whenever extraction is ambiguous.

### Constraints
- **Deterministic Calculation**: Calculations are strictly implemented in verified application code with exact half-up rounding (2 decimal places).
- **Subject Visibility (Rule D-21)**: Wherever a subject code is rendered, its complete subject name must accompany it (`[code] — [name]`).
- **No Silent Overwrites**: Academic results must never be silently overwritten or modified without explicit user approval.
- **Tenant Isolation**: Student records are strictly partitioned by authenticated user ID (HTTP 403 on cross-tenant access).
- **Guest Mode**: Guest students can calculate SGPA/CGPA and parse marksheets locally in browser `localStorage` without forced login or phone number requirement.
<!-- GSD:project-end -->

<!-- GSD:stack-start source:STACK.md -->
## Technology Stack
- **Frontend**: React 18, TypeScript, Vite, Tailwind CSS, Lucide icons.
- **Backend**: Java 21, Spring Boot 3.3+, Spring Security, Flyway, Apache PDFBox, Tess4J OCR.
- **Database**: PostgreSQL (production), H2 (in-memory test isolation).
<!-- GSD:stack-end -->

<!-- GSD:conventions-start source:CONVENTIONS.md -->
## Conventions
- Half-up rounding to two decimal places for all GPA calculations.
- Clean DTO separation from JPA entities.
- Zero credential hardcoding; externalized via environment variables.
<!-- GSD:conventions-end -->

<!-- GSD:workflow-start source:GSD defaults -->
## GSD Workflow Enforcement
Use these entry points:
- `/gsd-plan-phase <number>` for planning a phase.
- `/gsd-execute-phase <number>` for executing plans.
- `/gsd-progress` to inspect project status.
<!-- GSD:workflow-end -->

