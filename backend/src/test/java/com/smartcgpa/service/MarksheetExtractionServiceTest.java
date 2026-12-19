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
    void sampleFilenameWithNoReadableTextReturnsNoFabricatedSubjects() {
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 10, 0, 0, 0, 10, 8, 2, 0, 0, 0, (byte) 0x90, 0x77, (byte) 0x8F, 0x61};
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sample_marksheet.png",
                "image/png",
                validPng
        );

        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);

        // F19: a "sample" file name must not fabricate subjects/register number.
        assertNotNull(result);
        assertNull(result.registerNumber());
        assertTrue(result.subjects().isEmpty());
        assertTrue(result.needsManualReview());
    }
}

