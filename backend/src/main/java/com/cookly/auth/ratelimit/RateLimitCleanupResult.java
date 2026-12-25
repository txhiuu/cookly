package com.cookly.auth.ratelimit;

import java.util.Objects;

/**
 * Summary of an expired-bucket batch cleanup execution.
 */
public record RateLimitCleanupResult(
        RateLimitCleanupOutcome outcome,
        long deletedCount,
        int batchesExecuted,
        boolean lockAcquired
) {

    public RateLimitCleanupResult {
        Objects.requireNonNull(outcome, "outcome must not be null");
        if (deletedCount < 0L) {
            throw new IllegalArgumentException("deletedCount must not be negative");
        }
        if (batchesExecuted < 0) {
            throw new IllegalArgumentException("batchesExecuted must not be negative");
        }
    }

    public static RateLimitCleanupResult disabled() {
        return new RateLimitCleanupResult(RateLimitCleanupOutcome.DISABLED, 0L, 0, false);
    }

    public static RateLimitCleanupResult skippedLockContention() {
        return new RateLimitCleanupResult(RateLimitCleanupOutcome.SKIPPED_LOCK_CONTENTION, 0L, 0, false);
    }
}
