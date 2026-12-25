package com.cookly.auth.ratelimit;

import java.time.Duration;
import java.util.List;

/**
 * Coordinates pseudonymous bucket-key derivation, atomic PostgreSQL consumption, and failure policy.
 */
public interface RateLimitService {

    boolean isEnabled();

    RateLimitDecision checkAndConsume(RateLimitPolicy policy, RateLimitScope scope, String identifier);

    RateLimitDecision checkAndConsumeAll(RateLimitOperation operation, List<RateLimitCheckTarget> targets);

    /**
     * Acquires a cluster-wide alert emission gate inside PostgreSQL so abuse signal warnings
     * never flood logs across multiple backend instances.
     */
    default boolean tryAcquireAbuseAlertWindow(
            RateLimitPolicy signalPolicy,
            RateLimitScope scope,
            String identifier,
            Duration suppressionWindow
    ) {
        return true;
    }
}
