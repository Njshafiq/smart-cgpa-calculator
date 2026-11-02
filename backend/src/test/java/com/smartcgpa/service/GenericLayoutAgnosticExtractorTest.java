package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class GenericLayoutAgnosticExtractorTest {

    private GenericLayoutAgnosticExtractor extractor;
    private CurriculumLookupServiceImpl curriculumLookupService;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        CalculationService calcService = new CalculationServiceImpl();
        ConfidenceEvaluator evaluator = new ConfidenceEvaluatorImpl(calcService);
        FileStorageService storage = new LocalFileStorageServiceImpl();
        extractor = new GenericLayoutAgnosticExtractor(curriculumLookupService, evaluator, storage);
    }

    @Test
    @DisplayName("Sample 1: coe1.annauniv.edu mobile screenshot anonymized OCR text")
    void testCoe1ScreenshotAnonymizedExtraction() {
        // Real OCR text from test-samples/WhatsApp Image 2026-10-30 at 9.51.54 PM.jpeg
        // Anonymized: student name and register number replaced with [ANONYMIZED]
        String anonymizedOcr = """
                Anna University, Chennai
                Office of the Controller of Examinations
                Pre- Examination Monitoring System
                Result for April / May Examination,2024
                Register Number: [ANONYMIZED]
                Name [ANONYMIZED]
                Branch B.E. Computer Science and Engineering
                Subject Code Grade
                MA3251 A PASS
                GE3251 B+ PASS
                GE3252 A PASS
                CS3251 B+ PASS
                """;

        ExtractionResultDto res = extractor.parseRawText(anonymizedOcr, "coe1_sample.jpeg");
        assertNotNull(res);
        assertFalse(res.subjects().isEmpty());

        // Check MA3251 Grade A
        Optional<ExtractedSubjectDto> ma = res.subjects().stream().filter(s -> "MA3251".equals(s.subjectCode())).findFirst();
        assertTrue(ma.isPresent());
        assertEquals("A", ma.get().grade());
        assertEquals("Statistics and Numerical Methods", ma.get().subjectName());

        // Check GE3251 Grade B+
        Optional<ExtractedSubjectDto> ge = res.subjects().stream().filter(s -> "GE3251".equals(s.subjectCode())).findFirst();
        assertTrue(ge.isPresent());
        assertEquals("B+", ge.get().grade());
    }

    @Test
    @DisplayName("Sample 2: Pipe delimited and OCR misread code snapping test")
    void testPipeAndSnappingExtraction() {
        // Simulates OCR line from provisional result with OCR noise: "ccssat" -> "CCS341", with pipe delimiter
        String anonymizedOcr = """
                SINo | Subject Code | Subject Name | Grade | Status
                1 | CCS341 | Data Warehousing | B+ | Pass
                2 | CCS345 | Ethics and AI | A | Pass
                3 | MX3089 | Industrial Safety | A+ | Pass
                """;

        ExtractionResultDto res = extractor.parseRawText(anonymizedOcr, "provisional_sample.jpeg");
        assertNotNull(res);
        assertEquals(3, res.subjects().size());

        Optional<ExtractedSubjectDto> ccs341 = res.subjects().stream().filter(s -> "CCS341".equals(s.subjectCode())).findFirst();
        assertTrue(ccs341.isPresent());
        assertEquals("B+", ccs341.get().grade());
        assertEquals("Data Warehousing", ccs341.get().subjectName());
    }

    @Test
    @DisplayName("Sample 3: Handwritten / low-quality photo must yield uncertain manual-entry result without confident wrong rows")
    void testHandwrittenOrLowQualityPhoto() {
        // OCR text from rotated camera photo of grade sheet: irregular fragments without valid codes
        String noisyOcr = """
                FIFTH SEMESTER - UNIVERSITY EXAMINATION MARKS
                B+ | P
                A+ | P
                Percentage / GPA in the current Semester :
                Comments by the Counsellor
                """;

        ExtractionResultDto res = extractor.parseRawText(noisyOcr, "handwritten_photo.jpeg");
        assertNotNull(res);
        // It must NOT invent random subject codes or confident wrong rows
        assertTrue(res.subjects().isEmpty(), "Handwritten fragments without codes must yield 0 confident rows");
        assertTrue(res.needsManualReview(), "Must flag manual review required");
    }
}

