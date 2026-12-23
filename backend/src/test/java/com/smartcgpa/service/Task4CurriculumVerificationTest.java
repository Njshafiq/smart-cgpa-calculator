package com.smartcgpa.service;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import com.smartcgpa.service.impl.MarksheetExtractionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class Task4CurriculumVerificationTest {

    private CurriculumLookupServiceImpl curriculumLookupService;
    private CalculationServiceImpl calculationService;
    private ConfidenceEvaluatorImpl confidenceEvaluator;
    private MarksheetExtractionServiceImpl extractionService;
    private GenericLayoutAgnosticExtractor genericExtractor;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();

        calculationService = new CalculationServiceImpl();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);
        LocalFileStorageServiceImpl storageService = new LocalFileStorageServiceImpl();

        MarksheetUploadRepository uploadRepository = Mockito.mock(MarksheetUploadRepository.class);
        MarksheetFieldExtractionRepository fieldRepository = Mockito.mock(MarksheetFieldExtractionRepository.class);
        UserRepository userRepository = Mockito.mock(UserRepository.class);

        extractionService = new MarksheetExtractionServiceImpl(
                storageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository
        );

        genericExtractor = new GenericLayoutAgnosticExtractor(
                curriculumLookupService,
                confidenceEvaluator,
                storageService
        );
    }

    @Test
    @DisplayName("MX3089 Industrial Safety has 0 credits, VERIFIED source, and passes validation")
    void testMx3089Verification() {
        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", "MX3089");
        assertTrue(lookup.isPresent(), "MX3089 must be present in official curriculum");
        assertEquals(0, lookup.get().defaultCredits().compareTo(BigDecimal.ZERO), "MX3089 must be 0 credits");
        assertEquals("Industrial Safety", lookup.get().subjectName());

        // Extract via generic parser from OCR text
        String text = "1 | MX3089 | Industrial Safety | A+ | Pass";
        ExtractionResultDto res = genericExtractor.parseRawText(text, "provisional.pdf");
        assertNotNull(res);

        Optional<ExtractedSubjectDto> mx = res.subjects().stream().filter(s -> "MX3089".equals(s.subjectCode())).findFirst();
        assertTrue(mx.isPresent());
        assertEquals(0, mx.get().credits().compareTo(BigDecimal.ZERO));
        assertEquals(CreditSource.VERIFIED, mx.get().creditSource());
    }

    @Test
    @DisplayName("OBT351 Food, Nutrition and Health has 3 credits as an Open Elective")
    void testObt351Verification() {
        Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", "OBT351");
        assertTrue(lookup.isPresent(), "OBT351 must be present in official curriculum");
        assertEquals(0, lookup.get().defaultCredits().compareTo(BigDecimal.valueOf(3.0)), "OBT351 must be 3.0 credits");
        assertEquals("Food, Nutrition and Health", lookup.get().subjectName());

        String text = "2 | OBT351 | Food, Nutrition and Health | B | Pass";
        ExtractionResultDto res = genericExtractor.parseRawText(text, "provisional.pdf");
        assertNotNull(res);

        Optional<ExtractedSubjectDto> obt = res.subjects().stream().filter(s -> "OBT351".equals(s.subjectCode())).findFirst();
        assertTrue(obt.isPresent());
        assertEquals(0, obt.get().credits().compareTo(BigDecimal.valueOf(3.0)));
        assertEquals(CreditSource.VERIFIED, obt.get().creditSource());
    }

    @Test
    @DisplayName("Unknown subject code extracts with null credits, UNVERIFIED source and needsConfirmation=true")
    void testUnknownSubjectCodeExtraction() {
        String text = "3 | UNK9999 | Unknown Advanced Topic | A | Pass";
        ExtractionResultDto res = genericExtractor.parseRawText(text, "sample.pdf");
        assertNotNull(res);

        Optional<ExtractedSubjectDto> unk = res.subjects().stream().filter(s -> "UNK9999".equals(s.subjectCode())).findFirst();
        assertTrue(unk.isPresent());
        assertNull(unk.get().credits(), "Credits must be null for unknown code");
        assertEquals(CreditSource.UNVERIFIED, unk.get().creditSource());
        assertTrue(unk.get().needsConfirmation(), "Must require confirmation");
    }

    @Test
    @DisplayName("Explicit zero credits from document are preserved and never overwritten")
    void testExplicitZeroCreditsPreserved() throws Exception {
        byte[] pdfBytes = getClass().getResourceAsStream("/zero_credit.pdf").readAllBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "zero_credit.pdf",
                "application/pdf",
                pdfBytes
        );

        ExtractionResultDto res = extractionService.processEphemeralMarksheet(file);
        assertNotNull(res);

        Optional<ExtractedSubjectDto> mx = res.subjects().stream().filter(s -> "MX3089".equals(s.subjectCode())).findFirst();
        assertTrue(mx.isPresent(), "MX3089 must be extracted");
        assertEquals(0, mx.get().credits().compareTo(BigDecimal.ZERO), "Explicit 0.0 credits must be preserved");
        assertTrue(mx.get().creditSource() == CreditSource.VERIFIED || mx.get().creditSource() == CreditSource.EXTRACTED,
                "MX3089 must have valid credit source (VERIFIED or EXTRACTED)");
    }

    @Test
    @DisplayName("Discrepancy flagged when extracted credits differ from verified curriculum")
    void testExtractedCreditDiscrepancy() throws Exception {
        byte[] pdfBytes = getClass().getResourceAsStream("/discrepancy.pdf").readAllBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "discrepancy.pdf",
                "application/pdf",
                pdfBytes
        );

        ExtractionResultDto res = extractionService.processEphemeralMarksheet(file);
        assertNotNull(res);

        Optional<ExtractedSubjectDto> cs = res.subjects().stream().filter(s -> "CS3251".equals(s.subjectCode())).findFirst();
        assertTrue(cs.isPresent(), "CS3251 must be extracted");
        assertEquals(0, cs.get().credits().compareTo(BigDecimal.valueOf(4.0)), "Extracted credit must be preserved");
        assertEquals(CreditSource.EXTRACTED, cs.get().creditSource());
        assertTrue(cs.get().needsConfirmation(), "Discrepancy must trigger student confirmation");
        assertTrue(cs.get().confirmationReason().contains("differ from curriculum"), "Reason must clearly state discrepancy");
    }

    @Test
    @DisplayName("Semester containing only zero-credit courses handles calculation without division-by-zero")
    void testZeroCreditSemesterCalculation() {
        List<SubjectCalculationItem> subjects = List.of(
                new SubjectCalculationItem("MX3089", "Industrial Safety", BigDecimal.ZERO, "Pass", true)
        );

        CalculationResultDto result = calculationService.calculateSgpa("2021", subjects);
        assertNotNull(result);
        org.junit.jupiter.api.Assertions.assertNull(result.gpa(), "No passed subjects: GPA unavailable, not 0.00");
        assertEquals(0, result.totalCreditsRegistered().compareTo(BigDecimal.ZERO));
        assertEquals(0, result.totalCreditsEarned().compareTo(BigDecimal.ZERO));
        assertNotNull(result.message(), "Informative message should be present");
        assertTrue(result.message().contains("GPA is not applicable"), "Message should inform user GPA is not applicable");
    }
}
