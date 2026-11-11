package com.smartcgpa.service.ocr;

import net.sourceforge.tess4j.ITesseract;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ImageNormalizationUtil {

    private static final Logger log = LoggerFactory.getLogger(ImageNormalizationUtil.class);

    private static final String[] ORIENTATION_KEYWORDS = {
            "semester", "examination", "marks", "university",
            "counsellor", "counselor", "grade", "anna",
            "subject", "course", "credits", "result",
            "register", "student", "percentage", "gpa",
            "regulation", "pass", "fail", "marks / grade",
            "marks /erade", "academic excellence"
    };

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b([A-Za-z]{2,4}\\d{3,4})\\b");

    public record OrientationResult(
            BufferedImage orientedImage,
            int rotationAngle,
            String ocrText,
            int score
    ) {}

    /**
     * Evaluates orientations (0, 90, 180, 270) and returns the oriented image with the highest
     * academic text score.
     */
    public static OrientationResult detectAndOrient(BufferedImage src, ITesseract tesseract) {
        if (src == null) {
            return new OrientationResult(null, 0, "", 0);
        }

        // Fast-path: If tesseract is unavailable (e.g. missing language files), avoid useless OCR iterations
        if (tesseract == null || (tesseract instanceof SafeTesseract st && !st.isAvailable())) {
            log.info("SafeTesseract unavailable; returning default 0 degree orientation without OCR");
            return new OrientationResult(src, 0, "", 0);
        }

        // 1. Test 0 degrees first
        BufferedImage norm0 = normalizeForOcr(src);
        String text0 = doOcrSafe(tesseract, norm0);
        int score0 = scoreOcrText(text0);

        // Fast-path: If upright orientation already has strong academic text and codes, keep 0
        if (score0 >= 250 && hasAcademicCodeAndKeyword(text0)) {
            return new OrientationResult(src, 0, text0, score0);
        }

        int bestAngle = 0;
        int bestScore = score0;
        String bestText = text0;
        BufferedImage bestImage = src;

        int[] candidateAngles = {90, 180, 270};
        for (int angle : candidateAngles) {
            BufferedImage rotated = rotate(src, angle);
            BufferedImage norm = normalizeForOcr(rotated);
            String txt = doOcrSafe(tesseract, norm);
            int score = scoreOcrText(txt);

            if (score > bestScore) {
                bestScore = score;
                bestAngle = angle;
                bestText = txt;
                bestImage = rotated;
            }
        }

        log.info("Detected best document orientation: {} deg (score={}, prevScore0={})", bestAngle, bestScore, score0);
        return new OrientationResult(bestImage, bestAngle, bestText, bestScore);
    }

    public static int scoreOcrText(String text) {
        if (text == null || text.isBlank()) return 0;
        String lower = text.toLowerCase(Locale.ROOT);
        int kwHits = 0;
        for (String kw : ORIENTATION_KEYWORDS) {
            if (lower.contains(kw)) {
                kwHits++;
            }
        }

        Matcher m = CODE_PATTERN.matcher(text);
        int codeMatches = 0;
        while (m.find()) {
            codeMatches++;
        }

        int validWords = 0;
        for (String token : text.split("\\s+")) {
            if (token.length() >= 3 && token.chars().allMatch(Character::isLetter)) {
                validWords++;
            }
        }

        return (kwHits * 50) + (codeMatches * 40) + (validWords * 2) + Math.min(text.length() / 5, 50);
    }

    private static boolean hasAcademicCodeAndKeyword(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        boolean hasKw = lower.contains("semester") || lower.contains("examination") || lower.contains("anna") || lower.contains("grade");
        boolean hasCode = CODE_PATTERN.matcher(text).find();
        return hasKw && hasCode;
    }

    private static String doOcrSafe(ITesseract tesseract, BufferedImage img) {
        if (tesseract == null || img == null) return "";
        try {
            String res = tesseract.doOCR(img);
            return res != null ? res : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Converts a BufferedImage into a PNG byte array preserving dimensions.
     */
    public static byte[] toByteArray(BufferedImage img, String format) {
        if (img == null) return new byte[0];
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(img, format != null ? format : "png", baos);
            return baos.toByteArray();
        } catch (IOException e) {
            log.warn("Failed to serialize BufferedImage to bytes: {}", e.getMessage());
            return new byte[0];
        }
    }

    /**
     * Preprocesses an image by converting to grayscale, increasing contrast,
     * and scaling if resolution is too low for OCR.
     */
    public static BufferedImage normalizeForOcr(BufferedImage src) {
        if (src == null) return null;

        int width = src.getWidth();
        int height = src.getHeight();

        // 1. Scale up if resolution is too low
        double scale = 1.0;
        if (width < 1400 || height < 1400) {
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

        // 2. High-contrast histogram stretch preserving gradient ink for handwriting
        return enhanceContrast(scaled);
    }

    /**
     * Rotates a BufferedImage by the given degrees (90, 180, 270).
     */
    public static BufferedImage rotate(BufferedImage src, int degrees) {
        if (src == null || degrees % 360 == 0) return src;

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
