package com.smartcgpa.service.ocr;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;

/**
 * Utility class to protect against image decompression bombs (pixel bombs).
 * Validates header dimensions using ImageReader metadata without allocating
 * full raster memory buffers in JVM heap.
 */
public final class SafeImageIoUtil {

    public static final int DEFAULT_MAX_WIDTH = 4096;
    public static final int DEFAULT_MAX_HEIGHT = 4096;
    public static final long DEFAULT_MAX_PIXELS = 16_000_000L; // 16 Megapixels

    public record ImageDimensions(int width, int height, long totalPixels) {}

    private SafeImageIoUtil() {}

    /**
     * Inspects image dimensions from file metadata without full decompression.
     * Throws IllegalArgumentException if dimensions exceed limits.
     */
    public static ImageDimensions validateAndGetDimensions(File file, int maxWidth, int maxHeight, long maxPixels) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            return validateDimensionsFromStream(in, maxWidth, maxHeight, maxPixels, file.getName());
        }
    }

    /**
     * Inspects image dimensions from byte array metadata without full decompression.
     * Throws IllegalArgumentException if dimensions exceed limits.
     */
    public static ImageDimensions validateAndGetDimensions(byte[] imageBytes, int maxWidth, int maxHeight, long maxPixels) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(imageBytes))) {
            return validateDimensionsFromStream(in, maxWidth, maxHeight, maxPixels, "byte array");
        }
    }

    private static ImageDimensions validateDimensionsFromStream(ImageInputStream in, int maxWidth, int maxHeight, long maxPixels, String sourceName) throws IOException {
        if (in == null) {
            throw new IllegalArgumentException("Cannot open image input stream for " + sourceName);
        }

        Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
        if (!readers.hasNext()) {
            throw new IllegalArgumentException("Unsupported or unrecognized image format for " + sourceName);
        }

        ImageReader reader = readers.next();
        try {
            reader.setInput(in, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            long totalPixels = (long) width * (long) height;

            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Invalid image dimensions: " + width + "x" + height);
            }

            if (width > maxWidth || height > maxHeight || totalPixels > maxPixels) {
                throw new IllegalArgumentException(String.format(
                        "Image dimensions exceed security limits (%dx%d, %d pixels). Maximum permitted: %dx%d (max %d pixels). Decompression-bomb protection triggered.",
                        width, height, totalPixels, maxWidth, maxHeight, maxPixels
                ));
            }

            return new ImageDimensions(width, height, totalPixels);
        } finally {
            reader.dispose();
        }
    }

    /**
     * Safely reads an image file into memory only after verifying its dimensions against decompression bomb limits.
     */
    public static BufferedImage readSafely(File file, int maxWidth, int maxHeight, long maxPixels) throws IOException {
        validateAndGetDimensions(file, maxWidth, maxHeight, maxPixels);
        return ImageIO.read(file);
    }

    /**
     * Safely reads an image from byte array into memory only after verifying its dimensions against decompression bomb limits.
     */
    public static BufferedImage readSafely(byte[] imageBytes, int maxWidth, int maxHeight, long maxPixels) throws IOException {
        validateAndGetDimensions(imageBytes, maxWidth, maxHeight, maxPixels);
        return ImageIO.read(new ByteArrayInputStream(imageBytes));
    }

    /**
     * Like {@link #readSafely(File, int, int, long)} but subsamples during
     * decode when the image is more than twice {@code capLongestSide}, so a
     * 4096px phone photo never materializes as a full-size raster (round 3:
     * full-size copies + PNG bytes + base64 OOM-restarted the 512MB
     * instance). The result may still exceed the cap by up to ~2x; callers
     * downscale to the exact cap, which is cheap at that size. Images at or
     * below 2x cap decode at full resolution to avoid quality loss from
     * integer subsampling factors (3000px -&gt; 1500px would lose detail
     * Vision/OCR could have used at 1600px).
     */
    public static BufferedImage readSafelyCapped(File file, int maxWidth, int maxHeight,
                                                 long maxPixels, int capLongestSide) throws IOException {
        ImageDimensions dims = validateAndGetDimensions(file, maxWidth, maxHeight, maxPixels);
        int factor = subsampleFactor(dims, capLongestSide);
        if (factor <= 1) {
            return ImageIO.read(file);
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            return readSubsampled(in, factor);
        }
    }

    /** Byte-array variant of {@link #readSafelyCapped(File, int, int, long, int)}. */
    public static BufferedImage readSafelyCapped(byte[] imageBytes, int maxWidth, int maxHeight,
                                                 long maxPixels, int capLongestSide) throws IOException {
        ImageDimensions dims = validateAndGetDimensions(imageBytes, maxWidth, maxHeight, maxPixels);
        int factor = subsampleFactor(dims, capLongestSide);
        if (factor <= 1) {
            return ImageIO.read(new ByteArrayInputStream(imageBytes));
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(imageBytes))) {
            return readSubsampled(in, factor);
        }
    }

    static int subsampleFactor(ImageDimensions dims, int capLongestSide) {
        int longest = Math.max(dims.width(), dims.height());
        if (capLongestSide <= 0 || longest <= capLongestSide * 2) {
            return 1;
        }
        return Math.max(1, longest / capLongestSide);
    }

    private static BufferedImage readSubsampled(ImageInputStream in, int factor) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
        if (!readers.hasNext()) {
            return null;
        }
        ImageReader reader = readers.next();
        try {
            reader.setInput(in, true, true);
            ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(factor, factor, 0, 0);
            return reader.read(0, param);
        } finally {
            reader.dispose();
        }
    }
}
