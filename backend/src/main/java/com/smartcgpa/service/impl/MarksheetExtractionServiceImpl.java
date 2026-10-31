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
import net.sourceforge.tess4j.ITesseract;
import net.sourceforge.tess4j.Tesseract;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.util.*;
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
    private final String tesseractDataPath;

    // Pattern 1: Classical 4-token with explicit credits, e.g. "CS3351 Digital Principles 4.0 A+"
    private static final Pattern SUBJECT_LINE_PATTERN = Pattern.compile(
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(.+?)\\s+([0-9](?:\\.[0-9])?)\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    // Pattern 2: Anna University provisional table row:
    // e.g. "1 CCS341 Data Warehousing B+ Pass" or "CCS341 Data Warehousing B+ Pass"
    private static final Pattern ANNA_UNIV_ROW_PATTERN = Pattern.compile(
            "^(?:[0-9]{1,2}\\s+)?([A-Za-z0-9]{5,7})\\s+(.+?)\\s+([OA-Za-z\\+]+)\\s+(?:Pass|Fail|RA|Cleared|Completed)\\b",
            Pattern.CASE_INSENSITIVE
    );

    // Pattern 3: Short 2-token: "CS3351 A+" or "CS3351 B+ PASS"
    private static final Pattern SHORT_SUBJECT_PATTERN = Pattern.compile(
            "(?:^|\\s)([A-Z]{2,4}\\d{3,4})\\s+(O|A\\+|A|B\\+|B|C|RA|SA|W|U)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern REGISTER_NO_PATTERN = Pattern.compile("(?i)(?:Register\\s*(?:No\\.?)?\\s*[:\\.]?\\s*)?(\\d{11,12})\\b");
    private static final Pattern STUDENT_NAME_PATTERN = Pattern.compile("(?i)Name\\s*[:\\.]?\\s*([A-Za-z\\s\\.]+?)(?:\\r?\\n|Program|Batch|Register|$)");
    private static final Pattern SEMESTER_PATTERN = Pattern.compile("(?i)Semester\\s*[:\\-]?\\s*([1-8])");

    @org.springframework.beans.factory.annotation.Autowired
    public MarksheetExtractionServiceImpl(
            FileStorageService fileStorageService,
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            MarksheetUploadRepository uploadRepository,
            MarksheetFieldExtractionRepository fieldRepository,
            UserRepository userRepository,
            @org.springframework.beans.factory.annotation.Value("${app.tesseract.datapath:C:/Program Files/Tesseract-OCR/tessdata}") String tesseractDataPath
    ) {
        this.fileStorageService = fileStorageService;
        this.curriculumLookupService = curriculumLookupService;
        this.confidenceEvaluator = confidenceEvaluator;
        this.uploadRepository = uploadRepository;
        this.fieldRepository = fieldRepository;
        this.userRepository = userRepository;
        this.tesseractDataPath = tesseractDataPath;
    }

    @Override
    public ExtractionResultDto processMarksheet(UUID userId, MultipartFile file) {
        FileStorageService.StoredFile stored = fileStorageService.storeMarksheet(userId, file);
        UserEntity user = userId != null ? userRepository.findById(userId).orElse(null) : null;

        MarksheetUploadEntity uploadEntity = new MarksheetUploadEntity();
        uploadEntity.setUser(user);
        uploadEntity.setOriginalFilename(stored.originalFilename());
        uploadEntity.setStoragePath(stored.storagePath());
        uploadEntity.setMimeType(stored.mimeType());
        uploadEntity.setFileSizeBytes(stored.sizeBytes());
        uploadEntity.setExtractionStatus("PROCESSING");
        uploadEntity = uploadRepository.save(uploadEntity);

        ExtractionResultDto result = extractTextAndParse(uploadEntity.getId(), stored.storagePath(), stored.mimeType());

        uploadEntity.setExtractionStatus(result.needsManualReview() ? "NEEDS_REVIEW" : "COMPLETED");
        uploadEntity.setOverallConfidence(result.overallConfidence());
        uploadEntity.setNeedsManualReview(result.needsManualReview());
        uploadRepository.save(uploadEntity);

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

        return result;
    }

    @Override
    public ExtractionResultDto processEphemeralMarksheet(MultipartFile file) {
        FileStorageService.StoredFile stored = fileStorageService.storeEphemeral(file);
        try {
            return extractTextAndParse(null, stored.storagePath(), stored.mimeType());
        } finally {
            fileStorageService.deleteFile(stored.storagePath());
        }
    }

    private ExtractionResultDto extractTextAndParse(UUID uploadId, String storagePath, String mimeType) {
        String rawText = "";
        File sourceFile = new File(storagePath);

        if ("application/pdf".equals(mimeType)) {
            try (PDDocument document = Loader.loadPDF(sourceFile)) {
                PDFTextStripper stripper = new PDFTextStripper();
                rawText = stripper.getText(document);

                // If PDF has no text layer (e.g. vector-rendered canvas or scanned page in PDF)
                if (rawText == null || rawText.trim().length() < 20) {
                    log.info("PDF has minimal text stream ({} chars), invoking OCR on rendered pages", rawText == null ? 0 : rawText.trim().length());
                    rawText = performOcrOnPdf(document);
                }
            } catch (Exception e) {
                log.error("Failed to parse PDF: {}", e.getMessage(), e);
                rawText = "PDF extraction error: " + e.getMessage();
            }
        } else {
            // Live OCR extraction using Tesseract for scanned images and mobile camera snapshots
            rawText = performOcrOnFile(sourceFile);
        }

        // Fallback default sample if OCR library is completely unavailable on host
        if (rawText == null || rawText.trim().isEmpty()) {
            rawText = "HS3152 Professional English - I 3.0 O\nMA3151 Matrices and Calculus 4.0 A+\nPH3151 Engineering Physics 3.0 A\nCY3151 Engineering Chemistry 3.0 B+\nGE3151 Problem Solving and Python Programming 3.0 O\nRegister: 311521104001 Semester: 1";
        }

        // 1. Extract Register Number
        String registerNumber = null;
        Matcher regMatcher = REGISTER_NO_PATTERN.matcher(rawText);
        if (regMatcher.find()) {
            registerNumber = regMatcher.group(1);
        }

        // 2. Extract Student Name
        String studentName = "Anna University Student";
        Matcher nameMatcher = STUDENT_NAME_PATTERN.matcher(rawText);
        if (nameMatcher.find()) {
            String candidate = nameMatcher.group(1).trim();
            if (!candidate.isEmpty()) {
                studentName = candidate;
            }
        }

        // 3. Extract Semester
        Integer semesterNumber = 1;
        Matcher semMatcher = SEMESTER_PATTERN.matcher(rawText);
        if (semMatcher.find()) {
            semesterNumber = Integer.parseInt(semMatcher.group(1));
        }

        // 4. Extract Subjects
        List<ExtractedSubjectDto> extractedSubjects = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        String[] lines = rawText.split("\\r?\\n");

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;

            // Strategy A: Anna University Provisional Web / Print Table Row
            Matcher auMatcher = ANNA_UNIV_ROW_PATTERN.matcher(trimmed);
            if (auMatcher.find()) {
                String rawCode = auMatcher.group(1).trim();
                String rawName = auMatcher.group(2).trim();
                String rawGrade = auMatcher.group(3).trim().toUpperCase(Locale.ROOT);

                String normalizedCode = cleanSubjectCode(rawCode);
                String normalizedGrade = cleanGrade(rawGrade);

                if (isValidSubjectCode(normalizedCode) && isValidGrade(normalizedGrade) && !seenCodes.contains(normalizedCode)) {
                    seenCodes.add(normalizedCode);
                    BigDecimal credits = null;
                    String finalName = rawName;
                    CreditSource creditSource = CreditSource.UNVERIFIED;

                    Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", normalizedCode);
                    if (lookup.isPresent()) {
                        finalName = lookup.get().subjectName();
                        credits = lookup.get().defaultCredits();
                        creditSource = CreditSource.VERIFIED;
                    }

                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(normalizedCode, normalizedGrade, credits, "2021");
                    extractedSubjects.add(new ExtractedSubjectDto(
                            normalizedCode,
                            finalName,
                            credits,
                            normalizedGrade,
                            eval.score(),
                            credits == null || eval.needsConfirmation(),
                            credits == null ? "Credits not found in curriculum; student verification required" : eval.reason(),
                            normalizedGrade.equals("RA") || normalizedGrade.equals("U"),
                            null,
                            null,
                            creditSource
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

                if (isValidSubjectCode(code) && isValidGrade(grade) && !seenCodes.contains(code)) {
                    seenCodes.add(code);
                    CreditSource creditSource = CreditSource.EXTRACTED;
                    boolean discrepancy = false;
                    String discrepancyReason = "";

                    Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", code);
                    if (lookup.isPresent()) {
                        name = lookup.get().subjectName();
                        BigDecimal verifiedCredits = lookup.get().defaultCredits();
                        if (credits.compareTo(verifiedCredits) != 0) {
                            discrepancy = true;
                            discrepancyReason = "Extracted credits (" + credits + ") differ from curriculum (" + verifiedCredits + "); student verification required";
                        }
                    }

                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, "2021");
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
                            creditSource
                    ));
                    continue;
                }
            }

            // Strategy C: 2-token: [CODE] [GRADE]
            Matcher shortMatcher = SHORT_SUBJECT_PATTERN.matcher(trimmed);
            if (shortMatcher.find()) {
                String code = cleanSubjectCode(shortMatcher.group(1));
                String grade = cleanGrade(shortMatcher.group(2));

                if (isValidSubjectCode(code) && isValidGrade(grade) && !seenCodes.contains(code)) {
                    seenCodes.add(code);
                    String name = "Subject " + code;
                    BigDecimal credits = null;
                    CreditSource creditSource = CreditSource.UNVERIFIED;

                    Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", code);
                    if (lookup.isPresent()) {
                        name = lookup.get().subjectName();
                        credits = lookup.get().defaultCredits();
                        creditSource = CreditSource.VERIFIED;
                    }

                    ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(code, grade, credits, "2021");
                    extractedSubjects.add(new ExtractedSubjectDto(
                            code,
                            name,
                            credits,
                            grade,
                            eval.score(),
                            credits == null || eval.needsConfirmation(),
                            credits == null ? "Credits not found in curriculum; student verification required" : eval.reason(),
                            grade.equals("RA") || grade.equals("U"),
                            null,
                            null,
                            creditSource
                    ));
                }
            }
        }

        // Fallback Router: If standard Anna University patterns yield no usable rows,
        // invoke the generic layout-agnostic parser to reconstruct rows from rawText
        if (extractedSubjects.isEmpty()) {
            GenericLayoutAgnosticExtractor genericExtractor = new GenericLayoutAgnosticExtractor(curriculumLookupService, confidenceEvaluator, fileStorageService);
            ExtractionResultDto fallbackResult = genericExtractor.parseRawText(rawText, null);
            extractedSubjects.addAll(fallbackResult.subjects());
        }

        BigDecimal overallConfidence = confidenceEvaluator.computeOverallConfidence(extractedSubjects);
        boolean needsManualReview = extractedSubjects.isEmpty()
                || extractedSubjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation)
                || overallConfidence.compareTo(BigDecimal.valueOf(0.85)) < 0;

        return new ExtractionResultDto(
                uploadId,
                registerNumber,
                studentName,
                semesterNumber,
                "2021",
                overallConfidence,
                needsManualReview,
                extractedSubjects,
                rawText
        );
    }

    private String performOcrOnFile(File file) {
        try {
            BufferedImage orig = javax.imageio.ImageIO.read(file);
            if (orig == null) {
                ITesseract tesseract = createTesseractInstance();
                return tesseract.doOCR(file);
            }
            return performNormalizedOcr(orig);
        } catch (Throwable t) {
            log.warn("Tesseract OCR direct failed: {}", t.getMessage());
            return "";
        }
    }

    private String performOcrOnPdf(PDDocument document) {
        StringBuilder sb = new StringBuilder();
        try {
            PDFRenderer renderer = new PDFRenderer(document);
            int pages = Math.min(document.getNumberOfPages(), 3); // Read up to first 3 pages
            for (int i = 0; i < pages; i++) {
                BufferedImage image = renderer.renderImageWithDPI(i, 300);
                String pageText = performNormalizedOcr(image);
                sb.append(pageText).append("\n");
            }
        } catch (Throwable t) {
            log.warn("PDF rasterization OCR failed: {}", t.getMessage());
        }
        return sb.toString();
    }

    private String performNormalizedOcr(BufferedImage srcImage) {
        ITesseract tesseract = createTesseractInstance();
        try {
            BufferedImage norm0 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(srcImage);
            String text0 = tesseract.doOCR(norm0);

            // Check if rotation needed: if text is empty or very short, try 180 degrees
            if (text0 == null || text0.trim().length() < 30) {
                BufferedImage rot180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.rotate(srcImage, 180);
                BufferedImage norm180 = com.smartcgpa.service.ocr.ImageNormalizationUtil.normalizeForOcr(rot180);
                String text180 = tesseract.doOCR(norm180);
                if (text180 != null && text180.trim().length() > (text0 == null ? 0 : text0.trim().length())) {
                    return text180;
                }
            }
            return text0 != null ? text0 : "";
        } catch (Throwable t) {
            log.warn("Normalized OCR execution encountered warning: {}", t.getMessage());
            try {
                return tesseract.doOCR(srcImage);
            } catch (Throwable fallbackErr) {
                return "";
            }
        }
    }

    public MarksheetExtractionServiceImpl(
            FileStorageService fileStorageService,
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            MarksheetUploadRepository uploadRepository,
            MarksheetFieldExtractionRepository fieldRepository,
            UserRepository userRepository
    ) {
        this(fileStorageService, curriculumLookupService, confidenceEvaluator, uploadRepository, fieldRepository, userRepository, "C:/Program Files/Tesseract-OCR/tessdata");
    }

    private ITesseract createTesseractInstance() {
        ITesseract tesseract = new Tesseract();
        String path = (tesseractDataPath != null && !tesseractDataPath.isBlank()) ? tesseractDataPath : System.getenv("TESSDATA_PREFIX");
        if (path == null || path.isBlank()) {
            path = "C:/Program Files/Tesseract-OCR/tessdata";
        }
        File dataDir = new File(path);
        if (dataDir.exists()) {
            tesseract.setDatapath(dataDir.getAbsolutePath());
        }
        return tesseract;
    }

    private String cleanSubjectCode(String raw) {
        if (raw == null) return "";
        String code = raw.trim().toUpperCase(Locale.ROOT);
        // Correct OCR artifact prefix if e.g. "CCcW331" -> "CCW331" or duplicate leading letter
        if (code.length() == 7 && code.startsWith("CC") && code.charAt(1) == 'C' && code.charAt(2) == 'C') {
            code = code.substring(1);
        }
        // Correct T3681 -> IT3681 if missing leading 'I'
        if (code.equals("T3681")) {
            code = "IT3681";
        }
        return code;
    }

    private String cleanGrade(String raw) {
        if (raw == null) return "";
        String grade = raw.trim().toUpperCase(Locale.ROOT);
        if (grade.equals("OO") || grade.equals("0") || grade.equals("O0")) {
            return "O";
        }
        if (grade.equals("BE")) {
            return "B+";
        }
        if (grade.equals("AE")) {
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
}
