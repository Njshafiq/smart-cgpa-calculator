package com.smartcgpa.service.impl;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.GeminiVisionProvider;
import com.smartcgpa.service.vision.VisionCircuitBreaker;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Regression tests for the printed-sample extraction defects:
 * studentName "Credits Grade", register number truncated to 12 zeros,
 * overallConfidence 1.00 on an incomplete OCR-only result, 4/6 subjects
 * from a printed 6-subject sheet, and a false "AI Vision is currently
 * unavailable" warning when Gemini was available but printed routing
 * deliberately skipped it.
 */
class ExtractionIdentityConfidenceRoutingTest {

    @TempDir
    Path tempDir;

    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver academicDataResolver;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(new CalculationServiceImpl());
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
    }

    // --- Identity: student name ---

    @Test
    void headerFragmentIsNotAStudentName() {
        assertNull(MarksheetExtractionServiceImpl.sanitizeStudentName("Credits Grade"));
        assertNull(MarksheetExtractionServiceImpl.extractStudentName(
                "Subject Code Subject Name Credits Grade\nCS3351 Programming 3 S"));
    }

    @Test
    void realNameAfterHeaderIsStillFound() {
        assertEquals("Ahamed Shafiq", MarksheetExtractionServiceImpl.extractStudentName(
                "Subject Name Credits Grade\nName: Ahamed Shafiq\nRegister No: 111111111111"));
        assertEquals("Ahamed Shafiq",
                MarksheetExtractionServiceImpl.sanitizeStudentName("Ahamed Shafiq"));
    }

    // --- Identity: register number ---

    @Test
    void registerNumberIsNeverTruncatedOrPlaceholder() {
        // 13-digit run: previously returned the last 12 digits.
        assertNull(MarksheetExtractionServiceImpl.extractRegisterNumber(
                "Register No: 1000000000000"));
        assertNull(MarksheetExtractionServiceImpl.extractRegisterNumber(
                "Register No: 000000000000"));
        assertNull(MarksheetExtractionServiceImpl.extractRegisterNumber(
                "some 1234567890123 number"));
        assertNull(MarksheetExtractionServiceImpl.sanitizeRegisterNumber("000000000000"));
        assertEquals("111111111112", MarksheetExtractionServiceImpl.extractRegisterNumber(
                "Register No: 111111111112"));
        assertEquals("111111111112", MarksheetExtractionServiceImpl.extractRegisterNumber(
                "111111111112"));
    }

    // --- Confidence ---

    @Test
    void overallConfidenceIsCappedWhenWarningsOrConfirmation() {
        assertEquals(new BigDecimal("0.84"), MarksheetExtractionServiceImpl
                .capOverallConfidence(new BigDecimal("1.00"), true, false));
        assertEquals(new BigDecimal("0.84"), MarksheetExtractionServiceImpl
                .capOverallConfidence(new BigDecimal("1.00"), false, true));
        assertEquals(new BigDecimal("1.00"), MarksheetExtractionServiceImpl
                .capOverallConfidence(new BigDecimal("1.00"), false, false));
        assertEquals(new BigDecimal("0.60"), MarksheetExtractionServiceImpl
                .capOverallConfidence(new BigDecimal("0.60"), true, false));
    }

    // --- Vision routing / warnings ---

    @Test
    void printedRouteWarningDoesNotClaimVisionUnavailable() {
        String warning = MarksheetExtractionServiceImpl.visionSkipWarning("printed-route");
        assertFalse(warning.contains("currently unavailable"), warning);
        assertTrue(warning.contains("not used for this printed sheet"), warning);
        assertEquals(warning, MarksheetExtractionServiceImpl.visionSkipWarning("available"));
        assertTrue(MarksheetExtractionServiceImpl.visionSkipWarning("not-configured")
                .contains("not configured"));
        assertTrue(MarksheetExtractionServiceImpl.visionSkipWarning("circuit-open")
                .contains("temporarily paused"));
        assertEquals("bad-request", MarksheetExtractionServiceImpl
                .visionFailureReason("Gemini API bad request (HTTP 400)."));
        assertTrue(MarksheetExtractionServiceImpl.visionFailureWarning("bad-request")
                .contains("rejected the image request"));
    }

    @Test
    void probeAcceptRequiresFullSemesterOfCodes() {
        String fourCodes = "Semester 1\nHS3152 English B+\nMA3151 Calculus C\n"
                + "PH3151 Physics B+\nCY3151 Chemistry B+";
        String sixCodes = fourCodes + "\nGE3151 Python B\nCS3151 Programming A";
        // 4 codes on the 800px probe must go to full OCR, not be final.
        assertEquals("ocr", MarksheetExtractionServiceImpl.routeForProbe(fourCodes));
        assertEquals("ocr-accept", MarksheetExtractionServiceImpl.routeForProbe(sixCodes));
    }

    @Test
    void ocrTextChoicePrefersMoreSubjectCodesOverLength() {
        String longerFewerCodes = "HS3152 English B+ " + "filler ".repeat(50);
        String shorterMoreCodes = "HS3152 English B+\nMA3151 Calculus C\nPH3151 Physics B+";
        assertEquals(shorterMoreCodes, MarksheetExtractionServiceImpl
                .chooseOcrText(longerFewerCodes, shorterMoreCodes));
    }

    @Test
    void warningResultsAreNotCachedSoRetryCanRerunVision() {
        ExtractedSubjectDto subject = new ExtractedSubjectDto(
                "CS3351", "Programming", new BigDecimal("3"), "A",
                new BigDecimal("1.00"), false, "", false, null, 1,
                CreditSource.EXTRACTED, null);
        ExtractionResultDto clean = new ExtractionResultDto(null, null, null, 1, "2021",
                new BigDecimal("1.00"), false, List.of(subject), "text", true);
        ExtractionResultDto warned = new ExtractionResultDto(null, null, null, 1, "2021",
                new BigDecimal("0.84"), true, List.of(subject), "text", true,
                null, null, null, null, null, null, null,
                List.of("AI Vision quota is exhausted right now"), false);
        assertTrue(MarksheetExtractionServiceImpl.isCacheableResult(clean));
        assertFalse(MarksheetExtractionServiceImpl.isCacheableResult(warned));
    }

    // --- Gemini config / circuit breaker ---

    @Test
    void geminiModelAndKeySanitization() {
        assertEquals("gemini-3.5-flash-lite", GeminiVisionProvider.sanitizeModelName(""));
        assertEquals("gemini-3.5-flash-lite", GeminiVisionProvider.sanitizeModelName(null));
        assertEquals("gemini-3.5-flash-lite",
                GeminiVisionProvider.sanitizeModelName(" models/gemini-3.5-flash-lite "));
        assertEquals("gemini-3.5-flash-lite",
                GeminiVisionProvider.sanitizeModelName("'gemini-3.5-flash-lite'"));
        assertEquals("abc", GeminiVisionProvider.sanitizeApiKey(" \"abc\" "));
    }

    @Test
    void quotaCooldownDoesNotReplaceBaseCooldown() throws Exception {
        VisionCircuitBreaker breaker = new VisionCircuitBreaker(
                1, Duration.ofMillis(40), Duration.ofMillis(300));
        breaker.recordQuotaExhaustion();
        assertEquals(VisionCircuitBreaker.State.OPEN, breaker.getState());
        Thread.sleep(340);
        assertTrue(breaker.allowRequest(), "quota cooldown elapsed");
        breaker.recordFailure();
        assertEquals(VisionCircuitBreaker.State.OPEN, breaker.getState());
        Thread.sleep(90);
        assertTrue(breaker.allowRequest(),
                "general failure must use the 40ms base cooldown, not the 300ms quota one");
    }

    // --- End-to-end printed sample (probe text, no Tesseract/Gemini) ---

    private MockMultipartFile blankImageFile() throws Exception {
        BufferedImage img = new BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1000, 600);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return new MockMultipartFile("file", "marksheet.png", "image/png", baos.toByteArray());
    }

    @Test
    void printedSixSubjectSampleExtractsAllSixWithoutFalseVisionWarning() throws Exception {
        // Regulation 2025 grades S and C+ were dropped by the main OCR
        // patterns (4/6); the header produced studentName "Credits Grade"
        // and the 13-zero placeholder a 12-zero register number.
        String probe = "ANNA UNIVERSITY\nRegulation 2025\nSemester 1\n"
                + "Register No: 0000000000000\n"
                + "Subject Code Subject Name Credits Grade\n"
                + "HS3152 Professional English 3 S\n"
                + "MA3151 Matrices and Calculus 4 A\n"
                + "PH3151 Engineering Physics 3 B+\n"
                + "CY3151 Engineering Chemistry 3 C+\n"
                + "GE3151 Problem Solving and Python Programming 3 B\n"
                + "CS3151 Programming in C 3 A+";
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.availabilityDetail()).thenReturn("available");

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                new LocalFileStorageServiceImpl(tempDir.resolve("uploads").toString()),
                curriculumLookupService, confidenceEvaluator,
                mock(MarksheetUploadRepository.class),
                mock(MarksheetFieldExtractionRepository.class),
                mock(UserRepository.class), academicDataResolver, vision,
                tempDir.resolve("missing_tessdata").toString()) {
            @Override
            protected String probeOcrText(BufferedImage orig, long deadlineMs, String requestId) {
                return probe;
            }
        };

        ExtractionResultDto result = service.processEphemeralMarksheet(blankImageFile(), true);

        assertEquals(6, result.subjects().size(), "all six subjects: " + result.subjects());
        assertTrue(result.subjects().stream().anyMatch(s -> "S".equals(s.grade())));
        assertTrue(result.subjects().stream().anyMatch(s -> "C+".equals(s.grade())));
        assertNull(result.studentName(), "header fragment must not be the student name");
        assertNull(result.registerNumber(), "placeholder must not be truncated to 12 zeros");
        assertTrue(result.extractionWarnings().stream()
                        .noneMatch(w -> w.contains("currently unavailable")),
                "no false unavailable warning: " + result.extractionWarnings());
        verify(vision, never()).extractFromImage(any(), any(), any(), anyLong());
    }
}
