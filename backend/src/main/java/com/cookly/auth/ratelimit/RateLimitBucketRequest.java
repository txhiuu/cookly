package com.cookly.auth.ratelimit;

import java.util.Objects;

/**
 * Storage-level bucket consumption tuple executed atomically by {@link RateLimitStore#consumeAll}.
 */
public record RateLimitBucketRequest(
        String storageBucketKey,
        RateLimitPolicy policy
) {
    public RateLimitBucketRequest {
        if (storageBucketKey == null || storageBucketKey.isBlank()) {
            throw new IllegalArgumentException("storageBucketKey must not be blank");
        }
        Objects.requireNonNull(policy, "policy must not be null");
    }
}
