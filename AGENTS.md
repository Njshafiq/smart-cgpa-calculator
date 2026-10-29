<!-- GSD:project-start source:PROJECT.md -->
## Project

**Smart CGPA Calculator & Academic Tracking Platform**

A web application for college students (initially Anna University, all departments and regulations) that eliminates manual SGPA/CGPA calculation. Students can import marksheets (PDF, scanned PDFs, images, screenshots), have subject codes/names/grades extracted with verified Anna University curriculum credit lookup, review and correct extracted data before saving, and track semester-wise academic history including backlogs and retakes. Supports guest usage via browser local storage and registered accounts via Google OAuth or email/password.

**Core Value:** Accurate, trustworthy SGPA/CGPA calculation using verified Anna University regulations and curriculum data — never guessing credits or calculation rules, and always requiring user confirmation when extraction or subject matching is uncertain.

### Constraints

- **Accuracy**: Accuracy is more important than automatically filling every field — verified university regulations and curriculum data only
- **No silent errors**: Never silently overwrite previous academic results; never silently accept incorrect extraction; unclear matches require user confirmation
- **Unsupported regulations**: Clearly identify when a regulation or curriculum is unsupported or missing
- **Deterministic calculation**: Actual grade calculations done in code, not AI-generated guesses
- **Scope**: Initial scope limited to academic calculation and tracking; study notes/project generation explicitly excluded
- **Tech direction (proposed, not final)**: React + TypeScript frontend; Java + Spring Boot monolithic backend; PostgreSQL database; REST JSON APIs; Spring Security with Google OAuth 2.0/OIDC and email/password auth; PDF text extraction + OCR for document processing; browser localStorage for guest data; server-side file storage for registered users' marksheets; Git/GitHub version control
<!-- GSD:project-end -->

<!-- GSD:stack-start source:STACK.md -->
## Technology Stack

Technology stack not yet documented. Will populate after codebase mapping or first phase.
<!-- GSD:stack-end -->

<!-- GSD:conventions-start source:CONVENTIONS.md -->
## Conventions

Conventions not yet established. Will populate as patterns emerge during development.
<!-- GSD:conventions-end -->

<!-- GSD:architecture-start source:ARCHITECTURE.md -->
## Architecture

Architecture not yet mapped. Follow existing patterns found in the codebase.
<!-- GSD:architecture-end -->

<!-- GSD:skills-start source:skills/ -->
## Project Skills

No project skills found. Add skills to any of: `.claude/skills/`, `.agents/skills/`, `.cursor/skills/`, `.github/skills/`, or `.codex/skills/` with a `SKILL.md` index file.
<!-- GSD:skills-end -->

<!-- GSD:workflow-start source:GSD defaults -->
## GSD Workflow Enforcement

Before using Edit, Write, or other file-changing tools, start work through a GSD command so planning artifacts and execution context stay in sync.

Use these entry points:
- `/gsd-quick` for small fixes, doc updates, and ad-hoc tasks
- `/gsd-debug` for investigation and bug fixing
- `/gsd-execute-phase` for planned phase work

Do not make direct repo edits outside a GSD workflow unless the user explicitly asks to bypass it.
<!-- GSD:workflow-end -->



<!-- GSD:profile-start -->
## Developer Profile

> Profile not yet configured. Run `/gsd-profile-user` to generate your developer profile.
> This section is managed by `generate-claude-profile` -- do not edit manually.
<!-- GSD:profile-end -->
