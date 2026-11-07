package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ClientIpRateLimiter {

    private static final int MAX_REQUESTS_PER_WINDOW = 10;
    private static final long WINDOW_SECONDS = 600; // 10 minutes

    private final Map<String, Deque<Instant>> ipRequestLog = new ConcurrentHashMap<>();

    public void checkIpRateLimit(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return;
        }

        Instant now = Instant.now();
        Instant windowStart = now.minusSeconds(WINDOW_SECONDS);

        Deque<Instant> timestamps = ipRequestLog.computeIfAbsent(ipAddress, k -> new ArrayDeque<>());

        synchronized (timestamps) {
            // Evict timestamps older than 10 minutes
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= MAX_REQUESTS_PER_WINDOW) {
                throw new RateLimitException("Too many password reset requests from this IP address. Please try again later.");
            }

            timestamps.addLast(now);
        }
    }

    // For testing purposes
    public void reset() {
        ipRequestLog.clear();
    }
}

