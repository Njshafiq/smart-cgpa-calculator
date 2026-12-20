package com.smartcgpa.service;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.extractor.AcademicDocumentDetector;
import com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import com.smartcgpa.service.impl.MarksheetExtractionServiceImpl;
import com.smartcgpa.service.ocr.ImageNormalizationUtil;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HandwrittenMarksheetExtractionTest {

    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver academicDataResolver;
    private FileStorageService fileStorageService;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        CalculationService calcService = new CalculationServiceImpl();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(calcService);
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
        fileStorageService = new LocalFileStorageServiceImpl();
        uploadRepository = mock(MarksheetUploadRepository.class);
        fieldRepository = mock(MarksheetFieldExtractionRepository.class);
        userRepository = mock(UserRepository.class);
    }

    @Test
    @DisplayName("Document signals: Recognizes semester counselling record with missing register number")
    void testRecognizesCounsellingRecordWithoutRegisterNumber() {
        String ocrText = """
                FIRST SEMESTER - UNIVERSITY EXAMINATION MARKS
                Comments by the Counsellor: Good progress
                Percentage / GPA in the current Semester : 8.5
                Subject Name Grade
                Data Structures B+
                Digital Principles and Computer Organization A
                """;

        assertTrue(AcademicDocumentDetector.hasAcademicSignals(ocrText));
        assertEquals(1, AcademicDocumentDetector.detectSemesterNumber(ocrText));
    }

    @Test
    @DisplayName("Document signals: Correctly rejects completely unrelated non-academic document")
    void testRejectsUnrelatedDocument() {
        String groceryReceipt = """
                SUPERMARKET MART #4401
                1x ORGANIC MILK 3.99
                2x WHOLE WHEAT BREAD 5.00
                TOTAL: $8.99
                THANK YOU FOR SHOPPING WITH US
                """;

        assertFalse(AcademicDocumentDetector.hasAcademicSignals(groceryReceipt));
        assertNull(AcademicDocumentDetector.detectSemesterNumber(groceryReceipt));
    }

    @Test
    @DisplayName("Rotation correction: Detects and rotates landscape 90-degree image correctly")
    void testRotationCorrectionForRotatedImage() throws IOException {
        BufferedImage image = new BufferedImage(800, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 800, 300);
        g.setColor(Color.BLACK);
        g.setFont(new Font("Arial", Font.BOLD, 24));
        g.drawString("FIRST SEMESTER - UNIVERSITY EXAMINATION MARKS", 20, 100);
        g.drawString("CS3301 Data Structures A+ PASS", 20, 200);
        g.dispose();

        // Rotate 90 degrees to simulate landscape photo upload
        BufferedImage rotated90 = ImageNormalizationUtil.rotate(image, 90);
        assertEquals(300, rotated90.getWidth());
        assertEquals(800, rotated90.getHeight());

        // Rotate 270 degrees back restores original dimensions
        BufferedImage restored = ImageNormalizationUtil.rotate(rotated90, 270);
        assertEquals(800, restored.getWidth());
        assertEquals(300, restored.getHeight());
    }

    @Test
    @DisplayName("Handwritten row parser: Rescues subjects by name lookup when code is absent")
    void testHandwrittenRowParsingByNameLookup() {
        GenericLayoutAgnosticExtractor extractor = new GenericLayoutAgnosticExtractor(
                curriculumLookupService, confidenceEvaluator, fileStorageService);

        String ocr = """
                FIRST SEMESTER - UNIVERSITY EXAMINATION MARKS
                1 | Matrices and Calculus | B+ | Pass
                2 | Engineering Physics | A | Pass
                """;

        ExtractionResultDto res = extractor.parseRawText(ocr, "counselling_record.jpeg");
        assertNotNull(res);
        assertTrue(res.isAcademicDocument());
        assertEquals(1, res.semesterNumber());
        assertEquals(2, res.subjects().size());

        ExtractedSubjectDto s1 = res.subjects().get(0);
        assertEquals("MA3151", s1.subjectCode());
        assertEquals("B+", s1.grade());
        assertTrue(s1.needsConfirmation(), "Inferred subject code from name must require student confirmation");

        ExtractedSubjectDto s2 = res.subjects().get(1);
        assertEquals("PH3151", s2.subjectCode());
        assertEquals("A", s2.grade());
    }

    @Test
    @DisplayName("Gemini fallback: Triggered when conventional OCR yields low confidence or partial rows")
    void testGeminiFallbackTriggeredOnPartialOcr() throws IOException {
        VisionExtractionProvider mockVision = mock(VisionExtractionProvider.class);
        when(mockVision.isAvailable()).thenReturn(true);

        RawVisionObservationDto visionResult = new RawVisionObservationDto(
                "Anna University",
                "College",
                "CSE",
                "2021",
                1,
                null, // Register number missing on internal counselling page
                "Student Name",
                List.of(
                        new VisionSubjectObservationDto("MA3151", "Matrices and Calculus", new BigDecimal("4.0"), "A+", "PASS"),
                        new VisionSubjectObservationDto("PH3151", "Engineering Physics", new BigDecimal("3.0"), "A", "PASS"),
                        new VisionSubjectObservationDto("CY3151", "Engineering Chemistry", new BigDecimal("3.0"), "B+", "PASS"),
                        new VisionSubjectObservationDto("GE3151", "Problem Solving and Python Programming", new BigDecimal("3.0"), "O", "PASS"),
                        new VisionSubjectObservationDto("HS3152", "Professional English - I", new BigDecimal("3.0"), "A+", "PASS"),
                        new VisionSubjectObservationDto("UN9999", "Elective Subject", null, "A", "PASS")
                ),
                "gemini-vision",
                true,
                null
        );

        when(mockVision.extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(visionResult);

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVision,
                "C:/Program Files/Tesseract-OCR/tessdata"
        );

        // Create synthetic image with only 1 partially recognized line
        BufferedImage img = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 600, 400);
        g.setColor(Color.BLACK);
        g.setFont(new Font("Arial", Font.PLAIN, 18));
        g.drawString("FIRST SEMESTER - UNIVERSITY EXAMINATION MARKS", 20, 50);
        g.drawString("MA3151 Matrices 4.0 A+", 20, 100);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);

        MockMultipartFile file = new MockMultipartFile(
                "file", "handwritten_counselling.png", "image/png", baos.toByteArray());

        ExtractionResultDto result = service.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertTrue(result.isAcademicDocument());
        assertEquals(1, result.semesterNumber());
        // Verify Gemini was invoked and recovered all subjects
        verify(mockVision, atLeastOnce()).extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
        assertEquals(6, result.subjects().size());
        assertTrue(result.needsManualReview());
    }

    @Test
    @DisplayName("Gemini unavailable: Graceful degradation to manual review without crashing")
    void testGeminiUnavailableFallback() throws IOException {
        VisionExtractionProvider mockVision = mock(VisionExtractionProvider.class);
        when(mockVision.isAvailable()).thenReturn(false); // No API key configured

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVision,
                "C:/Program Files/Tesseract-OCR/tessdata"
        );

        BufferedImage img = new BufferedImage(600, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 600, 300);
        g.setColor(Color.BLACK);
        g.setFont(new Font("Arial", Font.PLAIN, 18));
        g.drawString("FIRST SEMESTER - UNIVERSITY EXAMINATION MARKS", 20, 50);
        g.drawString("Counsellor Comments: Satisfactory", 20, 100);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);

        MockMultipartFile file = new MockMultipartFile(
                "file", "counselling_no_key.png", "image/png", baos.toByteArray());

        ExtractionResultDto result = service.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertTrue(result.isAcademicDocument());
        assertEquals(1, result.semesterNumber());
        assertTrue(result.needsManualReview());
        // Gemini was not invoked because it was unavailable
        verify(mockVision, never()).extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
    }
}

