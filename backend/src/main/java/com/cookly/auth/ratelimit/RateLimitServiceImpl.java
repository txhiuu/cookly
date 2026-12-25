package com.cookly.auth.ratelimit;

import com.cookly.auth.security.RateLimitProperties;
import com.cookly.common.exception.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies {@link RateLimitOperation} fail-closed / fail-open resilience over {@link RateLimitStore}.
 * Never logs raw identifiers, derived bucket keys, or HMAC secrets.
 */
@Service
public class RateLimitServiceImpl implements RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitServiceImpl.class);

    public static final String ERROR_CODE_RATE_LIMITER_UNAVAILABLE = "RATE_LIMITER_UNAVAILABLE";
    private static final BigDecimal ALERT_GATE_REFILL_RATE = new BigDecimal("0.000001");
    private static final int MAX_POLICY_NAME_LENGTH = 64;

    private final RateLimitProperties properties;
    private final RateLimitKeyGenerator keyGenerator;
    private final RateLimitStore rateLimitStore;

    public RateLimitServiceImpl(
            RateLimitProperties properties,
            RateLimitKeyGenerator keyGenerator,
            RateLimitStore rateLimitStore
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.keyGenerator = Objects.requireNonNull(keyGenerator, "keyGenerator must not be null");
        this.rateLimitStore = Objects.requireNonNull(rateLimitStore, "rateLimitStore must not be null");
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    @Override
    public RateLimitDecision checkAndConsume(RateLimitPolicy policy, RateLimitScope scope, String identifier) {
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException("Rate limit identifier must not be blank");
        }

        if (!properties.isEnabled()) {
            return RateLimitDecision.disabledBypass(policy);
        }

        String storageBucketKey = keyGenerator.deriveStorageBucketKey(policy, scope, identifier);
        try {
            return rateLimitStore.consume(storageBucketKey, policy);
        } catch (RateLimitStoreException ex) {
            return handleStoreFailure(policy.operation(), policy.policyName(), ex);
        }
    }

    @Override
    public RateLimitDecision checkAndConsumeAll(RateLimitOperation operation, List<RateLimitCheckTarget> targets) {
        Objects.requireNonNull(operation, "operation must not be null");
        if (targets == null || targets.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        for (RateLimitCheckTarget target : targets) {
            Objects.requireNonNull(target, "target must not be null");
            if (target.policy().operation() != operation) {
                throw new IllegalArgumentException("Every rate-limit policy in batch must match operation " + operation);
            }
        }

        if (!properties.isEnabled()) {
            return RateLimitDecision.disabledBypass(targets.get(0).policy());
        }

        if (targets.size() == 1) {
            RateLimitCheckTarget single = targets.get(0);
            return checkAndConsume(single.policy(), single.scope(), single.identifier());
        }

        List<RateLimitBucketRequest> bucketRequests = new ArrayList<>(targets.size());
        for (RateLimitCheckTarget target : targets) {
            String key = keyGenerator.deriveStorageBucketKey(target.policy(), target.scope(), target.identifier());
            bucketRequests.add(new RateLimitBucketRequest(key, target.policy()));
        }

        try {
            return rateLimitStore.consumeAll(bucketRequests);
        } catch (RateLimitStoreException ex) {
            return handleStoreFailure(operation, targets.get(0).policy().policyName(), ex);
        }
    }

    @Override
    public boolean tryAcquireAbuseAlertWindow(
            RateLimitPolicy signalPolicy,
            RateLimitScope scope,
            String identifier,
            Duration suppressionWindow
    ) {
        Objects.requireNonNull(signalPolicy, "signalPolicy must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException("Alert suppression identifier must not be blank");
        }
        if (!properties.isEnabled()) {
            return false;
        }
        if (suppressionWindow == null || suppressionWindow.isZero() || suppressionWindow.isNegative()) {
            return true;
        }

        // Shared cluster gate in rate_limit_buckets: refill 0.000001/s guarantees window resets purely via TTL expiry.
        RateLimitPolicy gatePolicy = new RateLimitPolicy(
                buildAlertGatePolicyName(signalPolicy.policyName()),
                signalPolicy.policyVersion(),
                signalPolicy.operation(),
                BigDecimal.ONE,
                ALERT_GATE_REFILL_RATE,
                BigDecimal.ONE,
                suppressionWindow,
                Duration.ZERO
        );
        String storageBucketKey = keyGenerator.deriveStorageBucketKey(gatePolicy, scope, identifier);
        try {
            RateLimitDecision gateDecision = rateLimitStore.consume(storageBucketKey, gatePolicy);
            return gateDecision.allowed();
        } catch (RateLimitStoreException ex) {
            // Suppression storage error must never break authentication or trigger cascading alert floods.
            log.debug(
                    "Distributed abuse alert suppression check degraded (operation={}, policy={})",
                    signalPolicy.operation(),
                    signalPolicy.policyName(),
                    ex
            );
            return false;
        }
    }

    private static String buildAlertGatePolicyName(String basePolicyName) {
        String candidate = "ALERT_" + basePolicyName;
        if (candidate.length() <= MAX_POLICY_NAME_LENGTH) {
            return candidate;
        }
        return candidate.substring(0, MAX_POLICY_NAME_LENGTH);
    }

    private RateLimitDecision handleStoreFailure(
            RateLimitOperation operation,
            String policyName,
            RateLimitStoreException ex
    ) {
        if (operation.getFailureMode() == RateLimitFailureMode.FAIL_CLOSED) {
            log.error(
                    "Rate limit storage unavailable for fail-closed operation={} policy={}",
                    operation,
                    policyName,
                    ex
            );
            throw new ServiceUnavailableException(
                    ERROR_CODE_RATE_LIMITER_UNAVAILABLE,
                    "Authentication protection service is temporarily unavailable"
            );
        }
        log.warn(
                "Rate limit storage unavailable; degrading fail-open for operation={} policy={}",
                operation,
                policyName,
                ex
        );
        return new RateLimitDecision(
                true,
                true,
                policyName,
                java.math.BigDecimal.ZERO,
                0L,
                java.time.Duration.ZERO,
                null,
                null
        );
    }
}
