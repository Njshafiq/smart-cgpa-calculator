package com.smartcgpa.service.impl;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Round 7 (speed): with AI consent + Gemini available, Vision runs first
 * and a solid result skips orientation OCR/Tesseract entirely. Failure,
 * empty, or low-quality Vision falls back to the OCR pipeline, Vision is
 * never called twice, and failures stay surfaced as warnings.
 */
class ParseRound7VisionFirstTest {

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

    private VisionExtractionProvider visionReturning(RawVisionObservationDto obs) {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.availabilityDetail()).thenReturn("available");
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenReturn(obs);
        return vision;
    }

    private static VisionSubjectObservationDto vrow(String code, String name, String grade) {
        return new VisionSubjectObservationDto(code, name, null, grade, null);
    }

    private static RawVisionObservationDto visionSuccess(List<VisionSubjectObservationDto> subjects) {
        return new RawVisionObservationDto("Anna University", null, "CSE", "2021", 1,
                null, null, subjects, "mock-vision", true, null);
    }

    @Test
    void visionFirstAcceptedReturnsSubjectsWithoutSecondVisionCall() throws Exception {
        VisionExtractionProvider vision = visionReturning(visionSuccess(List.of(
                vrow("HS3152", "Professional English - I", "B+"),
                vrow("MA3151", "Matrices and Calculus", "C"),
                vrow("PH3151", "Engineering Physics", "B+"),
                vrow("CY3151", "Engineering Chemistry", "B+"),
                vrow("GE3151", "Problem Solving and Python Programming", "B"))));

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertEquals(5, result.subjects().size(), "all Vision subjects returned: " + result.subjects());
        assertTrue(result.subjects().stream().anyMatch(s -> "MA3151".equals(s.subjectCode())));
        assertEquals(1, result.semesterNumber());
        verify(vision, times(1)).extractFromImage(any(), any(), any(), anyLong());
    }

    @Test
    void visionFirstFailureFallsBackAndWarnsOnce() throws Exception {
        VisionExtractionProvider vision = visionReturning(new RawVisionObservationDto(
                null, null, null, null, null, null, null,
                List.of(), "mock-vision", false,
                "Gemini API quota exhausted (HTTP 429). Falling back to OCR/manual review."));

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.extractionWarnings().stream()
                        .anyMatch(w -> w.toLowerCase().contains("quota")),
                "quota warning surfaced: " + result.extractionWarnings());
        // OCR fallback ran (blank image -> no subjects locally), and Vision
        // was not retried a second time after OCR.
        verify(vision, times(1)).extractFromImage(any(), any(), any(), anyLong());
        assertTrue(result.needsManualReview());
    }

    @Test
    void visionFirstLowQualityMergesAndDoesNotRecallVision() throws Exception {
        // Only 2 coded rows: below the accept threshold, so OCR also runs
        // and rows merge; Vision must not be called again afterwards.
        VisionExtractionProvider vision = visionReturning(visionSuccess(List.of(
                vrow("MA3151", "Matrices and Calculus", "C"),
                vrow("PH3151", "Engineering Physics", "B+"))));

        ExtractionResultDto result = serviceWithVision(vision)
                .processEphemeralMarksheet(blankImageFile(), true);

        assertTrue(result.subjects().stream().anyMatch(s -> "MA3151".equals(s.subjectCode())),
                "low-quality Vision rows still merged: " + result.subjects());
        verify(vision, times(1)).extractFromImage(any(), any(), any(), anyLong());
    }

    private MarksheetExtractionServiceImpl serviceWithProbe(VisionExtractionProvider vision, String probeText) {
        return new MarksheetExtractionServiceImpl(
                new LocalFileStorageServiceImpl(tempDir.resolve("uploads").toString()),
                curriculumLookupService, confidenceEvaluator,
                mock(MarksheetUploadRepository.class),
                mock(MarksheetFieldExtractionRepository.class),
                mock(UserRepository.class), academicDataResolver, vision,
                tempDir.resolve("missing_tessdata").toString()) {
            @Override
            protected String probeOcrText(java.awt.image.BufferedImage orig, long deadlineMs, String requestId) {
                return probeText;
            }
        };
    }

    private static final String PRINTED_PROBE = "ANNA UNIVERSITY\nSemester 1\nSubject Grade\n"
            + "HS3152 Professional English B+\nMA3151 Matrices and Calculus C\n"
            + "PH3151 Engineering Physics B+\nCY3151 Engineering Chemistry B+\n"
            + "GE3151 Problem Solving and Python Programming B\n"
            + "CS3151 Programming in C A";
    private static final String HANDWRITTEN_PROBE = "ere, Honitoge oof Tomile GE 2152! ME it Dy thon fohonatos";

    @Test
    void probeScoringRoutesPrintedToOcrHandwritingToVision() {
        assertEquals("ocr-accept", MarksheetExtractionServiceImpl.routeForProbe(PRINTED_PROBE));
        assertEquals("vision", MarksheetExtractionServiceImpl.routeForProbe(HANDWRITTEN_PROBE));
        assertEquals("vision", MarksheetExtractionServiceImpl.routeForProbe(""));
        assertTrue(MarksheetExtractionServiceImpl.probeScores(HANDWRITTEN_PROBE)[3]
                > MarksheetExtractionServiceImpl.probeScores(PRINTED_PROBE)[3]);
    }

    @Test
    void printedRouteNeverCallsGemini() throws Exception {
        VisionExtractionProvider vision = visionReturning(visionSuccess(List.of(
                vrow("MA3151", "Matrices and Calculus", "C"))));
        ExtractionResultDto result = serviceWithProbe(vision, PRINTED_PROBE)
                .processEphemeralMarksheet(blankImageFile(), true);
        verify(vision, never()).extractFromImage(any(), any(), any(), anyLong());
        assertTrue(result.subjects().size() >= 4, "printed subjects parsed from probe: " + result.subjects());
    }

    @Test
    void handwritingRouteGoesDirectToGemini() throws Exception {
        VisionExtractionProvider vision = visionReturning(visionSuccess(List.of(
                vrow("HS3152", "Professional English - I", "B+"),
                vrow("MA3151", "Matrices and Calculus", "C"),
                vrow("PH3151", "Engineering Physics", "B+"),
                vrow("CY3151", "Engineering Chemistry", "B+"))));
        ExtractionResultDto result = serviceWithProbe(vision, HANDWRITTEN_PROBE)
                .processEphemeralMarksheet(blankImageFile(), true);
        verify(vision, times(1)).extractFromImage(any(), any(), any(), anyLong());
        assertEquals(4, result.subjects().size());
    }

    @Test
    void noConsentNeverCallsVisionFirst() throws Exception {
        VisionExtractionProvider vision = visionReturning(visionSuccess(List.of(
                vrow("MA3151", "Matrices and Calculus", "C"))));

        serviceWithVision(vision).processEphemeralMarksheet(blankImageFile(), false);

        verify(vision, never()).extractFromImage(any(), any(), any(), anyLong());
    }
}
