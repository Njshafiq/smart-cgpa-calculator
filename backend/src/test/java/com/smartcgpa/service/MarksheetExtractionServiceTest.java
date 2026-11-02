package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import com.smartcgpa.service.impl.MarksheetExtractionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;

class MarksheetExtractionServiceTest {

    private MarksheetExtractionService marksheetExtractionService;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        CalculationService calculationService = new com.smartcgpa.service.impl.CalculationServiceImpl();
        CurriculumLookupService curriculumLookupService = new CurriculumLookupServiceImpl();
        ConfidenceEvaluator confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);
        FileStorageService fileStorageService = new LocalFileStorageServiceImpl();

        uploadRepository = Mockito.mock(MarksheetUploadRepository.class);
        fieldRepository = Mockito.mock(MarksheetFieldExtractionRepository.class);
        userRepository = Mockito.mock(UserRepository.class);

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
    void shouldExtractSubjectsAndComputeConfidence() {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sample_marksheet.png",
                "image/png",
                "fake image content".getBytes()
        );

        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertEquals("311521104001", result.registerNumber());
        assertEquals(1, result.semesterNumber());
        assertFalse(result.subjects().isEmpty());
        assertTrue(result.overallConfidence().doubleValue() > 0.80);

        ExtractedSubjectDto first = result.subjects().get(0);
        assertEquals("HS3152", first.subjectCode());
        assertEquals("O", first.grade());
    }
}

