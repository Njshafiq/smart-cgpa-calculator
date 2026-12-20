package com.smartcgpa.service.impl;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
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
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Round-3 regressions (live evidence 20 Dec 2026): Vision failures/skips
 * were silent (errorMessage dropped, circuit-breaker indistinguishable
 * from "found nothing"), OCR garbage rows survived a good Vision merge,
 * and OCR could consume the whole deadline leaving Vision &lt;8s.
 */
class ParseRound3VisionGarbageTest {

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

    private MarksheetExtractionServiceImpl serviceWithVision(VisionExtractionProvider vision) {
        return new MarksheetExtractionServiceImpl(
                new LocalFileStorageServiceImpl(tempDir.resolve("uploads").toString()),
                curriculumLookupService,
                confidenceEvaluator,
                mock(MarksheetUploadRepository.class),
                mock(MarksheetFieldExtractionRepository.class),
                mock(UserRepository.class),
                academicDataResolver,
                vision,
                tempDir.resolve("missing_tessdata").toString());
    }

    private MockMultipartFile blankImageFile() throws IOException {
        BufferedImage img = new BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1000, 600);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return new MockMultipartFile("file", "marksheet.png", "image/png", baos.toByteArray());
    }

    private static ExtractedSubjectDto row(String code, String name, String credits, String grade,
                                           CreditSource source, boolean isArrear) {
        return new ExtractedSubjectDto(code, name,
                credits == null ? null : new BigDecimal(credits), grade,
                source == CreditSource.VERIFIED ? BigDecimal.valueOf(0.95) : BigDecimal.ZERO,
                source != CreditSource.VERIFIED, "", false, null, 1, source,
                null, null, null, null, null, isArrear ? 1 : null, isArrear);
    }

    /** The exact live garbage row: code='' name='ere,' A+ credits null UNVERIFIED conf 0. */
    private static ExtractedSubjectDto liveGarbageRow() {
        return row("", "ere,", null, "A+", CreditSource.UNVERIFIED, false);
    }

    // ---------- Garbage filtering / merge supersede ----------

    @Test
    void ocrGarbageDroppedWhenVisionReturnsCodedRows() {
        List<ExtractedSubjectDto> ocr = List.of(liveGarbageRow());
        List<ExtractedSubjectDto> vision = List.of(
                row("HS3152", "Professional English - I", "3", "A+", CreditSource.VERIFIED, false),
                row("MA3151", "Matrices and Calculus", "4", "A", CreditSource.VERIFIED, false),
                row("PH3151", "Engineering Physics", "3", "B+", CreditSource.VERIFIED, false));

        List<ExtractedSubjectDto> merged = MarksheetExtractionServiceImpl.mergeVisionSubjects(ocr, vision);

        assertEquals(3, merged.size(), "garbage row must not survive a good Vision result");
        assertTrue(merged.stream().allMatch(s -> s.subjectCode() != null && !s.subjectCode().isBlank()));
    }

    @Test
    void visionGarbageDroppedWhenOcrHasCodedRows() {
        List<ExtractedSubjectDto> ocr = List.of(
                row("MA3151", "Matrices and Calculus", "4", "A", CreditSource.VERIFIED, false));
        List<ExtractedSubjectDto> vision = List.of(
                row("XYZ", "x,", null, "A+", CreditSource.UNVERIFIED, false),
                row("", "of Subject", null, "A", CreditSource.UNVERIFIED, false));

        List<ExtractedSubjectDto> merged = MarksheetExtractionServiceImpl.mergeVisionSubjects(ocr, vision);

        assertEquals(1, merged.size());
        assertEquals("MA3151", merged.get(0).subjectCode());
    }

    @Test
    void arrearRepeatsWithValidCodeAreNeverGarbage() {
        // Same code, different grade/section: legitimate arrear repeat.
        List<ExtractedSubjectDto> subjects = new ArrayList<>(List.of(
                row("CS3352", "Foundations of Data Science", null, "RA", CreditSource.UNVERIFIED, true),
                row("CS3352", "Foundations of Data Science", "3", "B+", CreditSource.VERIFIED, false),
                liveGarbageRow()));

        int dropped = MarksheetExtractionServiceImpl.dropGarbageRowsIfBetterExist(subjects);

        assertEquals(1, dropped, "only the code-less garbage row drops");
        assertEquals(2, subjects.size(), "both arrear-repeat rows kept");
        assertTrue(subjects.stream().allMatch(s -> "CS3352".equals(s.subjectCode())));
    }

    @Test
    void allGarbageIsKeptNotSilentlyLost() {
        List<ExtractedSubjectDto> subjects = new ArrayList<>(List.of(
                liveGarbageRow(),
                row("", "zz", null, "B", CreditSource.UNVERIFIED, false)));

        int dropped = MarksheetExtractionServiceImpl.dropGarbageRowsIfBetterExist(subjects);

        assertEquals(0, dropped, "all-garbage must be kept (caller warns) rather than emptied");
        assertEquals(2, subjects.size());
        assertTrue(subjects.stream().allMatch(MarksheetExtractionServiceImpl::isGarbageRow));

        // Same through merge: Vision returning only garbage keeps flagged rows.
        List<ExtractedSubjectDto> merged = MarksheetExtractionServiceImpl.mergeVisionSubjects(
                List.of(liveGarbageRow()), List.of());
        assertEquals(1, merged.size());
    }

    @Test
    void plausibleNameOnlyRowWithCreditsIsNotGarbage() {
        ExtractedSubjectDto nameOnly = row("", "Professional Ethics", "3", "A",
                CreditSource.UNVERIFIED, false);
        assertFalse(MarksheetExtractionServiceImpl.isGarbageRow(nameOnly),
                "plausible name + credits is a fixable row, not debris");
    }

    @Test
    void headerFragmentsSanitized() {
        assertNull(MarksheetExtractionServiceImpl.sanitizeStudentName("of Subject"));
        assertNull(MarksheetExtractionServiceImpl.sanitizeStudentName("Name of the Student"));
        assertNull(MarksheetExtractionServiceImpl.sanitizeStudentName("Name of Subject"));
        assertEquals("Ahamed Shafiq", MarksheetExtractionServiceImpl.sanitizeStudentName("Ahamed Shafiq"));

        assertNull(MarksheetExtractionServiceImpl.sanitizeDegree("ME"));
        assertNull(MarksheetExtractionServiceImpl.sanitizeDegree("XYZ"));
        assertEquals("M.E.", MarksheetExtractionServiceImpl.sanitizeDegree("M.E."));
        assertEquals("B.E", MarksheetExtractionServiceImpl.sanitizeDegree("B.E"));
        assertEquals("B.Tech", MarksheetExtractionServiceImpl.sanitizeDegree("B.Tech"));
    }

    // ---------- Budget reserve ----------

    @Test
    void visionReserveLeavesTwentySecondsOfSixty() {
        assertEquals(20_000L, MarksheetExtractionServiceImpl.visionReserveMs(60_000L, true, true));
        long now = 1_000_000L;
        long deadline = now + 60_000L;
        assertEquals(now + 40_000L,
                MarksheetExtractionServiceImpl.ocrDeadlineMs(deadline, now, true, true),
                "OCR/orientation clamped to first 40s so Vision keeps 20s");
        assertEquals(0L, MarksheetExtractionServiceImpl.visionReserveMs(60_000L, false, true),
                "no reserve when AI consent is off");
        assertEquals(0L, MarksheetExtractionServiceImpl.visionReserveMs(60_000L, true, false),
                "no reserve when provider known unavailable; OCR may use full budget");
        assertEquals(15_000L, MarksheetExtractionServiceImpl.visionReserveMs(30_000L, true, true));
    }

    // ---------- Vision failure classification ----------

    @Test
    void visionFailureReasonsAreDistinct() {
        assertEquals("quota-429", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini API quota exhausted (HTTP 429). Falling back to OCR/manual review."));
        assertEquals("auth", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini API authentication failed (HTTP 403). Check GEMINI_API_KEY."));
        assertEquals("model-404", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini API model not found (HTTP 404). Check GEMINI_MODEL."));
        assertEquals("server-5xx", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini API server error (HTTP 503)"));
        assertEquals("timeout", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini Vision request timed out"));
        assertEquals("circuit-open", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini Vision circuit breaker is OPEN; falling back to OCR/manual review"));
        assertEquals("not-configured", MarksheetExtractionServiceImpl.visionFailureReason(
                "Gemini Vision not configured (no API key)"));
        assertEquals("bad-response", MarksheetExtractionServiceImpl.visionFailureReason(
                "Failed to parse Gemini response: unexpected token"));
        // Warnings must be user-friendly and never echo provider/key text.
        for (String reason : List.of("quota-429", "auth", "model-404", "server-5xx",
                "timeout", "empty", "bad-response", "unknown")) {
            String warning = MarksheetExtractionServiceImpl.visionFailureWarning(reason);
            assertFalse(warning.isBlank(), reason);
            assertFalse(warning.contains("GEMINI"), reason + " warning must not leak config names");
            assertFalse(warning.toLowerCase().contains("api_key"), reason);
        }
    }

    // ---------- Vision skip/failure surfacing (service level) ----------

    private VisionExtractionProvider visionReturning(RawVisionObservationDto obs) {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.availabilityDetail()).thenReturn("available");
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenReturn(obs);
        return vision;
    }

    private static RawVisionObservationDto visionError(String message) {
        return new RawVisionObservationDto(null, null, null, null, null, null, null,
                List.of(), "mock-vision", false, message);
    }

    @Test
    void visionQuotaFailureIsWarnedNotSilent() throws Exception {
        MarksheetExtractionServiceImpl service = serviceWithVision(visionReturning(
                visionError("Gemini API quota exhausted (HTTP 429). Falling back to OCR/manual review.")));

        ExtractionResultDto result = service.processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("quota")),
                "429 must surface as a quota warning: " + result.extractionWarnings());
        assertTrue(result.needsManualReview());
    }

    @Test
    void visionAuthAndModelFailuresAreWarnedDistinctly() throws Exception {
        ExtractionResultDto auth = serviceWithVision(visionReturning(
                visionError("Gemini API authentication failed (HTTP 401). Check GEMINI_API_KEY.")))
                .processEphemeralMarksheet(blankImageFile(), true);
        assertTrue(auth.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("authentication")),
                "401 must surface: " + auth.extractionWarnings());

        ExtractionResultDto model = serviceWithVision(visionReturning(
                visionError("Gemini API model not found (HTTP 404). Check GEMINI_MODEL.")))
                .processEphemeralMarksheet(blankImageFile(), true);
        assertTrue(model.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("model")),
                "404 must surface: " + model.extractionWarnings());
    }

    @Test
    void visionEmptyResultIsWarned() throws Exception {
        RawVisionObservationDto emptySuccess = new RawVisionObservationDto(
                null, null, null, null, null, null, null,
                List.of(), "mock-vision", true, null);
        ExtractionResultDto result = serviceWithVision(visionReturning(emptySuccess))
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("found no subjects")),
                "empty Vision success must warn: " + result.extractionWarnings());
    }

    @Test
    void visionExceptionIsWarnedNotSilent() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.availabilityDetail()).thenReturn("available");
        when(vision.extractFromImage(any(), any(), any(), anyLong()))
                .thenThrow(new RuntimeException("Gemini Vision request timed out"));

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("timed out")),
                "provider exception must warn: " + result.extractionWarnings());
    }

    @Test
    void circuitOpenSkipIsWarned() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(false);
        when(vision.availabilityDetail()).thenReturn("circuit-open");

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("temporarily paused")),
                "circuit-open must warn distinctly: " + result.extractionWarnings());
        verify(vision, never()).extractFromImage(any(), any(), any(), anyLong());
    }

    @Test
    void notConfiguredSkipIsWarned() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(false);
        when(vision.availabilityDetail()).thenReturn("not-configured");

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("not configured")),
                "no-key must warn distinctly: " + result.extractionWarnings());
    }

    @Test
    void noConsentWithPoorOcrHintsEnableAiVision() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.availabilityDetail()).thenReturn("available");

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), false);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.contains("Enable AI Vision")),
                "aiConsent=false + poor OCR must hint enabling AI: " + result.extractionWarnings());
        verify(vision, never()).extractFromImage(any(), any(), any(), anyLong());
    }
}
