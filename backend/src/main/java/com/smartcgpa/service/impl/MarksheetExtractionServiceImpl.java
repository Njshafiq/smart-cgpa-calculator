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

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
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
    @org.springframework.beans.factory.annotation.Value("${app.extraction.parse-deadline-ms:60000}")
    private long parseDeadlineMs = 60_000L;

    public void setParseDeadlineMs(long parseDeadlineMs) {
        this.parseDeadlineMs = parseDeadlineMs;
    }

    private long effectiveParseDeadlineMs() {
        return parseDeadlineMs > 0 ? parseDeadlineMs : 60_000L;
    }

    private final ThreadPoolExecutor extractionExecutor = new ThreadPoolExecutor(
            1, 1, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2),
            runnable -> {
                Thread t = new Thread(runnable, "marksheet-extraction");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    {
        // Idle extraction threads (many short-lived instances in tests) expire.
        extractionExecutor.allowCoreThreadTimeOut(true);
    }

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
        Future<ExtractionResultDto> future;
        try {
            future = extractionExecutor.submit(() ->
                    extractTextAndParse(uploadId, storagePath, mimeType, aiConsent, reqId, deadlineEpochMs));
        } catch (RejectedExecutionException e) {
            log.warn("[PARSE][reqId={}] stage=queue-full budgetMs={} (extraction busy; returning partial result)",
                    reqId, budgetMs);
            return partialTimedOutResult(uploadId,
                    "Server is busy parsing another marksheet right now. Please wait a few seconds and tap Retry.");
        }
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

    // Pattern 1: Classical 4-token with explicit credits, e.g. "CS3351 Digital Principles 4.0 A+"
    private static final Pattern SUBJECT_LINE_PATTERN = Pattern.compile(
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(.+?)\\s+([0-9](?:\\.[0-9])?)\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    // Pattern 2: Anna University provisional table row:
    // e.g. "03 CS3352 Data Science B+ Pass" or "1 CCS341 Data Warehousing B+ Pass" or "CCS341 Data Warehousing B+ Pass"
    private static final Pattern ANNA_UNIV_ROW_WITH_SEM_PATTERN = Pattern.compile(
            "^(\\d+)\\s+(\\d+)\\s+([A-Za-z0-9]{5,7})\\s+(.+?)\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U|P|S|D|E|F|AB|BE|AE|BT|AT|OO)\\s+(?:Pass|Fail|RA|Cleared|Completed|PASS|FAIL)\\b",
            Pattern.CASE_INSENSITIVE
    );

    // Fallback pattern without explicit semester column (e.g. S.No + Code + Name + Grade + Pass)
    private static final Pattern ANNA_UNIV_ROW_PATTERN = Pattern.compile(
            "^(?:([0-9]{1,2})\\s+)?([A-Za-z0-9]{5,7})\\s+(.+?)\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U|P|S|D|E|F|AB|BE|AE|BT|AT|OO)\\s+(?:Pass|Fail|RA|Cleared|Completed|PASS|FAIL)\\b",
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
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern REGISTER_NO_PATTERN = Pattern.compile("(?i)(?:Register\\s*(?:No\\.?)?\\s*[:\\.]?\\s*)?(\\d{11,12})\\b");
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
        ExtractionResultDto result = runExtractionBounded(
                uploadEntity.getId(), stored.storagePath(), stored.mimeType(), aiConsent, reqId);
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
        FileStorageService.StoredFile stored = fileStorageService.storeEphemeral(file);
        log.info("[PARSE][reqId={}] stage=stored mode=guest sizeBytes={} mimeType={}",
                reqId, stored.sizeBytes(), stored.mimeType());
        try {
            ExtractionResultDto result = runExtractionBounded(
                    null, stored.storagePath(), stored.mimeType(), aiConsent, reqId);
            log.info("[PARSE][reqId={}] stage=extraction-returned mode=guest subjects={} needsManualReview={} timedOut={}",
                    reqId, result.subjects().size(), result.needsManualReview(), result.timedOut());
            return result;
        } finally {
            fileStorageService.deleteFile(stored.storagePath());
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
                    PdfOcrResult ocrResult = performOcrOnPdf(document, deadlineMs, requestId, aiConsent);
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
                BufferedImage orig = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafely(sourceFile, maxImageWidth, maxImageHeight, maxImagePixels);
                if (orig != null) {
                    dimensions = orig.getWidth() + "x" + orig.getHeight();
                    log.info("[PARSE][reqId={}] stage=image-decoded dims={} remainingMs={}",
                            requestId, dimensions, remainingMs(deadlineMs));
                    int timeoutsBefore = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount();
                    ITesseract tesseract = createTesseractInstance();
                    long tOcr0 = System.currentTimeMillis();
                    log.info("[PARSE][reqId={}] stage=orientation-start dims={} remainingMs={}",
                            requestId, dimensions, remainingMs(deadlineMs));
                    com.smartcgpa.service.ocr.ImageNormalizationUtil.OrientationResult orientResult =
                            com.smartcgpa.service.ocr.ImageNormalizationUtil.detectAndOrient(orig, tesseract, deadlineMs);
                    tTesseract = System.currentTimeMillis() - tOcr0;
                    timeoutCount = com.smartcgpa.service.ocr.SafeTesseract.getGlobalTimeoutCount() - timeoutsBefore;
                    log.info("[PARSE][reqId={}] stage=orientation-end angle={} score={} ocrTimeouts={} elapsedMs={} remainingMs={}",
                            requestId, orientResult.rotationAngle(), orientResult.score(),
                            timeoutCount, tTesseract, remainingMs(deadlineMs));
                    tPrep = Math.max(0, (System.currentTimeMillis() - tImg0) - tTesseract);
                    rawText = orientResult.ocrText();
                    // PNG encode only when Vision may actually run: round 1
                    // paid it on every parse, including aiConsent=false.
                    if (aiConsent) {
                        orientedImageBytes = com.smartcgpa.service.ocr.ImageNormalizationUtil.toByteArray(orientResult.orientedImage(), "png");
                    }
                } else {
                    log.info("[PARSE][reqId={}] stage=image-decode-null fallback=direct-ocr remainingMs={}",
                            requestId, remainingMs(deadlineMs));
                    rawText = performOcrOnFile(sourceFile, deadlineMs, requestId);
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
                if (timeoutCount == 0 && remainingMs(deadlineMs) > 10_000) {
                    rawText = performOcrOnFile(sourceFile, deadlineMs, requestId);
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

        // 1. Extract Register Number
        String registerNumber = null;
        Matcher regMatcher = REGISTER_NO_PATTERN.matcher(rawText);
        if (regMatcher.find()) {
            registerNumber = regMatcher.group(1);
        }

        // 2. Extract Student Name
        String studentName = null;
        Matcher nameMatcher = STUDENT_NAME_PATTERN.matcher(rawText);
        if (nameMatcher.find()) {
            String candidate = nameMatcher.group(1).trim();
            if (!candidate.isEmpty()) {
                studentName = candidate;
            }
        }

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
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(normalizedCode, normalizedGrade, credits, checkAnnaCurriculum ? "2021" : null);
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
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(normalizedCode, normalizedGrade, credits, checkAnnaCurriculum ? "2021" : null);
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
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, checkAnnaCurriculum ? "2021" : null);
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
                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, checkAnnaCurriculum ? "2021" : null);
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

        // Fallback Router: If standard patterns yield no usable rows,
        // invoke the generic layout-agnostic parser to reconstruct rows from rawText
        if (extractedSubjects.isEmpty()) {
            GenericLayoutAgnosticExtractor genericExtractor = new GenericLayoutAgnosticExtractor(curriculumLookupService, confidenceEvaluator, fileStorageService);
            ExtractionResultDto fallbackResult = genericExtractor.parseRawText(rawText, null);
            extractedSubjects.addAll(fallbackResult.subjects());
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

        // Vision AI Fallback: Triggered when conventional OCR yields 0 rows, low confidence,
        // incomplete rows, or recognized academic grade sheet with unparseable handwriting
        boolean hasAcademicSignals = com.smartcgpa.service.extractor.AcademicDocumentDetector.hasAcademicSignals(rawText);
        BigDecimal currentConfidence = confidenceEvaluator.computeOverallConfidence(extractedSubjects);
        boolean shouldTriggerVision = aiConsent && visionProvider != null && visionProvider.isAvailable() && (
                extractedSubjects.isEmpty()
                || extractedSubjects.size() < 4
                || currentConfidence.compareTo(BigDecimal.valueOf(0.75)) < 0
                || extractedSubjects.stream().allMatch(ExtractedSubjectDto::needsConfirmation)
                || (hasAcademicSignals && extractedSubjects.size() < 6)
        );

        log.info("[PARSE][reqId={}] stage=parse-end subjects={} elapsedMs={} remainingMs={} visionTriggered={}",
                requestId, extractedSubjects.size(), System.currentTimeMillis() - tParse0,
                remainingMs(deadlineMs), shouldTriggerVision);
        if (shouldTriggerVision && remainingMs(deadlineMs) < 8_000) {
            // Vision needs a real slice of budget; starting one with <8s
            // left (round 1: <=5s, then a full unclamped 30s provider call)
            // is how slow OCR + Vision exceeded the client timeout.
            extractionWarnings.add("Vision check skipped because OCR used the parse time budget; please verify manually");
            log.warn("[PARSE][reqId={}] stage=vision-skipped reason=deadline remainingMs={}",
                    requestId, remainingMs(deadlineMs));
            shouldTriggerVision = false;
        }

        if (shouldTriggerVision) {
            long tGemini0 = System.currentTimeMillis();
            log.info("[PARSE][reqId={}] stage=vision-start remainingMs={}",
                    requestId, remainingMs(deadlineMs));
            try {
                // F4: Vision runs per page (up to maxPdfPages), not page 1 only,
                // and its rows are merged with OCR rows instead of replacing them.
                List<byte[]> pageImages = extractPageImageBytes(sourceFile, mimeType, orientedImageBytes, deadlineMs);
                if ("application/pdf".equals(mimeType) && pdfPages > pageImages.size()) {
                    extractionWarnings.add("Vision processed " + pageImages.size() + " of " + pdfPages
                            + " pages; later pages were not vision-checked, please verify manually");
                }
                int pageIndex = 0;
                for (byte[] imgBytes : pageImages) {
                    pageIndex++;
                    if (imgBytes == null || imgBytes.length == 0) continue;
                    if (remainingMs(deadlineMs) < 8_000) {
                        extractionWarnings.add("Vision stopped after " + (pageIndex - 1) + " of " + pageImages.size()
                                + " pages due to the parse time budget; please verify manually");
                        log.warn("[PARSE][reqId={}] stage=vision-stopped page={} remainingMs={}",
                                requestId, pageIndex, remainingMs(deadlineMs));
                        break;
                    }
                    // Clamp the provider to the remaining budget minus a
                    // 2s reserve for resolver/serialization/return.
                    long visionTimeoutMs = Math.max(1_000L, remainingMs(deadlineMs) - 2_000L);
                    log.info("[PARSE][reqId={}] stage=vision-page-start page={} visionTimeoutMs={} remainingMs={}",
                            requestId, pageIndex, visionTimeoutMs, remainingMs(deadlineMs));
                    RawVisionObservationDto visionObs = visionProvider.extractFromImage(imgBytes, "image/png", "Academic marksheet, semester examination grade sheet, or student record, page " + pageIndex, visionTimeoutMs);
                    log.info("[PARSE][reqId={}] stage=vision-page-end page={} success={} remainingMs={}",
                            requestId, pageIndex,
                            visionObs != null && visionObs.success(), remainingMs(deadlineMs));
                    if (visionObs == null || !visionObs.success() || visionObs.subjects() == null || visionObs.subjects().isEmpty()) {
                        continue;
                    }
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
                    if (visionObs.detectedDegree() != null && detectedDegree == null) detectedDegree = visionObs.detectedDegree();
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
                    extractedSubjects = mergeVisionSubjects(extractedSubjects, resolvedVision);

                    if (visionObs.detectedRegisterNumber() != null && registerNumber == null) {
                        registerNumber = visionObs.detectedRegisterNumber();
                    }
                    if (visionObs.detectedStudentName() != null && studentName == null) {
                        studentName = visionObs.detectedStudentName();
                    }
                }
            } catch (Exception e) {
                log.warn("[PARSE][reqId={}] stage=vision-error error={}", requestId, e.getMessage());
            } finally {
                tGemini = System.currentTimeMillis() - tGemini0;
                log.info("[PARSE][reqId={}] stage=vision-end elapsedMs={} remainingMs={}",
                        requestId, tGemini, remainingMs(deadlineMs));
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

        boolean isAcademicDocument = hasAcademicSignals || !extractedSubjects.isEmpty();
        BigDecimal overallConfidence = confidenceEvaluator.computeOverallConfidence(extractedSubjects);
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
            BufferedImage orig = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafely(file, maxImageWidth, maxImageHeight, maxImagePixels);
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
                    // First-page PNG only when Vision may run (aiConsent).
                    if (aiConsent) {
                        try (java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
                            javax.imageio.ImageIO.write(image, "PNG", baos);
                            firstPageBytes = baos.toByteArray();
                        } catch (Exception ignored) {}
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
        return grade != null && grade.matches("^(O|A\\+|A|B\\+|B|C|RA|SA|W|U)$");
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

    /**
     * Merge Vision rows into OCR rows (F7): OCR rows Vision did not return are
     * kept, agreeing Vision rows add nothing, grade conflicts for the same code
     * flag the OCR row for confirmation, and Vision-only rows are appended
     * (already flagged needsConfirmation by the resolver).
     */
    public static List<ExtractedSubjectDto> mergeVisionSubjects(List<ExtractedSubjectDto> ocrSubjects,
                                                         List<ExtractedSubjectDto> visionSubjects) {
        List<ExtractedSubjectDto> result = new ArrayList<>(ocrSubjects);
        if (visionSubjects == null) return result;
        for (ExtractedSubjectDto vs : visionSubjects) {
            if (vs == null || vs.subjectCode() == null || vs.subjectCode().isBlank()) continue;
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
        return result;
    }

    /** Max pages sent to Vision per parse (round 2 cap; was maxPdfPages). */
    static final int MAX_VISION_PAGES = 3;

    /** One image per page, up to {@link #MAX_VISION_PAGES}, for per-page Vision (F4). */
    private List<byte[]> extractPageImageBytes(File sourceFile, String mimeType, byte[] orientedImageBytes, long deadlineMs) {
        List<byte[]> pages = new ArrayList<>();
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
                        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                        javax.imageio.ImageIO.write(bim, "PNG", baos);
                        pages.add(baos.toByteArray());
                    }
                }
            } else if (orientedImageBytes != null && orientedImageBytes.length > 0) {
                pages.add(orientedImageBytes);
            } else if (sourceFile.exists() && sourceFile.isFile()) {
                com.smartcgpa.service.ocr.SafeImageIoUtil.validateAndGetDimensions(sourceFile, maxImageWidth, maxImageHeight, maxImagePixels);
                pages.add(java.nio.file.Files.readAllBytes(sourceFile.toPath()));
            }
        } catch (Exception e) {
            log.warn("Could not extract image bytes for vision provider: {}", e.getMessage());
        }
        return pages;
    }
}
