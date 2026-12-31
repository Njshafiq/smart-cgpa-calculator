package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Login throttling must slow guessing without ever locking a student out:
 * pair-scoped (account + IP), progressive, temporary, cleared by success.
 */
class LoginAttemptLimiterTest {

    private static final String EMAIL = "student@annauniv.edu";
    private static final String IP = "198.51.100.20";
    private static final String OTHER_IP = "198.51.100.21";

    /** Manually advanced clock so cooldown expiry needs no sleeping. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-31T00:00:00Z");

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private void fail(LoginAttemptLimiter limiter, String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(email, ip);
        }
    }

    @Test
    @DisplayName("A few typos never throttle: first 4 failures, next attempt still allowed")
    void fewTyposDoNotThrottle() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(new MutableClock());
        fail(limiter, EMAIL, IP, 4);
        assertDoesNotThrow(() -> limiter.checkNotInCooldown(EMAIL, IP));
    }

    @Test
    @DisplayName("After 5 failures the pair waits ~1 minute with a friendly message and Retry-After")
    void fifthFailureStartsShortCooldown() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(new MutableClock());
        fail(limiter, EMAIL, IP, 5);

        RateLimitException ex = assertThrows(RateLimitException.class,
                () -> limiter.checkNotInCooldown(EMAIL, IP));
        assertTrue(ex.getMessage().contains("wait about"), ex.getMessage());
        assertTrue(ex.getMessage().contains("Forgot password"), ex.getMessage());
        assertEquals(60, ex.getRetryAfterSeconds());
    }

    @Test
    @DisplayName("Pair-scoped: same account from another IP, and another account from same IP, are unaffected")
    void cooldownIsPairScopedNotAccountOrIpWide() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(new MutableClock());
        fail(limiter, EMAIL, IP, 5);

        // Attacker guessing from their IP cannot lock the student out elsewhere.
        assertDoesNotThrow(() -> limiter.checkNotInCooldown(EMAIL, OTHER_IP));
        // College-WiFi neighbours sharing the IP are not blocked either.
        assertDoesNotThrow(() -> limiter.checkNotInCooldown("neighbour@annauniv.edu", IP));
    }

    @Test
    @DisplayName("Temporary, never permanent: cooldown expires on its own")
    void cooldownExpires() {
        MutableClock clock = new MutableClock();
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
        fail(limiter, EMAIL, IP, 5);
        assertThrows(RateLimitException.class, () -> limiter.checkNotInCooldown(EMAIL, IP));

        clock.advanceSeconds(61);
        assertDoesNotThrow(() -> limiter.checkNotInCooldown(EMAIL, IP));
    }

    @Test
    @DisplayName("Progressive: further failures double the wait, capped at 15 minutes")
    void cooldownGrowsProgressivelyWithCap() {
        assertEquals(60, LoginAttemptLimiter.cooldownSecondsFor(5));
        assertEquals(120, LoginAttemptLimiter.cooldownSecondsFor(6));
        assertEquals(240, LoginAttemptLimiter.cooldownSecondsFor(7));
        assertEquals(480, LoginAttemptLimiter.cooldownSecondsFor(8));
        assertEquals(900, LoginAttemptLimiter.cooldownSecondsFor(9));
        assertEquals(900, LoginAttemptLimiter.cooldownSecondsFor(50));
    }

    @Test
    @DisplayName("Successful sign-in clears the pair completely")
    void successClearsFailures() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(new MutableClock());
        fail(limiter, EMAIL, IP, 5);
        limiter.recordSuccess(EMAIL, IP);
        assertDoesNotThrow(() -> limiter.checkNotInCooldown(EMAIL, IP));
        assertEquals(0, limiter.getTrackedPairCount());
    }

    @Test
    @DisplayName("Spaced-out typos are forgotten: failures older than the window do not add up")
    void staleFailuresAreForgotten() {
        MutableClock clock = new MutableClock();
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
        fail(limiter, EMAIL, IP, 4);
        clock.advanceSeconds(LoginAttemptLimiter.FAILURE_WINDOW_SECONDS + 1);
        fail(limiter, EMAIL, IP, 4);
        assertDoesNotThrow(() -> limiter.checkNotInCooldown(EMAIL, IP));
    }

    @Test
    @DisplayName("Email matching is case/space-insensitive, like the account lookup")
    void emailKeyIsNormalized() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(new MutableClock());
        fail(limiter, "  Student@AnnaUniv.EDU ", IP, 5);
        assertThrows(RateLimitException.class, () -> limiter.checkNotInCooldown(EMAIL, IP));
    }
}
