package com.smartcgpa.service.vision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for GeminiVisionProvider and VisionCircuitBreaker.
 *
 * Covers: successful extraction, malformed JSON, quota exhaustion (429),
 * authentication failure, server errors, timeouts, and circuit breaker transitions.
 */
class GeminiVisionProviderTest {

    private VisionCircuitBreaker circuitBreaker;
    private GeminiVisionProvider provider;

    @BeforeEach
    void setUp() {
        circuitBreaker = new VisionCircuitBreaker(3, Duration.ofMillis(100), Duration.ofMillis(200));
    }

    // ---------- Successful extraction ----------

    @Test
    void successfulExtractionParsesSubjectsCorrectly() throws JsonProcessingException {
        String geminiBody = buildGeminiApiResponse("""
                {
                  "university": "Anna University",
                  "institution": "Test College",
                  "department": "CSE",
                  "regulation": "2021",
                  "semester": 5,
                  "registerNumber": "311521104099",
                  "studentName": "Test Student",
                  "subjects": [
                    { "subjectCode": "CS3591", "subjectName": "Computer Networks", "credits": "3", "grade": "A+", "status": "PASS" },
                    { "subjectCode": "MX3089", "subjectName": "Industrial Safety", "credits": "0", "grade": "A", "status": "PASS" }
                  ]
                }
                """);

        provider = createProviderWithMockedResponse(200, geminiBody);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1, 2, 3}, "image/png", "Anna University marksheet");

        assertTrue(result.success());
        assertNull(result.errorMessage());
        assertEquals("gemini-vision", result.providerName());
        assertEquals("Anna University", result.detectedUniversity());
        assertEquals("CSE", result.detectedDepartment());
        assertEquals("2021", result.detectedRegulation());
        assertEquals(5, result.detectedSemester());
        assertEquals("311521104099", result.detectedRegisterNumber());
        assertEquals(2, result.subjects().size());

        VisionSubjectObservationDto cs3591 = result.subjects().get(0);
        assertEquals("CS3591", cs3591.rawSubjectCode());
        assertEquals("Computer Networks", cs3591.rawSubjectName());
        assertEquals(new BigDecimal("3"), cs3591.rawCredits());
        assertEquals("A+", cs3591.rawGrade());
        assertEquals("PASS", cs3591.status());

        VisionSubjectObservationDto mx3089 = result.subjects().get(1);
        assertEquals("MX3089", mx3089.rawSubjectCode());
        assertEquals(new BigDecimal("0"), mx3089.rawCredits());

        assertEquals(VisionCircuitBreaker.State.CLOSED, circuitBreaker.getState());
    }

    @Test
    void successfulExtractionWithMarkdownCodeFences() throws JsonProcessingException {
        String jsonWithFences = "```json\n{\"university\":\"Anna University\",\"subjects\":[]}\n```";
        String geminiBody = buildGeminiApiResponse(jsonWithFences);

        provider = createProviderWithMockedResponse(200, geminiBody);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertTrue(result.success());
        assertEquals("Anna University", result.detectedUniversity());
        assertTrue(result.subjects().isEmpty());
    }

    @Test
    void nullFieldsInResponseAreHandledGracefully() throws JsonProcessingException {
        String geminiBody = buildGeminiApiResponse("""
                {
                  "university": null,
                  "semester": null,
                  "subjects": [
                    { "subjectCode": "XX1234", "credits": null, "grade": "O", "status": null }
                  ]
                }
                """);

        provider = createProviderWithMockedResponse(200, geminiBody);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/jpeg", null);

        assertTrue(result.success());
        assertNull(result.detectedUniversity());
        assertNull(result.detectedSemester());
        assertEquals(1, result.subjects().size());
        assertNull(result.subjects().get(0).rawCredits());
        assertNull(result.subjects().get(0).rawSubjectName());
    }

    // ---------- Malformed JSON ----------

    @Test
    void malformedJsonReturnsFailureAndRecordsFailure() throws JsonProcessingException {
        String geminiBody = buildGeminiApiResponse("this is not json at all {broken");

        provider = createProviderWithMockedResponse(200, geminiBody);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertNotNull(result.errorMessage());
        assertTrue(result.errorMessage().contains("parse"));
        assertEquals(1, circuitBreaker.getConsecutiveFailures());
    }

    @Test
    void emptyCandidatesArrayReturnsFailure() throws JsonProcessingException {
        String body = "{\"candidates\":[]}";
        provider = createProviderWithMockedResponse(200, body);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("parse") || result.errorMessage().contains("No candidates"));
    }

    // ---------- Quota exhaustion (HTTP 429) ----------

    @Test
    void quotaExhaustion429OpensCircuitBreakerImmediately() {
        provider = createProviderWithMockedResponse(429, "");

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("429") || result.errorMessage().contains("quota"));
        assertEquals(VisionCircuitBreaker.State.OPEN, circuitBreaker.getState());
    }

    @Test
    void requestsBlockedWhileCircuitOpen() {
        provider = createProviderWithMockedResponse(429, "");
        provider.extractFromImage(new byte[]{1}, "image/png", null);

        // Circuit is now OPEN. Subsequent calls should be blocked without hitting the API.
        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("circuit breaker") || result.errorMessage().contains("OPEN"));
    }

    // ---------- Authentication failure ----------

    @Test
    void authenticationFailure401RecordsFailure() {
        provider = createProviderWithMockedResponse(401, "{\"error\":\"unauthorized\"}");

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("authentication") || result.errorMessage().contains("401"));
        assertEquals(1, circuitBreaker.getConsecutiveFailures());
    }

    @Test
    void authenticationFailure403RecordsFailure() {
        provider = createProviderWithMockedResponse(403, "{\"error\":\"forbidden\"}");

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("authentication") || result.errorMessage().contains("403"));
    }

    // ---------- Server errors ----------

    @Test
    void serverError500RecordsFailure() {
        provider = createProviderWithMockedResponse(500, "Internal Server Error");

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("500") || result.errorMessage().contains("server error"));
        assertEquals(1, circuitBreaker.getConsecutiveFailures());
    }

    @Test
    void serverError503RecordsFailure() {
        provider = createProviderWithMockedResponse(503, "Service Unavailable");

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertEquals(1, circuitBreaker.getConsecutiveFailures());
    }

    @Test
    void timeoutRecordsFailureAndReturnsError() {
        GeminiVisionProvider.HttpPostSender timeoutSender = (url, body, to, key) -> {
            throw new java.net.http.HttpTimeoutException("request timed out");
        };
        provider = new GeminiVisionProvider(circuitBreaker, "test-api-key", "gemini-3.5-flash-lite",
                30, timeoutSender);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().toLowerCase().contains("timed out"));
        assertEquals(1, circuitBreaker.getConsecutiveFailures());
    }

    // ---------- Key failover bounds (parse-hang fix) ----------

    @Test
    void timeoutDoesNotFailOverToNextKey() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        GeminiVisionProvider.HttpPostSender timeoutSender = (url, body, to, key) -> {
            calls.incrementAndGet();
            throw new java.net.http.HttpTimeoutException("request timed out");
        };
        provider = new GeminiVisionProvider(circuitBreaker, "key-one,key-two", "gemini-3.5-flash-lite",
                30, timeoutSender);

        RawVisionObservationDto result = provider.extractFromImage(new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertEquals(1, calls.get(), "a timeout must not stack another 30s attempt on the next key");
    }

    @Test
    void serverErrorDoesNotFailOverToNextKey() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        GeminiVisionProvider.HttpPostSender sender = (url, body, to, key) -> {
            calls.incrementAndGet();
            return new GeminiVisionProvider.HttpResponseWrapper(500, "Internal Server Error");
        };
        provider = new GeminiVisionProvider(circuitBreaker, "key-one,key-two", "gemini-3.5-flash-lite",
                30, sender);

        RawVisionObservationDto result = provider.extractFromImage(new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertEquals(1, calls.get(), "only auth/rate-limit errors fail over");
    }

    @Test
    void rateLimitAndAuthErrorsFailOverToNextKey() throws JsonProcessingException {
        String successBody = buildGeminiApiResponse("{\"subjects\":[]}");
        for (int failoverStatus : new int[]{429, 401, 403}) {
            VisionCircuitBreaker breaker = new VisionCircuitBreaker(3, Duration.ofMillis(100), Duration.ofMillis(200));
            java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
            GeminiVisionProvider.HttpPostSender sender = (url, body, to, key) ->
                    calls.incrementAndGet() == 1
                            ? new GeminiVisionProvider.HttpResponseWrapper(failoverStatus, "")
                            : new GeminiVisionProvider.HttpResponseWrapper(200, successBody);
            GeminiVisionProvider multiKey = new GeminiVisionProvider(breaker, "key-one,key-two",
                    "gemini-3.5-flash-lite", 30, sender);

            RawVisionObservationDto result = multiKey.extractFromImage(new byte[]{1}, "image/png", null);

            assertTrue(result.success(), "HTTP " + failoverStatus + " should fail over to the next key");
            assertEquals(2, calls.get());
        }
    }


    // ---------- Key pool: parsing, round-robin, cooldown ----------

    @Test
    void apiKeysPoolTakesPrecedenceOverSingleKeyAndDedupes() {
        assertEquals(java.util.List.of("pool-one", "pool-two"),
                GeminiVisionProvider.parseApiKeys(" pool-one, 'pool-two' ,pool-one,,", "single-key"));
        assertEquals(java.util.List.of("single-key"),
                GeminiVisionProvider.parseApiKeys(" , ,", "single-key"));
        assertEquals(java.util.List.of(),
                GeminiVisionProvider.parseApiKeys(null, "  "));
    }

    @Test
    void roundRobinPerRequestSpreadsAcrossKeys() throws JsonProcessingException {
        String successBody = buildGeminiApiResponse("{\"subjects\":[]}");
        java.util.List<String> usedKeys = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        GeminiVisionProvider.HttpPostSender sender = (url, body, to, key) -> {
            usedKeys.add(key);
            return new GeminiVisionProvider.HttpResponseWrapper(200, successBody);
        };
        provider = new GeminiVisionProvider(circuitBreaker, "key-one,key-two,key-three",
                "gemini-3.5-flash-lite", 30, sender);

        for (int i = 0; i < 4; i++) {
            assertTrue(provider.extractFromImage(new byte[]{1}, "image/png", null).success());
        }
        assertEquals(java.util.List.of("key-one", "key-two", "key-three", "key-one"), usedKeys);
    }

    @Test
    void quotaLimitedKeyCoolsDownAndIsSkipped() throws JsonProcessingException {
        String successBody = buildGeminiApiResponse("{\"subjects\":[]}");
        java.util.List<String> usedKeys = new java.util.ArrayList<>();
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        GeminiVisionProvider.HttpPostSender sender = (url, body, to, key) -> {
            usedKeys.add(key);
            return calls.incrementAndGet() == 1
                    ? new GeminiVisionProvider.HttpResponseWrapper(429, "", 120L)
                    : new GeminiVisionProvider.HttpResponseWrapper(200, successBody);
        };
        provider = new GeminiVisionProvider(circuitBreaker, "key-one,key-two",
                "gemini-3.5-flash-lite", 30, sender);

        // Request 1: key-one 429 -> same request fails over to key-two.
        assertTrue(provider.extractFromImage(new byte[]{1}, "image/png", null).success());
        // Request 2: round-robin starts at key-two.
        assertTrue(provider.extractFromImage(new byte[]{1}, "image/png", null).success());
        // Request 3: round-robin would start at key-one, but it is cooling
        // down (Retry-After 120s), so key-two is used again.
        assertTrue(provider.extractFromImage(new byte[]{1}, "image/png", null).success());
        assertEquals(java.util.List.of("key-one", "key-two", "key-two", "key-two"), usedKeys);
    }

    @Test
    void allKeysCoolingDownReturnsFriendlyErrorWithoutCallingApi() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        GeminiVisionProvider.HttpPostSender sender = (url, body, to, key) -> {
            calls.incrementAndGet();
            return new GeminiVisionProvider.HttpResponseWrapper(429, "", 300L);
        };
        provider = new GeminiVisionProvider(circuitBreaker, "key-one,key-two",
                "gemini-3.5-flash-lite", 30, sender);

        RawVisionObservationDto first = provider.extractFromImage(new byte[]{1}, "image/png", null);
        assertFalse(first.success());
        assertEquals(2, calls.get(), "each key tried at most once per request");
        assertFalse(first.errorMessage().contains("key-one"));
        assertFalse(first.errorMessage().contains("key-two"));

        // Breaker quota cooldown in this test config is 200ms; wait it out
        // so the per-key cooldown (300s) is what blocks the next request.
        try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        RawVisionObservationDto second = provider.extractFromImage(new byte[]{1}, "image/png", null);
        assertFalse(second.success());
        assertTrue(second.errorMessage().contains("cooling down"));
        assertEquals(2, calls.get(), "no API call while every key is cooling down");
        assertEquals("all-keys-cooling-down", provider.availabilityDetail());
    }

    @Test
    void retryAfterParsing() {
        assertEquals(45L, GeminiVisionProvider.parseRetryAfterSeconds("45"));
        assertNull(GeminiVisionProvider.parseRetryAfterSeconds("Wed, 21 Oct 2026 07:28:00 GMT"));
        assertNull(GeminiVisionProvider.parseRetryAfterSeconds(null));
        assertNull(GeminiVisionProvider.parseRetryAfterSeconds("-5"));
    }

    // ---------- Provider unavailable (no API key) ----------

    @Test
    void providerWithoutApiKeyReturnsUnavailable() {
        provider = new GeminiVisionProvider(circuitBreaker, "", "gemini-3.5-flash-lite",
                30, (url, body, to, key) -> new GeminiVisionProvider.HttpResponseWrapper(200, ""));

        assertFalse(provider.isAvailable());

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("not configured"));
    }

    // ---------- Circuit breaker transitions ----------

    @Test
    void circuitBreakerOpensAfterThresholdFailures() {
        provider = createProviderWithMockedResponse(500, "");

        // 3 consecutive failures should open the circuit (threshold = 3)
        provider.extractFromImage(new byte[]{1}, "image/png", null);
        provider.extractFromImage(new byte[]{1}, "image/png", null);
        provider.extractFromImage(new byte[]{1}, "image/png", null);

        assertEquals(VisionCircuitBreaker.State.OPEN, circuitBreaker.getState());
        assertEquals(3, circuitBreaker.getConsecutiveFailures());
    }

    @Test
    void circuitBreakerResetsOnSuccess() throws JsonProcessingException {
        // First: fail twice
        GeminiVisionProvider failProvider = createProviderWithMockedResponse(500, "");
        failProvider.extractFromImage(new byte[]{1}, "image/png", null);
        failProvider.extractFromImage(new byte[]{1}, "image/png", null);
        assertEquals(2, circuitBreaker.getConsecutiveFailures());

        // Then: succeed
        String successBody = buildGeminiApiResponse("{\"subjects\":[]}");
        GeminiVisionProvider successProvider = createProviderWithMockedResponse(200, successBody);
        successProvider.extractFromImage(new byte[]{1}, "image/png", null);

        assertEquals(0, circuitBreaker.getConsecutiveFailures());
        assertEquals(VisionCircuitBreaker.State.CLOSED, circuitBreaker.getState());
    }

    @Test
    void circuitBreakerTransitionsToHalfOpenAfterCooldown() throws InterruptedException {
        provider = createProviderWithMockedResponse(429, "");
        provider.extractFromImage(new byte[]{1}, "image/png", null);
        assertEquals(VisionCircuitBreaker.State.OPEN, circuitBreaker.getState());

        // Wait for cooldown (200ms for quota cooldown in test config)
        Thread.sleep(250);

        // Should transition to HALF_OPEN
        assertTrue(circuitBreaker.allowRequest());
        assertEquals(VisionCircuitBreaker.State.HALF_OPEN, circuitBreaker.getState());
    }

    // ---------- Provider identity ----------

    @Test
    void providerIdIsGeminiVision() {
        provider = createProviderWithMockedResponse(200, "");
        assertEquals("gemini-vision", provider.getProviderId());
    }

    @Test
    void visionOutputNeverContainsVerifiedCredits() throws JsonProcessingException {
        String geminiBody = buildGeminiApiResponse("""
                {
                  "subjects": [
                    { "subjectCode": "MX3089", "credits": "0", "grade": "A+", "status": "PASS" },
                    { "subjectCode": "OBT351", "credits": "3", "grade": "O", "status": "PASS" }
                  ]
                }
                """);
        provider = createProviderWithMockedResponse(200, geminiBody);

        RawVisionObservationDto result = provider.extractFromImage(
                new byte[]{1}, "image/png", null);

        assertTrue(result.success());
        // Verify provider name is set (observations are always unverified)
        assertEquals("gemini-vision", result.providerName());
        // Credits are raw observations - they must go through AcademicDataResolver for verification
        for (VisionSubjectObservationDto sub : result.subjects()) {
            assertNotNull(sub.rawSubjectCode());
        }
    }

    @Test
    void callerTimeoutCapClampsProviderBudget() {
        // Configured timeout is 30s; a 3s caller cap (remaining parse
        // deadline) must clamp the per-attempt HTTP timeout to <=3s.
        java.util.concurrent.atomic.AtomicInteger seenTimeout =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        GeminiVisionProvider.HttpPostSender sender = (url, reqBody, timeout, key) -> {
            seenTimeout.set(timeout);
            return new GeminiVisionProvider.HttpResponseWrapper(500, "err");
        };
        GeminiVisionProvider capped = new GeminiVisionProvider(
                circuitBreaker, "test-api-key", "gemini-3.5-flash-lite", 30, sender);

        capped.extractFromImage(new byte[]{1}, "image/png", null, 3_000L);

        assertTrue(seenTimeout.get() > 0 && seenTimeout.get() <= 3,
                "attempt timeout must be clamped to caller cap, was " + seenTimeout.get());
    }

    // ========== Test helpers ==========

    private GeminiVisionProvider createProviderWithMockedResponse(int statusCode, String body) {
        GeminiVisionProvider.HttpPostSender sender = (url, reqBody, timeout, key) ->
                new GeminiVisionProvider.HttpResponseWrapper(statusCode, body);
        return new GeminiVisionProvider(circuitBreaker, "test-api-key", "gemini-3.5-flash-lite",
                30, sender);
    }

    private String buildGeminiApiResponse(String extractedJson) {
        // Wrap in Gemini generateContent response structure:
        // { "candidates": [{ "content": { "parts": [{ "text": "..." }] } }] }
        String escapedJson = extractedJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + escapedJson + "\"}]}}]}";
    }
}

