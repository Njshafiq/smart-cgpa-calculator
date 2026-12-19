package com.smartcgpa.service.ocr;

import net.sourceforge.tess4j.ITesseract;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Parse-hang regressions: bounded OCR image scaling and bounded
 * orientation search (single pass when upright text is decent, downscaled
 * rotation trials, no trials after a timeout).
 */
class ImageNormalizationUtilTest {

    private static BufferedImage image(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }

    @Test
    void normalizeCapsLongestSideAt2200() {
        BufferedImage out = ImageNormalizationUtil.normalizeForOcr(image(4096, 4096));
        assertEquals(2200, out.getWidth());
        assertEquals(2200, out.getHeight());

        // Previously: either dimension < 1400 triggered a 2x upscale with no
        // cap, so 4096x1000 became 8192x2000.
        BufferedImage wide = ImageNormalizationUtil.normalizeForOcr(image(4096, 1000));
        assertEquals(2200, wide.getWidth());
        assertTrue(wide.getHeight() < 1000);
    }

    @Test
    void normalizeUpscaleIsBounded() {
        // Small image: at most 2x.
        BufferedImage small = ImageNormalizationUtil.normalizeForOcr(image(300, 200));
        assertEquals(600, small.getWidth());
        assertEquals(400, small.getHeight());

        // Longest side < 1400: upscale toward ~1800, never past it.
        BufferedImage mid = ImageNormalizationUtil.normalizeForOcr(image(1300, 1000));
        assertEquals(1800, mid.getWidth());
        assertTrue(mid.getHeight() <= 1800);

        // Already in the good range: unchanged.
        BufferedImage good = ImageNormalizationUtil.normalizeForOcr(image(2000, 1000));
        assertEquals(2000, good.getWidth());
        assertEquals(1000, good.getHeight());
    }

    @Test
    void decentUprightTextIsAcceptedInSingleOcrPass() throws Exception {
        ITesseract tesseract = mock(ITesseract.class);
        // Score >= 120 with a subject code + academic keyword, but < 250:
        // the lowered single-pass threshold must accept this at 0 degrees.
        String text = "Semester CS3351 grade";
        int score = ImageNormalizationUtil.scoreOcrText(text);
        assertTrue(score >= 120 && score < 250, "fixture score was " + score);
        when(tesseract.doOCR(any(BufferedImage.class))).thenReturn(text);

        ImageNormalizationUtil.OrientationResult result =
                ImageNormalizationUtil.detectAndOrient(image(1600, 1200), tesseract);

        assertEquals(0, result.rotationAngle());
        assertEquals(text, result.ocrText());
        verify(tesseract, times(1)).doOCR(any(BufferedImage.class));
    }

    @Test
    void weakImageRotationTrialsUseDownscaledImages() throws Exception {
        ITesseract tesseract = mock(ITesseract.class);
        when(tesseract.doOCR(any(BufferedImage.class))).thenReturn("x");

        ImageNormalizationUtil.OrientationResult result =
                ImageNormalizationUtil.detectAndOrient(image(2400, 1600), tesseract);

        assertEquals(0, result.rotationAngle());
        ArgumentCaptor<BufferedImage> captor = ArgumentCaptor.forClass(BufferedImage.class);
        verify(tesseract, times(4)).doOCR(captor.capture());
        List<BufferedImage> calls = captor.getAllValues();
        // First pass: full capped resolution. Trials: downscaled.
        assertEquals(2200, Math.max(calls.get(0).getWidth(), calls.get(0).getHeight()));
        for (int i = 1; i < calls.size(); i++) {
            assertTrue(Math.max(calls.get(i).getWidth(), calls.get(i).getHeight())
                            <= ImageNormalizationUtil.TRIAL_LONGEST_SIDE,
                    "trial " + i + " must be downscaled");
        }
    }

    @Test
    void readableRotationStopsTrialsEarly() throws Exception {
        ITesseract tesseract = mock(ITesseract.class);
        AtomicInteger calls = new AtomicInteger();
        when(tesseract.doOCR(any(BufferedImage.class))).thenAnswer(invocation ->
                calls.incrementAndGet() == 1
                        ? "x"
                        : "Anna University Semester Examination CS3351 Digital Principles grade credits");

        ImageNormalizationUtil.OrientationResult result =
                ImageNormalizationUtil.detectAndOrient(image(1600, 1200), tesseract);

        assertEquals(90, result.rotationAngle());
        // 0deg + 90deg trial + one full-resolution re-OCR of the winner;
        // 180/270 trials are skipped.
        assertEquals(3, calls.get());
    }

    @Test
    void safeTesseractTimeoutIsConfigurableAndFlagStartsClear() throws Exception {
        SafeTesseract safe = new SafeTesseract("/nonexistent-tessdata-dir-xyz");
        assertTrue(safe.getOcrTimeoutMs() <= 15_000L, "default per-call timeout must be <= 15s");
        safe.setOcrTimeoutMs(6_000L);
        assertEquals(6_000L, safe.getOcrTimeoutMs());
        safe.setOcrTimeoutMs(1L);
        assertTrue(safe.getOcrTimeoutMs() >= 250L, "timeout is clamped to a sane minimum");

        // Unavailable OCR returns empty quickly and does not report a timeout.
        assertEquals("", safe.doOCR(image(100, 100)));
        assertFalse(safe.isLastCallTimedOut());
    }
}
