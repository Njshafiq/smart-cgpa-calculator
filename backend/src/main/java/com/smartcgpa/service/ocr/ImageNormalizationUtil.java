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

    /** Longest side cap for full OCR: a 4096x4096 upload is OCR'd at 2200px, not full size. */
    public static final int MAX_OCR_LONGEST_SIDE = 2200;
    /** Small images are upscaled at most 2x and never past this longest side. */
    public static final int UPSCALE_TARGET_LONGEST_SIDE = 1800;
    /** Rotation trials run on a downscaled image; only the winner is re-OCR'd full-size. */
    public static final int TRIAL_LONGEST_SIDE = 1200;
    /** Overall orientation budget: 0deg + rotation trials + winner re-OCR. */
    public static final long ORIENTATION_BUDGET_MS = 25_000L;
    /** Per-trial OCR timeout for rotation candidates. */
    public static final long TRIAL_OCR_TIMEOUT_MS = 6_000L;
    /** Per-call timeout cap for the initial 0-degree OCR. */
    public static final long INITIAL_OCR_TIMEOUT_MS = 12_000L;

    public record OrientationResult(
            BufferedImage orientedImage,
            int rotationAngle,
            String ocrText,
            int score
    ) {}

    /**
     * Evaluates orientations (0, 90, 180, 270) and returns the oriented image with the highest
     * academic text score.
     *
     * <p>Bounded so a weak/blank image cannot hang a parse request: a decent
     * 0-degree result is accepted in a single OCR pass; rotation trials run
     * on a downscaled image with a short per-trial timeout; the whole search
     * has an overall budget; and no further trials run after an OCR timeout
     * (a timed-out engine will almost certainly time out again).</p>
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

        long startNanos = System.nanoTime();
        SafeTesseract safe = (tesseract instanceof SafeTesseract st) ? st : null;
        long originalTimeoutMs = safe != null ? safe.getOcrTimeoutMs() : 0L;
        try {
            // 1. Test 0 degrees first, at full (capped) OCR resolution, since
            // this text is what the caller parses when upright is accepted.
            if (safe != null) {
                safe.setOcrTimeoutMs(Math.min(originalTimeoutMs, INITIAL_OCR_TIMEOUT_MS));
            }
            BufferedImage norm0 = normalizeForOcr(src);
            String text0 = doOcrSafe(tesseract, norm0);
            int score0 = scoreOcrText(text0);

            // Fast-path: decent upright text is accepted in one pass. The
            // lower bar requires both a subject code and an academic keyword,
            // so random weak OCR still falls through to rotation trials.
            if (score0 >= 250 || (score0 >= 120 && hasAcademicCodeAndKeyword(text0))) {
                return new OrientationResult(src, 0, text0, score0);
            }
            if (safe != null && safe.isLastCallTimedOut()) {
                log.warn("Orientation OCR timed out at 0 deg; skipping rotation trials");
                return new OrientationResult(src, 0, text0, score0);
            }

            int bestAngle = 0;
            int bestScore = score0;
            String bestText = text0;
            BufferedImage bestImage = src;
            boolean bestFromTrial = false;

            int[] candidateAngles = {90, 180, 270};
            for (int angle : candidateAngles) {
                long remainingMs = ORIENTATION_BUDGET_MS - elapsedMs(startNanos);
                if (remainingMs <= 500) {
                    log.warn("Orientation budget ({}ms) exhausted; returning best so far ({} deg, score={})",
                            ORIENTATION_BUDGET_MS, bestAngle, bestScore);
                    break;
                }
                if (safe != null) {
                    safe.setOcrTimeoutMs(Math.min(TRIAL_OCR_TIMEOUT_MS, remainingMs));
                }
                BufferedImage rotated = rotate(src, angle);
                // Trial OCR on a downscaled image: enough to score
                // orientation, far cheaper than full-resolution OCR.
                BufferedImage trial = normalizeForOcr(rotated, TRIAL_LONGEST_SIDE);
                String txt = doOcrSafe(tesseract, trial);
                int score = scoreOcrText(txt);

                if (score > bestScore) {
                    bestScore = score;
                    bestAngle = angle;
                    bestText = txt;
                    bestImage = rotated;
                    bestFromTrial = true;
                }

                if (safe != null && safe.isLastCallTimedOut()) {
                    log.warn("Orientation trial OCR timed out at {} deg; aborting further trials", angle);
                    break;
                }
                // A clearly readable rotation needs no further trials.
                if (score >= 250 || (score >= 120 && hasAcademicCodeAndKeyword(txt))) {
                    break;
                }
            }

            // If a rotation won on trial text, re-OCR it once at full capped
            // resolution (within the remaining budget) so the caller parses
            // full-quality text, not the downscaled trial text.
            if (bestFromTrial && bestAngle != 0 && !(safe != null && safe.isLastCallTimedOut())) {
                long remainingMs = ORIENTATION_BUDGET_MS - elapsedMs(startNanos);
                if (remainingMs > 1_000) {
                    if (safe != null) {
                        safe.setOcrTimeoutMs(Math.min(originalTimeoutMs, remainingMs));
                    }
                    String fullText = doOcrSafe(tesseract, normalizeForOcr(bestImage));
                    int fullScore = scoreOcrText(fullText);
                    if (fullScore >= bestScore) {
                        bestText = fullText;
                        bestScore = fullScore;
                    }
                }
            }

            log.info("Detected best document orientation: {} deg (score={}, prevScore0={}, elapsedMs={})",
                    bestAngle, bestScore, score0, elapsedMs(startNanos));
            return new OrientationResult(bestImage, bestAngle, bestText, bestScore);
        } finally {
            if (safe != null) {
                safe.setOcrTimeoutMs(originalTimeoutMs);
            }
        }
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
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
     * and scaling to a bounded size for OCR.
     *
     * <p>Scaling is bounded in both directions: the longest side is capped
     * at {@link #MAX_OCR_LONGEST_SIDE} (a 4096x4096 upload is downscaled,
     * not OCR'd full-size), and upscaling only happens when the longest
     * side is below 1400px, at most 2x and never past
     * {@link #UPSCALE_TARGET_LONGEST_SIDE}. Previously either dimension
     * below 1400 triggered a 2x upscale with no cap, so e.g. 4096x1000
     * became 8192x2000.</p>
     */
    public static BufferedImage normalizeForOcr(BufferedImage src) {
        return normalizeForOcr(src, MAX_OCR_LONGEST_SIDE);
    }

    /** As {@link #normalizeForOcr(BufferedImage)} with a custom longest-side cap (orientation trials). */
    static BufferedImage normalizeForOcr(BufferedImage src, int maxLongestSide) {
        if (src == null) return null;

        int width = src.getWidth();
        int height = src.getHeight();
        int longest = Math.max(width, height);
        int cap = Math.max(1, maxLongestSide);

        double scale;
        if (longest > cap) {
            scale = (double) cap / longest;
        } else if (longest < 1400) {
            int upscaleTarget = Math.min(UPSCALE_TARGET_LONGEST_SIDE, cap);
            scale = Math.min(2.0, (double) upscaleTarget / longest);
            if (scale < 1.0) scale = 1.0;
        } else {
            scale = 1.0;
        }

        int targetW = Math.max(1, (int) Math.round(width * scale));
        int targetH = Math.max(1, (int) Math.round(height * scale));

        BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g2d = scaled.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.drawImage(src, 0, 0, targetW, targetH, null);
        g2d.dispose();

        // High-contrast histogram stretch preserving gradient ink for handwriting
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
