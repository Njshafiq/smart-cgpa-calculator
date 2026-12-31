package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Progressive, temporary login throttling scoped to an (account, IP) pair.
 *
 * Deliberately NOT a permanent account lockout and NOT per-IP alone:
 *  - Pair-scoping means an attacker guessing from their own connection
 *    cannot lock the real student out from home/college (different IP),
 *    and a whole college-WiFi NAT is never blocked because one account
 *    was mistyped -- only that account from that shared address waits,
 *    and only briefly.
 *  - After {@value #FAILURES_BEFORE_COOLDOWN} failures the pair waits
 *    1 minute; each further failure doubles the wait (2, 4, 8 minutes)
 *    up to a {@value #MAX_COOLDOWN_SECONDS}-second cap. It always
 *    expires on its own -- there is no state a student can get stuck in.
 *  - A successful sign-in clears the pair immediately, and failures
 *    older than the window are forgotten, so a few typos in the morning
 *    never combine with a few in the evening.
 *  - Failures are recorded for unknown emails too (keyed by the
 *    submitted address), so throttling reveals nothing about whether
 *    the account exists; the invalid-credentials message is unchanged.
 *
 * In-memory only, like the other rate limiters: a restart forgives
 * everyone, which is the friendly failure mode for this app.
 */
@Component
public class LoginAttemptLimiter {

    static final int FAILURES_BEFORE_COOLDOWN = 5;
    static final long BASE_COOLDOWN_SECONDS = 60;
    static final long MAX_COOLDOWN_SECONDS = 15 * 60;
    static final long FAILURE_WINDOW_SECONDS = 15 * 60;
    private static final int MAX_TRACKED_PAIRS = 10_000;

    private static final class Attempts {
        int failures;
        Instant lastFailureAt;
        Instant cooldownUntil;
    }

    private final Clock clock;
    private final Object lock = new Object();
    // Access-ordered so the eldest (least recently touched) pair is
    // evicted first when the bound is reached.
    private final Map<String, Attempts> attemptsByPair = new LinkedHashMap<>(128, 0.75f, true);

    public LoginAttemptLimiter() {
        this(Clock.systemUTC());
    }

    LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Throws a friendly 429 (with Retry-After) while this account+IP pair
     * is in a cooldown. Called before the password is checked, so even a
     * correct password waits out the short cooldown from that address --
     * the message says exactly how long and offers the reset path.
     */
    public void checkNotInCooldown(String email, String clientIp) {
        String key = key(email, clientIp);
        Instant now = clock.instant();
        synchronized (lock) {
            Attempts attempts = attemptsByPair.get(key);
            if (attempts == null || attempts.cooldownUntil == null) {
                return;
            }
            if (now.isBefore(attempts.cooldownUntil)) {
                long waitSeconds = Math.max(1, Duration.between(now, attempts.cooldownUntil).toSeconds());
                throw new RateLimitException(
                        "Too many incorrect sign-in attempts. Please wait about "
                                + friendlyWait(waitSeconds)
                                + " and try again, or use \"Forgot password\" to reset it.",
                        waitSeconds);
            }
        }
    }

    /** Records one failed attempt and starts/extends the cooldown if due. */
    public void recordFailure(String email, String clientIp) {
        String key = key(email, clientIp);
        Instant now = clock.instant();
        synchronized (lock) {
            Attempts attempts = attemptsByPair.get(key);
            if (attempts == null) {
                evictIfFull();
                attempts = new Attempts();
                attemptsByPair.put(key, attempts);
            }
            // Forget stale failures so spaced-out typos never add up.
            boolean cooldownActive = attempts.cooldownUntil != null && now.isBefore(attempts.cooldownUntil);
            if (!cooldownActive && attempts.lastFailureAt != null
                    && attempts.lastFailureAt.isBefore(now.minusSeconds(FAILURE_WINDOW_SECONDS))) {
                attempts.failures = 0;
                attempts.cooldownUntil = null;
            }
            attempts.failures++;
            attempts.lastFailureAt = now;
            if (attempts.failures >= FAILURES_BEFORE_COOLDOWN) {
                long cooldown = cooldownSecondsFor(attempts.failures);
                attempts.cooldownUntil = now.plusSeconds(cooldown);
            }
        }
    }

    /** A successful sign-in forgives the pair completely. */
    public void recordSuccess(String email, String clientIp) {
        synchronized (lock) {
            attemptsByPair.remove(key(email, clientIp));
        }
    }

    /** Clears all tracked pairs (tests; a restart has the same effect). */
    public void reset() {
        synchronized (lock) {
            attemptsByPair.clear();
        }
    }

    /** Test/metrics hook: number of pairs currently tracked. */
    int getTrackedPairCount() {
        synchronized (lock) {
            return attemptsByPair.size();
        }
    }

    /** 5th failure -> 60s, then doubling per extra failure, capped at 15 min. */
    static long cooldownSecondsFor(int failures) {
        int stepsBeyondThreshold = Math.max(0, failures - FAILURES_BEFORE_COOLDOWN);
        long cooldown = BASE_COOLDOWN_SECONDS << Math.min(stepsBeyondThreshold, 10);
        return Math.min(cooldown, MAX_COOLDOWN_SECONDS);
    }

    private static String friendlyWait(long waitSeconds) {
        if (waitSeconds < 90) {
            return waitSeconds + " seconds";
        }
        long minutes = (waitSeconds + 59) / 60;
        return minutes + (minutes == 1 ? " minute" : " minutes");
    }

    private static String key(String email, String clientIp) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String ip = clientIp == null || clientIp.isBlank() ? "UNKNOWN_IP" : clientIp.trim();
        return normalizedEmail + "|" + ip;
    }

    private void evictIfFull() {
        while (attemptsByPair.size() >= MAX_TRACKED_PAIRS) {
            Iterator<String> it = attemptsByPair.keySet().iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
    }
}
