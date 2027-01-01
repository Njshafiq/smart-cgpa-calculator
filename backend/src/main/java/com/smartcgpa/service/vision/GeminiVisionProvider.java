package com.smartcgpa.service.vision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * Gemini Vision provider for AI-assisted academic document extraction.
 *
 * <p>Calls the Gemini generateContent REST API with a structured prompt
 * that requests JSON output matching our observation DTOs. All returned
 * fields are <strong>unverified observations</strong>.</p>
 *
 * <p>Configuration is via environment variables / Spring properties:
 * <ul>
 *   <li>{@code GEMINI_API_KEYS} (comma-separated pool, takes precedence) or
 *       {@code GEMINI_API_KEY} (single-key fallback)</li>
 *   <li>{@code app.vision.gemini.model} (default: gemini-3.5-flash-lite)</li>
 *   <li>{@code app.vision.gemini.timeout-seconds} (default: 30)</li>
 * </ul>
 */
@Service
public class GeminiVisionProvider implements VisionExtractionProvider {

    private static final Logger log = LoggerFactory.getLogger(GeminiVisionProvider.class);
    private static final String PROVIDER_ID = "gemini-vision";

    public record HttpResponseWrapper(int statusCode, String body, Long retryAfterSeconds) {
        public HttpResponseWrapper(int statusCode, String body) {
            this(statusCode, body, null);
        }
    }

    @FunctionalInterface
    public interface HttpPostSender {
        HttpResponseWrapper sendPost(String url, String requestBody, int timeoutSeconds, String apiKey) throws Exception;
    }

    @Value("${app.vision.gemini.api-keys:${GEMINI_API_KEYS:}}")
    private String apiKeysConfig;

    @Value("${app.vision.gemini.api-key:${GEMINI_API_KEY:}}")
    private String apiKey;

    @Value("${app.vision.gemini.model:gemini-3.5-flash-lite}")
    private String modelName;

    @Value("${app.vision.gemini.timeout-seconds:30}")
    private int timeoutSeconds;

    private final VisionCircuitBreaker circuitBreaker;
    private final ObjectMapper objectMapper;
    private HttpClient httpClient;
    private HttpPostSender httpPostSender;
    private boolean configured = false;
    private List<String> apiKeys = new ArrayList<>();
    /** Round-robin cursor: each Gemini request starts at the next key. */
    private final java.util.concurrent.atomic.AtomicInteger nextKeyIndex = new java.util.concurrent.atomic.AtomicInteger(0);
    /** Per-key cooldown deadline (nanoTime) after HTTP 429; index-only, never key material. */
    private volatile java.util.concurrent.atomic.AtomicLongArray keyCooldownUntilNanos =
            new java.util.concurrent.atomic.AtomicLongArray(0);
    static final long DEFAULT_QUOTA_COOLDOWN_SECONDS = 60L;

    @Autowired
    public GeminiVisionProvider(VisionCircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
        this.objectMapper = new ObjectMapper();
    }

    /** Constructor for unit testing with injected HTTP sender. */
    GeminiVisionProvider(VisionCircuitBreaker circuitBreaker, String apiKey, String modelName,
                         int timeoutSeconds, HttpPostSender httpPostSender) {
        this(circuitBreaker, null, apiKey, modelName, timeoutSeconds, httpPostSender);
    }

    /** Constructor for unit testing pool precedence with injected HTTP sender. */
    GeminiVisionProvider(VisionCircuitBreaker circuitBreaker, String apiKeysConfig, String apiKey,
                         String modelName, int timeoutSeconds, HttpPostSender httpPostSender) {
        this.circuitBreaker = circuitBreaker;
        this.objectMapper = new ObjectMapper();
        this.apiKeysConfig = apiKeysConfig;
        this.apiKey = apiKey;
        this.modelName = modelName;
        this.timeoutSeconds = timeoutSeconds;
        this.httpPostSender = httpPostSender;
        initKeys();
    }

    static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";

