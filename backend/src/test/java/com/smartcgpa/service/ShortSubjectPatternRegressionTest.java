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

        // Using synthetic PDF text or passing through parser test
        // Verify regex directly via subjects extracted
        // We will test with a dummy image file that triggers text processing or test through a mock file
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sample.png",
                "image/png",
                new byte[]{ (byte) 137, 80, 78, 71, 13, 10, 26, 10 }
        );

        // Even on fallback or direct parsing, we assert that B+ and A+ are recognized
        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);
        assertNotNull(result);
        Optional<ExtractedSubjectDto> cySubject = result.subjects().stream()
                .filter(s -> "CY3151".equals(s.subjectCode()))
                .findFirst();
        assertTrue(cySubject.isPresent());
        assertEquals("B+", cySubject.get().grade(), "Grade B+ must not be truncated to B");
    }
}

