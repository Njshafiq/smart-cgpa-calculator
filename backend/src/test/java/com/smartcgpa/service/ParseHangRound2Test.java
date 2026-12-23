package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.entity.MarksheetUploadEntity;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import com.smartcgpa.service.impl.MarksheetExtractionServiceImpl;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import com.smartcgpa.service.vision.VisionExtractionProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Round-2 parse-hang regressions: extraction runs on a bounded executor
 * with a hard deadline and returns a 200 partial DTO (timedOut=true)
 * instead of hanging; queue-full behaves the same; the authenticated path
 * records NEEDS_REVIEW for a timed-out result instead of crashing.
 */
class ParseHangRound2Test {

    @TempDir
    Path tempDir;

    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver academicDataResolver;
    private MarksheetUploadRepository uploadRepository;
    private MarksheetFieldExtractionRepository fieldRepository;
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(new CalculationServiceImpl());
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
        uploadRepository = mock(MarksheetUploadRepository.class);
        fieldRepository = mock(MarksheetFieldExtractionRepository.class);
        userRepository = mock(UserRepository.class);
    }

    private MarksheetExtractionServiceImpl serviceWithVision(VisionExtractionProvider vision) {
        return new MarksheetExtractionServiceImpl(
                new LocalFileStorageServiceImpl(tempDir.resolve("uploads").toString()),
                curriculumLookupService,
                confidenceEvaluator,
                uploadRepository,
                fieldRepository,
                userRepository,
                academicDataResolver,
                vision,
                tempDir.resolve("missing_tessdata").toString());
    }

    private byte[] imageBytes() throws IOException {
        BufferedImage img = new BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1000, 600);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("file", "marksheet.png", "image/png", bytes);
    }

    /** Vision mock that blocks until interrupted (simulates a stuck provider). */
    private VisionExtractionProvider blockingVision() {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        org.mockito.stubbing.Answer<Object> blocking = invocation -> {
            Thread.sleep(60_000L);
            return null;
        };
        when(vision.extractFromImage(any(), any(), any())).thenAnswer(blocking);
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenAnswer(blocking);
        return vision;
    }

    @Test
    void deadlineReturnsPartialTimedOutResultInsteadOfHanging() throws Exception {
        MarksheetExtractionServiceImpl service = serviceWithVision(blockingVision());
        // Vision only starts with >=8s remaining, so the deadline must be
        // a little above that for the blocking call to be reached.
        service.setParseDeadlineMs(9_000L);

        long t0 = System.currentTimeMillis();
        ExtractionResultDto result = service.processEphemeralMarksheet(file(imageBytes()), true);
        long elapsed = System.currentTimeMillis() - t0;

        assertTrue(elapsed < 16_000L,
                "must return shortly after the 9s deadline, took " + elapsed + "ms");
        assertTrue(result.timedOut(), "partial result must be flagged timedOut");
        assertTrue(result.needsManualReview());
        assertTrue(result.isAcademicDocument(), "compat: partial result stays academic-document=true");
        assertTrue(result.subjects().isEmpty());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.overallConfidence()));
        assertFalse(result.extractionWarnings().isEmpty());
        assertTrue(result.extractionWarnings().get(0).toLowerCase().contains("timed out"),
                "warning must explain the timeout: " + result.extractionWarnings());
    }

    @Test
    void queueFullReturnsPartialTimedOutResult() throws Exception {
        CountDownLatch releaseVision = new CountDownLatch(1);
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        org.mockito.stubbing.Answer<Object> latchBlocking = invocation -> {
            releaseVision.await(30, TimeUnit.SECONDS);
            return new RawVisionObservationDto(null, null, null, null, null, null, null,
                    List.of(), "mock-vision", false, "no subjects");
        };
        when(vision.extractFromImage(any(), any(), any())).thenAnswer(latchBlocking);
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenAnswer(latchBlocking);

        MarksheetExtractionServiceImpl service = serviceWithVision(vision);
        service.setParseDeadlineMs(30_000L);
        // 1 running + 2 queued admission, as in the original bounded design
        service.setConcurrencyLimits(1, 2, 1);
        byte[] bytes = imageBytes();

        // 1 running + 2 queued fills the bounded executor; the 4th parse
        // must be rejected immediately with a partial result, not queued
        // behind a full second budget.
        ExecutorService callers = Executors.newFixedThreadPool(4);
        try {
            List<Future<ExtractionResultDto>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(callers.submit(() -> service.processEphemeralMarksheet(file(bytes), true)));
            }

            ExtractionResultDto rejected = null;
            long waitDeadline = System.currentTimeMillis() + 15_000L;
            while (rejected == null && System.currentTimeMillis() < waitDeadline) {
                for (Future<ExtractionResultDto> future : futures) {
                    if (future.isDone()) {
                        rejected = future.get();
                        break;
                    }
                }
                if (rejected == null) {
                    Thread.sleep(50L);
                }
            }
            assertNotNull(rejected, "one parse must return promptly with queue-full partial result");
            assertTrue(rejected.timedOut());
            assertTrue(rejected.needsManualReview());
            assertTrue(rejected.subjects().isEmpty());
            assertTrue(rejected.extractionWarnings().stream()
                            .anyMatch(w -> w.toLowerCase().contains("busy")),
                    "queue-full warning must say the server is busy: " + rejected.extractionWarnings());

            releaseVision.countDown();
            int completedNormally = 0;
            for (Future<ExtractionResultDto> future : futures) {
                ExtractionResultDto result = future.get(30, TimeUnit.SECONDS);
                if (!result.timedOut()) {
                    completedNormally++;
                }
            }
            assertEquals(3, completedNormally, "running + queued parses complete after release");
        } finally {
            releaseVision.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void authenticatedTimedOutResultIsSavedAsNeedsReview() throws Exception {
        AtomicReference<MarksheetUploadEntity> saved = new AtomicReference<>();
        when(uploadRepository.save(any(MarksheetUploadEntity.class))).thenAnswer(invocation -> {
            MarksheetUploadEntity entity = invocation.getArgument(0);
            if (entity.getId() == null) {
                entity.setId(UUID.randomUUID());
            }
            saved.set(entity);
            return entity;
        });

        MarksheetExtractionServiceImpl service = serviceWithVision(blockingVision());
        service.setParseDeadlineMs(9_000L);

        ExtractionResultDto result = assertDoesNotThrow(() ->
                service.processMarksheet(UUID.randomUUID(), file(imageBytes()), true));

        assertTrue(result.timedOut());
        assertTrue(result.needsManualReview());
        assertNotNull(saved.get());
        assertEquals("NEEDS_REVIEW", saved.get().getExtractionStatus(),
                "timed-out authenticated upload must be recorded as NEEDS_REVIEW, not crash");
        verify(fieldRepository, never()).save(any());
    }

    @Test
    void normalResultCarriesWarningsAndTimedOutFalse() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(false);
        MarksheetExtractionServiceImpl service = serviceWithVision(vision);

        ExtractionResultDto result = service.processEphemeralMarksheet(file(imageBytes()), false);

        assertFalse(result.timedOut());
        assertNotNull(result.extractionWarnings());
        assertNotNull(result.subjects());
    }
}
