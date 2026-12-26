package com.smartcgpa.service.vision;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Simple circuit breaker for vision AI provider calls.
 *
 * <p>Transitions: CLOSED → OPEN (after {@code failureThreshold} consecutive failures)
 * → HALF_OPEN (after {@code cooldownDuration}) → CLOSED (on success) or back to OPEN.</p>
 *
 * <p>Quota exhaustion (HTTP 429) immediately opens the circuit with a longer cooldown.</p>
 */
@Component
public class VisionCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(VisionCircuitBreaker.class);

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final AtomicReference<State> state = new AtomicReference<>(State.CLOSED);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private volatile Instant openedAt = Instant.MIN;

    private int failureThreshold = 3;
    private final Duration cooldownDuration;
    private final Duration quotaCooldownDuration;
    // Cooldown of the current OPEN episode. Previously tripOpen overwrote
    // cooldownDuration itself, so after one 429 every later failure also
    // used the quota cooldown (and vice versa the distinction was lost).
    private volatile Duration openedCooldown;

    public VisionCircuitBreaker() {
        this(3, Duration.ofSeconds(15), Duration.ofSeconds(60));
    }

    /** Constructor for testing with custom thresholds. */
    public VisionCircuitBreaker(int failureThreshold, Duration cooldownDuration, Duration quotaCooldownDuration) {
        this.failureThreshold = failureThreshold;
        this.cooldownDuration = cooldownDuration;
        this.quotaCooldownDuration = quotaCooldownDuration;
        this.openedCooldown = cooldownDuration;
    }

    /**
     * Whether the circuit allows a request attempt.
     */
    public boolean allowRequest() {
        State current = state.get();
        if (current == State.CLOSED) {
            return true;
        }
        if (current == State.OPEN) {
            if (Instant.now().isAfter(openedAt.plus(openedCooldown))) {
                if (state.compareAndSet(State.OPEN, State.HALF_OPEN)) {
                    log.info("Vision circuit breaker transitioning to HALF_OPEN (cooldown elapsed)");
                }
                return true;
            }
            return false;
        }
        // HALF_OPEN: allow exactly one probe request
        return true;
    }

    /**
     * Record a successful call. Resets the circuit to CLOSED.
     */
    public void recordSuccess() {
        consecutiveFailures.set(0);
        State prev = state.getAndSet(State.CLOSED);
        if (prev != State.CLOSED) {
            log.info("Vision circuit breaker CLOSED (success recorded)");
        }
    }

    /**
     * Record a general failure (timeout, server error, parse error).
     */
    public void recordFailure() {
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= failureThreshold || state.get() == State.HALF_OPEN) {
            tripOpen(cooldownDuration);
        }
    }

    /**
     * Record a quota exhaustion (HTTP 429). Immediately opens with a longer cooldown.
     */
    public void recordQuotaExhaustion() {
        consecutiveFailures.incrementAndGet();
        tripOpen(quotaCooldownDuration);
        log.warn("Vision circuit breaker OPEN due to quota exhaustion (429). Cooldown: {}", quotaCooldownDuration);
    }

    public State getState() {
        // Re-evaluate in case cooldown has elapsed
        if (state.get() == State.OPEN && Instant.now().isAfter(openedAt.plus(openedCooldown))) {
            state.compareAndSet(State.OPEN, State.HALF_OPEN);
        }
        return state.get();
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures.get();
    }

    /** Manually reset the circuit breaker (for testing). */
    public void reset() {
        state.set(State.CLOSED);
        consecutiveFailures.set(0);
        openedAt = Instant.MIN;
        openedCooldown = cooldownDuration;
    }

    private void tripOpen(Duration withCooldown) {
        this.openedCooldown = withCooldown;
        openedAt = Instant.now();
        state.set(State.OPEN);
        log.warn("Vision circuit breaker OPEN after {} consecutive failures. Cooldown: {}",
                consecutiveFailures.get(), withCooldown);
    }
}

