package com.cookly.auth.ratelimit;

/**
 * Outcome of a single distributed rate-limit cleanup tick.
 */
public enum RateLimitCleanupOutcome {
    CLEANED,
    NO_EXPIRED_BUCKETS,
    SKIPPED_LOCK_CONTENTION,
    DISABLED
}
