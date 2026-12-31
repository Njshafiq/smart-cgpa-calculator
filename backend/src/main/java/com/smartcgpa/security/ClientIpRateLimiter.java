package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class ClientIpRateLimiter {

    public static final int DEFAULT_MAX_CAPACITY = 10_000;
    // Sustained forgot-password cap per IP. Generous on purpose: a whole
    // college-WiFi NAT shares one address, and each account is already
    // protected by its own cooldown/attempt limits in the reset service.
    // The interceptor adds a 20/minute burst cap on top of this.
    private static final int PWD_RESET_MAX_REQUESTS = 30;
    private static final long PWD_RESET_WINDOW_SECONDS = 600; // 10 minutes

    private final int maxCapacity;
    private final Object lock = new Object();
    private final Map<String, Deque<Instant>> ipRequestLog;

    public ClientIpRateLimiter() {
        this(DEFAULT_MAX_CAPACITY);
    }

    public ClientIpRateLimiter(int maxCapacity) {
        this.maxCapacity = Math.max(1, maxCapacity);
        // LinkedHashMap with access-order (true) enables true LRU eviction
        this.ipRequestLog = new LinkedHashMap<>(128, 0.75f, true);
    }

    /**
     * Backward-compatible IP rate limit check for password reset requests.
     */
    public void checkIpRateLimit(String ipAddress) {
        checkRateLimit(
                "pwd_reset:" + (ipAddress == null || ipAddress.isBlank() ? "UNKNOWN_IP" : ipAddress.trim()),
                PWD_RESET_MAX_REQUESTS,
                PWD_RESET_WINDOW_SECONDS,
                "Too many password reset requests from this connection. Please wait a few minutes and try again."
        );
    }

    /**
     * Reusable sliding-window rate limiter for arbitrary endpoints and client keys.
     * Safely bounds memory and rate-limits null/blank keys under a shared bucket rather than failing open.
     */
    public void checkRateLimit(String rawKey, int maxRequests, long windowSeconds, String errorMessage) {
        String key = (rawKey == null || rawKey.isBlank()) ? "UNKNOWN_IP" : rawKey.trim();
        Instant now = Instant.now();
        Instant windowStart = now.minusSeconds(windowSeconds);

        synchronized (lock) {
            // Evict stale keys or cap capacity when threshold is reached
            if (ipRequestLog.size() >= maxCapacity) {
                purgeStaleEntries(now);
                while (ipRequestLog.size() >= maxCapacity) {
                    Iterator<String> it = ipRequestLog.keySet().iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    } else {
                        break;
                    }
                }
            }

            Deque<Instant> timestamps = ipRequestLog.computeIfAbsent(key, k -> new ArrayDeque<>());

            // Evict timestamps outside the sliding window
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= maxRequests) {
                Instant earliest = timestamps.peekFirst();
                long retryAfter = earliest != null ? Math.max(1, Duration.between(windowStart, earliest).toSeconds()) : windowSeconds;
                throw new RateLimitException(errorMessage, retryAfter > 0 ? retryAfter : windowSeconds);
            }

            timestamps.addLast(now);
        }
    }

    /**
     * Purges entries whose recorded timestamps have all expired.
     */
    private void purgeStaleEntries(Instant now) {
        Iterator<Map.Entry<String, Deque<Instant>>> iterator = ipRequestLog.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Deque<Instant>> entry = iterator.next();
            Deque<Instant> deque = entry.getValue();
            // Remove timestamps older than 1 hour (the longest window in
            // use: the hourly extraction caps). Purging sooner would
            // silently forgive hourly-bucket history under memory pressure.
            Instant oldestRetainable = now.minusSeconds(3600);
            while (!deque.isEmpty() && deque.peekFirst().isBefore(oldestRetainable)) {
                deque.pollFirst();
            }
            if (deque.isEmpty()) {
                iterator.remove();
            }
        }
    }

    /**
     * Returns current number of tracked IP / client keys (for testing and metrics).
     */
    public int getTrackedKeyCount() {
        synchronized (lock) {
            return ipRequestLog.size();
        }
    }

    /**
     * Resets all tracked rate-limiting state.
     */
    public void reset() {
        synchronized (lock) {
            ipRequestLog.clear();
        }
    }
}
