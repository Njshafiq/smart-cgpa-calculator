# Smart CGPA — Extraction, Arrear & Live-Site Startup Fixes

**Date:** 19 December 2026
**Where:** Prepared in a staging copy of `Njshafiq/smart-cgpa-calculator` (base commit `e7a84ec`), for branch `fix/extraction-arrear-parse` at the owner's request so it can be experienced/tested via Render branch deploy + Vercel preview. `main` must not be modified or merged without testing; nothing was deployed by Muse.
**Source report:** `~/workspace/smart-cgpa-report/extraction-arrear-report.md` (findings F1–F32)
**Patch:** `~/workspace/smart-cgpa-report/smart-cgpa-fixes.patch` (original vs this copy, excluding `node_modules/`, `target/`, `dist/`, `.git/`)

> ⚠️ **Live site first:** The backend returning HTTP 503 `x-render-routing: hibernate-wake-error` means the Render service is asleep-and-failing-to-wake, crash-looping, OOM-killed, or suspended. **These code fixes alone will not revive a suspended service, a failed build, or a crash caused by missing Render env vars.** Nothing was deployed. See "Render dashboard checklist" below — that part only you can do.

---

## 1. Arrear save + CGPA rule + review gating (F1, F2, F10, F13)

### F1 — Authenticated save no longer drops arrear subjects
- **Files:** `frontend/src/components/marksheet/ReviewCorrection.tsx`, `frontend/src/utils/calculator.ts` (new helpers `groupArrearsByOriginalSemester`, `mergeArrearSubjects`)
- **What changed:** No backend/API change needed. The existing `GET /api/records/semesters` returns all semesters with subjects and `POST /api/records/semesters` overwrites one semester. The frontend now groups extracted arrears by `originalSemester`, fetches existing records first (aborts with an error instead of dropping arrears if the fetch fails), merges each group into that semester's existing subjects (preserving its other subjects, recomputing its SGPA), POSTs each group, then the current semester. Arrears whose original semester equals the current semester merge into the current payload. Partial failure: all groups are attempted, the error lists saved vs failed semesters/codes, and success is not reported; retry is safe because merging dedupes the same attempt. The 401/no-token guest fallback also saves arrears now (it dropped them too).
- **Why:** Previously the logged-in payload contained only current-semester rows, so a cleared arrear shown in review was permanently lost on save.
- **Limitation:** Each semester save is transactional (`@Transactional`), but the multi-group save is not one transaction; partial-failure surfacing is the mitigation.

### F2 — One CGPA rule everywhere
- **Files:** `backend/.../service/impl/CalculationServiceImpl.java`, `backend/.../service/impl/AcademicRecordServiceImpl.java`, `frontend/src/utils/backlogTracker.ts`
- **Rule (now identical in frontend, backend calculate, backend stored CGPA):** latest attempt per normalized subject code; pending arrear credits stay in the denominator at 0 points; retaken credits counted **once**. "Latest" = ascending semester order, then stored/item order within a semester (documented in code). Audit/zero-credit rows are ignored and don't erase an earlier credited attempt. Code-less rows: backend counts each once (stored records always have codes, so no practical divergence from the frontend, which skips them).
- **Why:** Backend previously summed every attempt row (failed 0 + cleared grade, credits twice), frontend counted latest only, spec said passed-only — three different CGPAs for the same student.

### F10 — Guest arrear merge no longer mislabels failures
- **Files:** `frontend/src/utils/calculator.ts` (`arrearStatusForGrade`, `mergeArrearSubjects`), `frontend/src/utils/backlogTracker.ts`, `backend/.../service/impl/AcademicRecordServiceImpl.java` (`isCleared` derivation)
- **What changed:** Status is derived from the new grade — `CLEARED` only on a pass, otherwise `PENDING` — in the shared merge used by guest and authenticated paths. Prior attempts are preserved in an `attempts` array (guest localStorage persists it; the backend DTO has no attempts field, so authenticated saves carry the summary via `attemptNumber`/`isBacklog`/`isCleared` only — server-side attempt history remains a data-model limitation). Backend no longer labels first-attempt passes or failed attempts as `isCleared`. Unknown original semester still falls back to the previous semester, but now triggers the F13 confirmation below (no picker UI added).

