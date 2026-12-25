package com.cookly.auth.ratelimit;

import java.util.Objects;

/**
 * Service-level rate limit target identifying a policy, identity scope, and unhashed input value.
 */
public record RateLimitCheckTarget(
        RateLimitPolicy policy,
        RateLimitScope scope,
        String identifier
) {
    public RateLimitCheckTarget {
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException("Rate limit identifier must not be blank");
        }
    }
}
