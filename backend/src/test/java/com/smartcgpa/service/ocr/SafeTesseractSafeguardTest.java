package com.smartcgpa.service.ocr;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.CalculationService;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.FileStorageService;
import com.smartcgpa.service.impl.*;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Verification test suite for SafeTesseract and OCR safeguards:
 * 1. Correct tessdata path detection.
 * 2. Successful English OCR initialization.
 * 3. Missing language data safeguard.
 * 4. OCR initialization failure handling.
 * 5. Image upload when OCR is unavailable.
 * 6. Alternative extraction fallback to Gemini Vision.
 * 7. Repeated image uploads without backend process termination.
 */
class SafeTesseractSafeguardTest {

    @TempDir
    Path tempDir;

    private FileStorageService fileStorageService;
    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver academicDataResolver;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        fileStorageService = new LocalFileStorageServiceImpl();
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        CalculationService calculationService = new CalculationServiceImpl();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
        uploadRepository = mock(MarksheetUploadRepository.class);
        fieldRepository = mock(MarksheetFieldExtractionRepository.class);
        userRepository = mock(UserRepository.class);
    }

    private byte[] createTestImageBytes(String text) throws IOException {
        BufferedImage img = new BufferedImage(600, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 600, 200);
        g.setColor(Color.BLACK);
        g.setFont(new Font("Arial", Font.BOLD, 20));
        g.drawString(text, 20, 60);
        g.drawString("CS3351 Digital Principles 4.0 A+", 20, 110);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    @DisplayName("1. Correct tessdata path detection: Resolves directory containing eng.traineddata")
    void testCorrectTessdataPathDetection() throws IOException {
        // Setup synthetic tessdata directory structure
        Path syntheticTessdata = tempDir.resolve("tessdata");
        Files.createDirectories(syntheticTessdata);
        Path engFile = syntheticTessdata.resolve("eng.traineddata");
        Files.writeString(engFile, "test-training-data");

        // Direct path verification
        String directResult = SafeTesseract.verifyTessdataCandidate(syntheticTessdata.toString());
        assertNotNull(directResult);
        assertEquals(syntheticTessdata.toFile().getAbsolutePath(), directResult);

        // Parent directory with tessdata subdirectory
        String parentResult = SafeTesseract.verifyTessdataCandidate(tempDir.toString());
        assertNotNull(parentResult);
        assertEquals(syntheticTessdata.toFile().getAbsolutePath(), parentResult);

        // Path resolution via preferred path
        String resolved = SafeTesseract.resolveTessdataPath(syntheticTessdata.toString());
        assertNotNull(resolved);
        assertEquals(syntheticTessdata.toFile().getAbsolutePath(), resolved);
    }

    @Test
    @DisplayName("2. Successful English OCR initialization: Validates availability when language data exists")
    void testSuccessfulEnglishOcrInitialization() throws IOException {
        // Check if host system has Tesseract available
        String hostDatapath = SafeTesseract.resolveTessdataPath(null);
        if (hostDatapath != null) {
            SafeTesseract safeTesseract = SafeTesseract.create(hostDatapath);
            assertTrue(safeTesseract.isAvailable(), "SafeTesseract should be available when eng.traineddata exists");
            assertTrue(SafeTesseract.hasLanguageData(hostDatapath, "eng"));

            BufferedImage img = new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 300, 100);
            g.setColor(Color.BLACK);
            g.setFont(new Font("Arial", Font.BOLD, 22));
            g.drawString("ANNA UNIVERSITY", 20, 50);
            g.dispose();

            assertDoesNotThrow(() -> {
                String text = safeTesseract.doOCR(img);
                assertNotNull(text);
            });
        } else {
            // Simulated validation on synthetic path
            Path mockDir = tempDir.resolve("valid_tessdata");
            Files.createDirectories(mockDir);
            Files.writeString(mockDir.resolve("eng.traineddata"), "dummy");
            assertTrue(SafeTesseract.hasLanguageData(mockDir.toString(), "eng"));
        }
    }

    @Test
    @DisplayName("3. Missing language data: Gracefully skips native OCR without JVM crash")
    void testMissingLanguageDataSafeguard() {
        Path emptyDir = tempDir.resolve("empty_tessdata");
        emptyDir.toFile().mkdirs();

        SafeTesseract safeTesseract = new SafeTesseract(emptyDir.toString());
        // Verify language data is detected as missing
        assertFalse(SafeTesseract.hasLanguageData(emptyDir.toString(), "eng"));

        BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        // Invoking doOCR on an instance where eng.traineddata is missing must return empty string safely
        assertDoesNotThrow(() -> {
            String result = safeTesseract.doOCR(img);
            assertEquals("", result);
        });
    }

    @Test
    @DisplayName("4. OCR initialization failure: Handles non-existent datapath without crash")
    void testOcrInitializationFailureHandledGracefully() {
        String nonExistentPath = tempDir.resolve("non_existent_folder_xyz").toString();
        SafeTesseract safeTesseract = new SafeTesseract(nonExistentPath);

        assertFalse(safeTesseract.isAvailable());

        File dummyFile = tempDir.resolve("dummy.png").toFile();
        assertDoesNotThrow(() -> {
            String result = safeTesseract.doOCR(dummyFile);
            assertEquals("", result);
        });
    }

    @Test
    @DisplayName("5. Image upload when OCR is unavailable: Gracefully degrades to manual review")
    void testImageUploadWhenOcrUnavailable() throws IOException {
        String missingDatapath = tempDir.resolve("missing_tessdata").toString();
        VisionExtractionProvider mockVision = mock(VisionExtractionProvider.class);
        when(mockVision.isAvailable()).thenReturn(false);

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVision,
                missingDatapath
        );

        byte[] imgBytes = createTestImageBytes("ANNA UNIVERSITY EXAMINATION");
        MockMultipartFile file = new MockMultipartFile("file", "marksheet_no_ocr.png", "image/png", imgBytes);

        ExtractionResultDto result = assertDoesNotThrow(() -> service.processEphemeralMarksheet(file));

        assertNotNull(result);
        assertTrue(result.needsManualReview(), "Should flag needsManualReview when OCR is unavailable");
        assertNotNull(result.rawText());
        assertFalse(result.rawText().isBlank(), "Should provide structured diagnostic rawText");
    }

    @Test
    @DisplayName("6. Alternative extraction fallback: Gemini Vision recovers subjects when OCR is unavailable")
    void testAlternativeExtractionFallbackToVision() throws IOException {
        String missingDatapath = tempDir.resolve("missing_tessdata").toString();
        VisionExtractionProvider mockVision = mock(VisionExtractionProvider.class);
        when(mockVision.isAvailable()).thenReturn(true);

        RawVisionObservationDto visionResult = new RawVisionObservationDto(
                "Anna University",
                "College of Engineering",
                "CSE",
                "2021",
                1,
                "311521104001",
                "Student Name",
                List.of(
                        new VisionSubjectObservationDto("MA3151", "Matrices and Calculus", new BigDecimal("4.0"), "A+", "PASS"),
                        new VisionSubjectObservationDto("PH3151", "Engineering Physics", new BigDecimal("3.0"), "A", "PASS"),
                        new VisionSubjectObservationDto("HS3152", "Professional English - I", new BigDecimal("3.0"), "O", "PASS")
                ),
                "gemini-vision",
                true,
                null
        );

        when(mockVision.extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(visionResult);

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVision,
                missingDatapath
        );

        byte[] imgBytes = createTestImageBytes("FIRST SEMESTER EXAMINATION");
        MockMultipartFile file = new MockMultipartFile("file", "marksheet_vision_fallback.png", "image/png", imgBytes);

        ExtractionResultDto result = service.processEphemeralMarksheet(file, true);

        assertNotNull(result);
        verify(mockVision, atLeastOnce()).extractFromImage(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
        assertEquals("311521104001", result.registerNumber());
        assertEquals(3, result.subjects().size());
        assertEquals("MA3151", result.subjects().get(0).subjectCode());
        assertEquals("Matrices and Calculus", result.subjects().get(0).subjectName());
    }

    @Test
    @DisplayName("7. Repeated image uploads without backend process termination: 20 sequential uploads")
    void testRepeatedImageUploadsWithoutProcessCrash() throws IOException {
        String invalidDatapath = tempDir.resolve("bad_tessdata").toString();
        VisionExtractionProvider mockVision = mock(VisionExtractionProvider.class);
        when(mockVision.isAvailable()).thenReturn(false);

        MarksheetExtractionServiceImpl service = new MarksheetExtractionServiceImpl(
                fileStorageService,
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                mockVision,
                invalidDatapath
        );

        // Perform 20 sequential uploads with varying image content and missing OCR
        for (int i = 0; i < 20; i++) {
            byte[] imgBytes = createTestImageBytes("SEMESTER " + (i % 8 + 1) + " EXAMINATION MARKS");
            MockMultipartFile file = new MockMultipartFile("file", "upload_seq_" + i + ".png", "image/png", imgBytes);

            ExtractionResultDto result = assertDoesNotThrow(
                    () -> service.processEphemeralMarksheet(file),
                    "Upload sequence " + i + " must not crash the JVM or throw unhandled exceptions"
            );

            assertNotNull(result);
            assertTrue(result.needsManualReview());
        }
    }

    @Test
    @DisplayName("8. CLI probe failure is not cached forever: next probe retries and can succeed")
    void testCliProbeFailureIsNotCachedForever() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"),
                "fake CLI script test is POSIX-only");
        SafeTesseract.resetCliProbeCacheForTests();
        try {
            // Missing binary: probe fails (fast existence check, no spawn).
            SafeTesseract.setCliCandidatesOverrideForTests(
                    List.of(tempDir.resolve("no-such-tesseract").toString()));
            assertNull(SafeTesseract.findTesseractCli());

            // A working binary appearing later must be found on the very
            // next probe -- round 1 cached the failure forever and pinned
            // every parse to the native JNA path.
            Path fakeCli = tempDir.resolve("fake-tesseract");
            Files.writeString(fakeCli, "#!/bin/sh\nexit 0\n");
            assertTrue(fakeCli.toFile().setExecutable(true));
            SafeTesseract.setCliCandidatesOverrideForTests(List.of(fakeCli.toString()));
            assertEquals(fakeCli.toString(), SafeTesseract.findTesseractCli());

            // Success IS cached.
            SafeTesseract.setCliCandidatesOverrideForTests(
                    List.of(tempDir.resolve("no-such-tesseract").toString()));
            assertEquals(fakeCli.toString(), SafeTesseract.findTesseractCli());
        } finally {
            SafeTesseract.resetCliProbeCacheForTests();
        }
    }
}
