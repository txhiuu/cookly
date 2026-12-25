package com.cookly.auth.ratelimit;

/**
 * Storage unavailability behavior for rate-limited operations (ADR-024).
 */
public enum RateLimitFailureMode {
    FAIL_CLOSED,
    FAIL_OPEN
}
