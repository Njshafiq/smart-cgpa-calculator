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

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ArrearResultExtractionTest {

    private MarksheetExtractionService marksheetExtractionService;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        CalculationService calculationService = new CalculationServiceImpl();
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
    @DisplayName("Extracts Current Semester and Arrear Results with correct semester and arrear flags")
    void testCurrentAndArrearResultsExtraction() throws Exception {
        // Create a PDF with text containing both Current Semester and Arrear Results
        org.apache.pdfbox.pdmodel.PDDocument document = new org.apache.pdfbox.pdmodel.PDDocument();
        org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
        document.addPage(page);

        try (org.apache.pdfbox.pdmodel.PDPageContentStream stream = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
            stream.beginText();
            stream.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD), 12);
            stream.newLineAtOffset(50, 700);
            stream.showText("ANNA UNIVERSITY :: CHENNAI - 600 025");
            stream.newLineAtOffset(0, -20);
            stream.showText("PROVISIONAL RESULTS OF UG DEGREE EXAMINATIONS NOV./DEC. 2024");
            stream.newLineAtOffset(0, -20);
            stream.showText("Register No. : 311521104001 Name : KAVIN M Branch : B.E. Computer Science and Engineering");
            stream.newLineAtOffset(0, -20);
            stream.showText("Semester : 05");
            stream.newLineAtOffset(0, -30);
            stream.showText("Current Semester Result:");
            stream.newLineAtOffset(0, -20);
            stream.showText("Sem Subject Code Subject Name Grade Result");
            stream.newLineAtOffset(0, -15);
            stream.showText("05 CB3491 Cryptography and Cyber Security B Pass");
            stream.newLineAtOffset(0, -15);
            stream.showText("05 CS3551 Distributed Computing A Pass");
            stream.newLineAtOffset(0, -30);
            stream.showText("Arrear Result:");
            stream.newLineAtOffset(0, -20);
            stream.showText("Sem Subject Code Subject Name Grade Result");
            stream.newLineAtOffset(0, -15);
            stream.showText("03 CS3352 Foundations of Data Science B+ Pass");
            stream.endText();
        }

        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        document.save(baos);
        document.close();

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sem5_with_arrear.pdf",
                "application/pdf",
                baos.toByteArray()
        );

        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file);

        assertNotNull(result);
        assertEquals(5, result.semesterNumber());
        List<ExtractedSubjectDto> subjects = result.subjects();
        assertEquals(3, subjects.size());

        // Verify current semester subjects
        ExtractedSubjectDto cb3491 = subjects.stream().filter(s -> s.subjectCode().equals("CB3491")).findFirst().orElseThrow();
        assertEquals("B", cb3491.grade());
        assertFalse(Boolean.TRUE.equals(cb3491.isArrear()));
        assertEquals(5, cb3491.originalSemester());

        ExtractedSubjectDto cs3551 = subjects.stream().filter(s -> s.subjectCode().equals("CS3551")).findFirst().orElseThrow();
        assertEquals("A", cs3551.grade());
        assertFalse(Boolean.TRUE.equals(cs3551.isArrear()));
        assertEquals(5, cs3551.originalSemester());

        // Verify arrear subject
        ExtractedSubjectDto cs3352 = subjects.stream().filter(s -> s.subjectCode().equals("CS3352")).findFirst().orElseThrow();
        assertEquals("B+", cs3352.grade());
        assertTrue(Boolean.TRUE.equals(cs3352.isArrear()));
        assertEquals(3, cs3352.originalSemester());
        assertEquals("Foundations of Data Science", cs3352.subjectName());
    }
}
