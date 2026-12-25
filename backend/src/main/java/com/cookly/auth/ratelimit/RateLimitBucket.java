package com.cookly.auth.ratelimit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable domain representation of a Token Bucket entry with deterministic linear refill math.
 */
public record RateLimitBucket(
        String storageBucketKey,
        String policyName,
        int policyVersion,
        BigDecimal capacity,
        BigDecimal refillRatePerSecond,
        BigDecimal tokens,
        Instant lastRefilledAt,
        Instant blockedUntil,
        Instant expiresAt
) {

    private static final BigDecimal BILLION = BigDecimal.valueOf(1_000_000_000L);

    public RateLimitBucket {
        Objects.requireNonNull(storageBucketKey, "storageBucketKey must not be null");
        Objects.requireNonNull(policyName, "policyName must not be null");
        Objects.requireNonNull(capacity, "capacity must not be null");
        Objects.requireNonNull(refillRatePerSecond, "refillRatePerSecond must not be null");
        Objects.requireNonNull(tokens, "tokens must not be null");
        Objects.requireNonNull(lastRefilledAt, "lastRefilledAt must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    public boolean matchesPolicy(RateLimitPolicy policy) {
        return policyName.equals(policy.policyName())
                && policyVersion == policy.policyVersion()
                && capacity.compareTo(policy.capacity()) == 0
                && refillRatePerSecond.compareTo(policy.refillRatePerSecond()) == 0;
    }

    public boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isBlockedAt(Instant now) {
        return blockedUntil != null && blockedUntil.isAfter(now);
    }

    /**
     * Computes linearly accrued available tokens clamped strictly within [0, capacity] at {@code now}.
     */
    public BigDecimal calculateAvailableTokens(Instant now) {
        if (!now.isAfter(lastRefilledAt)) {
            return tokens.min(capacity).max(BigDecimal.ZERO);
        }
        Duration elapsed = Duration.between(lastRefilledAt, now);
        BigDecimal elapsedSeconds = BigDecimal.valueOf(elapsed.getSeconds())
                .add(BigDecimal.valueOf(elapsed.getNano()).divide(BILLION, 9, RoundingMode.DOWN));
        BigDecimal accrued = elapsedSeconds.multiply(refillRatePerSecond);
        return tokens.add(accrued)
                .min(capacity)
                .max(BigDecimal.ZERO)
                .setScale(RateLimitPolicy.SCALE, RoundingMode.DOWN);
    }

    /**
     * Applies a deterministic Token Bucket transition for unit/model verification.
     * Denied requests preserve tokens and lastRefilledAt so continuous attacker traffic cannot stall refill.
     */
    public ConsumptionOutcome simulateConsume(RateLimitPolicy policy, Instant now) {
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(now, "now must not be null");

        if (!matchesPolicy(policy) || isExpiredAt(now)) {
            BigDecimal nextTokens = policy.capacity().subtract(policy.cost()).max(BigDecimal.ZERO);
            Instant nextExpires = now.plus(policy.ttl());
            RateLimitBucket resetBucket = new RateLimitBucket(
                    storageBucketKey,
                    policy.policyName(),
                    policy.policyVersion(),
                    policy.capacity(),
                    policy.refillRatePerSecond(),
                    nextTokens,
                    now,
                    null,
                    nextExpires
            );
            return new ConsumptionOutcome(
                    resetBucket,
                    RateLimitDecision.allowed(policy.policyName(), nextTokens, now, nextExpires)
            );
        }

        BigDecimal available = calculateAvailableTokens(now);
        boolean blocked = isBlockedAt(now);
        if (!blocked && available.compareTo(policy.cost()) >= 0) {
            BigDecimal remaining = available.subtract(policy.cost())
                    .min(policy.capacity())
                    .max(BigDecimal.ZERO)
                    .setScale(RateLimitPolicy.SCALE, RoundingMode.HALF_UP);
            Instant nextExpires = now.plus(policy.ttl());
            RateLimitBucket updated = new RateLimitBucket(
                    storageBucketKey,
                    policyName,
                    policyVersion,
                    capacity,
                    refillRatePerSecond,
                    remaining,
                    now,
                    null,
                    nextExpires
            );
            return new ConsumptionOutcome(
                    updated,
                    RateLimitDecision.allowed(policy.policyName(), remaining, now, nextExpires)
            );
        }

        Instant nextBlockedUntil = blockedUntil;
        Instant nextExpires = expiresAt;
        if (!blocked && !policy.cooldown().isZero()) {
            nextBlockedUntil = now.plus(policy.cooldown());
            if (nextBlockedUntil.isAfter(nextExpires)) {
                nextExpires = nextBlockedUntil;
            }
        }

        Duration retryAfter = RateLimitDecision.calculateRetryAfter(available, policy, nextBlockedUntil, now);

        RateLimitBucket preserved = new RateLimitBucket(
                storageBucketKey,
                policyName,
                policyVersion,
                capacity,
                refillRatePerSecond,
                tokens,
                lastRefilledAt,
                nextBlockedUntil,
                nextExpires
        );
        return new ConsumptionOutcome(
                preserved,
                RateLimitDecision.denied(policy.policyName(), available, retryAfter, now, nextExpires)
        );
    }

    public record ConsumptionOutcome(RateLimitBucket bucket, RateLimitDecision decision) {
    }
}
