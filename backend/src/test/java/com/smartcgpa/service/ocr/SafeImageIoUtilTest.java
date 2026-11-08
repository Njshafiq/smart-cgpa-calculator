package com.smartcgpa.service.ocr;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

class SafeImageIoUtilTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Should validate and decode normal-sized image within limits")
    void shouldAcceptNormalImageWithinLimits() throws IOException {
        BufferedImage img = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "PNG", baos);
        byte[] normalImageBytes = baos.toByteArray();

        SafeImageIoUtil.ImageDimensions dims = SafeImageIoUtil.validateAndGetDimensions(
                normalImageBytes, 4096, 4096, 16_000_000L
        );

        assertEquals(800, dims.width());
        assertEquals(600, dims.height());
        assertEquals(480_000L, dims.totalPixels());

        // Should successfully read safely
        BufferedImage readImg = SafeImageIoUtil.readSafely(normalImageBytes, 4096, 4096, 16_000_000L);
        assertNotNull(readImg);
        assertEquals(800, readImg.getWidth());
        assertEquals(600, readImg.getHeight());
    }

    @Test
    @DisplayName("Should reject image exceeding maximum width before full raster allocation")
    void shouldRejectImageExceedingMaxWidth() throws IOException {
        // Construct a synthetic PNG with header dimensions 5000 x 100
        byte[] oversizedWidthPng = createSyntheticPngHeader(5000, 100);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                SafeImageIoUtil.validateAndGetDimensions(oversizedWidthPng, 4096, 4096, 16_000_000L));

        assertTrue(ex.getMessage().contains("Image dimensions exceed security limits"));
        assertTrue(ex.getMessage().contains("5000x100"));
        assertTrue(ex.getMessage().contains("Decompression-bomb protection triggered"));
    }

    @Test
    @DisplayName("Should reject image exceeding maximum height before full raster allocation")
    void shouldRejectImageExceedingMaxHeight() throws IOException {
        // Construct a synthetic PNG with header dimensions 100 x 6000
        byte[] oversizedHeightPng = createSyntheticPngHeader(100, 6000);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                SafeImageIoUtil.validateAndGetDimensions(oversizedHeightPng, 4096, 4096, 16_000_000L));

        assertTrue(ex.getMessage().contains("Image dimensions exceed security limits"));
        assertTrue(ex.getMessage().contains("100x6000"));
        assertTrue(ex.getMessage().contains("Decompression-bomb protection triggered"));
    }

    @Test
    @DisplayName("Should reject decompression bomb image exceeding total pixel count (e.g. 50,000 x 50,000 pixels)")
    void shouldRejectDecompressionBombTotalPixels() throws IOException {
        // Decompression bomb: 50,000 x 50,000 = 2.5 billion pixels (~10GB heap uncompressed)
        byte[] pixelBombPng = createSyntheticPngHeader(50_000, 50_000);

        File bombFile = tempDir.resolve("pixel_bomb.png").toFile();
        try (FileOutputStream fos = new FileOutputStream(bombFile)) {
            fos.write(pixelBombPng);
        }

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                SafeImageIoUtil.readSafely(bombFile, 4096, 4096, 16_000_000L));

        assertTrue(ex.getMessage().contains("Decompression-bomb protection triggered"));
        assertTrue(ex.getMessage().contains("50000x50000"));
    }

    @Test
    @DisplayName("Should reject invalid or unrecognized image stream")
    void shouldRejectUnrecognizedImage() {
        byte[] junkBytes = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};
        assertThrows(IllegalArgumentException.class, () ->
                SafeImageIoUtil.validateAndGetDimensions(junkBytes, 4096, 4096, 16_000_000L));
    }

    /**
     * Helper to construct a minimal valid PNG with arbitrary width/height in the IHDR chunk.
     * Takes only ~45 bytes of memory to represent any theoretical image dimension.
     */
    private byte[] createSyntheticPngHeader(int width, int height) {
        ByteBuffer buf = ByteBuffer.allocate(45);
        // PNG magic signature (8 bytes)
        buf.put(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});

        // IHDR chunk length = 13
        buf.putInt(13);

        // IHDR chunk type = "IHDR"
        byte[] ihdrType = new byte[]{(byte) 'I', (byte) 'H', (byte) 'D', (byte) 'R'};
        buf.put(ihdrType);

        // IHDR data: width (4 bytes), height (4 bytes), bitDepth=8, colorType=2 (RGB), compression=0, filter=0, interlace=0
        byte[] ihdrData = new byte[13];
        ByteBuffer.wrap(ihdrData)
                .putInt(width)
                .putInt(height)
                .put((byte) 8)  // 8-bit
                .put((byte) 2)  // RGB
                .put((byte) 0)  // default compression
                .put((byte) 0)  // default filter
                .put((byte) 0); // no interlace

        buf.put(ihdrData);

        // CRC32 for IHDR type + data
        CRC32 crc = new CRC32();
        crc.update(ihdrType);
        crc.update(ihdrData);
        buf.putInt((int) crc.getValue());

        return buf.array();
    }
}

