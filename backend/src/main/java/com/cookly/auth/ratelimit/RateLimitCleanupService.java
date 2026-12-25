package com.cookly.auth.ratelimit;

/**
 * Coordinates bounded multi-instance cleanup of expired entries in {@code rate_limit_buckets}.
 */
public interface RateLimitCleanupService {

    RateLimitCleanupResult cleanExpiredBuckets();
}
