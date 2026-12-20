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

    /** Longest side cap for full OCR: a 4096x4096 upload is OCR'd at 1600px, not full size. */
    public static final int MAX_OCR_LONGEST_SIDE = 1600;
    /** Small images are upscaled at most 2x and never past this longest side. */
    public static final int UPSCALE_TARGET_LONGEST_SIDE = 1400;
    /** Rotation trials run on a downscaled image; only the winner is re-OCR'd full-size. */
    public static final int TRIAL_LONGEST_SIDE = 1000;
    /** Overall orientation budget cap: 0deg + rotation trials + winner re-OCR. */
    public static final long ORIENTATION_BUDGET_MS = 20_000L;
    /** Time kept back from the caller's parse deadline for parse/resolver/return. */
    public static final long ORIENTATION_DEADLINE_RESERVE_MS = 5_000L;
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
        return detectAndOrient(src, tesseract,
                System.currentTimeMillis() + ORIENTATION_BUDGET_MS + ORIENTATION_DEADLINE_RESERVE_MS);
    }

    /**
     * Deadline-aware orientation: the budget is
     * {@code min(20s, remaining parse time - reserve)} and every OCR pass
     * timeout is clamped to the budget remaining <em>after</em> that pass's
     * normalize/rotate work, so orientation can never eat the whole parse
     * deadline (round-1 it had its own unclamped 25s on top of everything).
     *
     * @param parseDeadlineEpochMs caller's hard parse deadline (epoch millis)
     */
    public static OrientationResult detectAndOrient(BufferedImage src, ITesseract tesseract,
                                                    long parseDeadlineEpochMs) {
        if (src == null) {
            return new OrientationResult(null, 0, "", 0);
        }

        // Fast-path: If tesseract is unavailable (e.g. missing language files), avoid useless OCR iterations
        if (tesseract == null || (tesseract instanceof SafeTesseract st && !st.isAvailable())) {
            log.info("SafeTesseract unavailable; returning default 0 degree orientation without OCR");
            return new OrientationResult(src, 0, "", 0);
        }

        long startNanos = System.nanoTime();
        long budgetMs = Math.min(ORIENTATION_BUDGET_MS,
                Math.max(0L, parseDeadlineEpochMs - System.currentTimeMillis()
                        - ORIENTATION_DEADLINE_RESERVE_MS));
        if (budgetMs <= 500L) {
            log.warn("[PARSE] stage=orientation-skipped reason=deadline budgetMs={}", budgetMs);
            return new OrientationResult(src, 0, "", 0);
        }
        SafeTesseract safe = (tesseract instanceof SafeTesseract st) ? st : null;
        long originalTimeoutMs = safe != null ? safe.getOcrTimeoutMs() : 0L;
        try {
            // 1. Test 0 degrees first, at full (capped) OCR resolution, since
            // this text is what the caller parses when upright is accepted.
            // Normalize first, then clamp the pass timeout to what is left.
            BufferedImage norm0 = normalizeForOcr(src);
            if (safe != null) {
                safe.setOcrTimeoutMs(Math.min(
                        Math.min(originalTimeoutMs, INITIAL_OCR_TIMEOUT_MS),
                        Math.max(250L, budgetMs - elapsedMs(startNanos))));
            }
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
                long remainingMs = budgetMs - elapsedMs(startNanos);
                if (remainingMs <= 500) {
                    log.warn("[PARSE] stage=orientation-budget-exhausted budgetMs={} bestAngle={} bestScore={}",
                            budgetMs, bestAngle, bestScore);
                    break;
                }
                BufferedImage rotated = rotate(src, angle);
                // Trial OCR on a downscaled image: enough to score
                // orientation, far cheaper than full-resolution OCR.
                BufferedImage trial = normalizeForOcr(rotated, TRIAL_LONGEST_SIDE);
                if (safe != null) {
                    // Clamp after rotate+normalize, not before.
                    safe.setOcrTimeoutMs(Math.min(TRIAL_OCR_TIMEOUT_MS,
                            Math.max(250L, budgetMs - elapsedMs(startNanos))));
                }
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
                long remainingMs = budgetMs - elapsedMs(startNanos);
                if (remainingMs > 1_000) {
                    BufferedImage fullImage = normalizeForOcr(bestImage);
                    if (safe != null) {
                        safe.setOcrTimeoutMs(Math.min(originalTimeoutMs,
                                Math.max(250L, budgetMs - elapsedMs(startNanos))));
                    }
                    String fullText = doOcrSafe(tesseract, fullImage);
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
     * Downscales so the longest side is at most {@code maxLongestSide}
     * (never upscales). Returns {@code src} itself when already within the
     * cap. Round 3: the extraction working image is capped early (1800px)
     * so orientation rotation copies, OCR normalization and the Vision
     * encode never hold several full-size (up to 4096px) rasters at once on
     * the 512MB instance. OCR caps at 1600px and Vision at 1600px, so the
     * cap loses nothing either stage would have used.
     */
    public static BufferedImage downscaleToCap(BufferedImage src, int maxLongestSide) {
        if (src == null || maxLongestSide <= 0) return src;
        int longest = Math.max(src.getWidth(), src.getHeight());
        if (longest <= maxLongestSide) return src;
        double scale = (double) maxLongestSide / longest;
        int targetW = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int targetH = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = scaled.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2d.drawImage(src, 0, 0, targetW, targetH, Color.WHITE, null);
        g2d.dispose();
        return scaled;
    }

    /**
     * Encodes as JPEG (given quality, 0..1) after capping the longest side.
     * JPEG bytes for a photo are a fraction of PNG bytes, which matters for
     * the Vision base64 payload and heap on the 512MB instance; the caller
     * must label the result {@code image/jpeg}.
     */
    public static byte[] toJpegByteArray(BufferedImage img, int maxLongestSide, float quality) {
        if (img == null) return new byte[0];
        BufferedImage capped = downscaleToCap(img, maxLongestSide);
        BufferedImage rgb = capped;
        if (capped.getType() != BufferedImage.TYPE_INT_RGB) {
            rgb = new BufferedImage(capped.getWidth(), capped.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g2d = rgb.createGraphics();
            g2d.drawImage(capped, 0, 0, Color.WHITE, null);
            g2d.dispose();
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            java.util.Iterator<javax.imageio.ImageWriter> writers =
                    ImageIO.getImageWritersByFormatName("jpeg");
            if (!writers.hasNext()) {
                ImageIO.write(rgb, "jpeg", baos);
                return baos.toByteArray();
            }
            javax.imageio.ImageWriter writer = writers.next();
            try (javax.imageio.stream.ImageOutputStream out =
                         ImageIO.createImageOutputStream(baos)) {
                writer.setOutput(out);
                javax.imageio.ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(Math.max(0.1f, Math.min(1.0f, quality)));
                writer.write(null, new javax.imageio.IIOImage(rgb, null, null), param);
            } finally {
                writer.dispose();
                if (rgb != capped && rgb != img) rgb.flush();
                if (capped != img) capped.flush();
            }
            return baos.toByteArray();
        } catch (IOException e) {
            log.warn("Failed to serialize BufferedImage to JPEG bytes: {}", e.getMessage());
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
     * side is below {@link #UPSCALE_TARGET_LONGEST_SIDE}, at most 2x and
     * never past it. On a 0.15-CPU instance OCR cost grows with pixel
     * count, so caps were lowered in round 2 (2200/1800/1200 -&gt;
     * 1600/1400/1000): a 1000px upload is now OCR'd at 1400px, not 1800px.</p>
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
        } else if (longest < UPSCALE_TARGET_LONGEST_SIDE) {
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
        // 256-entry LUT over the raw byte raster. The previous per-pixel
        // getSample/setSample loop was a measurable slice of parse time on
        // a 0.15-CPU instance (millions of bounds-checked raster calls).
        if (grayImg.getType() != BufferedImage.TYPE_BYTE_GRAY
                || !(grayImg.getRaster().getDataBuffer()
                        instanceof java.awt.image.DataBufferByte buffer)) {
            return grayImg;
        }
        byte[] data = buffer.getData();
        int min = 255;
        int max = 0;
        for (int i = 0; i < data.length; i += 16) {
            int val = data[i] & 0xFF;
            if (val < min) min = val;
            if (val > max) max = val;
        }
        if (max <= min) return grayImg;

        double factor = 255.0 / (max - min);
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            int stretched = (int) ((v - min) * factor);
            lut[v] = stretched < 0 ? 0 : Math.min(stretched, 255);
        }
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) lut[data[i] & 0xFF];
        }
        return grayImg;
    }
}