    /**
     * A blank/quoted/"models/"-prefixed GEMINI_MODEL from the host env
     * otherwise builds ".../models/:generateContent" (or a quoted model
     * name) and every call 404s. Normalize to a bare model id, falling
     * back to the default when unset/blank.
     */
    public static String sanitizeModelName(String model) {
        if (model == null) return DEFAULT_MODEL;
        String cleaned = model.trim().replaceAll("^['\"]+|['\"]+$", "").trim();
        if (cleaned.startsWith("models/")) {
            cleaned = cleaned.substring("models/".length()).trim();
        }
        return cleaned.isBlank() ? DEFAULT_MODEL : cleaned;
    }

    /** Strip whitespace/surrounding quotes pasted into GEMINI_API_KEY. */
    public static String sanitizeApiKey(String key) {
        if (key == null) return "";
        return key.trim().replaceAll("^['\"]+|['\"]+$", "").trim();
    }

    /**
     * Parse the key pool. {@code GEMINI_API_KEYS} (comma-separated) takes
     * precedence when it contains at least one usable key; otherwise the
     * single {@code GEMINI_API_KEY} is used. Duplicates are dropped so one
     * key pasted twice cannot take two round-robin slots.
     */
    static List<String> parseApiKeys(String apiKeysConfig, String singleApiKey) {
        List<String> pool = splitKeys(apiKeysConfig);
        return !pool.isEmpty() ? pool : splitKeys(singleApiKey);
    }

    private static List<String> splitKeys(String config) {
        if (config == null || config.isBlank()) return List.of();
        return Arrays.stream(config.split(","))
                .map(GeminiVisionProvider::sanitizeApiKey)
                .filter(k -> !k.isBlank())
                .distinct()
                .toList();
    }

    private void initKeys() {
        this.modelName = sanitizeModelName(this.modelName);
        this.apiKeys = parseApiKeys(apiKeysConfig, apiKey);
        this.keyCooldownUntilNanos = new java.util.concurrent.atomic.AtomicLongArray(apiKeys.size());
        this.configured = !apiKeys.isEmpty();
    }

    private boolean isKeyCoolingDown(int idx) {
        return idx < keyCooldownUntilNanos.length()
                && keyCooldownUntilNanos.get(idx) > System.nanoTime();
    }

    private boolean anyKeyAvailable() {
        for (int i = 0; i < apiKeys.size(); i++) {
            if (!isKeyCoolingDown(i)) return true;
        }
        return false;
    }

    private void coolDownKey(int idx, Long retryAfterSeconds) {
        long seconds = retryAfterSeconds != null && retryAfterSeconds > 0
                ? Math.min(retryAfterSeconds, 3600L)
                : DEFAULT_QUOTA_COOLDOWN_SECONDS;
        if (idx < keyCooldownUntilNanos.length()) {
            keyCooldownUntilNanos.set(idx, System.nanoTime() + Duration.ofSeconds(seconds).toNanos());
        }
        log.warn("Gemini API key #{} of {} quota-limited (HTTP 429); cooling down {}s, next requests use other keys",
                idx + 1, apiKeys.size(), seconds);
    }

