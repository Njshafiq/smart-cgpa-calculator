package com.smartcgpa.service.vision;

import com.smartcgpa.dto.RawVisionObservationDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Round-3 Gemini provider regressions: optimized JPEG bytes were sent
 * labelled with the original mimeType (image/png), small-but-heavy images
 * could be upscaled, HTTP 404 (wrong model) was indistinguishable from
 * other errors, and circuit-open/not-configured had no distinct detail.
 */
class GeminiVisionRound3Test {

    private VisionCircuitBreaker circuitBreaker;

    @BeforeEach
    void setUp() {
        circuitBreaker = new VisionCircuitBreaker(3, Duration.ofSeconds(15), Duration.ofSeconds(30));
    }

    private GeminiVisionProvider provider(String apiKey, int status, String body) {
        return new GeminiVisionProvider(circuitBreaker, apiKey, "gemini-3.5-flash-lite", 30,
                (url, reqBody, timeout, key) -> new GeminiVisionProvider.HttpResponseWrapper(status, body));
    }

    private static byte[] pngBytes(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLACK);
        g.drawString("HS3152 Professional English A+", 20, 40);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    void optimizedImageIsJpegCappedAt1600WithMatchingMime() throws Exception {
        GeminiVisionProvider provider = provider("test-key", 200, "{}");
        byte[] bigPng = pngBytes(3200, 2400);

        GeminiVisionProvider.OptimizedVisionImage optimized =
                provider.optimizeImageForVision(bigPng, "image/png");

        assertEquals("image/jpeg", optimized.mimeType(),
                "JPEG bytes must be labelled image/jpeg, not the original image/png");
        assertEquals((byte) 0xFF, optimized.bytes()[0]);
        assertEquals((byte) 0xD8, optimized.bytes()[1]);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(optimized.bytes()));
        assertNotNull(decoded);
        assertTrue(Math.max(decoded.getWidth(), decoded.getHeight()) <= 1600,
                "vision image longest side capped at 1600, was "
                        + decoded.getWidth() + "x" + decoded.getHeight());
    }

    @Test
    void smallImageIsNotUpscaled() throws Exception {
        GeminiVisionProvider provider = provider("test-key", 200, "{}");
        byte[] smallPng = pngBytes(800, 600);

        GeminiVisionProvider.OptimizedVisionImage optimized =
                provider.optimizeImageForVision(smallPng, "image/png");

        assertEquals("image/jpeg", optimized.mimeType());
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(optimized.bytes()));
        assertEquals(800, decoded.getWidth(), "must never upscale for Vision");
        assertEquals(600, decoded.getHeight());
    }

    @Test
    void requestBodyCarriesJpegMimeType() throws Exception {
        String[] seenBody = new String[1];
        GeminiVisionProvider provider = new GeminiVisionProvider(
                circuitBreaker, "test-key", "gemini-3.5-flash-lite", 30,
                (url, reqBody, timeout, key) -> {
                    seenBody[0] = reqBody;
                    return new GeminiVisionProvider.HttpResponseWrapper(500, "err");
                });

        provider.extractFromImage(pngBytes(2000, 1500), "image/png", null);

        assertNotNull(seenBody[0]);
        assertTrue(seenBody[0].contains("\"mimeType\":\"image/jpeg\""),
                "request must label optimized bytes as jpeg");
        assertFalse(seenBody[0].contains("\"mimeType\":\"image/png\""));
    }

    @Test
    void http404IsDistinctModelError() {
        RawVisionObservationDto result = provider("test-key", 404, "not found")
                .extractFromImage(new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("404"), result.errorMessage());
        assertTrue(result.errorMessage().toLowerCase().contains("model"), result.errorMessage());
    }

    @Test
    void availabilityDetailDistinguishesNotConfiguredAndCircuitOpen() {
        assertEquals("not-configured", provider("", 200, "{}").availabilityDetail());
        assertEquals("available", provider("test-key", 200, "{}").availabilityDetail());

        circuitBreaker.recordQuotaExhaustion();
        assertEquals(VisionCircuitBreaker.State.OPEN, circuitBreaker.getState());
        assertEquals("circuit-open", provider("test-key", 200, "{}").availabilityDetail(),
                "quota cooldown must be distinguishable from not-configured");
    }

    @Test
    void sniffMimeTypeNeverMislabels() {
        assertEquals("image/jpeg", GeminiVisionProvider.sniffMimeType(
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}, "image/png"));
        assertEquals("image/png", GeminiVisionProvider.sniffMimeType(
                new byte[]{(byte) 0x89, 'P', 'N', 'G'}, "image/jpeg"));
    }
}
