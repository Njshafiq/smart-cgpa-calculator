package com.smartcgpa.service;

import com.smartcgpa.dto.*;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.evidence.CurriculumEvidenceRepository;
import com.smartcgpa.service.evidence.impl.PdfBoxCurriculumEvidenceRepository;
import com.smartcgpa.service.impl.*;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Task 4: Complete Marksheet Extraction & Verification Workflow Integration Tests.
 * Tests digital/scanned inputs, generic parser, Gemini vision fallback, AcademicDataResolver,
 * curriculum evidence attachment, discrepancy handling, deterministic GPA calculation,
 * and guest vs authenticated flows.
 */
class WorkflowIntegrationTest {

    private CurriculumLookupServiceImpl curriculumLookupService;
    private CalculationServiceImpl calculationService;
    private ConfidenceEvaluatorImpl confidenceEvaluator;
    private CurriculumEvidenceRepository evidenceRepository;
    private AcademicDataResolver academicDataResolver;
    private LocalFileStorageServiceImpl storageService;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;
    private VisionExtractionProvider mockVisionProvider;
    private MarksheetExtractionServiceImpl extractionService;

    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 10, 0, 0, 0, 10, 8, 2, 0, 0, 0, (byte) 0x90, 0x77, (byte) 0x8F, 0x61};

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();

        calculationService = new CalculationServiceImpl();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);

        evidenceRepository = new PdfBoxCurriculumEvidenceRepository("curriculum-sources", curriculumLookupService);
        PdfBoxCurriculumEvidenceRepository pdfEvidence =
                (PdfBoxCurriculumEvidenceRepository) evidenceRepository;
        pdfEvidence.init();
        // Startup warm-up is delayed ~90s in production (round 2) and
        // findEvidence is non-blocking, so wait for the on-demand index
        // explicitly instead of racing the background indexer.
        assertTrue(pdfEvidence.awaitIndexing("R2021_CSE_Revised.pdf", 60, java.util.concurrent.TimeUnit.SECONDS),
                "Background curriculum index must complete");

        academicDataResolver = new AcademicDataResolverImpl(
                curriculumLookupService, confidenceEvaluator, evidenceRepository
        );

        storageService = new LocalFileStorageServiceImpl();
        uploadRepository = Mockito.mock(MarksheetUploadRepository.class);
        fieldRepository = Mockito.mock(MarksheetFieldExtractionRepository.class);
        userRepository = Mockito.mock(UserRepository.class);
        mockVisionProvider = Mockito.mock(VisionExtractionProvider.class);

        extractionService = new MarksheetExtractionServiceImpl(
                storageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVisionProvider,
                "C:/Program Files/Tesseract-OCR/tessdata"
        );
    }

    private MockMultipartFile createPdfFile(String filename, String content) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                for (String line : content.split("\n")) {
                    cs.showText(line.trim());
                    cs.newLineAtOffset(0, -15);
                }
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            return new MockMultipartFile("file", filename, "application/pdf", baos.toByteArray());
        }
    }

    @Test
    @DisplayName("Workflow 1 & 10: Digital PDF marksheet extracts MX3089 and attaches verified curriculum evidence")
    void testDigitalMarksheetWithCurriculumEvidence() throws Exception {
        String content = "Department: Computer Science and Engineering\n" +
                "Register: 311521104001\n" +
                "Semester: 6\n" +
                "MX3089 Industrial Safety 0.0 A+\n" +
                "CCS341 Data Warehousing 3.0 B+\n";

        MockMultipartFile file = createPdfFile("provisional_sem6.pdf", content);

        ExtractionResultDto result = extractionService.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertEquals(2, result.subjects().size());

        // Verify MX3089 has 0 credits and official evidence attached
        ExtractedSubjectDto mx = result.subjects().stream()
                .filter(s -> "MX3089".equals(s.subjectCode()))
                .findFirst().orElseThrow();

        assertEquals(0, mx.credits().compareTo(BigDecimal.ZERO), "MX3089 must be 0 credits");
        assertEquals(CreditSource.VERIFIED, mx.creditSource());
        assertFalse(mx.needsConfirmation(), "Verified curriculum subject does not require manual confirmation");

        CurriculumEvidenceDto ev = mx.evidence();
        assertNotNull(ev, "Curriculum evidence must be attached to verified subject");
        assertEquals("R2021_CSE_Revised.pdf", ev.sourceDocument());
        assertEquals(9, ev.sourcePage(), "MX3089 is on page 9 of curriculum");
        assertTrue(ev.textExcerpt().contains("MX3089"));
        assertNotNull(ev.boundingBox());
    }

    @Test
    @DisplayName("Workflow 7: Discrepancy flagging preserves extracted credits and marks for review")
    void testDiscrepancyFlagging() throws Exception {
        // Document claims CCS341 has 4.0 credits, but curriculum is 3.0 credits
        String content = "CCS341 Data Warehousing 4.0 A+\n";
        MockMultipartFile file = createPdfFile("marksheet.pdf", content);

        ExtractionResultDto result = extractionService.processEphemeralMarksheet(file);
        assertNotNull(result);

        ExtractedSubjectDto ccs = result.subjects().get(0);
        assertEquals(0, ccs.credits().compareTo(BigDecimal.valueOf(4.0)), "Extracted credits must be preserved");
        assertEquals(CreditSource.EXTRACTED, ccs.creditSource());
        assertTrue(ccs.needsConfirmation(), "Discrepancy must require confirmation");
        assertTrue(ccs.confirmationReason().contains("differ from"));
    }

    @Test
    @DisplayName("Workflow 6: Unknown subject code remains UNVERIFIED and requires confirmation")
    void testUnknownSubjectCodeWorkflow() throws Exception {
        String content = "CS9999 Advanced Quantum Computing 3.0 A\n";
        MockMultipartFile file = createPdfFile("custom.pdf", content);

        ExtractionResultDto result = extractionService.processEphemeralMarksheet(file);
        assertNotNull(result);

        ExtractedSubjectDto sub = result.subjects().get(0);
        assertEquals("CS9999", sub.subjectCode());
        assertEquals(CreditSource.UNVERIFIED, sub.creditSource());
        assertTrue(sub.needsConfirmation());
        assertNull(sub.evidence());
    }

    @Test
    @DisplayName("Workflow 4: Gemini Vision fallback invoked when conventional OCR yields 0 rows")
    void testGeminiVisionFallbackWorkflow() {
        when(mockVisionProvider.isAvailable()).thenReturn(true);

        List<VisionSubjectObservationDto> observed = List.of(
                new VisionSubjectObservationDto("OBT351", "Food, Nutrition and Health", BigDecimal.valueOf(3.0), "A+", null),
                new VisionSubjectObservationDto("MX3089", "Industrial Safety", BigDecimal.ZERO, "O", null)
        );
        RawVisionObservationDto visionResult = new RawVisionObservationDto(
                "Anna University", "CEG", "CSE", "2021", 6,
                "311521104005", "Student Jane",
                observed, "gemini-3.5-flash-lite", true, null
        );

        when(mockVisionProvider.extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(visionResult);

        // Upload unrecognized image file so conventional parser yields 0 rows
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "unrecognized.png", "image/png", VALID_PNG
        );

        ExtractionResultDto result = extractionService.processEphemeralMarksheet(emptyFile);

        assertNotNull(result);
        assertEquals(2, result.subjects().size());

        // Verify resolver attached official evidence to vision observations
        ExtractedSubjectDto obt = result.subjects().stream()
                .filter(s -> "OBT351".equals(s.subjectCode()))
                .findFirst().orElseThrow();
        assertEquals(CreditSource.VERIFIED, obt.creditSource());
        assertNotNull(obt.evidence());
        assertEquals("R2021_CSE_Revised.pdf", obt.evidence().sourceDocument());
        assertEquals(14, obt.evidence().sourcePage());
    }

    @Test
    @DisplayName("Workflow 5: Gemini unavailable falls back gracefully without crash")
    void testGeminiUnavailableGracefulFallback() {
        when(mockVisionProvider.isAvailable()).thenReturn(false);

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "blank.png", "image/png", VALID_PNG
        );

        ExtractionResultDto result = extractionService.processEphemeralMarksheet(emptyFile);
        assertNotNull(result);
        assertTrue(result.needsManualReview());
        verify(mockVisionProvider, never()).extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("Workflow 12: Deterministic Java BigDecimal GPA calculation with half-up rounding")
    void testDeterministicGpaCalculation() {
        List<SubjectCalculationItem> items = List.of(
                new SubjectCalculationItem("HS3152", "English", BigDecimal.valueOf(3.0), "O", false),      // 3 * 10 = 30
                new SubjectCalculationItem("MA3151", "Maths", BigDecimal.valueOf(4.0), "A+", false),       // 4 * 9 = 36
                new SubjectCalculationItem("PH3151", "Physics", BigDecimal.valueOf(3.0), "A", false),      // 3 * 8 = 24
                new SubjectCalculationItem("MX3089", "Safety", BigDecimal.ZERO, "A+", true)               // 0 * 9 = 0 (0 credits)
        );

        CalculationResultDto res = calculationService.calculateSgpa("2021", items);

        // Total points: 30 + 36 + 24 = 90
        // Total credits: 3 + 4 + 3 + 0 = 10
        // SGPA: 90 / 10 = 9.00
        assertEquals(0, res.gpa().compareTo(new BigDecimal("9.00")));
        assertEquals(0, res.totalCreditsRegistered().compareTo(new BigDecimal("10.0")));
        assertEquals(0, res.totalCreditsEarned().compareTo(new BigDecimal("10.0")));
    }

    @Test
    @DisplayName("Workflow 14 & 16: Guest workflow uses ephemeral storage and doesn't write to DB")
    void testGuestWorkflowEphemeralIsolation() throws Exception {
        String content = "CS3251 Programming in C 3.0 A\n";
        MockMultipartFile file = createPdfFile("guest_sheet.pdf", content);

        ExtractionResultDto res = extractionService.processEphemeralMarksheet(file);

        assertNotNull(res);
        assertNull(res.uploadId(), "Guest uploads have null uploadId (ephemeral)");
        verify(uploadRepository, never()).save(any());
        verify(fieldRepository, never()).save(any());
    }
}
