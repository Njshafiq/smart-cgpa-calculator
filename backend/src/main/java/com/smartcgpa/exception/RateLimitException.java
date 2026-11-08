package com.smartcgpa.exception;

public class RateLimitException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitException(String message) {
        this(message, 60);
    }

    public RateLimitException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds > 0 ? retryAfterSeconds : 60;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
