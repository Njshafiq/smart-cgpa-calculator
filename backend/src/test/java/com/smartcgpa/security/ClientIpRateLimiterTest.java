package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ClientIpRateLimiterTest {

    private ClientIpRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new ClientIpRateLimiter(5); // small capacity for test verification
    }

    @Test
    @DisplayName("Should enforce maximum capacity and evict eldest entries")
    void shouldEnforceCapacityCapping() {
        // Add 10 different IPs to a limiter with capacity 5
        for (int i = 1; i <= 10; i++) {
            rateLimiter.checkRateLimit("ip-" + i, 10, 60, "Rate limit exceeded");
        }

        // Tracked entries must never exceed max capacity (5)
        assertTrue(rateLimiter.getTrackedKeyCount() <= 5,
                "Tracked key count (" + rateLimiter.getTrackedKeyCount() + ") exceeded max capacity 5");
    }

    @Test
    @DisplayName("Should safely handle null and empty IP without failing open")
    void shouldSafelyHandleNullAndEmptyIp() {
        // Null and blank IPs should map to a shared fallback bucket rather than failing open
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> rateLimiter.checkRateLimit(null, 5, 60, "Limit reached"));
        }

        // 6th request with blank IP shares the UNKNOWN_IP bucket and must be blocked
        RateLimitException ex = assertThrows(RateLimitException.class, () ->
                rateLimiter.checkRateLimit("   ", 5, 60, "Limit reached"));
        assertEquals("Limit reached", ex.getMessage());
        assertTrue(ex.getRetryAfterSeconds() > 0);
    }

    @Test
    @DisplayName("Should enforce sliding window rate limits")
    void shouldEnforceSlidingWindowLimit() {
        String testIp = "192.168.1.50";

        for (int i = 0; i < 3; i++) {
            assertDoesNotThrow(() -> rateLimiter.checkRateLimit(testIp, 3, 60, "Too many requests"));
        }

        RateLimitException ex = assertThrows(RateLimitException.class, () ->
                rateLimiter.checkRateLimit(testIp, 3, 60, "Too many requests"));
        assertTrue(ex.getMessage().contains("Too many requests"));
        assertTrue(ex.getRetryAfterSeconds() > 0);
    }

    @Test
    @DisplayName("Should handle concurrent requests safely without state corruption")
    void shouldHandleConcurrentRequestsSafely() throws InterruptedException {
        int threads = 10;
        int requestsPerThread = 5;
        int totalRequests = threads * requestsPerThread;
        int allowedLimit = 20;

        ClientIpRateLimiter limiter = new ClientIpRateLimiter(100);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);

        AtomicInteger allowedCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        String testIp = "10.0.0.99";

        for (int t = 0; t < threads; t++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    for (int r = 0; r < requestsPerThread; r++) {
                        try {
                            limiter.checkRateLimit(testIp, allowedLimit, 60, "Limit exceeded");
                            allowedCount.incrementAndGet();
                        } catch (RateLimitException e) {
                            rejectedCount.incrementAndGet();
                        }
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        assertEquals(totalRequests, allowedCount.get() + rejectedCount.get());
        assertEquals(allowedLimit, allowedCount.get());
        assertEquals(totalRequests - allowedLimit, rejectedCount.get());
    }

    @Test
    @DisplayName("Should reset all rate limiting state")
    void shouldResetState() {
        rateLimiter.checkRateLimit("1.1.1.1", 1, 60, "Blocked");
        assertThrows(RateLimitException.class, () -> rateLimiter.checkRateLimit("1.1.1.1", 1, 60, "Blocked"));

        rateLimiter.reset();
        assertEquals(0, rateLimiter.getTrackedKeyCount());
        assertDoesNotThrow(() -> rateLimiter.checkRateLimit("1.1.1.1", 1, 60, "Blocked"));
    }

    @Test
    @DisplayName("Should calculate positive retryAfter bounded by windowSeconds")
    void shouldCalculatePositiveRetryAfter() {
        String testKey = "client-retry-test";
        int max = 2;
        long window = 30;

        rateLimiter.checkRateLimit(testKey, max, window, "Rate limit exceeded");
        rateLimiter.checkRateLimit(testKey, max, window, "Rate limit exceeded");

        RateLimitException ex = assertThrows(RateLimitException.class, () ->
                rateLimiter.checkRateLimit(testKey, max, window, "Rate limit exceeded"));

        assertTrue(ex.getRetryAfterSeconds() >= 1, "Retry-After should be at least 1 second");
        assertTrue(ex.getRetryAfterSeconds() <= window, "Retry-After should not exceed windowSeconds");
    }
}

