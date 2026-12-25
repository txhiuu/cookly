package com.cookly.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an incoming authentication request exceeds configured distributed rate-limit thresholds.
 * Always produces HTTP 429 with a positive RFC 9110 integer Retry-After delay without exposing PII.
 */
public class TooManyRequestsException extends BusinessException {

    public static final String DEFAULT_ERROR_CODE = "RATE_LIMIT_EXCEEDED";
    public static final String DEFAULT_MESSAGE = "Too many requests. Please try again later.";

    private final long retryAfterSeconds;

    public TooManyRequestsException(long retryAfterSeconds) {
        this(DEFAULT_ERROR_CODE, DEFAULT_MESSAGE, retryAfterSeconds);
    }

    public TooManyRequestsException(String errorCode, String message, long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, errorCode, message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
