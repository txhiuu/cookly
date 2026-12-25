package com.cookly.auth.ratelimit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable validated Token Bucket rate-limit policy contract.
 * Enforces positive finite capacity, refill rate, valid cost <= capacity, positive TTL, and non-negative cooldown.
 */
public record RateLimitPolicy(
        String policyName,
        int policyVersion,
        RateLimitOperation operation,
        BigDecimal capacity,
        BigDecimal refillRatePerSecond,
        BigDecimal cost,
        Duration ttl,
        Duration cooldown
) {

    public static final int SCALE = 6;
    private static final BigDecimal MAX_CAPACITY = new BigDecimal("1000000.000000");
    private static final BigDecimal MAX_REFILL_RATE = new BigDecimal("1000000.000000");
    private static final Duration MAX_TTL = Duration.ofDays(30);
    private static final Duration MAX_COOLDOWN = Duration.ofDays(7);
    private static final Pattern POLICY_NAME_PATTERN = Pattern.compile("^[A-Z0-9_:-]{1,64}$");

    public RateLimitPolicy {
        if (policyName == null || !POLICY_NAME_PATTERN.matcher(policyName).matches()) {
            throw new IllegalArgumentException(
                    "policyName must match ^[A-Z0-9_:-]{1,64}$"
            );
        }
        if (policyVersion < 1) {
            throw new IllegalArgumentException("policyVersion must be at least 1");
        }
        Objects.requireNonNull(operation, "operation must not be null");
        capacity = normalizePositiveDecimal("capacity", capacity, MAX_CAPACITY);
        refillRatePerSecond = normalizePositiveDecimal("refillRatePerSecond", refillRatePerSecond, MAX_REFILL_RATE);
        cost = normalizePositiveDecimal("cost", cost, capacity);

        if (ttl == null || ttl.isZero() || ttl.isNegative() || ttl.compareTo(MAX_TTL) > 0) {
            throw new IllegalArgumentException("ttl must be positive and at most 30 days");
        }
        if (cooldown == null || cooldown.isNegative() || cooldown.compareTo(MAX_COOLDOWN) > 0) {
            throw new IllegalArgumentException("cooldown must be non-negative and at most 7 days");
        }
    }

    public static RateLimitPolicy of(
            String policyName,
            int policyVersion,
            RateLimitOperation operation,
            double capacity,
            double refillRatePerSecond,
            double cost,
            Duration ttl,
            Duration cooldown
    ) {
        return new RateLimitPolicy(
                policyName,
                policyVersion,
                operation,
                finiteDecimal("capacity", capacity),
                finiteDecimal("refillRatePerSecond", refillRatePerSecond),
                finiteDecimal("cost", cost),
                ttl,
                cooldown
        );
    }

    public long ttlSecondsRoundedUp() {
        long seconds = ttl.getSeconds();
        if (ttl.getNano() > 0) {
            seconds = Math.addExact(seconds, 1L);
        }
        return Math.max(1L, seconds);
    }

    public long cooldownMillis() {
        return cooldown.toMillis();
    }

    private static BigDecimal finiteDecimal(String fieldName, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be a finite number");
        }
        return BigDecimal.valueOf(value);
    }

    private static BigDecimal normalizePositiveDecimal(String fieldName, BigDecimal value, BigDecimal upperBound) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " must not be null");
        }
        BigDecimal scaled = value.setScale(SCALE, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(fieldName + " must be positive");
        }
        if (scaled.compareTo(upperBound) > 0) {
            throw new IllegalArgumentException(fieldName + " exceeds maximum allowed bound");
        }
        return scaled;
    }
}
