package com.smartcgpa.service.vision;

import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.service.ocr.ImageNormalizationUtil;
import net.sourceforge.tess4j.ITesseract;
import net.sourceforge.tess4j.Tesseract;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * LIVE GEMINI VISION HANDWRITTEN MARKSHEET EXTRACTION TEST.
 *
 * Distinguishes mocked unit tests from real end-to-end Gemini 2.0 Flash Vision API extraction.
 *
 * When GEMINI_API_KEY environment variable is present, this test performs live multimodal extraction
 * using the real rotated handwritten counselling record image in test-samples/.
 *
 * When not present in the CI / local environment, it safely skips live network calls.
 */
class GeminiVisionHandwrittenLiveTest {

    private static final Logger log = LoggerFactory.getLogger(GeminiVisionHandwrittenLiveTest.class);

    @Test
    @DisplayName("LIVE GEMINI TEST: Extracts actual handwritten marksheet from test-samples if GEMINI_API_KEY is configured")
    void testLiveGeminiHandwrittenMarksheetExtraction() throws Exception {
        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            log.info("[LIVE GEMINI HANDWRITTEN TEST SKIPPED] GEMINI_API_KEY not set in environment.");
            log.info("To execute live verification against Gemini API: set GEMINI_API_KEY in your environment or launch command.");
            return;
        }

        File sampleFile = new File("test-samples/WhatsApp Image 2026-10-29 at 7.54.47 PM (1).jpeg");
        if (!sampleFile.exists()) {
            sampleFile = new File("../test-samples/WhatsApp Image 2026-10-29 at 7.54.47 PM (1).jpeg");
        }
        assertTrue(sampleFile.exists(), "Sample handwritten image must exist in test-samples");

        log.info("[LIVE GEMINI HANDWRITTEN TEST EXECUTING] Normalizing and orienting handwritten marksheet: {}", sampleFile.getName());

        BufferedImage orig = ImageIO.read(sampleFile);
        assertNotNull(orig);

        // Detect and correct orientation
        ITesseract tesseract = new Tesseract();
        ImageNormalizationUtil.OrientationResult orientResult = ImageNormalizationUtil.detectAndOrient(orig, tesseract);
        byte[] orientedBytes = ImageNormalizationUtil.toByteArray(orientResult.orientedImage(), "png");

        log.info("Document oriented to {} degrees (score={}), sending {} bytes to Gemini 2.0 Flash...",
                orientResult.rotationAngle(), orientResult.score(), orientedBytes.length);

        VisionCircuitBreaker breaker = new VisionCircuitBreaker(3, Duration.ofSeconds(5), Duration.ofSeconds(30));
        GeminiVisionProvider provider = new GeminiVisionProvider(breaker, apiKey, "gemini-2.0-flash", 30, null);
        provider.init();

        RawVisionObservationDto observation = provider.extractFromImage(
                orientedBytes,
                "image/png",
                "Anna University semester examination marksheet or student counselling record"
        );

        assertNotNull(observation);
        assertTrue(observation.success(), "Gemini Vision API call must succeed: " + observation.errorMessage());
        assertNotNull(observation.subjects());
        assertFalse(observation.subjects().isEmpty(), "Gemini must extract subject rows from the handwritten marksheet");

        log.info("[LIVE GEMINI SUCCESS] Extracted {} subjects from handwritten sheet:", observation.subjects().size());
        observation.subjects().forEach(s ->
                log.info("  -> Code: '{}', Name: '{}', Grade: '{}', Status: '{}'",
                        s.rawSubjectCode(), s.rawSubjectName(), s.rawGrade(), s.status())
        );
    }
}

