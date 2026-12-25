package com.cookly.auth.ratelimit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Result of checking and optionally consuming a token bucket for an operation.
 */
public record RateLimitDecision(
        boolean allowed,
        boolean degradedFailOpen,
        String policyName,
        BigDecimal remainingTokens,
        long remainingWholeTokens,
        Duration retryAfter,
        Instant evaluatedAt,
        Instant expiresAt
) {

    public RateLimitDecision {
        Objects.requireNonNull(policyName, "policyName must not be null");
        remainingTokens = remainingTokens == null
                ? BigDecimal.ZERO
                : remainingTokens.max(BigDecimal.ZERO);
        if (remainingWholeTokens < 0) {
            remainingWholeTokens = 0L;
        }
        retryAfter = retryAfter == null || retryAfter.isNegative() ? Duration.ZERO : retryAfter;
    }

    public static RateLimitDecision allowed(
            String policyName,
            BigDecimal remainingTokens,
            Instant evaluatedAt,
            Instant expiresAt
    ) {
        BigDecimal normalized = normalizeRemaining(remainingTokens);
        return new RateLimitDecision(
                true,
                false,
                policyName,
                normalized,
                toWholeTokens(normalized),
                Duration.ZERO,
                evaluatedAt,
                expiresAt
        );
    }

    public static RateLimitDecision denied(
            String policyName,
            BigDecimal remainingTokens,
            Duration retryAfter,
            Instant evaluatedAt,
            Instant expiresAt
    ) {
        BigDecimal normalized = normalizeRemaining(remainingTokens);
        Duration effectiveRetry = (retryAfter == null || retryAfter.isZero() || retryAfter.isNegative())
                ? Duration.ofMillis(1L)
                : retryAfter;
        return new RateLimitDecision(
                false,
                false,
                policyName,
                normalized,
                toWholeTokens(normalized),
                effectiveRetry,
                evaluatedAt,
                expiresAt
        );
    }

    public static RateLimitDecision disabledBypass(RateLimitPolicy policy) {
        return new RateLimitDecision(
                true,
                false,
                policy.policyName(),
                policy.capacity(),
                toWholeTokens(policy.capacity()),
                Duration.ZERO,
                null,
                null
        );
    }

    public static RateLimitDecision failOpenBypass(RateLimitPolicy policy) {
        return new RateLimitDecision(
                true,
                true,
                policy.policyName(),
                BigDecimal.ZERO,
                0L,
                Duration.ZERO,
                null,
                null
        );
    }

    public long retryAfterSecondsCeil() {
        if (allowed || retryAfter.isZero() || retryAfter.isNegative()) {
            return 0L;
        }
        long seconds = retryAfter.getSeconds();
        if (retryAfter.getNano() > 0) {
            seconds++;
        }
        return Math.max(1L, seconds);
    }

    public static Duration calculateRetryAfter(
            BigDecimal availableTokens,
            RateLimitPolicy policy,
            Instant blockedUntil,
            Instant evaluatedAt
    ) {
        long refillWaitMs = 0L;
        if (availableTokens.compareTo(policy.cost()) < 0) {
            BigDecimal deficit = policy.cost().subtract(availableTokens);
            refillWaitMs = deficit
                    .divide(policy.refillRatePerSecond(), 9, RoundingMode.CEILING)
                    .multiply(BigDecimal.valueOf(1000L))
                    .setScale(0, RoundingMode.CEILING)
                    .longValueExact();
        }
        long cooldownWaitMs = 0L;
        if (blockedUntil != null && evaluatedAt != null && blockedUntil.isAfter(evaluatedAt)) {
            cooldownWaitMs = Math.max(0L, Duration.between(evaluatedAt, blockedUntil).toMillis());
        }
        long retryMs = Math.max(1L, Math.max(refillWaitMs, cooldownWaitMs));
        return Duration.ofMillis(retryMs);
    }

    private static BigDecimal normalizeRemaining(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    private static long toWholeTokens(BigDecimal value) {
        return value.setScale(0, RoundingMode.FLOOR).longValueExact();
    }
}
