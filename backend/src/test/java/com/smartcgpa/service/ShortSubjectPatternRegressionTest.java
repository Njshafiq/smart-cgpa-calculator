package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ShortSubjectPatternRegressionTest {

    private MarksheetExtractionService marksheetExtractionService;

    @BeforeEach
    void setUp() {
        CalculationService calculationService = new CalculationServiceImpl();
        CurriculumLookupService curriculumLookupService = new CurriculumLookupServiceImpl();
        if (curriculumLookupService instanceof CurriculumLookupServiceImpl impl) {
            impl.init();
        }
        ConfidenceEvaluator confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);
        FileStorageService fileStorageService = new LocalFileStorageServiceImpl();

        MarksheetUploadRepository uploadRepository = Mockito.mock(MarksheetUploadRepository.class);
        MarksheetFieldExtractionRepository fieldRepository = Mockito.mock(MarksheetFieldExtractionRepository.class);
        UserRepository userRepository = Mockito.mock(UserRepository.class);

        marksheetExtractionService = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository
        );
    }

    @Test
    @DisplayName("Regression Test: Ensure B+ and A+ grades in 2-token lines are preserved without truncation to B or A")
    void shouldPreservePlusInGrades() {
        // Line format matching coe1.annauniv.edu 2-token rows
        String sampleText = """
                Result for April / May Examination,2024
                Register Number: 110123104096
                Name SHAFIQ AHAMED N.J
                Branch B.E. Computer Science and Engineering
                Subject Code Grade
                GE3251 B+
                GE3252 A
                MA3251 A+
                PH3256 B+
                """;

        // Parse the OCR text directly (no fabricated fallback subjects -- F19)
        CurriculumLookupServiceImpl lookup = new CurriculumLookupServiceImpl();
        lookup.init();
        com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor extractor =
                new com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor(
                        lookup,
                        new ConfidenceEvaluatorImpl(new CalculationServiceImpl()),
                        new LocalFileStorageServiceImpl());
        ExtractionResultDto result = extractor.parseRawText(sampleText, "coe1.png");
        assertNotNull(result);
        Optional<ExtractedSubjectDto> geSubject = result.subjects().stream()
                .filter(s -> "GE3251".equals(s.subjectCode()))
                .findFirst();
        assertTrue(geSubject.isPresent());
        assertEquals("B+", geSubject.get().grade(), "Grade B+ must not be truncated to B");
        Optional<ExtractedSubjectDto> maSubject = result.subjects().stream()
                .filter(s -> "MA3251".equals(s.subjectCode()))
                .findFirst();
        assertTrue(maSubject.isPresent());
        assertEquals("A+", maSubject.get().grade(), "Grade A+ must not be truncated to A");
    }
}