    /** Retry-After delta-seconds only; HTTP-date form falls back to default cooldown. */
    static Long parseRetryAfterSeconds(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) return null;
        try {
            long seconds = Long.parseLong(headerValue.trim());
            return seconds > 0 ? seconds : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @PostConstruct
    void init() {
        if (timeoutSeconds <= 0) {
            log.warn("Invalid GEMINI_TIMEOUT={}s; falling back to 30s", timeoutSeconds);
            timeoutSeconds = 30;
        }
        initKeys();
        if (configured) {
            if (httpPostSender == null) {
                try {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                            .build();
                    httpPostSender = (url, body, timeout, keyToUse) -> {
                        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                                .uri(URI.create(url))
                                .header("Content-Type", "application/json")
                                .timeout(Duration.ofSeconds(timeout))
                                .POST(HttpRequest.BodyPublishers.ofString(body));
                        if (keyToUse != null && !keyToUse.isBlank()) {
                            reqBuilder.header("x-goog-api-key", keyToUse);
                        }
                        HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
                        Long retryAfter = parseRetryAfterSeconds(
                                resp.headers().firstValue("Retry-After").orElse(null));
                        return new HttpResponseWrapper(resp.statusCode(), resp.body(), retryAfter);
                    };
                    log.info("GeminiVisionProvider configured with {} key(s), model={}, timeout={}s", apiKeys.size(), modelName, timeoutSeconds);
                } catch (Exception e) {
                    log.warn("Could not initialize HttpClient for GeminiVisionProvider; Gemini extraction disabled, OCR/manual review will be used: {}", e.getMessage());
                    this.configured = false;
                }
            } else {
                log.info("GeminiVisionProvider configured with {} key(s), model={}, timeout={}s", apiKeys.size(), modelName, timeoutSeconds);
            }
        } else {
            log.warn("GeminiVisionProvider disabled: GEMINI_API_KEYS/GEMINI_API_KEY is not configured; extraction will fall back to OCR/manual review. The rest of the application is unaffected.");
        }
    }

    @Override
    public String getProviderId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isAvailable() {
        return configured && anyKeyAvailable() && circuitBreaker.allowRequest();
    }

    @Override
    public String availabilityDetail() {
        if (!configured || apiKeys.isEmpty()) {
            return "not-configured";
        }
        // getState() re-evaluates an elapsed cooldown (OPEN -> HALF_OPEN),
        // so an expired cooldown reports available, matching allowRequest().
        if (circuitBreaker.getState() == VisionCircuitBreaker.State.OPEN) {
            return "circuit-open";
        }
        if (!anyKeyAvailable()) {
            return "all-keys-cooling-down";
        }
        return "available";
    }

    @Override
    public RawVisionObservationDto extractFromImage(byte[] imageBytes, String mimeType, String contextHint) {
        return extractFromImage(imageBytes, mimeType, contextHint, 0L);
    }

    @Override
    public RawVisionObservationDto extractFromImage(byte[] imageBytes, String mimeType, String contextHint,
                                                    long timeoutMs) {
        if (!configured || apiKeys.isEmpty()) {
            return errorResult("Gemini Vision not configured (no API key)");
        }
        if (!circuitBreaker.allowRequest()) {
            return errorResult("Gemini Vision circuit breaker is OPEN; falling back to OCR/manual review");
        }

        try {
            // Round 3: the optimized bytes are JPEG, so the mimeType sent
            // must be the OPTIMIZED image's type, not the caller's original
            // (previously JPEG bytes went out labelled image/png).
            OptimizedVisionImage optimized = optimizeImageForVision(imageBytes, mimeType);
            log.info("[PARSE] stage=vision-image inputBytes={} inputMime={} visionBytes={} visionMime={}",
                    imageBytes != null ? imageBytes.length : 0, mimeType,
                    optimized.bytes() != null ? optimized.bytes().length : 0, optimized.mimeType());
            String base64Image = Base64.getEncoder().encodeToString(optimized.bytes());
            String requestBody = buildRequestJson(base64Image, optimized.mimeType(), contextHint);
            // Release the byte copies before the (slow) HTTP call: on a
            // 512MB instance base64 + JSON + bytes held together matter.
            base64Image = null;
            optimized = null;

            String url = String.format(
                    "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent",
                    modelName);

            // Failover is bounded in two ways so Vision cannot stack another
            // 30s-per-key on top of slow OCR:
            //  - only auth/rate-limit responses (401/403/429) fail over to
            //    the next key; timeouts and other errors return immediately
            //    (a timed-out request would likely time out again);
            //  - the total time across all keys is capped at timeoutSeconds,
            //    with each attempt getting only the remaining budget.
            int configuredBudgetSeconds = timeoutSeconds > 0 ? timeoutSeconds : 30;
            // Caller cap (remaining parse deadline) wins over the configured
            // timeout; floor to whole seconds so we never exceed the cap.
            int totalBudgetSeconds = timeoutMs > 0
                    ? (int) Math.max(1L, Math.min(configuredBudgetSeconds, timeoutMs / 1000L))
                    : configuredBudgetSeconds;
            long deadlineNanos = System.nanoTime() + Duration.ofSeconds(totalBudgetSeconds).toNanos();
            HttpResponseWrapper lastResponse = null;
            // Round-robin per request (not per user count): quota is
            // per-minute/per-day per key, so consecutive requests must
            // spread evenly across the pool.
            int startIdx = Math.floorMod(nextKeyIndex.getAndIncrement(), apiKeys.size());
            int tried = 0;
            for (int offset = 0; offset < apiKeys.size(); offset++) {
                int idx = (startIdx + offset) % apiKeys.size();
                if (isKeyCoolingDown(idx)) {
                    continue;
                }
                int attempt = tried++;
                long remainingNanos = deadlineNanos - System.nanoTime();
                long remainingSeconds = (remainingNanos + 999_999_999L) / 1_000_000_000L;
                if (attempt > 0 && remainingSeconds <= 0) {
                    log.warn("Gemini Vision total budget of {}s exhausted; not failing over to another key", totalBudgetSeconds);
                    break;
                }
                int attemptTimeoutSeconds = (int) Math.max(1, Math.min(totalBudgetSeconds, remainingSeconds));
                String activeKey = apiKeys.get(idx);

                try {
                    lastResponse = httpPostSender.sendPost(url, requestBody, attemptTimeoutSeconds, activeKey);
                } catch (java.net.http.HttpTimeoutException e) {
                    log.warn("Gemini Vision request timed out after {}s; not failing over to another key", attemptTimeoutSeconds);
                    circuitBreaker.recordFailure();
                    return errorResult("Gemini Vision request timed out");
                } catch (Exception e) {
                    if (e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("timed out")) {
                        log.warn("Gemini Vision request timed out; not failing over to another key");
                        circuitBreaker.recordFailure();
                        return errorResult("Gemini Vision request timed out");
                    }
                    log.error("Gemini Vision request failed: {}", e.getMessage());
                    circuitBreaker.recordFailure();
                    return errorResult("Gemini Vision request failed: " + e.getMessage());
                }

                if (lastResponse.statusCode() == 200) {
                    return handleResponse(lastResponse);
                }

                if (lastResponse.statusCode() == 429) {
                    coolDownKey(idx, lastResponse.retryAfterSeconds());
                }
                boolean failoverEligible = lastResponse.statusCode() == 429
                        || lastResponse.statusCode() == 401
                        || lastResponse.statusCode() == 403;
                boolean anotherKeyMayWork = false;
                for (int o = offset + 1; o < apiKeys.size(); o++) {
                    if (!isKeyCoolingDown((startIdx + o) % apiKeys.size())) {
                        anotherKeyMayWork = true;
                        break;
                    }
                }
                if (failoverEligible && anotherKeyMayWork) {
                    log.warn("Gemini API key #{} of {} returned HTTP {}. Failing over to next key...",
                            idx + 1, apiKeys.size(), lastResponse.statusCode());
                    continue;
                }

                return handleResponse(lastResponse);
            }

            if (lastResponse != null) {
                return handleResponse(lastResponse);
            }

            if (tried == 0) {
                log.warn("All {} Gemini API key(s) are cooling down after quota limits; falling back to OCR/manual review",
                        apiKeys.size());
                return errorResult("All Gemini API keys are cooling down after quota limits. Falling back to OCR/manual review.");
            }
            circuitBreaker.recordQuotaExhaustion();
            return errorResult("All configured Gemini API keys exhausted quota. Falling back to OCR/manual review.");

        } catch (Exception e) {
            log.error("Gemini Vision request failed: {}", e.getMessage());
            circuitBreaker.recordFailure();
            return errorResult("Gemini Vision request failed: " + e.getMessage());
        }
    }

    /** Vision image bytes plus the mimeType that actually describes them. */
    record OptimizedVisionImage(byte[] bytes, String mimeType) {}

    /** Longest side sent to Vision; handwriting stays legible at 1600px. */
    static final int MAX_VISION_LONGEST_SIDE = 1600;

    /**
     * Prepares the Vision image: longest side capped at
     * {@link #MAX_VISION_LONGEST_SIDE} and always re-encoded as JPEG
     * (quality 0.88) when decodable, with the returned mimeType matching
     * the bytes. Round 2 only compressed &gt;500KB inputs, could UPSCALE a
     * small-but-heavy image (scale &gt; 1), and the caller still labelled
     * the JPEG bytes with the original mimeType (image/png). Undecodable
     * input passes through with a sniffed mimeType so the provider error
     * (if any) is surfaced by the caller instead of hidden here.
     */
    OptimizedVisionImage optimizeImageForVision(byte[] imageBytes, String mimeType) {
        if (imageBytes == null || imageBytes.length == 0) {
            return new OptimizedVisionImage(imageBytes, mimeType);
        }
        java.awt.image.BufferedImage original = null;
        try {
            original = com.smartcgpa.service.ocr.SafeImageIoUtil.readSafelyCapped(
                    imageBytes,
                    com.smartcgpa.service.ocr.SafeImageIoUtil.DEFAULT_MAX_WIDTH,
                    com.smartcgpa.service.ocr.SafeImageIoUtil.DEFAULT_MAX_HEIGHT,
                    com.smartcgpa.service.ocr.SafeImageIoUtil.DEFAULT_MAX_PIXELS,
                    MAX_VISION_LONGEST_SIDE);
            if (original == null) {
                return new OptimizedVisionImage(imageBytes, sniffMimeType(imageBytes, mimeType));
            }
            byte[] jpeg = com.smartcgpa.service.ocr.ImageNormalizationUtil
                    .toJpegByteArray(original, MAX_VISION_LONGEST_SIDE, 0.88f);
            if (jpeg == null || jpeg.length == 0) {
                return new OptimizedVisionImage(imageBytes, sniffMimeType(imageBytes, mimeType));
            }
            log.info("Prepared marksheet for vision AI: {} KB ({}) -> {} KB (image/jpeg, {}x{})",
                    imageBytes.length / 1024, mimeType, jpeg.length / 1024,
                    original.getWidth(), original.getHeight());
            return new OptimizedVisionImage(jpeg, "image/jpeg");
        } catch (Exception e) {
            log.warn("Vision image optimization failed, sending original bytes: {}", e.getMessage());
            return new OptimizedVisionImage(imageBytes, sniffMimeType(imageBytes, mimeType));
        } finally {
            if (original != null) original.flush();
        }
    }

    /** Magic-byte mime sniff so pass-through bytes are never mislabelled. */
    static String sniffMimeType(byte[] bytes, String fallback) {
        if (bytes != null && bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes != null && bytes.length >= 4
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        return fallback != null && !fallback.isBlank() ? fallback : "image/jpeg";
    }

    // --- Internal helpers ---

    RawVisionObservationDto handleResponse(HttpResponseWrapper response) {
        int statusCode = response.statusCode();

        if (statusCode == 429) {
            log.warn("Gemini API quota exhausted (HTTP 429); circuit breaker opening for cooldown");
            circuitBreaker.recordQuotaExhaustion();
            return errorResult("Gemini API quota exhausted (HTTP 429). Falling back to OCR/manual review.");
        }
        if (statusCode == 401 || statusCode == 403) {
            circuitBreaker.recordFailure();
            return errorResult("Gemini API authentication failed (HTTP " + statusCode + "). Check GEMINI_API_KEYS/GEMINI_API_KEY.");
        }
        if (statusCode == 400) {
            // Bad request (malformed payload / unsupported image / invalid
            // key format): distinct from auth/quota/model so logs and the
            // user warning do not collapse into a generic failure.
            circuitBreaker.recordFailure();
            return errorResult("Gemini API bad request (HTTP 400).");
        }
        if (statusCode == 404) {
            // Distinct from auth/quota: almost always a wrong GEMINI_MODEL.
            circuitBreaker.recordFailure();
            return errorResult("Gemini API model not found (HTTP 404). Check GEMINI_MODEL.");
        }
        if (statusCode >= 500) {
            circuitBreaker.recordFailure();
            return errorResult("Gemini API server error (HTTP " + statusCode + ")");
        }
        if (statusCode != 200) {
            circuitBreaker.recordFailure();
            return errorResult("Gemini API unexpected response (HTTP " + statusCode + ")");
        }

        try {
            RawVisionObservationDto result = parseGeminiResponse(response.body());
            circuitBreaker.recordSuccess();
            return result;
        } catch (Exception e) {
            log.warn("Failed to parse Gemini response JSON: {}", e.getMessage());
            circuitBreaker.recordFailure();
            return errorResult("Failed to parse Gemini response: " + e.getMessage());
        }
    }

    RawVisionObservationDto parseGeminiResponse(String responseBody) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(responseBody);

        // Navigate Gemini response: candidates[0].content.parts[0].text
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new IllegalArgumentException("No candidates in Gemini response");
        }
        JsonNode firstCandidate = candidates.get(0);
        JsonNode parts = firstCandidate.path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            throw new IllegalArgumentException("No content parts in Gemini response");
        }
        String textContent = parts.get(0).path("text").asText("");

