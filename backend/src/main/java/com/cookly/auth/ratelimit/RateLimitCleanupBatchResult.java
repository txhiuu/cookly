package com.cookly.auth.ratelimit;

/**
 * Result of executing one bounded PostgreSQL cleanup batch protected by an advisory lock.
 */
public record RateLimitCleanupBatchResult(
        boolean lockAcquired,
        int deletedRows
) {

    public RateLimitCleanupBatchResult {
        if (deletedRows < 0) {
            throw new IllegalArgumentException("deletedRows must not be negative");
        }
    }
}