### F13 — Save gating for uncertain rows
- **Files:** `frontend/src/components/marksheet/ReviewCorrection.tsx`, `frontend/src/utils/calculator.ts` (`REVIEW_CONFIDENCE_THRESHOLD`, `rowsNeedingConfirmation`)
- **What changed:** Per-row threshold 0.85 (same value as the backend `needsManualReview` mean cutoff, applied per row so one bad grade can't average away). Saving requires an explicit confirm dialog listing each flagged row (`CODE — Name: reasons`) when `needsConfirmation`, confidence < 0.85, or an arrear has an unknown original semester; the same list shows in an amber banner. Cancelling aborts the save.

## 2. Extraction correctness (F3, F4/F7, F13/F22, F19, F21)

### F3 — Repeat subject codes are kept, not silently dropped
- **Files:** `backend/.../service/impl/MarksheetExtractionServiceImpl.java`, `backend/.../service/extractor/GenericLayoutAgnosticExtractor.java`
- **What changed:** Removed code-only `seenCodes` dropping in all four primary parsing strategies and the generic extractor. Only exact duplicates (same code + grade + arrear flag + originalSemester) are deduped; repeat codes in another section or with another grade are kept as separate observations and flagged `needsConfirmation` with a reason. The generic extractor now tracks current/arrear sections and carries `isArrear`/`originalSemester` into the DTO. The Anna row grade token was tightened to known grades — previously `... Data Science RA Fail` parsed the grade as "Science" and the RA row was silently dropped.

### F4/F7 — Multi-page OCR/Vision and merge instead of replacement
- **File:** `backend/.../service/impl/MarksheetExtractionServiceImpl.java`
- **What changed:** Scanned-PDF OCR processes all pages up to `maxPdfPages` (was 3). Vision runs per page (provider API is single-image) up to `maxPdfPages`, and results are merged: OCR rows Vision didn't return are kept, agreeing rows add nothing, grade conflicts for the same code flag the OCR row with both grades in the reason, Vision-only rows are appended flagged. Wholesale replacement by row count is gone. Vision page truncation adds an extraction warning and forces manual review.
- **Note:** Multi-page Vision can mean up to `maxPdfPages` provider calls on a long PDF when Vision triggers — bounded by existing config, but watch cost/latency.

### F21 — Semester detection
- **Files:** `backend/.../service/extractor/AcademicDocumentDetector.java`, `MarksheetExtractionServiceImpl.java`
- **What changed:** Rewrote `detectSemesterNumber`: longest-match, word-boundary roman numerals (II–VIII no longer collapse to Semester 1), word/ordinal/digit forms, explicit "current semester" heading wins, otherwise first non-arrear heading wins; arrear/backlog/supplementary mentions can't override the document semester. Removed a digit-only fallback regex that could reintroduce arrear-semester picks; a Vision semester is adopted only if no semester was detected from text.
- **Limitation:** Semester still defaults to 1 in the result DTO when undetected (returning null would change the API contract); detection itself no longer picks wrong semesters.

### F19 — No fabricated subjects
- **File:** `MarksheetExtractionServiceImpl.java` (+ 3 existing tests updated)
- **What changed:** Removed fabricated fallback subjects/register number for `dummy`/`sample`/`sem1_marksheet` filenames. Empty OCR now returns empty subjects + manual review (Vision may still run). A real user file named `sample.pdf` can no longer return invented Semester 1 subjects.

### F13/F22 — Confidence honesty (backend)
- **Files:** `backend/.../service/resolver/impl/AcademicDataResolverImpl.java`, `backend/.../service/impl/ConfidenceEvaluatorImpl.java`, generic extractor / primary parser name checks
- **What changed:** Vision rows start at 0.60 confidence with `needsConfirmation=true` and a "not cross-checked" reason (was hard-coded 0.90, unflagged). The resolver preserves prior `needsConfirmation` and appends reasons instead of overwriting them; name-only code suggestions flag confirmation; an exact code match with a clearly mismatched extracted name (no shared significant word) flags confirmation showing both names. Resolver confidence is `min(extracted, evaluator)` so it never raises confidence. Confidence evaluator: verified zero credits score normally; missing/negative/>10 credits flag confirmation.
- **Limitation:** The Vision DTO schema has no table/section/originalSemester fields, so Vision rows still default `isArrear=false` — they're now flagged for confirmation instead of being trusted, and merge conflicts are surfaced.

## 3. Live-site startup failure (Render 503 `hibernate-wake-error`)

The 503 is generated by Render's edge before the request reaches the app: the instance is asleep-and-failing-to-wake, crash-looping, OOM-killed, or suspended. Ranked code-side causes found:

1. **Missing/short required secrets → instant startup crash.** `APP_JWT_SECRET` defaults empty and `JwtUtils` throws if missing/<32 bytes; `APP_AUTH_PASSWORD_RESET_HMAC_SECRET` defaults empty and `PasswordResetServiceImpl` (`@PostConstruct`, non-dev) throws if <32 chars. Either missing in Render = crash loop = wake error, buried as bean-creation stack traces.
2. **Missing/malformed `DATABASE_URL` → silent localhost fallback → connection-refused crash.** Datasource defaulted to localhost (with a hardcoded default password). The old `DatabaseUrlEnvironmentPostProcessor` silently ignored unrecognized `DATABASE_URL` forms and could embed credentials into an unparseable JDBC URL. Flyway + `ddl-auto: validate` run at startup; migration failure, checksum drift, Flyway through Neon's pooled endpoint without `DATABASE_URL_UNPOOLED`, or Neon cold-start without connect retries can also kill/hang startup.
3. **OOM on 512MB free tier.** Dockerfile had no JVM memory flags (default heap ~128MB if cgroup-visible, host-sized → OOM-kill if not). Spring Boot + Hibernate + PDFBox/Tesseract + Gemini base64 easily exceeds that. Hikari pool 10/2 with 60s max-lifetime churn and Tomcat's default 200 threads added pressure.
4. **Health path marking a live app dead.** Plain `/actuator/health` includes the DB indicator, so a DB/Neon hiccup returns 503 even when the process is up. Port binding itself was correct (`$PORT`, `0.0.0.0`).
5. **Verified degrade-safe (not startup killers):** Gemini key empty, Google client-id empty, mail host empty, lazy OCR, curriculum PDF/JSON loading, upload-dir creation. **CORS** would break the browser after wake if `APP_CORS_ALLOWED_ORIGINS` is unset (default is localhost-only) — not the cause of the curl-level 503, but required for the Vercel frontend.
6. **Parser bugs fixed:** literal `+` in DB passwords was decoded to a space; decoding userinfo before splitting broke encoded `:` in passwords; Neon's `channel_binding` is ignored by pgJDBC (correct name `channelBinding`; ignored ≠ fatal); IPv6 hosts lost brackets; `sslmode=require` was forced even for localhost.

### Changes
- **`backend/Dockerfile`** — entrypoint now `exec java -XX:MaxRAMPercentage=65 -XX:InitialRAMPercentage=40 -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true … $JAVA_OPTS -jar app.jar` (`JAVA_OPTS` last so Render env can override); `MALLOC_ARENA_MAX=2` for native Tesseract allocations.
- **`backend/src/main/resources/application.yml`** — Hikari defaults 5 max / 1 min-idle, max-lifetime 300s, connection-timeout 30s (Neon cold start); Flyway `connect-retries: 3` (5s interval); SMTP timeouts 10s; Tomcat threads max 50 / min-spare 5; explicit health groups (`liveness: livenessState` only, `readiness: readinessState,db`, details never shown); **removed the hardcoded default datasource password** (now `${SPRING_DATASOURCE_PASSWORD:}` — local dev must set the env var or `DATABASE_URL`; test profile uses H2 and is unaffected).
- **`backend/.../config/DatabaseUrlEnvironmentPostProcessor.java`** — rewritten parser (quotes tolerated, scheme normalization, split-then-percent-decode preserving `+`/`%3A`, `channel_binding`→`channelBinding`, sslmode only for remote hosts, IPv6 brackets). Malformed/unsupported `DATABASE_URL`/`DATABASE_URL_UNPOOLED` **fails fast naming the variable** (never the value). On Render (detected via platform env), missing DB URL / `APP_JWT_SECRET` (<32B) / `APP_AUTH_PASSWORD_RESET_HMAC_SECRET` (<32 chars) fails fast with one clear message before Flyway/Hibernate timeouts; missing optional vars log `[WARN] Smart CGPA startup config: …` and degrade.
- **`backend/.../security/JwtUtils.java`** — fail-fast messages point to Render → Environment → `APP_JWT_SECRET`. No default secret added.
- **`EmailServiceImpl.java` / `GeminiVisionProvider.java` / `SafeTesseract.java`** — optional integrations log WARN and degrade instead of failing silently or killing startup; invalid `GEMINI_TIMEOUT ≤ 0` falls back to 30s with WARN.
- **`frontend/src/config/api.ts`** — `fetchWithWakeRetry`: retries only 502/503/504 + network errors, backoff 2/4/7/10/14/18/20s (~75s + request time), `onRetry` callback, clear final message.
- **`frontend/src/components/marksheet/MarksheetUploader.tsx`** — guest `parse-guest` auto-retries with "Server is waking up — retrying…" shown per queue item (fresh FormData per attempt; also fixes FormData reuse in the 401→guest fallback). **Authenticated `/upload` is deliberately not auto-retried** (a 502/504/network drop can occur after the server stored the upload; re-POSTing could duplicate records) — it shows the clear wake message + a labelled manual **Retry** button.

### Env vars to verify in Render (names only)
- **Required (app will not start without):** `DATABASE_URL` (Neon pooled) *or* `SPRING_DATASOURCE_URL` + `SPRING_DATASOURCE_USERNAME` + `SPRING_DATASOURCE_PASSWORD`; `APP_JWT_SECRET` (≥32 bytes); `APP_AUTH_PASSWORD_RESET_HMAC_SECRET` (≥32 chars); `APP_CORS_ALLOWED_ORIGINS` (exact Vercel origin, no trailing slash — required for browser use).
- **Strongly recommended:** `DATABASE_URL_UNPOOLED` (Neon direct connection, for Flyway).
- **Optional (feature degrades, app boots):** `GEMINI_API_KEY`, `GEMINI_MODEL`, `GEMINI_TIMEOUT`, `GOOGLE_CLIENT_ID`, `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `SPRING_MAIL_FROM`.
- **Do not set:** `PORT` (Render injects it). Optional tuning: `JAVA_OPTS`, `DB_POOL_*`, `SERVER_TOMCAT_THREADS_MAX`. On Vercel: `VITE_API_BASE_URL` must be the Render backend URL (rebuild after changing).

### Render dashboard checklist (only you can do this)
1. Service top status: **Suspended?** A suspended free service will not wake regardless of code — resume/upgrade first. Note instance type (Free = 512MB, sleeps after ~15 min idle; first wake ~50s+ is normal).
2. **Events/Deploys:** did the latest deploy succeed, or fail at build (Maven/apt tesseract) vs runtime crash-loop? Check deployed commit/branch and that Root Directory / Dockerfile path point at `backend/`.
3. **Logs** (deploy + runtime), search for: `cannot start on Render` (new fail-fast, names the missing var), `APP_JWT_SECRET`, `APP_AUTH_PASSWORD_RESET_HMAC_SECRET`, `DATABASE_URL`, `Flyway`, `HikariPool`, `OutOfMemoryError`, `Killed` / exit code 137 (OOM), `No open ports detected`, and the healthy line `Started SmartCgpaApplication` / `Tomcat started on port`.
4. **Environment:** verify every required name above exists (watch typos like `JWT_SECRET` vs `APP_JWT_SECRET`, and values pasted with quotes). Re-copy `DATABASE_URL`/`DATABASE_URL_UNPOOLED` from Neon if the password was rotated; confirm the Neon project/compute isn't suspended.
5. **Settings → Health Check Path:** set to `/actuator/health/liveness` (process-up only; `/actuator/health` and `/actuator/health/readiness` return 503 when the DB is down, by design).
6. After fixing env/code: **Manual Deploy → Deploy latest commit** (clear build cache if the image looks stale), watch logs for `Started SmartCgpaApplication`, and test `GET /actuator/health/liveness` before testing upload.

## Tests run

**Frontend** (`cd frontend && npm test`, `npm run build` — `tsc -b && vite build`):
- All suites pass: parity 10/10, features audit 59 (was 30; +29 new assertions for F1/F2/F10/F13 helpers), multi-document 50, functional defects 26, wake-retry 12 (new). Build clean. Baseline before edits also passed; no regressions.

**Backend** (JDK 21 + Maven 3.9.9 fetched into `~/workspace/tools/`; Java TCP egress is sandbox-blocked, so Maven Central artifacts were seeded into `~/.m2/repository` via Python and Maven run offline):
```
export JAVA_HOME=$HOME/workspace/tools/jdk-21.0.13.1+2
export PATH=$JAVA_HOME/bin:$HOME/workspace/tools/apache-maven-3.9.9/bin:$PATH
cd backend
mvn -o -Dmaven.repo.local=$HOME/.m2/repository \
  -Dtest=CalculationCgpaArrearTest,ParityCalculationTest,DatabaseUrlEnvironmentPostProcessorTest,ExtractionCorrectnessFixTest \
  -DargLine="-Xmx512m" test
# Tests run: 26, Failures: 0, Errors: 0 — BUILD SUCCESS
```
- New tests: `ExtractionCorrectnessFixTest` (10), `CalculationCgpaArrearTest` (4), `DatabaseUrlEnvironmentPostProcessorTest` (+6).
- Related existing extraction classes (9 classes): 37 run, 36 passed, 1 failure — `HandwrittenMarksheetExtractionTest.testGeminiUnavailableFallback` expects academic-document detection from OCR of a rendered image; there is no Tesseract on this machine, so OCR text is empty. That path is unchanged by these edits: pre-existing, environment-dependent, not a regression.
- Full backend suite was **not** run. Docker image was **not** built (no docker binary here) — verify on first Render deploy via logs.

## What was NOT fixed, and why

- **Server-side attempt-history model** (report's data-model plan): needs schema migration + API changes; too large/risky for this pass. Guest mode preserves attempts locally; authenticated mode carries summary fields only.
- **Vision arrear classification:** Vision DTO has no section/originalSemester fields; rows are flagged for confirmation instead. Adding fields end-to-end (prompt, DTO, provider, review UI) is the follow-up.
- **Semester default 1 in DTO** when undetected (API contract), **unknown-original-semester picker UI**, **fractional-credit totals** (F11; arrear-group totals rounded to DTO integers), **reconciliation vs printed totals** (F18), **grade vocabulary widening** (F9), **defaults inventing university/department** (F8), and the remaining medium/low findings (F14–F18, F20, F23–F32) — documented in the report, out of scope for this top-issues pass.
- **Multi-group arrear save is not one transaction** (see F1 limitation).
- **Nothing deployed; Render service not revived** — see checklist above.

## How to review / apply to the original repo yourself

1. Review the patch: `~/workspace/smart-cgpa-report/smart-cgpa-fixes.patch`, or diff folders directly:
   `diff -ru --exclude=node_modules --exclude=target --exclude=dist ~/workspace/repos/smart-cgpa-calculator ~/workspace/smart-cgpa-fix`
2. Apply in your real repo checkout (not done for you): from the repo root, `git apply --check smart-cgpa-fixes.patch` then `git apply smart-cgpa-fixes.patch` (patch paths are `a/…`/`b/…` relative to repo root; `FIXES.md` itself is included as a new file — delete it if you don't want it committed). Alternatively copy individual changed files from `~/workspace/smart-cgpa-fix/`.
3. Before committing: set local dev env (`DATABASE_URL` or `SPRING_DATASOURCE_*` — the hardcoded default DB password was removed), run `mvn test` in `backend/` and `npm test && npm run build` in `frontend/` on your machine, then commit/push and redeploy Render + Vercel yourself, following the Render checklist above.

---

## 4. Image parse hang (backend UP, parse never returns)

Live evidence 19 Dec 2026 evening: backend health `UP`, but `POST /api/marksheet/parse-guest` with a small synthetic PNG (`aiConsent=false`) timed out after 120s with 0 bytes; the UI showed a generic failure. Root causes and fixes:

1. **Orientation detection ran up to 4 full OCR passes × 20s.** `ImageNormalizationUtil.detectAndOrient` now accepts 0° in one pass (score ≥250, or ≥120 with subject-code + keyword); rotation trials run downscaled (longest side 1200) with ~6s timeouts, a 25s overall budget, early stop on a readable rotation, and abort after any OCR timeout. `normalizeForOcr` caps the longest side at 2200px and bounds upscale (only if longest side <1400, max 2× / ~1800) — previously a 4096×1000 image became 8192×2000.
2. **Curriculum evidence blocked the parse request.** First lookup synchronously indexed 35 pages of the ~823-page curriculum PDF; unknown codes then scanned **all** pages per code with no negative cache. Indexing is now async warm-up at startup, `findEvidence` returns empty immediately while warming (evidence is optional), the full-document scan is removed, and unknown codes are negative-cached. Behavior change: codes outside the indexed curriculum tables return no evidence instead of a deep-page match.
3. **Tesseract overhead.** CLI/datapath probing is statically cached (was per instance); CLI runs with `OMP_THREAD_LIMIT=1` and `--oem 1`; per-call timeout is configurable, default 15s; the native JNA fallback is timeout-wrapped instead of unbounded.
4. **No overall deadline.** `extractTextAndParse` now has a 75s parse deadline (`app.extraction.parse-deadline-ms`): Vision is skipped/stopped when ≤5s remains (warning → manual review), PDF page OCR stops after the deadline or a page timeout, and 180° retries only run with time remaining and no prior timeout.
5. **Gemini failover compounded latency.** Key failover now happens only on 401/403/429, never on timeout/500, and total time across keys is capped at the configured timeout.
6. **Frontend had no parse timeout.** `fetchWithTimeout` (90s, AbortController) wraps guest parse and authenticated upload; a hang surfaces "Parsing is taking too long… tap Retry, ideally with a smaller, clearer image (or a PDF)" instead of spinning forever. Wake-retry for fast 502/503/504 is unchanged; a timeout is not wake-retried. Authenticated upload is still not auto-retried (manual Retry).

### Tests (parse-hang pass)
- Backend targeted: 70 run, 0 failures (`CalculationCgpaArrearTest, ParityCalculationTest, DatabaseUrlEnvironmentPostProcessorTest, ExtractionCorrectnessFixTest, PdfBoxCurriculumEvidenceRepositoryTest, ImageNormalizationUtilTest, GeminiVisionProviderTest, SafeTesseractSafeguardTest`); broader regression set 30 run, 0 failures. Full suite not run.
- Frontend: `npm test` all pass (parity 10, features audit 59, multi-document 50, functional defects 26, wake-retry 12, parse-timeout 21); `npm run build` clean.

### How to experience/test this branch
1. **Render:** smart-cgpa-backend → Settings → Branch: `fix/extraction-arrear-parse` → Manual Deploy. Health Check Path: `/actuator/health/liveness`. Verify env names: `DATABASE_URL`, `APP_JWT_SECRET`, `APP_AUTH_PASSWORD_RESET_HMAC_SECRET`, `APP_CORS_ALLOWED_ORIGINS` (add the Vercel preview origin if testing from preview), recommended `DATABASE_URL_UNPOOLED`. Watch logs for `Started SmartCgpaApplication`.
2. **Vercel:** the branch push creates a Preview deployment; open its URL (ensure `VITE_API_BASE_URL` points at the Render backend).
3. Test image parse (guest + logged in), arrear save, and CGPA values. If parse still fails, capture Render logs during the attempt and search: `timed out`, `OutOfMemoryError`, `Killed`, `Started SmartCgpaApplication`.
4. Merge to `main` only after testing; until then the live site keeps running the old code.

---

## 5. Parse hang round 2 (branch deployed, health UP, guest parse still silent-hangs)

Live evidence 19–20 Dec 2026: branch `fix/extraction-arrear-parse` deployed on Render free
(512MB / 0.15 CPU), health `UP`, but a synthetic guest parse (1000×600 PNG, `aiConsent=false`)
timed out after 100s with 0 bytes and **no app log lines for the request**. Round 1's deadline
was cooperative only and started after storage; orientation OCR had its own unclamped 25s budget
(1.8× upscale 1000→1800, up to 5 passes, per-pixel contrast, PNG encode even with
`aiConsent=false`), the Vision call was not clamped to remaining time, several OCR second passes
were unclamped, CLI stdout/stderr could add 4s/pass, the SafeTesseract CLI probe (2s, inside
`synchronized`) cached failure **forever** (→ native JNA path, lingering threads, no
`OMP_THREAD_LIMIT` in the Dockerfile), the curriculum indexer started at `@PostConstruct`
(2 PDFs × 35 pages) competing with first parses, there were no entry/stage logs, no extraction
concurrency limit (Tomcat 50 threads), and the DTO had no `warnings`/`timedOut` (warnings were
buried in `rawText`, which the frontend ignores; its gate threw on empty subjects +
`!isAcademicDocument`).

### Changes

1. **Hard budget + bounded executor** (`MarksheetExtractionServiceImpl`, `ExtractionResultDto`,
   `application.yml`): guest + authenticated extraction core runs on a 1-thread executor
   (queue 2, daemon); the request waits at most `app.extraction.parse-deadline-ms`
   (default now **60000**, env `APP_EXTRACTION_PARSE_DEADLINE_MS`; queue wait counts against
   it). On timeout/queue-full: `cancel(true)` and return **HTTP 200 partial DTO** — empty
   subjects, `needsManualReview=true`, `overallConfidence=0`, `isAcademicDocument=true`
   (compat), `extractionWarnings=[clear message]`, `timedOut=true`. (Deliberately not
   503/504: that would trigger the frontend wake-retry storm.) DTO gained
   `extractionWarnings` + `timedOut` (17/10/9-arg constructors kept, defaulting empty/false;
   null collections normalized). Normal completion populates structured warnings,
   `timedOut=false`. Authenticated path persists the partial result as `NEEDS_REVIEW`.
2. **Stage logs with reqId** (`MarksheetUploadController` sets MDC `reqId`;
   `logging.level` explicit in `application.yml`): `[PARSE][reqId=…] stage=controller-entry`
   (size/type/aiConsent only, no filename), `service-start`, `stored`, `extraction-start`,
   `image-decoded dims=…`, `orientation-start/end` (angle/score/ocrTimeouts),
   `ocr-*-start` (clamped timeout), `stage=ocr-timeout`, `parse-start/end`,
   `vision-start/page-start/page-end/end/skipped/stopped`, `resolver-start/end`,
   `deadline-expiry`, `queue-full`, `extraction-complete totalMs=…`, `controller-exit`.
   Existing `[PERF][reqId=…]` completion line kept.
3. **CLI probe** (`SafeTesseract`, new `OcrWarmupRunner`): prefers `/usr/bin/tesseract`
   (existence-checked before spawn), probe timeout 10s, output `DISCARD`,
   `destroyForcibly` + reap on timeout, **failure never cached forever** (30s backoff only
   after a probe *timeout*; not-found retries next instance), success cached. Startup warmup
   component probes CLI+datapath on a daemon thread (`[OCR-WARMUP] stage=warmup-done
   available=… cli='…' datapath='…'`; disable via `OCR_WARMUP_ENABLED=false`, off in test
   profile; missing binary fails fast).
4. **Indexer delay** (`PdfBoxCurriculumEvidenceRepository`): startup warm-up delayed ~90s
   (`CURRICULUM_WARMUP_DELAY_SECONDS`), logged as `[INDEXER] stage=warmup-delayed /
   warmup-start / index-start / index-done`. On-demand `ensureIndexingAsync`
   (`findEvidence`/`awaitIndexing`) still starts immediately.
5. **Orientation cost** (`ImageNormalizationUtil`): deadline passed into `detectAndOrient`;
   budget = `min(20s, remaining − 5s reserve)`; every pass timeout clamped to remaining
   *after* normalize/rotate; caps 2200/1800/1200 → **1600/1400/1000** (1000px upload now
   OCR'd at 1400px, not 1800px); `enhanceContrast` via 256-entry LUT over the byte raster;
   oriented PNG encode skipped when `!aiConsent` (also PDF first-page PNG).
6. **All other OCR passes clamped** to remaining deadline: `performOcrOnFile` direct-file
   pass, `performNormalizedOcr` 2nd/fallback passes, PDF 180° second pass. CLI: reap after
   `destroyForcibly` (≤2s), IO futures cancelled, combined stdout/stderr budget ≤1s total;
   interrupt (deadline cancel) kills + reaps the child.
7. **Vision clamped** (`VisionExtractionProvider` 4-arg default method,
   `GeminiVisionProvider` override): timeout = remaining − 2s, starts only with ≥8s
   remaining, max **3 pages**; Gemini caps total time across keys at the passed timeout.
   Note: Mockito mocks do **not** delegate interface default methods, so existing test
   stubs/verifies were updated to the 4-arg overload.
8. **Dockerfile / config**: `ENV OMP_THREAD_LIMIT=1`; Tomcat threads max default 50 → **20**
   (`SERVER_TOMCAT_THREADS_MAX`); extraction deadline + indexer delay + warmup env vars above.
9. **Frontend** (new `src/utils/extractionResult.ts`): uploader gate
   `shouldRejectExtractionResult` exempts `timedOut`/`needsManualReview`/`extractionWarnings`
   partial results (they reach review for manual entry); `ReviewCorrection` banner lists
   `extractionWarnings`; 90s client parse timeout unchanged.

### Tests (round-2 pass)

- Backend targeted set **103 run, 0 failures** (offline Maven, `-Xmx512m`):
  `CalculationCgpaArrearTest, ParityCalculationTest, DatabaseUrlEnvironmentPostProcessorTest,
  ExtractionCorrectnessFixTest, PdfBoxCurriculumEvidenceRepositoryTest,
  ImageNormalizationUtilTest, GeminiVisionProviderTest, SafeTesseractSafeguardTest,
  ParseHangRound2Test, WorkflowIntegrationTest, MarksheetExtractionServiceTest,
  ArrearResultExtractionTest, AnnaUniversityExtractionCharacterizationTest,
  GenericLayoutAgnosticExtractorTest, Task4CurriculumVerificationTest,
  UniversityAgnosticExtractionTest, ShortSubjectPatternRegressionTest`.
  New: `ParseHangRound2Test` (4 — blocking-Vision deadline returns partial `timedOut` within
  margin, queue-full partial, authenticated timed-out → `NEEDS_REVIEW`, normal
  warnings/`timedOut=false`), CLI probe failure-not-cached, orientation deadline clamp +
  skip-when-exhausted, Gemini caller-timeout cap. `WorkflowIntegrationTest` now
  `awaitIndexing(...)` in setUp (it previously raced the background indexer).
- `HandwrittenMarksheetExtractionTest`: 6 run, 1 failure
  (`testGeminiUnavailableFallback`) — the same pre-existing environment failure as round 1
  (no Tesseract on this machine, OCR text empty); not a regression.
- Frontend: `npm test` all pass (parity 10, features audit 59, multi-document 50, functional
  defects 26, wake-retry 12, parse-timeout **28** incl. 7 new gate-helper assertions);
  `npm run build` clean. Full backend suite not run; Docker image not built here.

### Render log lines to watch (exact prefixes)

- Startup: `[OCR-WARMUP] stage=warmup-done available=true cli='/usr/bin/tesseract' datapath='…'`
  — if `available=false` or `cli='none (native-only)'`, OCR is degraded; check
  `[OCR-PROBE] stage=cli-probe-ok|cli-probe-failed|cli-probe-timeout|cli-probe-backoff`.
- `[INDEXER] stage=warmup-delayed delaySeconds=90`, then ~90s later
  `[INDEXER] stage=warmup-start` / `index-start` / `index-done`.
- Per parse, in order: `[PARSE][reqId=…] stage=controller-entry` → `service-start` →
  `stored` → `extraction-start` → `image-decoded dims=…` (or `pdf-open`) →
  `orientation-start` → `orientation-end … ocrTimeouts=…` → `parse-start` → `parse-end` →
  (`vision-start` → `vision-page-start/end` → `vision-end`) → `resolver-start/end` →
  `extraction-complete totalMs=…` → `controller-exit`. The last stage printed before a stall
  is where it stalls.
- Deadline/queue: `[PARSE][reqId=…] stage=deadline-expiry` or `stage=queue-full` means the
  client got a 200 partial result (`timedOut=true`) instead of hanging — check which stage
  preceded it. `stage=ocr-timeout` / `stage=ocr-cli-timeout` mark OCR passes that hit their
  clamped timeout.

### Retest steps

1. Push to branch `fix/extraction-arrear-parse` (parent/owner does this; nothing pushed from
   staging), Render auto-deploys; Vercel preview rebuilds.
2. Watch startup logs for `[OCR-WARMUP] stage=warmup-done available=true cli='/usr/bin/tesseract'`
   and `Started SmartCgpaApplication`; `GET /actuator/health/liveness` → UP.
3. Guest-parse the same synthetic 1000×600 PNG with `aiConsent=false`: expect a response
   within ~60s worst case (normally far sooner) and a full `[PARSE][reqId=…]` stage trail;
   if it times out, the UI should show the review screen with the timeout warning (manual
   entry), not spin or error.
4. Repeat with a real marksheet image (guest + logged in, AI on and off) and a scanned PDF;
   confirm subjects extract, warnings banner shows when present, and a second simultaneous
   parse either queues or returns the "busy" partial instead of hanging.
5. Merge only after testing; default branch stays untouched until then.

---

## 6. Round 3 — Vision silent failure, OCR garbage rows, delete button, OOM hardening

Live evidence 20 Dec 2026 evening: user (logged in, phone) uploaded a sideways
handwritten First Semester counselling-record photo (9 subjects). First upload:
all subjects correct (Vision worked) **plus 2 extra garbage rows** (no code,
garbled names, UNVERIFIED, credits "Required") with no way to delete them.
Re-upload: parse failed once, then only the 2 garbage rows returned — Vision
absent, no explanation shown. Render emailed 21:24 IST that the backend
exceeded its 512MB memory limit and auto-restarted during these uploads.
Muse's live guest retest of the same image (aiConsent=true) at ~21:50 IST:
HTTP 200 in 35.4s, all 9 subjects correct and verified, **plus 1 OCR garbage
row** (`code='' name='ere,' grade A+`) kept by the merge — proving key/model/
quota were fine then and the earlier Vision absence was transient and silent.

### Root causes
1. **Vision failure was silent three ways:** failed/empty Vision result →
   `continue` with `errorMessage` dropped; provider exception → log only;
   circuit-breaker open (e.g. after a 429, 30s cooldown) or missing key made
   `isAvailable()` false so Vision never triggered and nothing warned.
2. **`mergeVisionSubjects` kept every OCR row** Vision didn't return,
   including code-less debris from handwriting OCR.
3. **OCR/orientation could eat the 60s deadline**, leaving Vision <8s →
   skipped (the one case that did warn).
4. **Memory:** working image stayed full-size (up to 4096px) through rotation
   copies, oriented image was a full-size PNG, Gemini re-decoded it and sent
   JPEG bytes labelled `image/png`; heap at 65% of 512MB left little room for
   metaspace/native/Tesseract subprocess → OOM restart.

### Changes
- **Vision skip/failure always surfaced** (`MarksheetExtractionServiceImpl`,
  `VisionExtractionProvider.availabilityDetail()`, `GeminiVisionProvider`):
  distinct `extractionWarnings` + `[PARSE] stage=vision-skipped|vision-failed
  reason=…` for not-configured, circuit-open, no-consent (hint to enable AI
  Vision for handwriting), deadline, quota-429, auth, model-404, server-5xx,
  timeout, empty, bad-response. Warnings never echo provider text/secrets.
  HTTP 404 is now a distinct model error; 429 no longer logs the response body.
- **Budget reserve:** with AI consent + provider available, OCR/orientation/
  PDF-OCR are clamped to deadline−20s so Vision keeps ≥20s of the 60s budget
  (`stage=budget … visionReserveMs=20000`).
- **Garbage filter:** a row is garbage iff no valid subject-code pattern,
  UNVERIFIED, and (garbled/short/header name or missing credits). Dropped
  pre-Vision, in merge (OCR and Vision debris), and after final resolution —
  only when a valid-code row exists. Valid-code rows are never garbage, so
  arrear repeats survive; all-garbage results are kept with a warning.
  Header fragments sanitized (student name "of Subject" → null, bare degree
  "ME" → null).
- **Memory hardening:** decode subsampling (`SafeImageIoUtil.readSafelyCapped`),
  working image ≤1800px early, oriented/PDF Vision bytes are JPEG ≤1600px
  with correct `image/jpeg` mime (never upscaled), rasters flushed/nulled,
  image dims/bytes + Vision bytes logged (`[PARSE]`). Dockerfile heap
  `MaxRAMPercentage 65→55`, `InitialRAMPercentage 40→30`,
  `MaxMetaspaceSize=160m`, `ReservedCodeCacheSize=64m`,
  `MALLOC_TRIM_THRESHOLD_=65536`.
- **Frontend delete:** red trash button as first column of each Review row
  (40×40px, aria-label, no confirm, `stopPropagation`), works for current +
  arrear rows; count/SGPA preview/confirmation banner/save payload update,
  deleting garbage "Required" rows unblocks save; evidence selection shifts
  safely and in-flight evidence fetches can't resurrect deleted rows
  (`deletionVersionRef`). `visibleExtractionWarnings()` helper + tests prove
  Vision-failure warnings show even when subjects exist. Add-subject does not
  exist in Review (manual calculator only) — not built this round.

### Tests (round-3 pass)
- Backend: round-2 targeted set + new `ParseRound3VisionGarbageTest` (15) +
  `GeminiVisionRound3Test` (6) + related = **135 run, 134 passed**; the 1
  failure is the pre-existing `HandwrittenMarksheetExtractionTest` (no
  Tesseract locally), not a regression. New tests 21/21.
- Frontend: `npm test` all pass (incl. new `reviewSubjectDelete` 27
  assertions); `npm run build` clean.

### Retest steps
1. Render auto-deploys the branch push; watch `[OCR-WARMUP]`, no OOM restart
   in Events, liveness UP.
2. Re-upload the same sideways handwritten photo (logged in, AI consent on):
   expect 9 subjects, **no garbage rows**, or a clear Vision warning saying
   why (quota/timeout/etc.) instead of silent garbage-only results.
3. Delete any wrong row with the trash button; confirm count/SGPA update and
   save unblocks. Try a large phone photo (>3MB) and confirm no restart.
4. Merge only after testing; default branch stays untouched until then.

---

## 7. Extraction speed (round 7, branch `fix/extraction-speed`)

User evidence 20 Dec 2026 night: extraction takes ~1 minute logged in
(guest synthetic/handwritten retest was ~27s). Profile from code + `[PARSE]`
stage logs on the 0.15-CPU/512MB instance: orientation detection (up to
several downscaled Tesseract trials) + Tesseract first pass ran **before**
Gemini Vision even though, with AI consent on, Vision was the stage that
actually read the handwriting — OCR time was mostly wasted, then Vision
added its own ~10-25s. Upload of a full-size phone photo (several MB)
added mobile upload + backend decode time. Cold start (free-tier spin
down, ~2-3 min wake) is separate and unchanged.

### Changes
- **Vision-first fast path (images, aiConsent=true, Gemini available):**
  downscaled JPEG (≤1600px) goes straight to Gemini — it handles rotation
  and handwriting — skipping orientation OCR trials + Tesseract entirely
  when the result is solid (≥4 coded rows, garbage not dominant; garbage
  filter + resolver + confirmation flags unchanged). Vision timeout is
  capped (≤30s, ~20s reserved) so failure/empty/low-quality results fall
  back to the full OCR pipeline and merge Vision rows; Vision is never
  called twice, and failure reasons still surface as distinct warnings
  (round-3 behaviour). Small/arrear-only sheets (<4 coded rows) take the
  slower OCR+merge path for completeness. `aiConsent=false` and PDFs keep
  the existing pipeline (PDF text layer is already fast; scanned PDFs
  keep OCR+Vision). Stage logs: `vision-first-start/end/failed/merge`
  with `elapsedMs` (existing `[PARSE]` timing kept).
- **Frontend image compression:** photos downscaled in-browser to
  ≤1800px JPEG q0.85 before upload (`src/utils/imageCompress.ts`; backend
  never uses more than 1800/1600px). PDFs unchanged; any failure or
  not-smaller result keeps the original; original kept for preview.
  Queue shows "Preparing image…" → "Extracting subjects…".

### Expected timings / trade-offs
- Before: ~27s guest / ~60s logged-in (OCR stages + Vision serially).
- After (expected, to verify live): Vision-only path ≈ upload (smaller)
  + Gemini call ≈ **10-25s** typical; OCR fallback path similar to before
  but bounded by the same 60s deadline.
- Trade-off: fast path depends on Gemini availability/quota — on
  429/timeout/circuit-open it falls back to OCR (slower, handwriting may
  need manual correction) with the warning shown. More Vision calls than
  before (every consented image, not only poor-OCR ones) → quota usage up.
  Printed marksheets go through Vision first too; rows remain
  confirmation-flagged and curriculum-resolved exactly as before.

### Tests (round-7 pass)
- Backend: new `ParseRound7VisionFirstTest` (accepted fast path, failure
  fallback + single Vision call, low-quality merge, no-consent never
  calls Vision) + round-3/round-2 targeted sets.
- Frontend: `npm test` all pass (incl. new `imageCompress` 8 assertions);
  `npm run build` clean.

### Retest steps
1. Point Render at `fix/extraction-speed` (or merge after approval);
   watch `[PARSE] stage=vision-first-end accepted=true elapsedMs=…`.
2. Upload the same handwritten photo logged in: expect subjects in
   ~10-25s, no garbage rows. Upload with AI off: OCR path as before.

### Refinement: handwriting/print routing (quota protection)
Not every image goes to Gemini. With AI consent + Gemini available, a
cheap probe runs first: ONE downscaled (≤1200px, ≤6s) OCR pass scored for
subject-code hits, academic keywords and readable words
(`stage=route-probe route=… handwritingScore=… codeHits=…`).
- **Printed** (≥4 code hits): probe text accepted directly — no full OCR,
  **no Gemini call**. 3 code hits (or 2 + ≥3 keywords): full free OCR
  pipeline, still no Gemini unless parse ends with <3 subjects.
- **Handwriting / poor probe** (<3 code hits, garbled): direct Gemini
  Vision-first as above, skipping full OCR.
- **Ambiguous**: Gemini (consent + availability already established);
  circuit-breaker/quota failures fall back to OCR with the round-3
  distinct warnings.
Expected Gemini reduction: printed marksheets (the common case) make
**zero** Gemini calls vs one per image in the unrouted Vision-first
design; only handwriting/ambiguous/poor-OCR images consume quota.
Detector fixtures: printed probe text routes `ocr-accept`,
handwritten-garbage probe text routes `vision` (unit-tested); live
accuracy to confirm from `route-probe` logs on real uploads.

## 8. Dark theme (2026-12-21)

- Tailwind `darkMode: 'class'`; header sun/moon toggle (40px, aria-label/
  pressed), default follows `prefers-color-scheme`, explicit choice
  persisted in localStorage (`smart-cgpa-theme`), system changes followed
  only until user chooses. Inline script in `index.html` applies theme
  before first paint (no flash); `color-scheme` set for native controls.
- `dark:` variants across header, calculator, upload, review/verify,
  history/analytics, grading guide, auth/report modals, banners, tables,
  inputs and evidence panel (slate-950 page, slate-900 cards, slate-100/
  300 text, indigo accent retained, rose/amber/emerald states kept clear).
- Tests: `theme.test.ts` 9 assertions (stored > system, toggle, key);
  frontend `npm test` all pass, `npm run build` clean, built CSS contains
  dark variants; className audit found no unstyled white panels.
