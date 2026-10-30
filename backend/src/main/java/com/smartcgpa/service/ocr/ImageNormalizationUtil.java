package com.smartcgpa.service.ocr;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

public class ImageNormalizationUtil {

    private static final Logger log = LoggerFactory.getLogger(ImageNormalizationUtil.class);

    /**
     * Preprocesses an image by converting to grayscale, increasing contrast,
     * and scaling if resolution is too low for OCR.
     */
    public static BufferedImage normalizeForOcr(BufferedImage src) {
        if (src == null) return null;

        int width = src.getWidth();
        int height = src.getHeight();

        // 1. Scale up 2x if smaller than standard A4 / table resolution
        double scale = 1.0;
        if (width < 1200 || height < 1200) {
            scale = 2.0;
        }

        int targetW = (int) (width * scale);
        int targetH = (int) (height * scale);

        BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g2d = scaled.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.drawImage(src, 0, 0, targetW, targetH, null);
        g2d.dispose();

        // 2. High-contrast histogram stretch / threshold
        return enhanceContrast(scaled);
    }

    /**
     * Rotates a BufferedImage by the given degrees (90, 180, 270).
     */
    public static BufferedImage rotate(BufferedImage src, int degrees) {
        if (degrees % 360 == 0) return src;

        int w = src.getWidth();
        int h = src.getHeight();

        int newW = (degrees == 90 || degrees == 270) ? h : w;
        int newH = (degrees == 90 || degrees == 270) ? w : h;

        BufferedImage rotated = new BufferedImage(newW, newH, src.getType() == 0 ? BufferedImage.TYPE_INT_RGB : src.getType());
        Graphics2D g2d = rotated.createGraphics();

        AffineTransform at = new AffineTransform();
        at.translate((newW - w) / 2.0, (newH - h) / 2.0);
        at.rotate(Math.toRadians(degrees), w / 2.0, h / 2.0);

        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2d.drawRenderedImage(src, at);
        g2d.dispose();

        return rotated;
    }

    private static BufferedImage enhanceContrast(BufferedImage grayImg) {
        int w = grayImg.getWidth();
        int h = grayImg.getHeight();
        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);

        int min = 255;
        int max = 0;

        // Sample min and max luminosity
        for (int y = 0; y < h; y += 4) {
            for (int x = 0; x < w; x += 4) {
                int val = grayImg.getRaster().getSample(x, y, 0);
                if (val < min) min = val;
                if (val > max) max = val;
            }
        }

        if (max <= min) return grayImg;

        double factor = 255.0 / (max - min);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int val = grayImg.getRaster().getSample(x, y, 0);
                int stretched = (int) ((val - min) * factor);
                if (stretched < 0) stretched = 0;
                if (stretched > 255) stretched = 255;
                result.getRaster().setSample(x, y, 0, stretched);
            }
        }

        return result;
    }
}
