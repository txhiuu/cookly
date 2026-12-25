package com.cookly.auth.ratelimit;

/**
 * Derives pseudonymous HMAC-SHA256 rate-limit bucket identifiers so raw emails/IPs are never persisted.
 */
public interface RateLimitKeyGenerator {

    /**
     * Derives a scoped pseudonymous digest using {@code HMAC-SHA256(RATE_LIMIT_HMAC_SECRET, scope + ":" + normalizedKey)}.
     */
    String deriveScopedKey(RateLimitScope scope, String identifier);

    /**
     * Combines policy name with the scoped pseudonymous digest to produce a PostgreSQL primary key.
     */
    String deriveStorageBucketKey(RateLimitPolicy policy, RateLimitScope scope, String identifier);
}
