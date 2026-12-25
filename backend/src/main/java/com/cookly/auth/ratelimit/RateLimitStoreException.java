package com.cookly.auth.ratelimit;

/**
 * Thrown when the backing PostgreSQL rate-limit storage cannot complete an atomic operation.
 * Distinguished from input validation and configuration errors so Failure Policy degrades cleanly.
 */
public class RateLimitStoreException extends RuntimeException {

    public RateLimitStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
