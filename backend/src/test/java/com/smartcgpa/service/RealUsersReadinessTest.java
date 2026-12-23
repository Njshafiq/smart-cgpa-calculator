package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Real-users readiness: parallel Vision waits, admission-before-storage
 * busy rejection, and the SHA-256 result cache.
 */
class RealUsersReadinessTest {

    @TempDir
    Path tempDir;

    private CurriculumLookupServiceImpl curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private AcademicDataResolver academicDataResolver;

    @BeforeEach
    void setUp() {
        curriculumLookupService = new CurriculumLookupServiceImpl();
        curriculumLookupService.init();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(new CalculationServiceImpl());
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
    }

    private MarksheetExtractionServiceImpl serviceWithVision(VisionExtractionProvider vision) {
        return new MarksheetExtractionServiceImpl(
                new LocalFileStorageServiceImpl(tempDir.resolve("uploads").toString()),
                curriculumLookupService,
                confidenceEvaluator,
                mock(MarksheetUploadRepository.class),
                mock(MarksheetFieldExtractionRepository.class),
                mock(UserRepository.class),
                academicDataResolver,
                vision,
                tempDir.resolve("missing_tessdata").toString());
    }

    private byte[] imageBytes(int seed) throws Exception {
        BufferedImage img = new BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(255 - seed, 255, 255));
        g.fillRect(0, 0, 1000, 600);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("file", "marksheet.png", "image/png", bytes);
    }

    private RawVisionObservationDto visionResult() {
        return new RawVisionObservationDto(
                "Anna University", "College", "CSE", "2021", 1, null, "Student",
                List.of(
                        new VisionSubjectObservationDto("MA3151", "Matrices and Calculus", new BigDecimal("4.0"), "A+", "PASS"),
                        new VisionSubjectObservationDto("PH3151", "Engineering Physics", new BigDecimal("3.0"), "A", "PASS"),
                        new VisionSubjectObservationDto("CY3151", "Engineering Chemistry", new BigDecimal("3.0"), "B+", "PASS"),
                        new VisionSubjectObservationDto("GE3151", "Problem Solving and Python Programming", new BigDecimal("3.0"), "O", "PASS")),
                "gemini-vision", true, null);
    }

    @Test
    void visionWaitsRunInParallel() throws Exception {
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maxInFlight = new AtomicInteger();
        CountDownLatch allInside = new CountDownLatch(4);
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenAnswer(inv -> {
            int now = inFlight.incrementAndGet();
            maxInFlight.accumulateAndGet(now, Math::max);
            allInside.countDown();
            allInside.await(20, TimeUnit.SECONDS);
            inFlight.decrementAndGet();
            return visionResult();
        });

        MarksheetExtractionServiceImpl service = serviceWithVision(vision);
        service.setParseDeadlineMs(60_000L);
        service.setConcurrencyLimits(4, 16, 1);

        ExecutorService callers = Executors.newFixedThreadPool(4);
        try {
            List<Future<ExtractionResultDto>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                byte[] bytes = imageBytes(i + 1);
                futures.add(callers.submit(() -> service.processEphemeralMarksheet(file(bytes), true)));
            }
            for (Future<ExtractionResultDto> f : futures) {
                ExtractionResultDto r = f.get(60, TimeUnit.SECONDS);
                assertFalse(r.timedOut(), "parallel parse must not time out: " + r.extractionWarnings());
                assertFalse(r.subjects().isEmpty());
            }
            assertTrue(maxInFlight.get() >= 3,
                    "Vision calls must overlap, max in-flight was " + maxInFlight.get());
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void admissionBusyLeavesNoStoredFile() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch inside = new CountDownLatch(1);
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenAnswer(inv -> {
            inside.countDown();
            release.await(30, TimeUnit.SECONDS);
            return visionResult();
        });

        MarksheetExtractionServiceImpl service = serviceWithVision(vision);
        service.setParseDeadlineMs(60_000L);
        service.setConcurrencyLimits(1, 0, 1);

        ExecutorService caller = Executors.newSingleThreadExecutor();
        try {
            Future<ExtractionResultDto> first =
                    caller.submit(() -> service.processEphemeralMarksheet(file(imageBytes(10)), true));
            assertTrue(inside.await(20, TimeUnit.SECONDS), "first parse must reach Vision");

            long filesBefore;
            try (var stream = Files.walk(tempDir.resolve("uploads"))) {
                filesBefore = stream.filter(Files::isRegularFile).count();
            }
            ExtractionResultDto busy = service.processEphemeralMarksheet(file(imageBytes(11)), true);
            assertTrue(busy.timedOut());
            assertTrue(busy.extractionWarnings().stream()
                    .anyMatch(w -> w.toLowerCase().contains("busy")));
            long filesAfter;
            try (var stream = Files.walk(tempDir.resolve("uploads"))) {
                filesAfter = stream.filter(Files::isRegularFile).count();
            }
            assertEquals(filesBefore, filesAfter, "busy rejection must not store a file");

            release.countDown();
            assertFalse(first.get(60, TimeUnit.SECONDS).timedOut());
        } finally {
            release.countDown();
            caller.shutdownNow();
        }
    }

    @Test
    void identicalReuploadHitsResultCache() throws Exception {
        VisionExtractionProvider vision = mock(VisionExtractionProvider.class);
        when(vision.isAvailable()).thenReturn(true);
        when(vision.extractFromImage(any(), any(), any(), anyLong())).thenReturn(visionResult());

        MarksheetExtractionServiceImpl service = serviceWithVision(vision);
        byte[] bytes = imageBytes(20);

        ExtractionResultDto first = service.processEphemeralMarksheet(file(bytes), true);
        ExtractionResultDto second = service.processEphemeralMarksheet(file(bytes), true);

        assertFalse(first.subjects().isEmpty());
        assertEquals(first.subjects().size(), second.subjects().size());
        verify(vision, times(1)).extractFromImage(any(), any(), any(), anyLong());
    }
}
