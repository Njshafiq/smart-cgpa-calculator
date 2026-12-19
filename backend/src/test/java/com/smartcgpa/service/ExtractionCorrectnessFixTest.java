package com.smartcgpa.service;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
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
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for extraction-correctness fixes F3, F4/F7, F13, F19, F21, F22.
 */
class ExtractionCorrectnessFixTest {

    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver resolver;
    private GenericLayoutAgnosticExtractor genericExtractor;
    private MarksheetExtractionService marksheetExtractionService;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(new CalculationServiceImpl());
        resolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
        FileStorageService fileStorageService = new LocalFileStorageServiceImpl();
        genericExtractor = new GenericLayoutAgnosticExtractor(
                curriculumLookupService, confidenceEvaluator, fileStorageService);
        marksheetExtractionService = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                Mockito.mock(MarksheetUploadRepository.class),
                Mockito.mock(MarksheetFieldExtractionRepository.class),
                Mockito.mock(UserRepository.class));
    }

    @Test
    @DisplayName("F3: repeat subject code across current/arrear sections is kept, exact duplicate is deduped")
    void repeatCodeAcrossSectionsKept() {
        String text = """
                Anna University
                VI SEMESTER
                Current Semester Results
                CS3351 Digital Principles and Computer Organization 4.0 RA
                CS3351 Digital Principles and Computer Organization 4.0 RA
                Arrear Results
                CS3351 Digital Principles and Computer Organization 4.0 B+
                """;

        ExtractionResultDto result = genericExtractor.parseRawText(text, "consolidated.pdf");

        assertEquals(2, result.subjects().size(), "exact duplicate deduped, repeat-code arrear row kept");
        assertEquals("RA", result.subjects().get(0).grade());
        assertFalse(Boolean.TRUE.equals(result.subjects().get(0).isArrear()));
        assertEquals("B+", result.subjects().get(1).grade());
        assertTrue(Boolean.TRUE.equals(result.subjects().get(1).isArrear()));
        assertTrue(result.subjects().get(1).needsConfirmation(), "repeat code must be flagged for review");
    }

    @Test
    @DisplayName("F3: primary parser keeps same code in current and arrear tables of one PDF")
    void primaryParserKeepsRepeatCodeAcrossTables() throws Exception {
        org.apache.pdfbox.pdmodel.PDDocument document = new org.apache.pdfbox.pdmodel.PDDocument();
        org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
        document.addPage(page);
        try (org.apache.pdfbox.pdmodel.PDPageContentStream stream =
                     new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
            stream.beginText();
            stream.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                    org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD), 12);
            stream.newLineAtOffset(50, 700);
            stream.showText("ANNA UNIVERSITY :: CHENNAI - 600 025");
            stream.newLineAtOffset(0, -20);
            stream.showText("Semester : 06");
            stream.newLineAtOffset(0, -30);
            stream.showText("Current Semester Result:");
            stream.newLineAtOffset(0, -20);
            stream.showText("06 CS3352 Foundations of Data Science RA Fail");
            stream.newLineAtOffset(0, -30);
            stream.showText("Arrear Result:");
            stream.newLineAtOffset(0, -20);
            stream.showText("03 CS3352 Foundations of Data Science B+ Pass");
            stream.endText();
        }
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        document.save(baos);
        document.close();

        MockMultipartFile file = new MockMultipartFile(
                "file", "consolidated.pdf", "application/pdf", baos.toByteArray());
        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);

        assertEquals(6, result.semesterNumber());
        assertEquals(2, result.subjects().size(), () -> "rawText=" + result.rawText() + " subjects=" + result.subjects());
        assertEquals("RA", result.subjects().get(0).grade());
        assertFalse(Boolean.TRUE.equals(result.subjects().get(0).isArrear()));
        assertEquals("B+", result.subjects().get(1).grade());
        assertTrue(Boolean.TRUE.equals(result.subjects().get(1).isArrear()));
        assertEquals(3, result.subjects().get(1).originalSemester());
        assertTrue(result.subjects().get(1).needsConfirmation());
    }

    @Test
    @DisplayName("F21: roman semesters II-VIII do not collapse to Semester 1")
    void romanSemesterDetection() {
        assertEquals(2, AcademicDocumentDetector.detectSemesterNumber("II SEMESTER"));
        assertEquals(3, AcademicDocumentDetector.detectSemesterNumber("III SEMESTER"));
        assertEquals(4, AcademicDocumentDetector.detectSemesterNumber("IV SEMESTER"));
        assertEquals(6, AcademicDocumentDetector.detectSemesterNumber("VI SEMESTER"));
        assertEquals(7, AcademicDocumentDetector.detectSemesterNumber("VII SEMESTER"));
        assertEquals(8, AcademicDocumentDetector.detectSemesterNumber("VIII SEMESTER"));
        assertEquals(1, AcademicDocumentDetector.detectSemesterNumber("I SEMESTER"));
    }

    @Test
    @DisplayName("F21: lower-semester arrear mention does not override the current semester heading")
    void arrearMentionDoesNotOverrideHeading() {
        String text = """
                VI SEMESTER
                Current Semester Results
                CS3691 Embedded Systems A Pass
                Arrear Results - Semester 3
                CS3352 Foundations of Data Science B+ Pass
                """;
        assertEquals(6, AcademicDocumentDetector.detectSemesterNumber(text));
    }

    @Test
    @DisplayName("F19: dummy/sample file name with no readable text returns no fabricated subjects")
    void dummyFilenameReturnsNoFabricatedSubjects() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "sem1_marksheet_sample_dummy.png", "image/png",
                new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});

        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertTrue(result.subjects().isEmpty());
        assertNull(result.registerNumber());
        assertTrue(result.needsManualReview());
    }

    @Test
    @DisplayName("F22: resolver preserves an earlier needsConfirmation flag and reason")
    void resolverPreservesConfirmationFlag() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MA3151", "Matrices and Calculus", null, "A+", BigDecimal.valueOf(0.95),
                true, "OCR uncertain about this row", false, "marksheet.pdf", 1,
                CreditSource.UNVERIFIED, null);

        ExtractedSubjectDto resolved = resolver.resolveSubject(
                raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("OCR uncertain about this row"));
    }

    @Test
    @DisplayName("F22: exact code match with a clearly mismatched extracted name flags confirmation")
    void resolverFlagsNameMismatchOnExactCode() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MA3151", "Quantum Basket Weaving", null, "A+", BigDecimal.valueOf(0.95),
                false, "", false, "marksheet.pdf", 1, CreditSource.UNVERIFIED, null);

        ExtractedSubjectDto resolved = resolver.resolveSubject(
                raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("Matrices and Calculus", resolved.subjectName());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("Quantum Basket Weaving"));
    }

    @Test
    @DisplayName("F13: Vision rows are flagged for confirmation and do not get 0.90 confidence")
    void visionRowNeedsConfirmationWithLowConfidence() {
        VisionSubjectObservationDto obs = new VisionSubjectObservationDto(
                "MA3151", "Matrices and Calculus", null, "A+", "PASS");

        ExtractedSubjectDto resolved = resolver.resolveVisionSubject(
                obs, AcademicDataResolver.ResolutionContext.of("2021"));

        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confidence().compareTo(BigDecimal.valueOf(0.90)) < 0);
        assertTrue(resolved.confirmationReason().contains("Vision"));
    }

    @Test
    @DisplayName("F4/F7: Vision merge keeps OCR-only rows and flags grade conflicts instead of replacing")
    void visionMergeKeepsOcrRowsAndFlagsConflicts() {
        ExtractedSubjectDto ocrOnly = new ExtractedSubjectDto(
                "CS3352", "Foundations of Data Science", new BigDecimal("3.0"), "B+",
                BigDecimal.valueOf(0.95), false, "", false, null, 2,
                CreditSource.VERIFIED, null, null, null, null, null, 3, true);
        ExtractedSubjectDto ocrConflict = new ExtractedSubjectDto(
                "MA3151", "Matrices and Calculus", new BigDecimal("4.0"), "A",
                BigDecimal.valueOf(0.95), false, "", false, null, 1,
                CreditSource.VERIFIED, null, null, null, null, null, 1, false);
        ExtractedSubjectDto visionConflict = new ExtractedSubjectDto(
                "MA3151", "Matrices and Calculus", new BigDecimal("4.0"), "O",
                BigDecimal.valueOf(0.60), true, "Vision AI observation", false, null, 1,
                CreditSource.VERIFIED, null, null, null, null, null, null, false);
        ExtractedSubjectDto visionOnly = new ExtractedSubjectDto(
                "PH3151", "Engineering Physics", new BigDecimal("3.0"), "A",
                BigDecimal.valueOf(0.60), true, "Vision AI observation", false, null, 1,
                CreditSource.VERIFIED, null, null, null, null, null, null, false);

        List<ExtractedSubjectDto> merged = MarksheetExtractionServiceImpl.mergeVisionSubjects(
                List.of(ocrOnly, ocrConflict), List.of(visionConflict, visionOnly));

        assertEquals(3, merged.size(), "OCR-only row kept, vision-only row added, conflict not duplicated");
        assertTrue(merged.stream().anyMatch(s -> "CS3352".equals(s.subjectCode())));
        ExtractedSubjectDto conflict = merged.stream()
                .filter(s -> "MA3151".equals(s.subjectCode())).findFirst().orElseThrow();
        assertEquals("A", conflict.grade(), "OCR grade kept pending confirmation");
        assertTrue(conflict.needsConfirmation());
        assertTrue(conflict.confirmationReason().contains("conflicts"));
    }

    @Test
    @DisplayName("F13: verified zero credits score normally, implausible credits flag confirmation")
    void confidenceCreditsRange() {
        ConfidenceEvaluator.EvaluationResult zero =
                confidenceEvaluator.evaluateSubject("MX3089", "A+", BigDecimal.ZERO, "2021");
        assertFalse(zero.needsConfirmation());
        assertEquals(0, BigDecimal.ONE.compareTo(zero.score()));

        ConfidenceEvaluator.EvaluationResult huge =
                confidenceEvaluator.evaluateSubject("MA3151", "A+", new BigDecimal("999"), "2021");
        assertTrue(huge.needsConfirmation());
    }
}
