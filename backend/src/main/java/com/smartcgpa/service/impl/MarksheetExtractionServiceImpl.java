package com.smartcgpa.service.impl;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.entity.MarksheetFieldExtractionEntity;
import com.smartcgpa.entity.MarksheetUploadEntity;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.FileStorageService;
import com.smartcgpa.service.MarksheetExtractionService;
import com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import com.smartcgpa.dto.RawVisionObservationDto;
import net.sourceforge.tess4j.ITesseract;
import net.sourceforge.tess4j.Tesseract;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.awt.geom.Rectangle2D;
import java.util.*;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class MarksheetExtractionServiceImpl implements MarksheetExtractionService {

    private static final Logger log = LoggerFactory.getLogger(MarksheetExtractionServiceImpl.class);

    private final FileStorageService fileStorageService;
    private final CurriculumLookupService curriculumLookupService;
    private final ConfidenceEvaluator confidenceEvaluator;
    private final MarksheetUploadRepository uploadRepository;
    private final MarksheetFieldExtractionRepository fieldRepository;
    private final UserRepository userRepository;
    private final AcademicDataResolver academicDataResolver;
    private final VisionExtractionProvider visionProvider;
    private final String tesseractDataPath;

    @org.springframework.beans.factory.annotation.Value("${app.storage.max-image-width:4096}")
    private int maxImageWidth = 4096;

    @org.springframework.beans.factory.annotation.Value("${app.storage.max-image-height:4096}")
    private int maxImageHeight = 4096;

    @org.springframework.beans.factory.annotation.Value("${app.storage.max-image-pixels:16000000}")
    private long maxImagePixels = 16_000_000L;

    @org.springframework.beans.factory.annotation.Value("${app.storage.max-pdf-pages:20}")
    private int maxPdfPages = 20;

    @org.springframework.beans.factory.annotation.Value("${app.ocr.pdf-dpi:200}")
    private int pdfDpi = 200;

    /**
     * Hard overall parse budget (round 2). Round 1's 75s deadline was only
     * cooperative: stages checked it between passes, but a single stuck
     * stage (orientation OCR, Vision, CLI IO) could blow straight past it
     * and the request hung with 0 bytes. Now the whole extraction core runs
     * on a bounded executor (1 thread, queue of 2 -- a 0.15-CPU instance
     * cannot OCR in parallel anyway) and the request thread waits at most
     * this long, then returns a 200 partial result (timedOut=true) instead
     * of hanging or 503/504-ing (which would trigger frontend wake-retries).
     * Cooperative per-stage clamps below still apply inside the budget.
     */
    @org.springframework.beans.factory.annotation.Value("${app.extraction.parse-deadline-ms:90000}")
    private long parseDeadlineMs = 90_000L;

    /**
     * Real-users concurrency (free-tier safe defaults, raise via env on a
     * bigger instance): up to maxConcurrentParses parses run at once --
     * their Gemini Vision waits overlap on virtual threads -- while OCR
     * CPU work stays serialized through ocrSemaphore (0.15 CPU cannot OCR
     * in parallel and parallel rasters would OOM 512MB). Admission admits
     * maxConcurrentParses + queueCapacity requests in total; beyond that
     * the caller gets an immediate honest "busy" partial result BEFORE
     * any file/DB storage, so the frontend can auto-retry safely.
     */
    @org.springframework.beans.factory.annotation.Value("${app.extraction.max-concurrent-parses:4}")
    private int maxConcurrentParses = 4;

    @org.springframework.beans.factory.annotation.Value("${app.extraction.queue-capacity:16}")
    private int queueCapacity = 16;

    @org.springframework.beans.factory.annotation.Value("${app.extraction.ocr-concurrent:1}")
    private int ocrConcurrent = 1;

    private volatile Semaphore admissionSemaphore;
    private volatile Semaphore guestAdmissionSemaphore;
    private volatile Semaphore parseSemaphore;
    private volatile Semaphore ocrSemaphore;

    private void initSemaphores() {
        if (admissionSemaphore == null) {
            synchronized (this) {
                if (admissionSemaphore == null) {
                    int concurrent = Math.max(1, maxConcurrentParses);
                    int totalAdmission = concurrent + Math.max(0, queueCapacity);
                    parseSemaphore = new Semaphore(concurrent, true);
                    ocrSemaphore = new Semaphore(Math.max(1, ocrConcurrent), true);
                    admissionSemaphore = new Semaphore(totalAdmission, true);
                    guestAdmissionSemaphore = new Semaphore(guestAdmissionCap(totalAdmission), true);
                }
            }
        }
    }

    /**
     * Queue fairness: guests may hold at most this many admission slots,
     * so a guest flood can never fill the whole queue and starve
     * logged-in students -- at least a quarter of the slots (up to 4, one
     * full parse wave at the default 4+16) are always left for them.
     * Small configurations (total &lt; 8, e.g. tests or a tiny instance)
     * keep the old behaviour: reserving slots there would leave guests
     * almost nothing, and guest mode must keep working.
     */
    static int guestAdmissionCap(int totalAdmission) {
        if (totalAdmission < 8) {
            return Math.max(1, totalAdmission);
        }
        int reservedForAuthenticated = Math.min(4, totalAdmission / 4);
        return totalAdmission - reservedForAuthenticated;
    }

    /** Test hook: set concurrency limits before first use. */
    public void setConcurrencyLimits(int maxConcurrentParses, int queueCapacity, int ocrConcurrent) {
        this.maxConcurrentParses = maxConcurrentParses;
        this.queueCapacity = queueCapacity;
        this.ocrConcurrent = ocrConcurrent;
        synchronized (this) {
            admissionSemaphore = null;
            guestAdmissionSemaphore = null;
            parseSemaphore = null;
            ocrSemaphore = null;
        }
    }

    /**
     * Admission check BEFORE storage: false = busy, nothing persisted.
     * Guests must also take a guest slot (see {@link #guestAdmissionCap});
     * if the overall queue is full after taking one, the guest slot is
     * handed back so it is never leaked.
     */
    private boolean tryAdmit(boolean guest) {
        initSemaphores();
        if (guest && !guestAdmissionSemaphore.tryAcquire()) {
            return false;
        }
        if (!admissionSemaphore.tryAcquire()) {
            if (guest) {
                guestAdmissionSemaphore.release();
            }
            return false;
        }
        return true;
    }

    private void releaseAdmission(boolean guest) {
        Semaphore sem = admissionSemaphore;
        if (sem != null) sem.release();
        if (guest) {
            Semaphore guestSem = guestAdmissionSemaphore;
            if (guestSem != null) guestSem.release();
        }
    }

    /**
     * Runs CPU-heavy OCR under the OCR semaphore so parallel parses wait
     * for CPU instead of thrashing/OOM-ing. Returns null if no permit
     * arrives before the deadline (caller degrades to Vision/manual).
     */
    private <T> T withOcrPermit(long deadlineMs, Callable<T> work) throws Exception {
        initSemaphores();
        long waitMs = Math.max(0L, remainingMs(deadlineMs));
        if (!ocrSemaphore.tryAcquire(waitMs, TimeUnit.MILLISECONDS)) {
            return null;
        }
        try {
            return work.call();
        } finally {
            ocrSemaphore.release();
        }
    }

    // --- SHA-256 result cache: identical re-uploads/retries are free ---
    // In-memory only (never persisted), bounded, TTL'd. Only successful
    // non-empty results are cached; busy/timeout/transient failures are not.
    private static final int RESULT_CACHE_MAX = 50;
    private static final long RESULT_CACHE_TTL_MS = 30L * 60L * 1000L;
    private record CachedResult(ExtractionResultDto result, long storedAtMs) {}
    private final Map<String, CachedResult> resultCache =
            Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CachedResult> eldest) {
                    return size() > RESULT_CACHE_MAX;
                }
            });

    private String resultCacheKey(MultipartFile file, boolean aiConsent) {
        if (file == null) return null;
        try (InputStream in = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                digest.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest()) + ":" + aiConsent;
        } catch (Exception e) {
            return null;
        }
    }

    private ExtractionResultDto cachedResult(String key, UUID uploadId) {
        if (key == null) return null;
        CachedResult hit = resultCache.get(key);
        if (hit == null) return null;
        if (System.currentTimeMillis() - hit.storedAtMs() > RESULT_CACHE_TTL_MS) {
            resultCache.remove(key);
            return null;
        }
        ExtractionResultDto r = hit.result();
        return new ExtractionResultDto(uploadId, r.registerNumber(), r.studentName(),
                r.semesterNumber(), r.regulationYear(), r.overallConfidence(),
                r.needsManualReview(), r.subjects(), r.rawText(), r.isAcademicDocument(),
                r.universityName(), r.institutionName(), r.department(), r.degree(),
                r.classSection(), r.academicYear(), r.examinationPeriod(),
                r.extractionWarnings(), r.timedOut());
    }

    /**
     * Only clean results are cacheable. A result carrying warnings
     * (quota/circuit/incomplete OCR) must not be cached: Retry with the
     * same file otherwise returned the same OCR-only result for 30
     * minutes and Gemini was never actually retried.
     */
    static boolean isCacheableResult(ExtractionResultDto result) {
        return result != null && !result.timedOut()
                && result.subjects() != null && !result.subjects().isEmpty()
                && (result.extractionWarnings() == null
                    || result.extractionWarnings().isEmpty());
    }

    private void cacheResult(String key, ExtractionResultDto result) {
        if (key == null || !isCacheableResult(result)) {
            return;
        }
        resultCache.put(key, new CachedResult(result, System.currentTimeMillis()));
    }

    public void setParseDeadlineMs(long parseDeadlineMs) {
        this.parseDeadlineMs = parseDeadlineMs;
    }

    private long effectiveParseDeadlineMs() {
        return parseDeadlineMs > 0 ? parseDeadlineMs : 90_000L;
    }

    // Virtual threads: queued parses and Gemini network waits are cheap;
    // real concurrency is bounded by parseSemaphore, CPU by ocrSemaphore.
    private final ExecutorService extractionExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /** reqId from the controller (MDC), or a fresh one for direct callers/tests. */
    private static String currentReqId() {
        String reqId = MDC.get("reqId");
        return reqId != null && !reqId.isBlank()
                ? reqId
                : UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Partial result for deadline expiry / queue-full: HTTP 200 with empty
     * subjects, manual review forced, and a clear warning. isAcademicDocument
     * stays true for frontend compatibility (the uploader gate also exempts
     * timedOut/needsManualReview/extractionWarnings).
     */
    private static ExtractionResultDto partialTimedOutResult(UUID uploadId, String warning) {
        return new ExtractionResultDto(
                uploadId, null, null, 1, null,
                BigDecimal.ZERO, true, List.of(),
                "[Structured Notice: " + warning + "]",
                true, null, null, null, null, null, null, null,
                List.of(warning), true);
    }

    /**
     * Runs the extraction core on the bounded executor with a hard wait.
     * Queue wait counts against the budget (the core receives the same
     * deadline epoch), so a queued request cannot stack a full second
     * budget behind the running one.
     */
    private ExtractionResultDto runExtractionBounded(UUID uploadId, String storagePath,
                                                     String mimeType, boolean aiConsent, String reqId) {
        long budgetMs = effectiveParseDeadlineMs();
        long startMs = System.currentTimeMillis();
        long deadlineEpochMs = startMs + budgetMs;
        initSemaphores();
        Future<ExtractionResultDto> future = extractionExecutor.submit(() -> {
            // Queue wait counts against the budget: a queued parse that
            // cannot start in time returns busy instead of stacking a
            // second full budget behind the running parses.
            boolean acquired = parseSemaphore.tryAcquire(
                    Math.max(0L, remainingMs(deadlineEpochMs)), TimeUnit.MILLISECONDS);
            if (!acquired) {
                log.warn("[PARSE][reqId={}] stage=queue-wait-expired budgetMs={}", reqId, budgetMs);
                return partialTimedOutResult(uploadId,
                        "Server is busy parsing other marksheets right now. Please wait a few seconds and tap Retry.");
            }
            try {
                return extractTextAndParse(uploadId, storagePath, mimeType, aiConsent, reqId, deadlineEpochMs);
            } finally {
                parseSemaphore.release();
            }
        });
        try {
            return future.get(budgetMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("[PARSE][reqId={}] stage=deadline-expiry budgetMs={} elapsedMs={} (returning 200 partial result, timedOut=true)",
                    reqId, budgetMs, System.currentTimeMillis() - startMs);
            return partialTimedOutResult(uploadId,
                    "Parsing timed out on the server. Please tap Retry, ideally with a smaller, clearer image (or a PDF), or enter subjects manually.");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            log.warn("[PARSE][reqId={}] stage=deadline-interrupted elapsedMs={}",
                    reqId, System.currentTimeMillis() - startMs);
            return partialTimedOutResult(uploadId,
                    "Parsing was interrupted on the server. Please tap Retry.");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Marksheet extraction failed: " + cause.getMessage(), cause);
        }
    }

    /** Clamps an OCR pass timeout to the time left before the parse deadline. */
    private static void clampOcrTimeout(ITesseract tesseract, long deadlineMs, String reqId, String stage) {
        if (tesseract instanceof com.smartcgpa.service.ocr.SafeTesseract safe) {
            long clamped = Math.min(safe.getOcrTimeoutMs(), Math.max(250L, remainingMs(deadlineMs)));
            safe.setOcrTimeoutMs(clamped);
            log.info("[PARSE][reqId={}] stage={} ocrTimeoutMs={} remainingMs={}",
                    reqId, stage, clamped, remainingMs(deadlineMs));
        }
    }

    private static void logOcrTimeoutIfAny(ITesseract tesseract, String reqId, String stage) {
        if (tesseract instanceof com.smartcgpa.service.ocr.SafeTesseract safe && safe.isLastCallTimedOut()) {
            log.warn("[PARSE][reqId={}] stage=ocr-timeout at={}", reqId, stage);
        }
    }

    private static long remainingMs(long deadlineMs) {
        return deadlineMs - System.currentTimeMillis();
    }

    // --- Round 3: Vision budget reserve ---
    /** Time reserved for Vision out of the parse deadline when AI is on. */
    static final long VISION_RESERVE_MS = 20_000L;
    /** Working-image longest-side cap (OCR and Vision both cap at 1600). */
    static final int MAX_WORKING_LONGEST_SIDE = 1800;
    /** Longest side of JPEG bytes handed to Vision. */
    static final int MAX_VISION_LONGEST_SIDE = 1600;

    /**
     * How much of the remaining budget OCR/orientation must leave for
     * Vision. Round 2 let OCR consume the deadline and then skipped Vision
     * with &lt;8s left -- exactly the sideways-handwriting case that needs
     * Vision most. With the default 60s deadline and AI consent, OCR is
     * clamped to the first ~40s so Vision always gets a &gt;=20s slice.
     * Smaller budgets scale down (half), and a tiny budget is given to
     * Vision entirely rather than split into two useless halves. No
     * reserve when AI is off or the provider is already known unavailable
     * (OCR may then use the whole budget; the skip is still warned about).
     */
    static long visionReserveMs(long remainingMs, boolean aiConsent, boolean providerAvailable) {
        if (!aiConsent || !providerAvailable || remainingMs <= 0) {
            return 0L;
        }
        if (remainingMs >= 2 * VISION_RESERVE_MS) {
            return VISION_RESERVE_MS;
        }
        if (remainingMs >= 16_000L) {
            return remainingMs / 2;
        }
        return remainingMs;
    }

    /** Deadline for OCR/orientation stages: parse deadline minus Vision reserve. */
    static long ocrDeadlineMs(long deadlineMs, long nowMs, boolean aiConsent,
                              boolean providerAvailable) {
        return deadlineMs - visionReserveMs(deadlineMs - nowMs, aiConsent, providerAvailable);
    }

    // --- Round 7: handwriting/print routing probe ---
    /**
     * Cheap printed-vs-handwriting detector: ONE downscaled OCR probe pass
     * (<=800px, <=8s; Render 0.1 CPU probe needs the slice) scored for subject-code hits, academic keywords and
     * readable words. Printed marksheets OCR cleanly (codes + keywords);
     * handwriting (especially sideways) produces few/no code hits and
     * garbled words. Routing: printed -> free OCR pipeline, no Gemini call
     * (quota saved); handwriting/poor probe -> direct Gemini, skipping
     * full OCR; ambiguous -> Gemini when consent+available (this probe
     * only runs then), else OCR with existing warnings.
     * Returns {codeHits, keywordHits, wordCount, handwritingScore 0-100}.
     */
    static int[] probeScores(String text) {
        if (text == null || text.isBlank()) return new int[]{0, 0, 0, 100};
        java.util.regex.Matcher m = Pattern.compile("\\b[A-Za-z]{2,4}\\d{3,4}\\b").matcher(text);
        int codes = 0; while (m.find()) codes++;
        String lower = text.toLowerCase(Locale.ROOT);
        int keywords = 0;
        for (String kw : new String[]{"semester","subject","grade","university","marks","credit","examination","result","name of","sub code"}) {
            if (lower.contains(kw)) keywords++;
        }
        int words = 0, readable = 0;
        for (String w : text.split("\\s+")) {
            if (w.length() >= 3) { words++; if (w.matches("[A-Za-z][A-Za-z.'-]*")) readable++; }
        }
        int printedScore = Math.min(100, codes * 18 + keywords * 8 + (words == 0 ? 0 : readable * 20 / Math.max(1, words)));
        return new int[]{codes, keywords, words, 100 - printedScore};
    }

    /** "ocr-accept" (probe text good enough), "ocr" (printed, full OCR), or "vision". */
    static String routeForProbe(String text) {
        int[] sc = probeScores(text);
        // Accept the 800px probe text as final only when it already shows
        // a full typical semester (>=6 codes). Accepting at >=3 silently
        // dropped subjects the downscaled probe missed (printed 6-subject
        // sheet returned 4/6 with no full OCR ever running); below 6 the
        // printed route still avoids Gemini but runs full-resolution OCR.
        if (sc[0] >= 6) return "ocr-accept";
        // Printed sheets often OCR-misread one code letter (CS->C), so
        // 2 codes, or academic keywords + readable words, still = printed.
        if (sc[0] >= 2 || (sc[1] >= 3 && sc[2] >= 15) || (sc[0] >= 1 && sc[1] >= 2)) return "ocr";
        return "vision";
    }

    /** Single quick OCR probe pass; overridable in tests (no Tesseract locally). */
    protected String probeOcrText(BufferedImage orig, long deadlineMs, String requestId) {
        try {
            String permitted = withOcrPermit(deadlineMs, () -> probeOcrTextLocked(orig, deadlineMs, requestId));
            return permitted == null ? "" : permitted;
        } catch (Throwable t) {
            log.warn("[PARSE][reqId={}] stage=route-probe-failed error={}", requestId, t.getMessage());
            return "";
        }
    }

    private String probeOcrTextLocked(BufferedImage orig, long deadlineMs, String requestId) {
        try {
            BufferedImage small = com.smartcgpa.service.ocr.ImageNormalizationUtil.downscaleToCap(orig, 800);
            BufferedImage norm = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(small);
            ITesseract tesseract = createTesseractInstance();
            if (tesseract instanceof com.smartcgpa.service.ocr.SafeTesseract safe) {
                safe.setOcrTimeoutMs(Math.max(250L, Math.min(8_000L, remainingMs(deadlineMs))));
            }
            String text = tesseract.doOCR(norm);
            if (norm != small) norm.flush();
            if (small != orig) small.flush();
            return text == null ? "" : text;
        } catch (Throwable t) {
            log.warn("[PARSE][reqId={}] stage=route-probe-failed error={}", requestId, t.getMessage());
            return "";
        }
    }

    /**
     * Provider availability detail, coping with mocks that do not delegate
     * the interface default method (returns null) and with providers that
     * throw. Returns "available" / "not-configured" / "circuit-open" /
     * "unavailable".
     */
    private String visionAvailabilityDetail() {
        if (visionProvider == null) {
            return "not-configured";
        }
        try {
            String detail = visionProvider.availabilityDetail();
            if (detail != null && !detail.isBlank()) {
                return detail;
            }
        } catch (Exception ignored) {
            // fall through to isAvailable()
        }
        try {
            return visionProvider.isAvailable() ? "available" : "unavailable";
        } catch (Exception e) {
            return "unavailable";
        }
    }

    /** User-friendly warning for a Vision skip reason; never contains secrets. */
    static String visionSkipWarning(String reason) {
        return switch (reason) {
            case "not-configured" -> "AI Vision is not configured on the server, so only OCR was used. "
                    + "Handwritten or sideways records may be incomplete; please verify manually.";
            case "circuit-open" -> "AI Vision is temporarily paused after recent failures or quota limits, "
                    + "so only OCR was used. Please wait a minute and tap Retry, and verify manually.";
            case "no-consent" -> "OCR could not read this clearly and AI Vision is off. "
                    + "Enable AI Vision for handwriting, or verify and enter subjects manually.";
            case "deadline" -> "AI Vision was skipped because OCR used the parse time budget; "
                    + "please tap Retry and verify manually.";
            case "no-image" -> "AI Vision could not run because no readable page image was available; "
                    + "please verify manually.";
            // Deliberate printed-sheet routing (Gemini reserved for
            // handwriting) must not be reported as Gemini being down:
            // reason "available" previously fell into the default below
            // and produced a false "currently unavailable" warning.
            case "available", "printed-route" -> "AI Vision was not used for this printed sheet, "
                    + "so only OCR was used. Please verify no subjects are missing before saving.";
            default -> "AI Vision is currently unavailable, so only OCR was used; please verify manually.";
        };
    }

    /**
     * Classifies a provider error message into a distinct reason code so
     * logs/warnings distinguish quota, auth, model, server, timeout and
     * parse failures. Round 2 dropped {@code errorMessage} entirely, so a
     * 429/circuit-open looked like "Vision found nothing".
     */
    static String visionFailureReason(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return "unknown";
        }
        String m = errorMessage.toLowerCase(Locale.ROOT);
        if (m.contains("429") || m.contains("quota")) return "quota-429";
        if (m.contains("401") || m.contains("403") || m.contains("authentication")
                || m.contains("api key") || m.contains("api_key")) {
            return m.contains("not configured") || m.contains("no api key")
                    ? "not-configured" : "auth";
        }
        if (m.contains("not configured")) return "not-configured";
        if (m.contains("404") || m.contains("model not found")) return "model-404";
        if (m.contains("400") || m.contains("bad request")) return "bad-request";
        if (m.contains("circuit")) return "circuit-open";
        if (m.contains("timed out") || m.contains("timeout")) return "timeout";
        if (m.contains("parse") && m.contains("response")) return "bad-response";
        if (m.matches(".*\\b5\\d\\d\\b.*") || m.contains("server error")) return "server-5xx";
        if (m.contains("no subjects") || m.contains("empty")) return "empty";
        return "unknown";
    }

    /** User-friendly warning for a Vision failure reason; no secrets, no raw provider text. */
    static String visionFailureWarning(String reason) {
        return switch (reason) {
            case "quota-429" -> "AI Vision quota is exhausted right now, so only OCR was used. "
                    + "Please wait a minute and tap Retry, and verify manually.";
            case "auth" -> "AI Vision authentication failed on the server, so only OCR was used; "
                    + "please verify manually.";
            case "model-404" -> "AI Vision model was not found on the server, so only OCR was used; "
                    + "please verify manually.";
            case "bad-request" -> "AI Vision rejected the image request, so only OCR was used. "
                    + "Please tap Retry with a smaller, clearer image and verify manually.";
            case "server-5xx" -> "AI Vision service returned a server error, so only OCR was used. "
                    + "Please tap Retry and verify manually.";
            case "timeout" -> "AI Vision timed out, so only OCR was used. "
                    + "Please tap Retry with a smaller, clearer image and verify manually.";
            case "empty" -> "AI Vision ran but found no subjects in the image, so only OCR was used; "
                    + "please verify manually.";
            case "bad-response" -> "AI Vision returned an unreadable response, so only OCR was used. "
                    + "Please tap Retry and verify manually.";
            case "not-configured", "circuit-open", "no-consent", "deadline", "no-image" ->
                    visionSkipWarning(reason);
            default -> "AI Vision failed, so only OCR was used. Please tap Retry and verify manually.";
        };
    }

    /** Adds a warning once (multi-page Vision can fail the same way per page). */
    private static void addWarningOnce(List<String> warnings, String warning) {
        if (warning != null && !warnings.contains(warning)) {
            warnings.add(warning);
        }
    }

    // Pattern 1: Classical 4-token with explicit credits, e.g. "CS3351 Digital Principles 4.0 A+"
    private static final Pattern SUBJECT_LINE_PATTERN = Pattern.compile(
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(.+?)\\s+([0-9](?:\\.[0-9])?)\\s+(O|S|A\\+|A|B\\+|B|C\\+|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    // Pattern 2: Anna University provisional table row:
    // e.g. "03 CS3352 Data Science B+ Pass" or "1 CCS341 Data Warehousing B+ Pass" or "CCS341 Data Warehousing B+ Pass"
    private static final Pattern ANNA_UNIV_ROW_WITH_SEM_PATTERN = Pattern.compile(
            "^(\\d+)\\s+(\\d+)\\s+([A-Za-z0-9]{5,7})\\s+(.+?)\\s+(O|S|A\\+|A|B\\+|B|C\\+|C|RA|SA|W|U|P|D|E|F|AB|BE|AE|BT|AT|OO)\\s+(?:Pass|Fail|RA|Cleared|Completed|PASS|FAIL)\\b",
            Pattern.CASE_INSENSITIVE
    );

    // Fallback pattern without explicit semester column (e.g. S.No + Code + Name + Grade + Pass)
    private static final Pattern ANNA_UNIV_ROW_PATTERN = Pattern.compile(
            "^(?:([0-9]{1,2})\\s+)?([A-Za-z0-9]{5,7})\\s+(.+?)\\s+(O|S|A\\+|A|B\\+|B|C\\+|C|RA|SA|W|U|P|D|E|F|AB|BE|AE|BT|AT|OO)\\s+(?:Pass|Fail|RA|Cleared|Completed|PASS|FAIL)\\b",
            Pattern.CASE_INSENSITIVE
    );

    // Section Patterns
    private static final Pattern ARREAR_SECTION_PATTERN = Pattern.compile(
            "(?i)\\b(arrear|arrears|backlog|backlogs|supplementary|previous\\s+semester)\\s*(results?|subjects?|courses?|examinations?)?\\b"
    );

    private static final Pattern CURRENT_SECTION_PATTERN = Pattern.compile(
            "(?i)\\b(current|regular)\\s*(?:semester)?\\s*(results?|subjects?|courses?|examinations?)\\b"
    );

    // Pattern to capture semester number in current section header, e.g., "Current Semester Result - Semester 6"
    private static final Pattern CURRENT_SECTION_WITH_SEM_PATTERN = Pattern.compile(
            "(?i)\\b(?:current|regular)\\s*semester\\s*(?:results?)?\\s*[-:]?\\s*semester\\s*(\\d{1,2})\\b|(?i)\\bcurrent.*semester\\s*[-:]?\\s*(\\d{1,2})\\b"
    );

    // Pattern 3: Short 2-token: "CS3351 A+" or "CS3351 B+ PASS"
    private static final Pattern SHORT_SUBJECT_PATTERN = Pattern.compile(
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(O|S|A\\+|A|B\\+|B|C\\+|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern REGISTER_NO_PATTERN = Pattern.compile("(?i)Register\\s*(?:No\\.?|Number)?\\s*[:\\.]?\\s*(\\d+)");
    private static final Pattern UNLABELLED_REGISTER_NO_PATTERN = Pattern.compile("(?<!\\d)(\\d{11,12})(?!\\d)");
    private static final Pattern STUDENT_NAME_PATTERN = Pattern.compile("(?i)Name\\s*[:\\.]?\\s*([A-Za-z\\s\\.]+?)(?:\\r?\\n|Program|Batch|Register|$)");

    public MarksheetExtractionServiceImpl(
            FileStorageService fileStorageService,
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            MarksheetUploadRepository uploadRepository,
            MarksheetFieldExtractionRepository fieldRepository,
            UserRepository userRepository
    ) {
        this(fileStorageService, curriculumLookupService, confidenceEvaluator,
                uploadRepository, fieldRepository, userRepository,
                new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator),
                null,
                "C:/Program Files/Tesseract-OCR/tessdata");
    }

    public MarksheetExtractionServiceImpl(
            FileStorageService fileStorageService,
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            MarksheetUploadRepository uploadRepository,
            MarksheetFieldExtractionRepository fieldRepository,
            UserRepository userRepository,
            @org.springframework.beans.factory.annotation.Value("${app.tesseract.datapath:C:/Program Files/Tesseract-OCR/tessdata}") String tesseractDataPath
    ) {
        this(fileStorageService, curriculumLookupService, confidenceEvaluator,
                uploadRepository, fieldRepository, userRepository,
                new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator),
                null,
                tesseractDataPath);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public MarksheetExtractionServiceImpl(
            FileStorageService fileStorageService,
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            MarksheetUploadRepository uploadRepository,
            MarksheetFieldExtractionRepository fieldRepository,
            UserRepository userRepository,
            AcademicDataResolver academicDataResolver,
            @org.springframework.beans.factory.annotation.Autowired(required = false) VisionExtractionProvider visionProvider,
            @org.springframework.beans.factory.annotation.Value("${app.tesseract.datapath:C:/Program Files/Tesseract-OCR/tessdata}") String tesseractDataPath
    ) {
        this.fileStorageService = fileStorageService;
        this.curriculumLookupService = curriculumLookupService;
        this.confidenceEvaluator = confidenceEvaluator;
        this.uploadRepository = uploadRepository;
        this.fieldRepository = fieldRepository;
        this.userRepository = userRepository;
        this.academicDataResolver = academicDataResolver;
        this.visionProvider = visionProvider;
        this.tesseractDataPath = tesseractDataPath;
    }

    @Override
    public ExtractionResultDto processMarksheet(UUID userId, MultipartFile file) {
        return processMarksheet(userId, file, true);
    }

    @Override
    public ExtractionResultDto processMarksheet(UUID userId, MultipartFile file, boolean aiConsent) {
        String reqId = currentReqId();
        log.info("[PARSE][reqId={}] stage=service-start mode=authenticated sizeBytes={} contentType={} aiConsent={}",
                reqId, file != null ? file.getSize() : -1,
                file != null ? file.getContentType() : null, aiConsent);
        String cacheKey = resultCacheKey(file, aiConsent);
        boolean cacheHit = cachedResult(cacheKey, null) != null;
        // Admission BEFORE file/DB storage: a busy rejection leaves no
        // orphan file or upload row, so frontend auto-retry is safe.
        boolean admitted = cacheHit || tryAdmit(false);
        if (!admitted) {
            log.warn("[PARSE][reqId={}] stage=admission-busy mode=authenticated", reqId);
            return partialTimedOutResult(null,
                    "Server is busy parsing other marksheets right now. Please wait a few seconds and tap Retry.");
        }
        try {
        FileStorageService.StoredFile stored = fileStorageService.storeMarksheet(userId, file);
        log.info("[PARSE][reqId={}] stage=stored mode=authenticated sizeBytes={} mimeType={}",
                reqId, stored.sizeBytes(), stored.mimeType());
        UserEntity user = userId != null ? userRepository.findById(userId).orElse(null) : null;

        MarksheetUploadEntity uploadEntity = new MarksheetUploadEntity();
        uploadEntity.setUser(user);
        uploadEntity.setOriginalFilename(stored.originalFilename());
        uploadEntity.setStoragePath(stored.storagePath());
        uploadEntity.setMimeType(stored.mimeType());
        uploadEntity.setFileSizeBytes(stored.sizeBytes());
        uploadEntity.setExtractionStatus("PROCESSING");
        uploadEntity = uploadRepository.save(uploadEntity);

        // Bounded + hard deadline: a timed-out result is a normal partial
        // DTO (empty subjects, needsManualReview), so the persistence below
        // records NEEDS_REVIEW instead of crashing or hanging.
        ExtractionResultDto cached = cachedResult(cacheKey, uploadEntity.getId());
        ExtractionResultDto result = cached != null ? cached : runExtractionBounded(
                uploadEntity.getId(), stored.storagePath(), stored.mimeType(), aiConsent, reqId);
        if (cached == null) {
            cacheResult(cacheKey, result);
        }
        log.info("[PARSE][reqId={}] stage=extraction-returned mode=authenticated subjects={} needsManualReview={} timedOut={}",
                reqId, result.subjects().size(), result.needsManualReview(), result.timedOut());

        uploadEntity.setExtractionStatus(result.needsManualReview() ? "NEEDS_REVIEW" : "COMPLETED");
        uploadEntity.setOverallConfidence(result.overallConfidence());
        uploadEntity.setNeedsManualReview(result.needsManualReview());
        uploadEntity.setUniversityName(result.universityName());
        uploadEntity.setInstitutionName(result.institutionName());
        uploadEntity.setDepartmentName(result.department());
        uploadEntity.setDegree(result.degree());
        uploadEntity.setAcademicYear(result.academicYear());
        uploadEntity.setExaminationPeriod(result.examinationPeriod());
        uploadRepository.save(uploadEntity);

        long tDb0 = System.currentTimeMillis();
        for (ExtractedSubjectDto sub : result.subjects()) {
            MarksheetFieldExtractionEntity field = new MarksheetFieldExtractionEntity();
            field.setUpload(uploadEntity);
            field.setFieldName(sub.subjectCode());
            field.setRawValue(sub.subjectCode() + " " + sub.grade());
            field.setParsedValue(sub.subjectCode() + " - " + sub.subjectName() + " (" + sub.grade() + ")");
            field.setConfidenceScore(sub.confidence());
            field.setIsFlagged(sub.needsConfirmation());
            field.setWarningMessage(sub.confirmationReason());
            fieldRepository.save(field);
        }
        long tDbSave = System.currentTimeMillis() - tDb0;
        log.info("[PERF][uploadId={}] Marksheet persistence completed in {} ms ({} subjects saved)",
                uploadEntity.getId(), tDbSave, result.subjects().size());

        return result;
        } finally {
            if (!cacheHit) {
                releaseAdmission(false);
            }
        }
    }

    @Override
    public ExtractionResultDto processEphemeralMarksheet(MultipartFile file) {
        return processEphemeralMarksheet(file, true);
    }

    @Override
    public ExtractionResultDto processEphemeralMarksheet(MultipartFile file, boolean aiConsent) {
        String reqId = currentReqId();
        log.info("[PARSE][reqId={}] stage=service-start mode=guest sizeBytes={} contentType={} aiConsent={}",
                reqId, file != null ? file.getSize() : -1,
                file != null ? file.getContentType() : null, aiConsent);
        String cacheKey = resultCacheKey(file, aiConsent);
        ExtractionResultDto cached = cachedResult(cacheKey, null);
        if (cached != null) {
            log.info("[PARSE][reqId={}] stage=result-cache-hit mode=guest subjects={}",
                    reqId, cached.subjects().size());
            return cached;
        }
        if (!tryAdmit(true)) {
            log.warn("[PARSE][reqId={}] stage=admission-busy mode=guest", reqId);
            return partialTimedOutResult(null,
                    "Server is busy parsing other marksheets right now. Please wait a few seconds and tap Retry.");
        }
        try {
        FileStorageService.StoredFile stored = fileStorageService.storeEphemeral(file);
        log.info("[PARSE][reqId={}] stage=stored mode=guest sizeBytes={} mimeType={}",
                reqId, stored.sizeBytes(), stored.mimeType());
        try {
            ExtractionResultDto result = runExtractionBounded(
                    null, stored.storagePath(), stored.mimeType(), aiConsent, reqId);
            log.info("[PARSE][reqId={}] stage=extraction-returned mode=guest subjects={} needsManualReview={} timedOut={}",
                    reqId, result.subjects().size(), result.needsManualReview(), result.timedOut());
            cacheResult(cacheKey, result);
            return result;
        } finally {
            fileStorageService.deleteFile(stored.storagePath());
        }
        } finally {
            releaseAdmission(true);
        }
    }

    private ExtractionResultDto extractTextAndParse(UUID uploadId, String storagePath, String mimeType,
                                                    boolean aiConsent, String requestId, long deadlineMs) {
        long tStart = System.currentTimeMillis();
        log.info("[PARSE][reqId={}] stage=extraction-start mimeType={} aiConsent={} remainingMs={}",
                requestId, mimeType, aiConsent, remainingMs(deadlineMs));
        // Declared before OCR so PDF/Vision truncation can warn; any
        // warning forces needsManualReview below (existing pattern).
        List<String> extractionWarnings = new ArrayList<>();
        long tPdfBox = 0;
        long tPrep = 0;
        long tTesseract = 0;
        int timeoutCount = 0;
        long tGemini = 0;
        int pdfPages = 0;
        String dimensions = "N/A";

        String rawText = "";
        File sourceFile = new File(storagePath);
        byte[] orientedImageBytes = null;
        // Round 7 Vision-first fast path (images only): when AI consent is
        // on and Gemini is available, Vision runs BEFORE orientation OCR /
        // Tesseract. Gemini handles rotation + handwriting, so the slow
        // OCR stages (the bulk of the ~60s on 0.15 CPU) are skipped when
        // Vision returns a solid result; on failure/empty/low quality we
        // fall back to the full OCR pipeline below and merge any Vision
        // rows. visionFirstAttempted prevents a second Vision call later.
        boolean visionFirstAttempted = false;
        boolean visionFirstAccepted = false;
        List<ExtractedSubjectDto> visionFirstSubjects = null;
        RawVisionObservationDto visionFirstObs = null;
        boolean printedRoute = false;
        String probeText = "";

        // Round 3 budget reserve: when AI consent is on and Vision is
        // available, OCR/orientation stages get a clamped deadline so
        // Vision keeps a >=20s slice of the 60s budget (see visionReserveMs).
        String visionDetailAtStart = aiConsent ? visionAvailabilityDetail() : "no-consent";
        boolean visionAvailableAtStart = "available".equals(visionDetailAtStart);
        long ocrDeadline = ocrDeadlineMs(deadlineMs, System.currentTimeMillis(),
                aiConsent, visionAvailableAtStart);
        log.info("[PARSE][reqId={}] stage=budget remainingMs={} ocrBudgetMs={} visionReserveMs={} aiConsent={} visionDetail={}",
                requestId, remainingMs(deadlineMs), Math.max(0L, ocrDeadline - System.currentTimeMillis()),
                Math.max(0L, deadlineMs - ocrDeadline), aiConsent, visionDetailAtStart);

        if ("application/pdf".equals(mimeType)) {
            try (PDDocument document = Loader.loadPDF(sourceFile)) {
                pdfPages = document.getNumberOfPages();
                if (pdfPages > maxPdfPages) {
                    throw new IllegalArgumentException(String.format("PDF exceeds maximum allowed page count of %d pages (found %d pages).", maxPdfPages, pdfPages));
                }
                log.info("[PARSE][reqId={}] stage=pdf-open pages={} remainingMs={}",
                        requestId, pdfPages, remainingMs(deadlineMs));
                long t0 = System.currentTimeMillis();
                PDFTextStripper stripper = new PDFTextStripper();
                rawText = stripper.getText(document);
                tPdfBox = System.currentTimeMillis() - t0;
                log.info("[PARSE][reqId={}] stage=pdf-text chars={} elapsedMs={}",
                        requestId, rawText == null ? 0 : rawText.trim().length(), tPdfBox);

                // If PDF has no text layer (e.g. vector-rendered canvas or scanned page in PDF)
                if (rawText == null || rawText.trim().length() < 20) {
                    log.info("[PERF][reqId={}] PDF has minimal text stream ({} chars), invoking OCR on rendered pages at {} DPI",
                            requestId, rawText == null ? 0 : rawText.trim().length(), pdfDpi);
                    PdfOcrResult ocrResult = performOcrOnPdf(document, ocrDeadline, requestId, aiConsent);
                    extractionWarnings.addAll(ocrResult.warnings());
                    rawText = ocrResult.text();
                    orientedImageBytes = ocrResult.firstPageBytes();
                    dimensions = ocrResult.dimensions();
                    tPrep = ocrResult.renderPrepMs();
                    tTesseract = ocrResult.tesseractMs();
                    timeoutCount = ocrResult.timeoutCount();
                }
            } catch (IllegalArgumentException e) {
                log.error("[PERF][reqId={}] PDF security check failed: {}", requestId, e.getMessage());
                throw e;
            } catch (Exception e) {
                log.error("[PERF][reqId={}] Failed to parse PDF: {}", requestId, e.getMessage(), e);
                rawText = "PDF extraction error: " + e.getMessage();
            }
        } else {
            pdfPages = 1;
            long tImg0 = System.currentTimeMillis();
            try {
                BufferedImage decoded = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafelyCapped(
                        sourceFile, maxImageWidth, maxImageHeight, maxImagePixels, MAX_WORKING_LONGEST_SIDE);
                if (decoded != null) {
                    dimensions = decoded.getWidth() + "x" + decoded.getHeight();
                    // Cap the working image early: orientation rotation
                    // copies, OCR normalization and the Vision encode then
                    // never hold full-size (up to 4096px) rasters together.
                    BufferedImage orig = com.smartcgpa.service.ocr.ImageNormalizationUtil
                            .downscaleToCap(decoded, MAX_WORKING_LONGEST_SIDE);
                    if (orig != decoded) {
                        decoded.flush();
                        decoded = null;
                    }
                    log.info("[PARSE][reqId={}] stage=image-decoded dims={} workingDims={}x{} fileBytes={} remainingMs={}",
                            requestId, dimensions, orig.getWidth(), orig.getHeight(),
                            sourceFile.length(), remainingMs(deadlineMs));
                    String probeRoute = "vision";
                    if (aiConsent && visionAvailableAtStart) {
                        long tProbe0 = System.currentTimeMillis();
                        probeText = probeOcrText(orig, deadlineMs, requestId);
                        probeRoute = routeForProbe(probeText);
                        int[] sc = probeScores(probeText);
                        printedRoute = probeRoute.startsWith("ocr");
                        log.info("[PARSE][reqId={}] stage=route-probe route={} handwritingScore={} codeHits={} keywordHits={} words={} elapsedMs={} remainingMs={}",
                                requestId, probeRoute, sc[3], sc[0], sc[1], sc[2],
                                System.currentTimeMillis() - tProbe0, remainingMs(deadlineMs));
                    }
                    if (aiConsent && visionAvailableAtStart && "vision".equals(probeRoute)) {
                        visionFirstAttempted = true;
                        long tVisionFirst0 = System.currentTimeMillis();
                        try {
                            byte[] visionBytes = com.smartcgpa.service.ocr.ImageNormalizationUtil
                                    .toJpegByteArray(orig, MAX_VISION_LONGEST_SIDE, 0.88f);
                            // Cap Vision so an OCR fallback still has budget:
                            // reserve ~20s when the full budget allows it.
                            long remaining = remainingMs(deadlineMs);
                            long visionTimeoutMs = remaining > 28_000
                                    ? Math.max(8_000L, Math.min(30_000L, remaining - 20_000L))
                                    : Math.max(1_000L, remaining - 2_000L);
                            log.info("[PARSE][reqId={}] stage=vision-first-start visionBytes={} visionTimeoutMs={} remainingMs={}",
                                    requestId, visionBytes != null ? visionBytes.length : 0,
                                    visionTimeoutMs, remaining);
                            RawVisionObservationDto obs = visionBytes == null ? null
                                    : visionProvider.extractFromImage(visionBytes, "image/jpeg",
                                            "Academic marksheet, semester examination grade sheet, or student record",
                                            visionTimeoutMs);
                            tGemini = System.currentTimeMillis() - tVisionFirst0;
                            boolean pageSuccess = obs != null && obs.success()
                                    && obs.subjects() != null && !obs.subjects().isEmpty();
                            if (!pageSuccess) {
                                String reason = obs == null ? "unknown"
                                        : obs.success() ? "empty"
                                        : visionFailureReason(obs.errorMessage());
                                addWarningOnce(extractionWarnings, visionFailureWarning(reason));
                                log.warn("[PARSE][reqId={}] stage=vision-first-failed reason={} elapsedMs={} remainingMs={} fallback=ocr",
                                        requestId, reason, tGemini, remainingMs(deadlineMs));
                            } else {
                                visionFirstObs = obs;
                                AcademicDataResolver.ResolutionContext vfCtx = AcademicDataResolver.ResolutionContext.of(
                                        obs.detectedUniversity() != null ? obs.detectedUniversity() : "Anna University",
                                        obs.detectedRegulation() != null ? obs.detectedRegulation() : "2021",
                                        obs.detectedDepartment(),
                                        obs.detectedSemester() != null ? obs.detectedSemester() : 1);
                                visionFirstSubjects = academicDataResolver.resolveVisionObservations(obs, vfCtx);
                                long coded = visionFirstSubjects.stream()
                                        .filter(x -> x.subjectCode() != null && isValidSubjectCode(x.subjectCode()))
                                        .count();
                                long garbage = visionFirstSubjects.stream()
                                        .filter(MarksheetExtractionServiceImpl::isGarbageRow).count();
                                // Accept (skip OCR) only on a solid result:
                                // >=4 coded rows and garbage not dominant.
                                // Small/arrear-only sheets fall through to
                                // OCR + merge for completeness.
                                visionFirstAccepted = coded >= 4 && garbage * 2 <= coded;
                                log.info("[PARSE][reqId={}] stage=vision-first-end accepted={} subjects={} coded={} garbage={} elapsedMs={} remainingMs={}",
                                        requestId, visionFirstAccepted, visionFirstSubjects.size(),
                                        coded, garbage, tGemini, remainingMs(deadlineMs));
                            }
                        } catch (Exception e) {
                            tGemini = System.currentTimeMillis() - tVisionFirst0;
                            String reason = visionFailureReason(e.getMessage());
                            addWarningOnce(extractionWarnings, visionFailureWarning(reason));
                            log.warn("[PARSE][reqId={}] stage=vision-first-failed reason={} elapsedMs={} fallback=ocr",
                                    requestId, reason, tGemini);
                        }
                    }
                    if ("ocr-accept".equals(probeRoute) && aiConsent && visionAvailableAtStart) {
                        // Printed sheet, probe already read it: skip full
                        // OCR and Gemini entirely (free + fast).
                        rawText = probeText;
                        if (aiConsent) {
                            orientedImageBytes = com.smartcgpa.service.ocr.ImageNormalizationUtil
                                    .toJpegByteArray(orig, MAX_VISION_LONGEST_SIDE, 0.88f);
                        }
                        tPrep = System.currentTimeMillis() - tImg0;
                        orig.flush();
                        orig = null;
                    } else if (visionFirstAccepted) {
                        // Skip orientation OCR + Tesseract entirely.
                        rawText = "";
                        tPrep = System.currentTimeMillis() - tImg0;
                        orig.flush();
                        orig = null;
                    } else {
                    int timeoutsBefore = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount();
                    ITesseract tesseract = createTesseractInstance();
                    long tOcr0 = System.currentTimeMillis();
                    log.info("[PARSE][reqId={}] stage=orientation-start dims={} remainingMs={}",
                            requestId, dimensions, remainingMs(deadlineMs));
                    BufferedImage origForOrientation = orig;
                    com.smartcgpa.service.ocr.ImageNormalizationUtil.OrientationResult orientResult =
                            withOcrPermit(ocrDeadline, () ->
                                    com.smartcgpa.service.ocr.ImageNormalizationUtil.detectAndOrient(origForOrientation, tesseract, ocrDeadline));
                    if (orientResult == null) {
                        orientResult = new com.smartcgpa.service.ocr.ImageNormalizationUtil.OrientationResult(orig, 0, "", 0);
                        extractionWarnings.add("OCR was busy with other marksheets; please verify manually or tap Retry");
                    }
                    tTesseract = System.currentTimeMillis() - tOcr0;
                    timeoutCount = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount() - timeoutsBefore;
                    log.info("[PARSE][reqId={}] stage=orientation-end angle={} score={} ocrTimeouts={} elapsedMs={} remainingMs={}",
                            requestId, orientResult.rotationAngle(), orientResult.score(),
                            timeoutCount, tTesseract, remainingMs(deadlineMs));
                    tPrep = Math.max(0, (System.currentTimeMillis() - tImg0) - tTesseract);
                    rawText = orientResult.ocrText();
                    if (printedRoute) {
                        // Pick the text showing more distinct subject codes,
                        // not merely the longer one: a longer 800px probe
                        // previously replaced fuller OCR text (and its rows).
                        rawText = chooseOcrText(rawText, probeText);
                    }
                    // JPEG encode only when Vision may actually run: round 1
                    // paid a full-size PNG encode on every parse. JPEG at
                    // <=1600px is a fraction of the bytes (heap + base64).
                    if (aiConsent) {
                        orientedImageBytes = com.smartcgpa.service.ocr.ImageNormalizationUtil
                                .toJpegByteArray(orientResult.orientedImage(), MAX_VISION_LONGEST_SIDE, 0.88f);
                        log.info("[PARSE][reqId={}] stage=vision-image-prepared visionBytes={} visionMime=image/jpeg remainingMs={}",
                                requestId, orientedImageBytes != null ? orientedImageBytes.length : 0,
                                remainingMs(deadlineMs));
                    }
                    // Release working rasters before parse/Vision stages.
                    if (orientResult.orientedImage() != null && orientResult.orientedImage() != orig) {
                        orientResult.orientedImage().flush();
                    }
                    orig.flush();
                    orig = null;
                    }
                } else {
                    log.info("[PARSE][reqId={}] stage=image-decode-null fallback=direct-ocr remainingMs={}",
                            requestId, remainingMs(deadlineMs));
                    rawText = performOcrOnFile(sourceFile, ocrDeadline, requestId);
                    tPrep = System.currentTimeMillis() - tImg0;
                }
            } catch (IllegalArgumentException e) {
                log.error("[PERF][reqId={}] Image security check failed: {}", requestId, e.getMessage());
                throw e;
            } catch (Throwable t) {
                log.warn("[PERF][reqId={}] Image orientation/OCR extraction failed: {}", requestId, t.getMessage());
                // Do not repeat a full OCR pass (plus its 180-degree retry)
                // after orientation OCR already consumed the budget or timed
                // out: that repeat was part of the >120s hang.
                if (timeoutCount == 0 && remainingMs(ocrDeadline) > 10_000) {
                    rawText = performOcrOnFile(sourceFile, ocrDeadline, requestId);
                } else {
                    rawText = "";
                    extractionWarnings.add("OCR did not complete within the parse time budget; please verify manually");
                }
                tPrep = System.currentTimeMillis() - tImg0;
            }
        }

        // F19: empty OCR stays empty (manual review / Vision below). Never
        // fabricate subjects based on the file name.
        if (rawText == null || rawText.trim().isEmpty()) {
            rawText = "";
        }

        long tParse0 = System.currentTimeMillis();
        log.info("[PARSE][reqId={}] stage=parse-start rawTextChars={} ocrTimeouts={} remainingMs={}",
                requestId, rawText.length(), timeoutCount, remainingMs(deadlineMs));

        // 1. Extract Register Number (never truncated: a 13-digit run is
        // rejected whole instead of dropping its first digit, and an
        // all-zero placeholder is not a register number)
        String registerNumber = extractRegisterNumber(rawText);

        // 2. Extract Student Name (skip table-header matches such as
        // "Subject Name Credits Grade" -> "Credits Grade")
        String studentName = extractStudentName(rawText);

        // 3. Extract University & Institution metadata
        String detectedUniv = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectUniversityName(rawText);
        // Default to Anna University if not explicitly detected from marksheets
        if (detectedUniv == null || detectedUniv.isBlank()) {
            detectedUniv = "Anna University";
        }
        String detectedInst = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectInstitutionName(rawText);
        String detectedDept = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectDepartment(rawText);
        String detectedDegree = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectDegree(rawText);
        String detectedAcadYear = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectAcademicYear(rawText);
        String detectedExamPeriod = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectExaminationPeriod(rawText);
        String detectedRegulation = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectRegulation(rawText);
        boolean isExplicitOtherUniv = (detectedUniv != null && !detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));
        boolean checkAnnaCurriculum = !isExplicitOtherUniv;
        boolean isAnnaUniv = (detectedUniv != null && detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));

        // 4. Extract Semester (heading/current-semester aware; arrear mentions
        // must not override it -- F21)
        Integer semesterNumber = 1;
        Integer detectedSem = com.smartcgpa.service.extractor.AcademicDocumentDetector.detectSemesterNumber(rawText);
        boolean semesterDetected = detectedSem != null;
        if (semesterDetected) {
            semesterNumber = detectedSem;
        }

        // Vision-first metadata fills gaps OCR text could not (rawText is
        // empty on the accepted fast path).
        if (visionFirstObs != null) {
            if (!semesterDetected && visionFirstObs.detectedSemester() != null) {
                semesterNumber = visionFirstObs.detectedSemester();
                semesterDetected = true;
            }
            if (visionFirstObs.detectedUniversity() != null) detectedUniv = visionFirstObs.detectedUniversity();
            if (detectedInst == null) detectedInst = visionFirstObs.detectedInstitution();
            if (detectedDept == null) detectedDept = visionFirstObs.detectedDepartment();
            if (detectedDegree == null) detectedDegree = sanitizeDegree(visionFirstObs.detectedDegree());
            if (detectedRegulation == null) detectedRegulation = visionFirstObs.detectedRegulation();
            if (detectedAcadYear == null) detectedAcadYear = visionFirstObs.detectedAcademicYear();
            if (detectedExamPeriod == null) detectedExamPeriod = visionFirstObs.detectedExaminationPeriod();
            if (registerNumber == null) registerNumber = sanitizeRegisterNumber(visionFirstObs.detectedRegisterNumber());
            if (studentName == null) studentName = sanitizeStudentName(visionFirstObs.detectedStudentName());
            isAnnaUniv = detectedUniv != null && detectedUniv.toLowerCase(Locale.ROOT).contains("anna");
        }

        // 5. Extract Subjects
        List<ExtractedSubjectDto> extractedSubjects = new ArrayList<>();
        // F3: no code-only dedupe; exact-duplicate checks happen per row below.
        String effectiveRegForExtraction = detectedRegulation != null ? detectedRegulation : "2021";
        String[] lines = rawText.split("\\r?\\n");
        boolean inArrearSection = false;
        boolean inCurrentSection = false;

        Integer currentSectionSemester = null;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;

            // Detect section headers
            if (ARREAR_SECTION_PATTERN.matcher(trimmed).find()) {
                inArrearSection = true;
                inCurrentSection = false;
                continue;
            }
            Matcher currentHeaderMatcher = CURRENT_SECTION_WITH_SEM_PATTERN.matcher(trimmed);
            if (currentHeaderMatcher.find()) {
                // Capture semester number from header like "Current Semester Result - Semester 6"
                try {
                    String g1 = currentHeaderMatcher.group(1);
                    if (g1 == null || g1.isBlank()) g1 = currentHeaderMatcher.group(2);
                    if (g1 != null && !g1.isBlank()) {
                        currentSectionSemester = Integer.parseInt(g1.trim());
                    }
                } catch (NumberFormatException ignored) {}
                inCurrentSection = true;
                inArrearSection = false;
                continue;
            }
            if (CURRENT_SECTION_PATTERN.matcher(trimmed).find()) {
                // Header without explicit semester number – keep previously captured semester if any
                inCurrentSection = true;
                inArrearSection = false;
                continue;
            }



            // Strategy A: Anna University Provisional Web / Print Table Row
            // First try pattern with explicit Semester column (S.No + Semester + Code + Name + Grade)
            Matcher auWithSemMatcher = ANNA_UNIV_ROW_WITH_SEM_PATTERN.matcher(trimmed);
            if (auWithSemMatcher.find()) {
                // Group 1 = S.No (ignored), 2 = Semester, 3 = Subject Code, 4 = Subject Name, 5 = Grade
                String semColumn = auWithSemMatcher.group(2);
                String rawCode = auWithSemMatcher.group(3).trim();
                String rawName = auWithSemMatcher.group(4).trim();
                String rawGrade = auWithSemMatcher.group(5).trim().toUpperCase(Locale.ROOT);

                String normalizedCode = cleanSubjectCode(rawCode);
                String normalizedGrade = cleanGrade(rawGrade);

                if (isValidSubjectCode(normalizedCode) && isValidGrade(normalizedGrade)) {
                    BigDecimal credits = null;
                    String finalName = rawName;
                    CreditSource creditSource = CreditSource.UNVERIFIED;

                    Integer rowSem = null;
                    if (semColumn != null && !semColumn.isBlank()) {
                        try { rowSem = Integer.parseInt(semColumn.trim()); } catch (NumberFormatException ignored) {}
                    }

                    boolean isArrear = inArrearSection || (rowSem != null && semesterNumber != null && rowSem.intValue() < semesterNumber.intValue());
                    Integer originalSemester = rowSem; // explicit Semester column takes precedence

                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", normalizedCode);
                        if (lookup.isPresent()) {
                            finalName = lookup.get().subjectName();
                            credits = lookup.get().defaultCredits();
                            creditSource = CreditSource.VERIFIED;
                            if (originalSemester == null && lookup.get().semester() != null) {
                                originalSemester = lookup.get().semester();
                            }
                        }
                    }

                    if (isExactDuplicate(extractedSubjects, normalizedCode, normalizedGrade, isArrear, originalSemester)) {
                        continue;
                    }
                    boolean repeatCode = isRepeatCode(extractedSubjects, normalizedCode);
                    boolean nameMismatch = AcademicDataResolverImpl.namesClearlyMismatch(rawName, finalName);
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(normalizedCode, normalizedGrade, credits, checkAnnaCurriculum ? effectiveRegForExtraction : null);
                    String confirmReason = credits == null ? "Credits not found; student verification required" : eval.reason();
                    if (repeatCode) confirmReason = appendReason(confirmReason, "Repeat subject code " + normalizedCode + " in another section or with a different grade; kept as a separate observation, please confirm");
                    if (nameMismatch) confirmReason = appendReason(confirmReason, "Extracted name '" + rawName + "' does not match curriculum name '" + finalName + "' for code " + normalizedCode + "; please confirm");
                    extractedSubjects.add(new ExtractedSubjectDto(
                            normalizedCode,
                            finalName,
                            credits,
                            normalizedGrade,
                            eval.score(),
                            credits == null || eval.needsConfirmation() || repeatCode || nameMismatch,
                            confirmReason,
                            normalizedGrade.equals("RA") || normalizedGrade.equals("U"),
                            null,
                            null,
                            creditSource,
                            null,
                            null,
                            null,
                            null,
                            null,
                            originalSemester,
                            isArrear
                    ));
                    continue;
                }
            }
            // Fallback to original pattern (no explicit Semester column)
            Matcher auMatcher = ANNA_UNIV_ROW_PATTERN.matcher(trimmed);
            if (auMatcher.find()) {
                String semPrefix = auMatcher.group(1);
                String rawCode = auMatcher.group(2).trim();
                String rawName = auMatcher.group(3).trim();
                String rawGrade = auMatcher.group(4).trim().toUpperCase(Locale.ROOT);

                String normalizedCode = cleanSubjectCode(rawCode);
                String normalizedGrade = cleanGrade(rawGrade);

                if (isValidSubjectCode(normalizedCode) && isValidGrade(normalizedGrade)) {
                    BigDecimal credits = null;
                    String finalName = rawName;
                    CreditSource creditSource = CreditSource.UNVERIFIED;

                    Integer rowSem = null;
                    if (semPrefix != null && !semPrefix.isBlank()) {
                        try { rowSem = Integer.parseInt(semPrefix.trim()); } catch (NumberFormatException ignored) {}
                    }

                    boolean isArrear;
                    Integer originalSemester;
                    if (inArrearSection) {
                        isArrear = true;
                        originalSemester = rowSem;
                    } else if (inCurrentSection || currentSectionSemester != null) {
                        isArrear = false;
                        originalSemester = currentSectionSemester != null ? currentSectionSemester : semesterNumber;
                    } else {
                        isArrear = (rowSem != null && semesterNumber != null && rowSem.intValue() < semesterNumber.intValue());
                        originalSemester = rowSem != null ? rowSem : semesterNumber;
                    }

                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", normalizedCode);
                        if (lookup.isPresent()) {
                            finalName = lookup.get().subjectName();
                            credits = lookup.get().defaultCredits();
                            creditSource = CreditSource.VERIFIED;
                            if (isArrear && originalSemester == null && lookup.get().semester() != null) {
                                originalSemester = lookup.get().semester();
                            }
                        }
                    }

                    if (isExactDuplicate(extractedSubjects, normalizedCode, normalizedGrade, isArrear, originalSemester)) {
                        continue;
                    }
                    boolean repeatCode = isRepeatCode(extractedSubjects, normalizedCode);
                    boolean nameMismatch = AcademicDataResolverImpl.namesClearlyMismatch(rawName, finalName);
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(normalizedCode, normalizedGrade, credits, checkAnnaCurriculum ? effectiveRegForExtraction : null);
                    String confirmReason = credits == null ? "Credits not found; student verification required" : eval.reason();
                    if (repeatCode) confirmReason = appendReason(confirmReason, "Repeat subject code " + normalizedCode + " in another section or with a different grade; kept as a separate observation, please confirm");
                    if (nameMismatch) confirmReason = appendReason(confirmReason, "Extracted name '" + rawName + "' does not match curriculum name '" + finalName + "' for code " + normalizedCode + "; please confirm");
                    extractedSubjects.add(new ExtractedSubjectDto(
                            normalizedCode,
                            finalName,
                            credits,
                            normalizedGrade,
                            eval.score(),
                            credits == null || eval.needsConfirmation() || repeatCode || nameMismatch,
                            confirmReason,
                            normalizedGrade.equals("RA") || normalizedGrade.equals("U"),
                            null,
                            null,
                            creditSource,
                            null,
                            null,
                            null,
                            null,
                            null,
                            originalSemester,
                            isArrear
                    ));
                    continue;
                }
            }

            // Strategy B: Standard 4-token with credits: [CODE] [NAME] [CREDITS] [GRADE]
            Matcher fullMatcher = SUBJECT_LINE_PATTERN.matcher(trimmed);
            if (fullMatcher.find()) {
                String code = cleanSubjectCode(fullMatcher.group(1));
                String name = fullMatcher.group(2).trim();
                BigDecimal credits = new BigDecimal(fullMatcher.group(3));
                String grade = cleanGrade(fullMatcher.group(4));

                if (isValidSubjectCode(code) && isValidGrade(grade)) {
                    CreditSource creditSource = CreditSource.EXTRACTED;
                    boolean discrepancy = false;
                    String discrepancyReason = "";
                    boolean isArrear = inArrearSection;
                    Integer originalSemester = inArrearSection ? null : semesterNumber;

                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", code);
                        if (lookup.isPresent()) {
                            if (AcademicDataResolverImpl.namesClearlyMismatch(name, lookup.get().subjectName())) {
                                discrepancy = true;
                                discrepancyReason = appendReason(discrepancyReason, "Extracted name '" + name + "' does not match curriculum name '" + lookup.get().subjectName() + "' for code " + code + "; please confirm");
                            }
                            name = lookup.get().subjectName();
                            BigDecimal verifiedCredits = lookup.get().defaultCredits();
                            if (credits.compareTo(verifiedCredits) != 0) {
                                discrepancy = true;
                                discrepancyReason = appendReason(discrepancyReason, "Extracted credits (" + credits + ") differ from curriculum (" + verifiedCredits + "); student verification required");
                            } else {
                                creditSource = CreditSource.VERIFIED;
                            }
                            if (isArrear && originalSemester == null && lookup.get().semester() != null) {
                                originalSemester = lookup.get().semester();
                            }
                        }
                    }

                    if (isExactDuplicate(extractedSubjects, code, grade, isArrear, originalSemester)) {
                        continue;
                    }
                    if (isRepeatCode(extractedSubjects, code)) {
                        discrepancy = true;
                        discrepancyReason = appendReason(discrepancyReason, "Repeat subject code " + code + " in another section or with a different grade; kept as a separate observation, please confirm");
                    }
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, checkAnnaCurriculum ? effectiveRegForExtraction : null);
                    extractedSubjects.add(new ExtractedSubjectDto(
                            code,
                            name,
                            credits,
                            grade,
                            eval.score(),
                            discrepancy || eval.needsConfirmation(),
                            discrepancy ? discrepancyReason : eval.reason(),
                            grade.equals("RA") || grade.equals("U"),
                            null,
                            null,
                            creditSource,
                            null,
                            null,
                            null,
                            null,
                            null,
                            originalSemester,
                            isArrear
                    ));
                    continue;
                }
            }

            // Strategy C: 2-token: [CODE] [GRADE]
            Matcher shortMatcher = SHORT_SUBJECT_PATTERN.matcher(trimmed);
            if (shortMatcher.find()) {
                String code = cleanSubjectCode(shortMatcher.group(1));
                String grade = cleanGrade(shortMatcher.group(2));

                if (isValidSubjectCode(code) && isValidGrade(grade)) {
                    String name = "Subject " + code;
                    BigDecimal credits = null;
                    CreditSource creditSource = CreditSource.UNVERIFIED;
                    boolean isArrear = inArrearSection;
                    Integer originalSemester = inArrearSection ? null : semesterNumber;

                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", code);
                        if (lookup.isPresent()) {
                            name = lookup.get().subjectName();
                            credits = lookup.get().defaultCredits();
                            creditSource = CreditSource.VERIFIED;
                            if (isArrear && originalSemester == null && lookup.get().semester() != null) {
                                originalSemester = lookup.get().semester();
                            }
                        }
                    }

                    if (isExactDuplicate(extractedSubjects, code, grade, isArrear, originalSemester)) {
                        continue;
                    }
                    boolean repeatCode = isRepeatCode(extractedSubjects, code);
                    boolean nameMismatch = false;
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, checkAnnaCurriculum ? effectiveRegForExtraction : null);
                    String confirmReason = credits == null ? "Credits not found; student verification required" : eval.reason();
                    if (repeatCode) confirmReason = appendReason(confirmReason, "Repeat subject code " + code + " in another section or with a different grade; kept as a separate observation, please confirm");
                    extractedSubjects.add(new ExtractedSubjectDto(
                            code,
                            name,
                            credits,
                            grade,
                            eval.score(),
                            credits == null || eval.needsConfirmation() || repeatCode || nameMismatch,
                            confirmReason,
                            grade.equals("RA") || grade.equals("U"),
                            null,
                            null,
                            creditSource,
                            null,
                            null,
                            null,
                            null,
                            null,
                            originalSemester,
                            isArrear
                    ));
                }
            }
        }

        // Fallback Router: if standard patterns yield no usable rows, OR
        // the text shows more distinct subject codes than rows parsed
        // (rows dropped by a pattern mismatch), invoke the generic
        // layout-agnostic parser. Previously it ran only when empty, so
        // a 4/6 partial parse never got the second parser's rows.
        boolean genericSupplementNeeded = extractedSubjects.isEmpty()
                || distinctSubjectCodes(rawText).size() > codedSubjectCount(extractedSubjects);
        if (genericSupplementNeeded) {
            GenericLayoutAgnosticExtractor genericExtractor = new GenericLayoutAgnosticExtractor(curriculumLookupService, confidenceEvaluator, fileStorageService);
            ExtractionResultDto fallbackResult = genericExtractor.parseRawText(rawText, null);
            if (extractedSubjects.isEmpty()) {
                extractedSubjects.addAll(fallbackResult.subjects());
            } else {
                // Supplement only: add coded rows whose code is not already
                // present, so existing rows/arrear repeats are untouched.
                Set<String> presentCodes = new HashSet<>();
                for (ExtractedSubjectDto existing : extractedSubjects) {
                    if (existing.subjectCode() != null) {
                        presentCodes.add(existing.subjectCode().trim().toUpperCase(Locale.ROOT));
                    }
                }
                for (ExtractedSubjectDto candidate : fallbackResult.subjects()) {
                    if (hasValidSubjectCode(candidate)
                            && presentCodes.add(candidate.subjectCode().trim().toUpperCase(Locale.ROOT))) {
                        extractedSubjects.add(candidate);
                    }
                }
            }
            if (fallbackResult.semesterNumber() != null && !semesterDetected) {
                semesterNumber = fallbackResult.semesterNumber();
            }
            if (detectedUniv == null && fallbackResult.universityName() != null) {
                detectedUniv = fallbackResult.universityName();
                isAnnaUniv = detectedUniv.toLowerCase(Locale.ROOT).contains("anna");
            }
            if (detectedInst == null && fallbackResult.institutionName() != null) detectedInst = fallbackResult.institutionName();
            if (detectedDept == null && fallbackResult.department() != null) detectedDept = fallbackResult.department();
            if (detectedDegree == null && fallbackResult.degree() != null) detectedDegree = fallbackResult.degree();
            if (detectedAcadYear == null && fallbackResult.academicYear() != null) detectedAcadYear = fallbackResult.academicYear();
            if (detectedExamPeriod == null && fallbackResult.examinationPeriod() != null) detectedExamPeriod = fallbackResult.examinationPeriod();
        }

        // Merge Vision-first rows: on the accepted fast path these are the
        // only rows; on OCR fallback they merge with OCR rows (arrear
        // repeats kept by mergeVisionSubjects).
        if (visionFirstSubjects != null && !visionFirstSubjects.isEmpty()) {
            int beforeVfMerge = extractedSubjects.size();
            extractedSubjects = mergeVisionSubjects(extractedSubjects, visionFirstSubjects);
            log.info("[PARSE][reqId={}] stage=vision-first-merge subjectsBefore={} subjectsAfter={} accepted={}",
                    requestId, beforeVfMerge, extractedSubjects.size(), visionFirstAccepted);
        }

        // Drop OCR garbage rows (no code, garbled name, no credits) when
        // better coded rows exist, BEFORE the Vision trigger decision so
        // garbage cannot inflate the subject count/confidence. All-garbage
        // is kept here and warned about after final resolution.
        int droppedOcrGarbage = dropGarbageRowsIfBetterExist(extractedSubjects);
        if (droppedOcrGarbage > 0) {
            log.info("[PARSE][reqId={}] stage=garbage-filter source=ocr dropped={} kept={}",
                    requestId, droppedOcrGarbage, extractedSubjects.size());
        }

        // Vision AI Fallback: Triggered when conventional OCR yields 0 rows, low confidence,
        // incomplete rows, or recognized academic grade sheet with unparseable handwriting.
        // Round 3: whether Vision is needed (ocrPoor) is decided separately
        // from whether it can run, so every skip/failure is surfaced as a
        // warning + [PARSE] log with a distinct reason -- never silent.
        boolean hasAcademicSignals = com.smartcgpa.service.extractor.AcademicDocumentDetector.hasAcademicSignals(rawText);
        BigDecimal currentConfidence = confidenceEvaluator.computeOverallConfidence(extractedSubjects);
        // Known-missing rows: the OCR text itself shows more distinct
        // subject codes than rows parsed. That is proof of incompleteness
        // (unlike merely having <6 subjects, which can be a real semester),
        // so it counts as poor OCR and overrides printed no-Gemini routing.
        boolean knownMissingRows = distinctSubjectCodes(rawText).size() > codedSubjectCount(extractedSubjects);
        boolean ocrPoor = !visionFirstAccepted && (extractedSubjects.isEmpty()
                || extractedSubjects.size() < 4
                || currentConfidence.compareTo(BigDecimal.valueOf(0.75)) < 0
                || extractedSubjects.stream().allMatch(ExtractedSubjectDto::needsConfirmation)
                || knownMissingRows
                || (hasAcademicSignals && extractedSubjects.size() < 6));
        String visionDetail = aiConsent ? visionAvailabilityDetail() : "no-consent";
        boolean visionAvailable = "available".equals(visionDetail);
        boolean printedRouteBlocksVision = printedRoute && extractedSubjects.size() >= 3 && !knownMissingRows;
        boolean shouldTriggerVision = ocrPoor && aiConsent && visionAvailable && !visionFirstAttempted
                && !printedRouteBlocksVision;

        log.info("[PARSE][reqId={}] stage=parse-end subjects={} elapsedMs={} remainingMs={} ocrPoor={} visionTriggered={} visionDetail={}",
                requestId, extractedSubjects.size(), System.currentTimeMillis() - tParse0,
                remainingMs(deadlineMs), ocrPoor, shouldTriggerVision, visionDetail);

        if (ocrPoor && !shouldTriggerVision && !visionFirstAttempted) {
            // Printed routing deliberately skipped an AVAILABLE provider:
            // report that, not "unavailable" (visionDetail="available"
            // previously fell through to the generic unavailable warning).
            String reason = !aiConsent ? "no-consent"
                    : (printedRouteBlocksVision && visionAvailable) ? "printed-route" : visionDetail;
            addWarningOnce(extractionWarnings, visionSkipWarning(reason));
            log.warn("[PARSE][reqId={}] stage=vision-skipped reason={} subjects={} remainingMs={}",
                    requestId, reason, extractedSubjects.size(), remainingMs(deadlineMs));
        }
        if (shouldTriggerVision && remainingMs(deadlineMs) < 8_000) {
            // Vision needs a real slice of budget; starting one with <8s
            // left is how slow OCR + Vision exceeded the client timeout.
            // (The round-3 OCR reserve should make this rare.)
            addWarningOnce(extractionWarnings, visionSkipWarning("deadline"));
            log.warn("[PARSE][reqId={}] stage=vision-skipped reason=deadline remainingMs={}",
                    requestId, remainingMs(deadlineMs));
            shouldTriggerVision = false;
        }

        if (shouldTriggerVision) {
            long tGemini0 = System.currentTimeMillis();
            boolean visionProducedSubjects = false;
            log.info("[PARSE][reqId={}] stage=vision-start remainingMs={}",
                    requestId, remainingMs(deadlineMs));
            try {
                // F4: Vision runs per page (up to 3), not page 1 only, and
                // its rows are merged with OCR rows instead of replacing them.
                List<PageImage> pageImages = extractPageImageBytes(sourceFile, mimeType, orientedImageBytes, deadlineMs);
                orientedImageBytes = null; // pageImages now owns the bytes
                if (pageImages.isEmpty()) {
                    addWarningOnce(extractionWarnings, visionSkipWarning("no-image"));
                    log.warn("[PARSE][reqId={}] stage=vision-skipped reason=no-image remainingMs={}",
                            requestId, remainingMs(deadlineMs));
                }
                if ("application/pdf".equals(mimeType) && pdfPages > pageImages.size()
                        && !pageImages.isEmpty()) {
                    extractionWarnings.add("Vision processed " + pageImages.size() + " of " + pdfPages
                            + " pages; later pages were not vision-checked, please verify manually");
                }
                int pageIndex = 0;
                for (PageImage pageImage : pageImages) {
                    byte[] imgBytes = pageImage.bytes();
                    pageIndex++;
                    if (imgBytes == null || imgBytes.length == 0) continue;
                    if (remainingMs(deadlineMs) < 8_000) {
                        extractionWarnings.add("Vision stopped after " + (pageIndex - 1) + " of " + pageImages.size()
                                + " pages due to the parse time budget; please verify manually");
                        log.warn("[PARSE][reqId={}] stage=vision-stopped reason=deadline page={} remainingMs={}",
                                requestId, pageIndex, remainingMs(deadlineMs));
                        break;
                    }
                    // Clamp the provider to the remaining budget minus a
                    // 2s reserve for resolver/serialization/return.
                    long visionTimeoutMs = Math.max(1_000L, remainingMs(deadlineMs) - 2_000L);
                    log.info("[PARSE][reqId={}] stage=vision-page-start page={} visionBytes={} visionTimeoutMs={} remainingMs={}",
                            requestId, pageIndex, imgBytes.length, visionTimeoutMs, remainingMs(deadlineMs));
                    RawVisionObservationDto visionObs = visionProvider.extractFromImage(imgBytes, pageImage.mimeType(), "Academic marksheet, semester examination grade sheet, or student record, page " + pageIndex, visionTimeoutMs);
                    boolean pageSuccess = visionObs != null && visionObs.success()
                            && visionObs.subjects() != null && !visionObs.subjects().isEmpty();
                    log.info("[PARSE][reqId={}] stage=vision-page-end page={} success={} subjects={} remainingMs={}",
                            requestId, pageIndex, pageSuccess,
                            visionObs != null && visionObs.subjects() != null ? visionObs.subjects().size() : 0,
                            remainingMs(deadlineMs));
                    if (!pageSuccess) {
                        // Round 3: surface WHY (quota/auth/model/5xx/timeout/
                        // empty) instead of silently continuing with OCR
                        // garbage rows as the only result.
                        String reason = visionObs == null ? "unknown"
                                : visionObs.success() ? "empty"
                                : visionFailureReason(visionObs.errorMessage());
                        addWarningOnce(extractionWarnings, visionFailureWarning(reason));
                        log.warn("[PARSE][reqId={}] stage=vision-failed reason={} page={} remainingMs={}",
                                requestId, reason, pageIndex, remainingMs(deadlineMs));
                        continue;
                    }
                    visionProducedSubjects = true;
                    log.info("[PERF][reqId={}] Vision AI fallback page {} extracted {} unverified subject observations", requestId, pageIndex, visionObs.subjects().size());
                    if (!semesterDetected && visionObs.detectedSemester() != null) {
                        semesterNumber = visionObs.detectedSemester();
                        semesterDetected = true;
                    }
                    if (visionObs.detectedUniversity() != null && detectedUniv == null) {
                        detectedUniv = visionObs.detectedUniversity();
                        isAnnaUniv = detectedUniv.toLowerCase(Locale.ROOT).contains("anna");
                    }
                    if (visionObs.detectedRegulation() != null && detectedRegulation == null) {
                        detectedRegulation = visionObs.detectedRegulation();
                    }
                    if (visionObs.detectedInstitution() != null && detectedInst == null) detectedInst = visionObs.detectedInstitution();
                    if (visionObs.detectedDepartment() != null && detectedDept == null) detectedDept = visionObs.detectedDepartment();
                    if (visionObs.detectedDegree() != null && detectedDegree == null) {
                        detectedDegree = sanitizeDegree(visionObs.detectedDegree());
                    }
                    if (visionObs.detectedAcademicYear() != null && detectedAcadYear == null) detectedAcadYear = visionObs.detectedAcademicYear();
                    if (visionObs.detectedExaminationPeriod() != null && detectedExamPeriod == null) detectedExamPeriod = visionObs.detectedExaminationPeriod();

                    String effectiveReg = detectedRegulation != null ? detectedRegulation : (isAnnaUniv ? "2021" : null);
                    AcademicDataResolver.ResolutionContext visionCtx = AcademicDataResolver.ResolutionContext.of(
                            detectedUniv, effectiveReg, detectedDept, semesterNumber
                    );
                    log.info("[PARSE][reqId={}] stage=resolver-start source=vision page={} remainingMs={}",
                            requestId, pageIndex, remainingMs(deadlineMs));
                    List<ExtractedSubjectDto> resolvedVision = academicDataResolver.resolveVisionObservations(visionObs, visionCtx);
                    log.info("[PARSE][reqId={}] stage=resolver-end source=vision page={} subjects={} remainingMs={}",
                            requestId, pageIndex, resolvedVision.size(), remainingMs(deadlineMs));
                    int beforeMerge = extractedSubjects.size();
                    extractedSubjects = mergeVisionSubjects(extractedSubjects, resolvedVision);
                    log.info("[PARSE][reqId={}] stage=vision-merge page={} subjectsBefore={} subjectsAfter={}",
                            requestId, pageIndex, beforeMerge, extractedSubjects.size());

                    if (visionObs.detectedRegisterNumber() != null && registerNumber == null) {
                        registerNumber = sanitizeRegisterNumber(visionObs.detectedRegisterNumber());
                    }
                    if (visionObs.detectedStudentName() != null && studentName == null) {
                        studentName = sanitizeStudentName(visionObs.detectedStudentName());
                    }
                }
            } catch (Exception e) {
                String reason = visionFailureReason(e.getMessage());
                addWarningOnce(extractionWarnings, visionFailureWarning(reason));
                log.warn("[PARSE][reqId={}] stage=vision-failed reason={} error={}",
                        requestId, reason, e.getMessage());
            } finally {
                tGemini = System.currentTimeMillis() - tGemini0;
                log.info("[PARSE][reqId={}] stage=vision-end elapsedMs={} producedSubjects={} remainingMs={}",
                        requestId, tGemini, visionProducedSubjects, remainingMs(deadlineMs));
            }
        }

        String finalRegulation = detectedRegulation != null ? detectedRegulation : (isAnnaUniv ? "2021" : null);

        // Final Resolution: Resolve all extracted subjects against curriculum records and attach evidence
        if (academicDataResolver != null && !extractedSubjects.isEmpty()) {
            long tResolver0 = System.currentTimeMillis();
            log.info("[PARSE][reqId={}] stage=resolver-start source=final subjects={} remainingMs={}",
                    requestId, extractedSubjects.size(), remainingMs(deadlineMs));
            AcademicDataResolver.ResolutionContext context = AcademicDataResolver.ResolutionContext.of(
                    detectedUniv, finalRegulation, detectedDept, semesterNumber
            );
            extractedSubjects = academicDataResolver.resolveSubjects(extractedSubjects, context);
            log.info("[PARSE][reqId={}] stage=resolver-end source=final subjects={} elapsedMs={} remainingMs={}",
                    requestId, extractedSubjects.size(),
                    System.currentTimeMillis() - tResolver0, remainingMs(deadlineMs));
        }

        // Final garbage sweep: the resolver can mint code-less rows
        // (confidence 0, UNVERIFIED) from OCR fragments. Drop them when
        // coded rows exist; keep + warn when they are all we have, so the
        // user can fix/delete them instead of silently losing a subject.
        List<ExtractedSubjectDto> mutableSubjects = new ArrayList<>(extractedSubjects);
        int droppedFinalGarbage = dropGarbageRowsIfBetterExist(mutableSubjects);
        extractedSubjects = mutableSubjects;
        if (droppedFinalGarbage > 0) {
            log.info("[PARSE][reqId={}] stage=garbage-filter source=final dropped={} kept={}",
                    requestId, droppedFinalGarbage, extractedSubjects.size());
        }
        if (!extractedSubjects.isEmpty()
                && extractedSubjects.stream().anyMatch(MarksheetExtractionServiceImpl::isGarbageRow)) {
            addWarningOnce(extractionWarnings,
                    "Some rows could not be read clearly (missing subject code or credits). "
                            + "Please verify, correct, or delete them before saving.");
            log.warn("[PARSE][reqId={}] stage=garbage-kept subjects={} (no better rows to supersede them)",
                    requestId, extractedSubjects.size());
        }

        // Header-fragment sanitization (name 'of Subject', degree 'ME').
        studentName = sanitizeStudentName(studentName);
        registerNumber = sanitizeRegisterNumber(registerNumber);
        detectedDegree = sanitizeDegree(detectedDegree);

        boolean isAcademicDocument = hasAcademicSignals || !extractedSubjects.isEmpty();
        // Mean per-subject confidence alone reported 1.00 for a 4/6 OCR-only
        // result with warnings: it measures parsed-row quality, not
        // completeness. Cap it below the review threshold whenever the
        // result carries warnings or rows needing confirmation.
        BigDecimal overallConfidence = capOverallConfidence(
                confidenceEvaluator.computeOverallConfidence(extractedSubjects),
                !extractionWarnings.isEmpty(),
                extractedSubjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation));
        boolean needsManualReview = extractedSubjects.isEmpty()
                || !extractionWarnings.isEmpty()
                || extractedSubjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation)
                || overallConfidence.compareTo(BigDecimal.valueOf(0.85)) < 0;

        if (extractedSubjects.isEmpty() && (rawText == null || rawText.isBlank())) {
            rawText = "[Structured Notice: No academic subject records could be automatically extracted via OCR or Vision AI. Document flagged for manual student review.]";
        }
        if (!extractionWarnings.isEmpty()) {
            rawText = rawText + "\n[Extraction warning: " + String.join("; ", extractionWarnings) + "]";
        }

        long tParse = Math.max(0, (System.currentTimeMillis() - tParse0) - tGemini);
        long totalDuration = System.currentTimeMillis() - tStart;
        log.info("[PERF][reqId={}] Marksheet extraction completed in {} ms | Pages: {} | Dim: {} | PDFBox: {} ms | Prep: {} ms | Tesseract: {} ms (Timeouts: {}) | Gemini: {} ms | Parse: {} ms | Subjects: {}",
                requestId, totalDuration, pdfPages, dimensions, tPdfBox, tPrep, tTesseract, timeoutCount, tGemini, tParse, extractedSubjects.size());
        log.info("[PARSE][reqId={}] stage=extraction-complete totalMs={} subjects={} needsManualReview={} warnings={} ocrTimeouts={}",
                requestId, totalDuration, extractedSubjects.size(), needsManualReview,
                extractionWarnings.size(), timeoutCount);

        return new ExtractionResultDto(
                uploadId,
                registerNumber,
                studentName,
                semesterNumber,
                finalRegulation,
                overallConfidence,
                needsManualReview,
                extractedSubjects,
                rawText,
                isAcademicDocument,
                detectedUniv,
                detectedInst,
                detectedDept,
                detectedDegree,
                null,
                detectedAcadYear,
                detectedExamPeriod,
                // Structured warnings (also appended to rawText above for
                // backward compatibility) + timedOut=false on normal return.
                List.copyOf(extractionWarnings),
                false
        );
    }

    public void setImageSecurityLimits(int maxWidth, int maxHeight, long maxPixels, int maxPages) {
        this.maxImageWidth = maxWidth;
        this.maxImageHeight = maxHeight;
        this.maxImagePixels = maxPixels;
        this.maxPdfPages = maxPages;
    }

    private String performOcrOnFile(File file, long deadlineMs, String reqId) {
        try {
            String permitted = withOcrPermit(deadlineMs, () -> performOcrOnFileLocked(file, deadlineMs, reqId));
            return permitted == null ? "" : permitted;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Tesseract OCR direct failed: {}", e.getMessage());
            return "";
        }
    }

    private String performOcrOnFileLocked(File file, long deadlineMs, String reqId) {
        try {
            BufferedImage decoded = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafelyCapped(
                    file, maxImageWidth, maxImageHeight, maxImagePixels, MAX_WORKING_LONGEST_SIDE);
            BufferedImage orig = decoded == null ? null
                    : com.smartcgpa.service.ocr.ImageNormalizationUtil.downscaleToCap(decoded, MAX_WORKING_LONGEST_SIDE);
            if (decoded != null && orig != decoded) {
                decoded.flush();
            }
            if (orig == null) {
                ITesseract tesseract = createTesseractInstance();
                // Round 1 left this pass at the full default timeout.
                clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-file-start");
                String text = tesseract.doOCR(file);
                logOcrTimeoutIfAny(tesseract, reqId, "ocr-file");
                return text;
            }
            return performNormalizedOcr(orig, deadlineMs, reqId);
        } catch (IllegalArgumentException e) {
            log.error("Image security check failed in performOcrOnFile: {}", e.getMessage());
            throw e;
        } catch (Throwable t) {
            log.warn("Tesseract OCR direct failed: {}", t.getMessage());
            return "";
        }
    }

    public record PdfOcrResult(
            String text,
            byte[] firstPageBytes,
            int pageCount,
            String dimensions,
            long renderPrepMs,
            long tesseractMs,
            int timeoutCount,
            List<String> warnings
    ) {}

    private PdfOcrResult performOcrOnPdf(PDDocument document, long deadlineMs, String reqId, boolean aiConsent) {
        try {
            PdfOcrResult permitted = withOcrPermit(deadlineMs,
                    () -> performOcrOnPdfLocked(document, deadlineMs, reqId, aiConsent));
            if (permitted != null) {
                return permitted;
            }
            return new PdfOcrResult("", null, document.getNumberOfPages(), "N/A", 0, 0, 0,
                    List.of("OCR was busy with other marksheets; please verify manually or tap Retry"));
        } catch (Exception e) {
            log.warn("PDF rasterization OCR failed: {}", e.getMessage());
            return new PdfOcrResult("", null, document.getNumberOfPages(), "N/A", 0, 0, 0,
                    List.of("PDF OCR did not complete; please verify manually"));
        }
    }

    private PdfOcrResult performOcrOnPdfLocked(PDDocument document, long deadlineMs, String reqId, boolean aiConsent) {
        StringBuilder sb = new StringBuilder();
        List<String> warnings = new ArrayList<>();
        byte[] firstPageBytes = null;
        String dimensions = "N/A";
        long totalRenderPrepMs = 0;
        long totalTesseractMs = 0;
        int timeoutsBefore = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount();
        int pageLimit = maxPdfPages > 0 ? maxPdfPages : document.getNumberOfPages();
        int pages = Math.min(document.getNumberOfPages(), pageLimit); // OCR all pages up to the configured limit (F4)
        if (pages < document.getNumberOfPages()) {
            log.warn("PDF OCR truncated: processed {} of {} pages (maxPdfPages={})", pages, document.getNumberOfPages(), maxPdfPages);
        }
        try {
            PDFRenderer renderer = new PDFRenderer(document);
            for (int i = 0; i < pages; i++) {
                if (remainingMs(deadlineMs) <= 1_000) {
                    warnings.add("PDF OCR stopped after " + i + " of " + pages
                            + " pages due to the parse time budget; please verify manually");
                    log.warn("PDF OCR stopped at page {} of {}: parse deadline exhausted", i, pages);
                    break;
                }
                long tRender0 = System.currentTimeMillis();
                BufferedImage image = renderer.renderImageWithDPI(i, pdfDpi);
                if (i == 0 && image != null) {
                    dimensions = image.getWidth() + "x" + image.getHeight() + " (" + pdfDpi + " DPI)";
                    log.info("[PARSE][reqId={}] stage=pdf-page-rendered page={} dims={} remainingMs={}",
                            reqId, i + 1, dimensions, remainingMs(deadlineMs));
                    // First-page JPEG (<=1600px) only when Vision may run.
                    if (aiConsent) {
                        firstPageBytes = com.smartcgpa.service.ocr.ImageNormalizationUtil
                                .toJpegByteArray(image, MAX_VISION_LONGEST_SIDE, 0.88f);
                        log.info("[PARSE][reqId={}] stage=vision-image-prepared source=pdf visionBytes={} visionMime=image/jpeg",
                                reqId, firstPageBytes != null ? firstPageBytes.length : 0);
                    }
                }
                long tNorm0 = System.currentTimeMillis();
                BufferedImage norm0 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(image);
                totalRenderPrepMs += (System.currentTimeMillis() - tRender0);

                long tOcr0 = System.currentTimeMillis();
                ITesseract tesseract = createTesseractInstance();
                clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-pdf-page-start");
                String text0 = tesseract.doOCR(norm0);
                logOcrTimeoutIfAny(tesseract, reqId, "ocr-pdf-page");
                totalTesseractMs += (System.currentTimeMillis() - tOcr0);
                boolean pageOcrTimedOut = tesseract instanceof com.smartcgpa.service.ocr.SafeTesseract safe
                        && safe.isLastCallTimedOut();

                // Only attempt 180 deg rotation if text is unexpectedly short,
                // it's page 0, the first pass did not time out, and the parse
                // budget still has room for another OCR pass.
                if ((text0 == null || text0.trim().length() < 30) && i == 0
                        && !pageOcrTimedOut && remainingMs(deadlineMs) > 7_000) {
                    long tRot0 = System.currentTimeMillis();
                    BufferedImage rot180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.rotate(image, 180);
                    BufferedImage norm180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(rot180);
                    totalRenderPrepMs += (System.currentTimeMillis() - tRot0);

                    long tOcrRot0 = System.currentTimeMillis();
                    // Re-clamp: the first pass already consumed part of the
                    // budget (round 1 reused its timeout for the 2nd pass).
                    clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-pdf-rot180-start");
                    String text180 = tesseract.doOCR(norm180);
                    logOcrTimeoutIfAny(tesseract, reqId, "ocr-pdf-rot180");
                    totalTesseractMs += (System.currentTimeMillis() - tOcrRot0);
                    if (text180 != null && text180.trim().length() > (text0 == null ? 0 : text0.trim().length())) {
                        text0 = text180;
                    }
                }
                sb.append(text0 != null ? text0 : "").append("\n");
                // Release page rasters before rendering the next page.
                if (norm0 != null) norm0.flush();
                if (image != null) image.flush();
                image = null;
                if (pageOcrTimedOut && i + 1 < pages) {
                    // A timed-out engine will almost certainly time out on
                    // the next page too; do not spend the whole budget
                    // proving it page by page.
                    warnings.add("PDF OCR stopped after " + (i + 1) + " of " + pages
                            + " pages because OCR timed out; please verify manually");
                    break;
                }
            }
        } catch (Throwable t) {
            log.warn("PDF rasterization OCR failed: {}", t.getMessage());
        }
        int timeoutsAfter = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount();
        return new PdfOcrResult(sb.toString(), firstPageBytes, pages, dimensions, totalRenderPrepMs, totalTesseractMs, (timeoutsAfter - timeoutsBefore), warnings);
    }

    private String performNormalizedOcr(BufferedImage srcImage, long deadlineMs, String reqId) {
        ITesseract tesseract = createTesseractInstance();
        try {
            // Normalize first, then clamp to what actually remains.
            BufferedImage norm0 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(srcImage);
            clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-normalized-start");
            String text0 = tesseract.doOCR(norm0);
            logOcrTimeoutIfAny(tesseract, reqId, "ocr-normalized");
            boolean timedOut = tesseract instanceof com.smartcgpa.service.ocr.SafeTesseract safe
                    && safe.isLastCallTimedOut();

            // Check if rotation needed: if text is empty or very short, try
            // 180 degrees -- only if the first pass did not time out and the
            // parse budget still has room for another OCR pass.
            if ((text0 == null || text0.trim().length() < 30) && !timedOut && remainingMs(deadlineMs) > 7_000) {
                BufferedImage rot180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.rotate(srcImage, 180);
                BufferedImage norm180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(rot180);
                clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-rot180-start");
                String text180 = tesseract.doOCR(norm180);
                logOcrTimeoutIfAny(tesseract, reqId, "ocr-rot180");
                if (text180 != null && text180.trim().length() > (text0 == null ? 0 : text0.trim().length())) {
                    return text180;
                }
            }
            return text0 != null ? text0 : "";
        } catch (Throwable t) {
            log.warn("Normalized OCR execution encountered warning: {}", t.getMessage());
            if (remainingMs(deadlineMs) <= 7_000) {
                return "";
            }
            try {
                clampOcrTimeout(tesseract, deadlineMs, reqId, "ocr-fallback-start");
                String text = tesseract.doOCR(srcImage);
                logOcrTimeoutIfAny(tesseract, reqId, "ocr-fallback");
                return text;
            } catch (Throwable fallbackErr) {
                return "";
            }
        }
    }

    private ITesseract createTesseractInstance() {
        return com.smartcgpa.service.ocr.SafeTesseract.create(tesseractDataPath);
    }

    private String cleanSubjectCode(String raw) {
        if (raw == null) return "";
        String code = raw.trim().toUpperCase(Locale.ROOT);
        // Correct OCR artifact duplicate letters, e.g. "CCCW331" -> "CCW331", "CCWW331" -> "CCW331"
        if (code.length() == 7 && code.startsWith("CCC")) {
            code = code.substring(1);
        }
        if (code.length() == 7 && code.startsWith("CCWW")) {
            code = "CCW" + code.substring(4);
        }
        // Correct T3681 -> IT3681 if missing leading 'I'
        if (code.equals("T3681")) {
            code = "IT3681";
        }
        return code;
    }

    private String cleanGrade(String raw) {
        if (raw == null) return "";
        String grade = raw.replaceAll("[\\(\\)\\[\\]]", "").trim().toUpperCase(Locale.ROOT);
        if (grade.equals("OO") || grade.equals("0") || grade.equals("O0") || grade.equals("OT") || grade.equals("FE") || grade.equals("FE)") || grade.equals("FO")) {
            return "O";
        }
        if (grade.equals("BE") || grade.equals("BT") || grade.equals("B7") || grade.equals("B*")) {
            return "B+";
        }
        if (grade.equals("AE") || grade.equals("AT") || grade.equals("A7") || grade.equals("A*")) {
            return "A+";
        }
        return grade;
    }

    private boolean isValidSubjectCode(String code) {
        return code != null && code.matches("^[A-Z]{2,4}\\d{3,4}$");
    }

    private boolean isValidGrade(String grade) {
        return grade != null && grade.matches("^(O|S|A\\+|A|B\\+|B|C\\+|C|RA|SA|W|U)$");
    }

    // --- Dedupe / merge helpers (F3, F4, F7) ---

    static boolean isExactDuplicate(List<ExtractedSubjectDto> existing, String code, String grade,
                                    boolean isArrear, Integer originalSemester) {
        for (ExtractedSubjectDto s : existing) {
            if (s.subjectCode() != null && s.subjectCode().equalsIgnoreCase(code)
                    && s.grade() != null && grade != null && s.grade().equalsIgnoreCase(grade)
                    && Boolean.TRUE.equals(s.isArrear()) == isArrear
                    && Objects.equals(s.originalSemester(), originalSemester)) {
                return true;
            }
        }
        return false;
    }

    static boolean isRepeatCode(List<ExtractedSubjectDto> existing, String code) {
        return existing.stream().anyMatch(s -> s.subjectCode() != null && s.subjectCode().equalsIgnoreCase(code));
    }

    static String appendReason(String existing, String addition) {
        if (addition == null || addition.isBlank()) return existing != null ? existing : "";
        if (existing == null || existing.isBlank()) return addition.trim();
        return existing.contains(addition.trim()) ? existing : existing + "; " + addition.trim();
    }

    private static ExtractedSubjectDto withConfirmation(ExtractedSubjectDto s, String reason) {
        return new ExtractedSubjectDto(
                s.subjectCode(), s.subjectName(), s.credits(), s.grade(), s.confidence(),
                true, appendReason(s.confirmationReason(), reason), s.isBacklog(),
                s.sourceFileName(), s.pageNumber(), s.creditSource(), s.evidence(), s.status(),
                s.internalMarks(), s.externalMarks(), s.totalMarks(), s.originalSemester(), s.isArrear());
    }

    // --- Round 3: garbage-row filtering / merge supersede ---

    private static final Pattern VALID_SUBJECT_CODE_PATTERN = Pattern.compile(
            "^([A-Z]{2,4}\\d{3,4}|\\d{2}[A-Z]{2,4}\\d{2,3}|[A-Z]{2,3}\\d{2})$");

    /** Plausible subject code (HS3152, CCS341, CS101, 18CS51); 'ere,' / '' / 'ME' are not. */
    static boolean hasValidSubjectCode(ExtractedSubjectDto s) {
        if (s == null || s.subjectCode() == null) return false;
        String code = s.subjectCode().trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
        return VALID_SUBJECT_CODE_PATTERN.matcher(code).matches();
    }

    /**
     * A name that looks like a real subject name: at least two words of
     * 3+ letters, or one word of 5+ letters, letters/spaces/&amp;/- only.
     * Header fragments and OCR debris ('ere,', 'of Subject', 'Unknown
     * Subject') are not plausible.
     */
    static boolean hasPlausibleSubjectName(ExtractedSubjectDto s) {
        if (s == null || s.subjectName() == null) return false;
        String name = s.subjectName().trim();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("of subject") || lower.contains("name of")
                || lower.contains("subject name") || lower.equals("unknown subject")
                || lower.contains("counsellor") || lower.contains("counselor")
                || lower.contains("signature") || lower.contains("comments by")) {
            return false;
        }
        if (!name.matches("[A-Za-z][A-Za-z &\\-\\.']*")) {
            return false;
        }
        String[] words = name.split("\\s+");
        int solidWords = 0;
        for (String w : words) {
            if (w.replaceAll("[^A-Za-z]", "").length() >= 3) solidWords++;
        }
        if (solidWords >= 2) return true;
        return words.length == 1 && name.replaceAll("[^A-Za-z]", "").length() >= 5;
    }

    /**
     * OCR/Vision debris row: no valid subject code, unverified, and either
     * a garbled/short name or missing credits. Live example (20 Dec):
     * code='' name='ere,' grade A+ credits null UNVERIFIED confidence 0,
     * kept alongside 9 correct Vision rows. Rows with a valid code are
     * NEVER garbage, so legitimate arrear repeats (same code, different
     * grade/section) always survive.
     */
    static boolean isGarbageRow(ExtractedSubjectDto s) {
        if (s == null) return true;
        if (hasValidSubjectCode(s)) return false;
        boolean unverified = s.creditSource() == null
                || s.creditSource() == CreditSource.UNVERIFIED;
        if (!unverified) return false;
        return !hasPlausibleSubjectName(s) || s.credits() == null;
    }

    /** A row good enough to supersede garbage: valid code present. */
    private static boolean isBetterRow(ExtractedSubjectDto s) {
        return hasValidSubjectCode(s);
    }

    /**
     * Removes garbage rows in place when at least one better (valid-code)
     * row exists; returns how many were dropped. When garbage is all we
     * have, nothing is dropped (caller warns) -- a flagged row the user
     * can fix beats silently losing a subject.
     */
    static int dropGarbageRowsIfBetterExist(List<ExtractedSubjectDto> subjects) {
        if (subjects == null || subjects.isEmpty()) return 0;
        boolean betterExists = subjects.stream().anyMatch(MarksheetExtractionServiceImpl::isBetterRow);
        if (!betterExists) return 0;
        int before = subjects.size();
        subjects.removeIf(MarksheetExtractionServiceImpl::isGarbageRow);
        return before - subjects.size();
    }

    /** Table-header words that are never part of a person's name. */
    private static final Set<String> NAME_HEADER_TOKENS = Set.of(
            "credit", "credits", "grade", "grades", "subject", "subjects",
            "code", "codes", "marks", "title", "course", "courses",
            "result", "results", "pass", "fail", "status", "semester",
            "register", "university", "department", "program", "programme",
            "batch", "student", "name", "examination", "total", "internal",
            "external", "counsellor", "counselor", "degree", "branch");

    /**
     * Sanitizes a student name: header fragments OCR/Vision sometimes
     * return ('of Subject', 'Name of the Student', 'Credits Grade')
     * become null instead of being shown/saved as a person.
     */
    static String sanitizeStudentName(String name) {
        if (name == null) return null;
        String trimmed = name.trim().replaceAll("\\s+", " ");
        if (trimmed.length() < 3) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("of subject") || lower.contains("name of")
                || lower.contains("subject name") || lower.contains("student name")
                || trimmed.matches(".*\\d.*")) {
            return null;
        }
        // Header fragments such as "Credits Grade" (from the column header
        // "Subject Name Credits Grade") contain header tokens; a real name
        // never does. Previously only a few phrases were blocked, so
        // "Credits Grade" was returned as the student name.
        for (String token : lower.split("[^a-z]+")) {
            if (NAME_HEADER_TOKENS.contains(token)) {
                return null;
            }
        }
        return trimmed;
    }

    /** First plausible "Name: ..." match, skipping table-header matches. */
    static String extractStudentName(String rawText) {
        if (rawText == null || rawText.isBlank()) return null;
        Matcher matcher = STUDENT_NAME_PATTERN.matcher(rawText);
        while (matcher.find()) {
            String candidate = sanitizeStudentName(matcher.group(1));
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * A register number is kept whole or not at all: 11-12 digits, not an
     * all-same-digit placeholder (e.g. twelve zeros). Alphanumeric IDs
     * (other universities' USNs) pass through uppercased. Anything else
     * (including a 13-digit run) becomes null for manual entry instead of
     * a silently truncated value.
     */
    static String sanitizeRegisterNumber(String registerNumber) {
        if (registerNumber == null) return null;
        String trimmed = registerNumber.trim().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty()) return null;
        if (trimmed.matches("\\d+")) {
            if (trimmed.length() < 11 || trimmed.length() > 12) return null;
            if (trimmed.chars().distinct().count() == 1) return null;
            return trimmed;
        }
        return trimmed.matches("[A-Z0-9]{6,20}") && trimmed.matches(".*\\d.*")
                ? trimmed : null;
    }

    /** Labelled register number first (full digit run), else a bounded 11-12 digit run. */
    static String extractRegisterNumber(String rawText) {
        if (rawText == null || rawText.isBlank()) return null;
        Matcher labelled = REGISTER_NO_PATTERN.matcher(rawText);
        while (labelled.find()) {
            String candidate = sanitizeRegisterNumber(labelled.group(1));
            if (candidate != null) {
                return candidate;
            }
            // A labelled but invalid/placeholder value must not fall back
            // to some other number elsewhere on the sheet.
            return null;
        }
        Matcher unlabelled = UNLABELLED_REGISTER_NO_PATTERN.matcher(rawText);
        while (unlabelled.find()) {
            String candidate = sanitizeRegisterNumber(unlabelled.group(1));
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static final Pattern DISTINCT_CODE_PATTERN = Pattern.compile("\\b[A-Za-z]{2,4}\\d{3,4}\\b");

    /** Distinct subject-code-looking tokens in OCR text (uppercased). */
    static Set<String> distinctSubjectCodes(String text) {
        Set<String> codes = new HashSet<>();
        if (text == null || text.isBlank()) return codes;
        Matcher matcher = DISTINCT_CODE_PATTERN.matcher(text);
        while (matcher.find()) {
            codes.add(matcher.group().toUpperCase(Locale.ROOT));
        }
        return codes;
    }

    static long codedSubjectCount(List<ExtractedSubjectDto> subjects) {
        if (subjects == null) return 0;
        return subjects.stream().filter(MarksheetExtractionServiceImpl::hasValidSubjectCode).count();
    }

    /** OCR text showing more distinct subject codes wins; ties go to the longer text. */
    static String chooseOcrText(String fullText, String probeText) {
        if (probeText == null || probeText.isBlank()) return fullText == null ? "" : fullText;
        if (fullText == null || fullText.isBlank()) return probeText;
        int fullCodes = distinctSubjectCodes(fullText).size();
        int probeCodes = distinctSubjectCodes(probeText).size();
        if (probeCodes != fullCodes) {
            return probeCodes > fullCodes ? probeText : fullText;
        }
        return probeText.length() > fullText.length() ? probeText : fullText;
    }

    /**
     * Overall confidence must not read 1.00 when the extraction itself
     * flagged warnings or rows needing confirmation: cap at 0.84 (just
     * below the 0.85 manual-review threshold) in those cases.
     */
    static BigDecimal capOverallConfidence(BigDecimal base, boolean hasWarnings,
                                           boolean anyNeedsConfirmation) {
        if (base == null) return BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        if ((hasWarnings || anyNeedsConfirmation)
                && base.compareTo(BigDecimal.valueOf(0.84)) > 0) {
            return BigDecimal.valueOf(0.84).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        return base;
    }

    private static final Set<String> KNOWN_DEGREES = Set.of(
            "BE", "BTECH", "BSC", "BCOM", "BCA", "BA", "BARCH", "MBBS", "BDS",
            "MTECH", "MBA", "MCA", "MSC", "MA", "MPHIL", "PHD", "DIPLOMA");

    /**
     * Sanitizes a degree: only known degrees survive. Bare 'ME' (a common
     * header fragment, e.g. from 'NAME') becomes null, while dotted
     * 'M.E.'/'M.E' is kept as the real postgraduate degree.
     */
    static String sanitizeDegree(String degree) {
        if (degree == null) return null;
        String trimmed = degree.trim();
        if (trimmed.isEmpty()) return null;
        String normalized = trimmed.toUpperCase(Locale.ROOT).replaceAll("[.\\s]", "");
        if (normalized.equals("ME")) {
            return trimmed.contains(".") ? trimmed : null;
        }
        return KNOWN_DEGREES.contains(normalized) ? trimmed : null;
    }

    /**
     * Merge Vision rows into OCR rows (F7 + round 3 supersede): agreeing
     * Vision rows add nothing, grade conflicts for the same code flag the
     * OCR row for confirmation, Vision-only coded rows are appended
     * (already flagged needsConfirmation by the resolver), and garbage
     * rows from EITHER source are dropped when valid coded rows exist --
     * OCR debris Vision did not return must not survive a good Vision
     * result, and Vision debris must not pollute good OCR. OCR-only coded
     * rows (including arrear repeats) are still kept.
     */
    public static List<ExtractedSubjectDto> mergeVisionSubjects(List<ExtractedSubjectDto> ocrSubjects,
                                                         List<ExtractedSubjectDto> visionSubjects) {
        List<ExtractedSubjectDto> result = new ArrayList<>(ocrSubjects != null ? ocrSubjects : List.of());
        if (visionSubjects == null || visionSubjects.isEmpty()) {
            dropGarbageRowsIfBetterExist(result);
            return result;
        }
        boolean betterExists = result.stream().anyMatch(MarksheetExtractionServiceImpl::isBetterRow)
                || visionSubjects.stream().anyMatch(MarksheetExtractionServiceImpl::isBetterRow);
        for (ExtractedSubjectDto vs : visionSubjects) {
            if (vs == null) continue;
            if (betterExists && isGarbageRow(vs)) continue;
            if (vs.subjectCode() == null || vs.subjectCode().isBlank()) {
                // Code-less Vision row: keep only when nothing better
                // exists anywhere (flagged row beats silent loss).
                if (!betterExists) result.add(vs);
                continue;
            }
            int conflictIndex = -1;
            boolean agrees = false;
            for (int i = 0; i < result.size(); i++) {
                ExtractedSubjectDto s = result.get(i);
                if (s.subjectCode() == null || !s.subjectCode().equalsIgnoreCase(vs.subjectCode())) continue;
                if (s.grade() != null && vs.grade() != null && s.grade().equalsIgnoreCase(vs.grade())) {
                    agrees = true;
                    break;
                }
                if (conflictIndex < 0
                        || Boolean.TRUE.equals(s.isArrear()) == Boolean.TRUE.equals(vs.isArrear())) {
                    conflictIndex = i;
                }
            }
            if (agrees) continue;
            if (conflictIndex >= 0) {
                ExtractedSubjectDto s = result.get(conflictIndex);
                result.set(conflictIndex, withConfirmation(s,
                        "Vision grade '" + vs.grade() + "' conflicts with OCR grade '" + s.grade()
                                + "' for " + s.subjectCode() + "; please confirm"));
            } else {
                result.add(vs);
            }
        }
        dropGarbageRowsIfBetterExist(result);
        return result;
    }

    /** Max pages sent to Vision per parse (round 2 cap; was maxPdfPages). */
    static final int MAX_VISION_PAGES = 3;

    /**
     * One JPEG image per page, up to {@link #MAX_VISION_PAGES}, for per-page
     * Vision (F4). Decodable pages are JPEG at &lt;=1600px (small base64
     * payload); an undecodable upload passes through raw with its real
     * mimeType. Round 3; previously full-size PNG / raw bytes labelled PNG.
     */
    /** One Vision page: bytes plus the mimeType that truthfully describes them. */
    record PageImage(byte[] bytes, String mimeType) {}

    private List<PageImage> extractPageImageBytes(File sourceFile, String mimeType, byte[] orientedImageBytes, long deadlineMs) {
        List<PageImage> pages = new ArrayList<>();
        try {
            if ("application/pdf".equals(mimeType)) {
                try (PDDocument doc = Loader.loadPDF(sourceFile)) {
                    int pageLimit = maxPdfPages > 0 ? maxPdfPages : doc.getNumberOfPages();
                    int count = Math.min(doc.getNumberOfPages(), Math.min(pageLimit, MAX_VISION_PAGES));
                    PDFRenderer renderer = new PDFRenderer(doc);
                    for (int i = 0; i < count; i++) {
                        if (i > 0 && remainingMs(deadlineMs) <= 5_000) {
                            log.warn("Vision page rendering stopped at page {} of {}: parse deadline nearly exhausted", i, count);
                            break;
                        }
                        BufferedImage bim = renderer.renderImageWithDPI(i, 150);
                        byte[] jpeg = com.smartcgpa.service.ocr.ImageNormalizationUtil
                                .toJpegByteArray(bim, MAX_VISION_LONGEST_SIDE, 0.88f);
                        if (bim != null) bim.flush();
                        if (jpeg != null && jpeg.length > 0) {
                            pages.add(new PageImage(jpeg, "image/jpeg"));
                        }
                    }
                }
            } else if (orientedImageBytes != null && orientedImageBytes.length > 0) {
                pages.add(new PageImage(orientedImageBytes, "image/jpeg"));
            } else if (sourceFile.exists() && sourceFile.isFile()) {
                // No oriented bytes (decode fallback): decode capped and
                // re-encode JPEG instead of holding the raw upload bytes.
                BufferedImage decoded = null;
                try {
                    decoded = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafelyCapped(
                            sourceFile, maxImageWidth, maxImageHeight, maxImagePixels, MAX_VISION_LONGEST_SIDE);
                } catch (Exception decodeFailure) {
                    // Truncated/undecodable: raw pass-through below.
                    log.warn("Vision fallback decode failed, passing raw upload to Vision: {}",
                            decodeFailure.getMessage());
                }
                if (decoded != null) {
                    byte[] jpeg = com.smartcgpa.service.ocr.ImageNormalizationUtil
                            .toJpegByteArray(decoded, MAX_VISION_LONGEST_SIDE, 0.88f);
                    decoded.flush();
                    if (jpeg != null && jpeg.length > 0) {
                        pages.add(new PageImage(jpeg, "image/jpeg"));
                    }
                }
                if (pages.isEmpty()) {
                    // ImageIO could not decode it (truncated header, or a
                    // format Gemini accepts but ImageIO does not, e.g.
                    // WebP): pass the raw upload through with its real
                    // mimeType rather than skipping Vision entirely. The
                    // provider re-encodes/sniffs and any provider error is
                    // surfaced as a warning by the caller.
                    pages.add(new PageImage(java.nio.file.Files.readAllBytes(sourceFile.toPath()),
                            mimeType != null && !mimeType.isBlank() ? mimeType : "image/jpeg"));
                }
            }
        } catch (Exception e) {
            log.warn("Could not extract image bytes for vision provider: {}", e.getMessage());
        }
        return pages;
    }
}