        // Strip markdown code fences if present
        textContent = textContent.trim();
        if (textContent.startsWith("```json")) {
            textContent = textContent.substring(7);
        } else if (textContent.startsWith("```")) {
            textContent = textContent.substring(3);
        }
        if (textContent.endsWith("```")) {
            textContent = textContent.substring(0, textContent.length() - 3);
        }
        textContent = textContent.trim();

        JsonNode extracted = objectMapper.readTree(textContent);
        return mapJsonToObservation(extracted);
    }

    private RawVisionObservationDto mapJsonToObservation(JsonNode node) {
        String university = node.path("university").asText(null);
        String institution = node.path("institution").asText(null);
        String department = node.path("department").asText(null);
        String degree = node.path("degree").asText(null);
        String regulation = node.path("regulation").asText(null);
        Integer semester = node.has("semester") && !node.path("semester").isNull()
                ? node.path("semester").asInt() : null;
        String academicYear = node.path("academicYear").asText(null);
        String examinationPeriod = node.path("examinationPeriod").asText(null);
        String registerNumber = node.path("registerNumber").asText(null);
        String studentName = node.path("studentName").asText(null);

        List<VisionSubjectObservationDto> subjects = new ArrayList<>();
        JsonNode subjectsNode = node.path("subjects");
        if (subjectsNode.isArray()) {
            for (JsonNode s : subjectsNode) {
                String code = s.path("subjectCode").asText(null);
                String name = s.path("subjectName").asText(null);
                BigDecimal credits = null;
                if (s.has("credits") && !s.path("credits").isNull()) {
                    try {
                        credits = new BigDecimal(s.path("credits").asText());
                    } catch (NumberFormatException ignored) {}
                }
                String grade = s.path("grade").asText(null);
                String status = s.path("status").asText(null);

                BigDecimal internalMarks = null;
                if (s.has("internalMarks") && !s.path("internalMarks").isNull()) {
                    try {
                        internalMarks = new BigDecimal(s.path("internalMarks").asText());
                    } catch (NumberFormatException ignored) {}
                }
                BigDecimal externalMarks = null;
                if (s.has("externalMarks") && !s.path("externalMarks").isNull()) {
                    try {
                        externalMarks = new BigDecimal(s.path("externalMarks").asText());
                    } catch (NumberFormatException ignored) {}
                }
                BigDecimal totalMarks = null;
                if (s.has("totalMarks") && !s.path("totalMarks").isNull()) {
                    try {
                        totalMarks = new BigDecimal(s.path("totalMarks").asText());
                    } catch (NumberFormatException ignored) {}
                }

                subjects.add(new VisionSubjectObservationDto(code, name, credits, grade, status, internalMarks, externalMarks, totalMarks));
            }
        }

        return new RawVisionObservationDto(
                university, institution, department, regulation, semester,
                registerNumber, studentName, subjects, PROVIDER_ID, true, null,
                degree, academicYear, examinationPeriod
        );
    }

    private String buildRequestJson(String base64Image, String mimeType, String contextHint) throws JsonProcessingException {
        String prompt = buildPrompt(contextHint);

        // Build the Gemini API request structure
        Map<String, Object> inlineData = new LinkedHashMap<>();
        inlineData.put("mimeType", mimeType);
        inlineData.put("data", base64Image);

        Map<String, Object> imagePart = Map.of("inlineData", inlineData);
        Map<String, Object> textPart = Map.of("text", prompt);

        Map<String, Object> content = Map.of("parts", List.of(imagePart, textPart));
        
        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("temperature", 0.1);
        generationConfig.put("maxOutputTokens", 8192);

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(content),
                "generationConfig", generationConfig
        );

        return objectMapper.writeValueAsString(requestBody);
    }

    private String buildPrompt(String contextHint) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are analyzing an academic marksheet, university grade sheet, or student counselling examination record image from ANY university.\n");
        if (contextHint != null && !contextHint.isBlank()) {
            sb.append("Context: ").append(contextHint).append("\n");
        }
        sb.append("\nExtract ALL visible information and return ONLY valid JSON (no markdown, no explanation) ");
        sb.append("with this exact structure:\n");
        sb.append("{\n");
        sb.append("  \"university\": \"string or null\",\n");
        sb.append("  \"institution\": \"string or null\",\n");
        sb.append("  \"department\": \"string or null\",\n");
        sb.append("  \"degree\": \"string or null (e.g. 'B.E.', 'B.Tech', 'B.Sc')\",\n");
        sb.append("  \"regulation\": \"string or null (e.g. '2025', '2021', '2017')\",\n");
        sb.append("  \"semester\": number_or_null,\n");
        sb.append("  \"academicYear\": \"string or null (e.g. '2022-2023')\",\n");
        sb.append("  \"examinationPeriod\": \"string or null (e.g. 'April / May 2024')\",\n");
        sb.append("  \"registerNumber\": \"string or null\",\n");
        sb.append("  \"studentName\": \"string or null\",\n");
        sb.append("  \"subjects\": [\n");
        sb.append("    {\n");
        sb.append("      \"subjectCode\": \"string\",\n");
        sb.append("      \"subjectName\": \"string or null\",\n");
        sb.append("      \"credits\": \"number or null\",\n");
        sb.append("      \"grade\": \"string or null (S, O, A+, A, B+, B, C+, C, P, U, RA, SA, W, WD, WC)\",\n");
        sb.append("      \"status\": \"string or null (PASS, FAIL, RA, ABSENT, CLEARED)\",\n");
        sb.append("      \"internalMarks\": \"number or null\",\n");
        sb.append("      \"externalMarks\": \"number or null\",\n");
        sb.append("      \"totalMarks\": \"number or null\"\n");
        sb.append("    }\n");
        sb.append("  ]\n");
        sb.append("}\n\n");
        sb.append("Rules:\n");
        sb.append("- Extract exactly what is visible. Do not invent or guess values.\n");
        sb.append("- Orientation: If the document image is upside-down or rotated, read it carefully in the proper orientation.\n");
        sb.append("- University-agnostic: Support documents from any university or educational institution.\n");
        sb.append("- Printed tables: If a 'CREDITS' column exists (e.g. 3, 4, 2), extract each course's credits accurately.\n");
        sb.append("- Handwritten records: Read handwritten subject names, codes, marks, and letter grades accurately.\n");
        sb.append("- Semester headings: If page states 'FIRST SEMESTER' or 'THIRD SEMESTER' or 'FIFTH SEMESTER', set semester to 1, 3, 5 etc.\n");
        sb.append("- If a field (e.g. registerNumber or credits) is not visible, set it to null.\n");
        sb.append("- Do not extract signatures, counsellor remarks ('Comments by Counsellor'), or summary GPA fields as subjects.\n");
        sb.append("- Subject codes are alphanumeric (e.g. CS3251, MX3089, HS3152, MA3354, 18CS51, CS101).\n");
        sb.append("- Return ONLY the JSON object, no additional text.\n");
        return sb.toString();
    }

    private RawVisionObservationDto errorResult(String message) {
        return new RawVisionObservationDto(
                null, null, null, null, null, null, null,
                Collections.emptyList(), PROVIDER_ID, false, message
        );
    }
}

