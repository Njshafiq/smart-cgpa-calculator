package com.smartcgpa.service.ocr;

import javax.imageio.ImageIO;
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
}

