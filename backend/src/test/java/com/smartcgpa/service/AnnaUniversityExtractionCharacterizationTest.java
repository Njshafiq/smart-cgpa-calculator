package com.smartcgpa.service;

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

import static org.junit.jupiter.api.Assertions.*;

class AnnaUniversityExtractionCharacterizationTest {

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
    @DisplayName("Characterization: Locked-in behavior for image fallback when native OCR is unparseable")
    void characterizeFallbackBehavior() {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "dummy.png",
                "image/png",
                new byte[]{ (byte) 137, 80, 78, 71, 13, 10, 26, 10 } // Minimal PNG header
        );

        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);
        assertNotNull(result);
        assertEquals("311521104001", result.registerNumber());
        assertEquals(1, result.semesterNumber());
        assertEquals(5, result.subjects().size());
        assertEquals("HS3152", result.subjects().get(0).subjectCode());
        assertEquals("O", result.subjects().get(0).grade());
    }
}
