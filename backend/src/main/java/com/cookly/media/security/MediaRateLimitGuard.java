package com.cookly.media.security;

import com.cookly.auth.ratelimit.RateLimitCheckTarget;
import com.cookly.auth.ratelimit.RateLimitDecision;
import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.ratelimit.RateLimitScope;
import com.cookly.auth.ratelimit.RateLimitService;
import com.cookly.auth.security.ClientIpResolver;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.Policies;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.common.util.NormalizationUtils;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Reuses the distributed PostgreSQL Token Bucket rate limiter (WP04-E2) for authenticated media uploads
 * with independent per-USER and per-IP HMAC-hashed buckets.
 */
@Component
public class MediaRateLimitGuard {

    private static final Logger log = LoggerFactory.getLogger(MediaRateLimitGuard.class);

    private final RateLimitService rateLimitService;
    private final RateLimitProperties properties;
    private final ClientIpResolver clientIpResolver;
    private final MeterRegistry meterRegistry;

    public MediaRateLimitGuard(
            RateLimitService rateLimitService,
            RateLimitProperties properties,
            ClientIpResolver clientIpResolver
    ) {
        this(rateLimitService, properties, clientIpResolver, null);
    }

    @Autowired
    public MediaRateLimitGuard(
            RateLimitService rateLimitService,
            RateLimitProperties properties,
            ClientIpResolver clientIpResolver,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.rateLimitService = Objects.requireNonNull(rateLimitService, "rateLimitService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clientIpResolver = Objects.requireNonNull(clientIpResolver, "clientIpResolver must not be null");
        this.meterRegistry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
    }

    public void guardUpload(UUID userId, HttpServletRequest request) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        Objects.requireNonNull(userId, "userId must not be null");
        String clientIp = requireClientIp(request);
        Policies policies = properties.getPolicies();

        final RateLimitDecision decision;
        try {
            decision = rateLimitService.checkAndConsumeAll(
                    RateLimitOperation.MEDIA_UPLOAD,
                    List.of(
                            new RateLimitCheckTarget(
                                    policies.toMediaUploadUserPolicy(),
                                    RateLimitScope.USER,
                                    userId.toString()
                            ),
                            new RateLimitCheckTarget(
                                    policies.toMediaUploadIpPolicy(),
                                    RateLimitScope.IP,
                                    clientIp
                            )
                    )
            );
        } catch (ServiceUnavailableException ex) {
            recordFailClosedMetric(RateLimitOperation.MEDIA_UPLOAD);
            throw ex;
        }
        recordDecisionMetric(RateLimitOperation.MEDIA_UPLOAD, decision);
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSecondsCeil());
        }
    }

    private String requireClientIp(HttpServletRequest request) {
        String resolved = NormalizationUtils.trimToNull(clientIpResolver.resolveClientIp(request));
        if (resolved == null) {
            throw new IllegalStateException("Resolved client IP address must not be blank");
        }
        return resolved;
    }

    private void recordFailClosedMetric(RateLimitOperation operation) {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.media.rate_limit.decisions",
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", "error_fail_closed"
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record media rate-limit metric: {}", ex.getMessage());
        }
    }

    private void recordDecisionMetric(RateLimitOperation operation, RateLimitDecision decision) {
        if (meterRegistry == null || decision == null) {
            return;
        }
        String outcome = decision.degradedFailOpen()
                ? "degraded_fail_open"
                : (decision.allowed() ? "allowed" : "denied");
        try {
            meterRegistry.counter(
                    "cookly.media.rate_limit.decisions",
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", outcome
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record media rate-limit metric: {}", ex.getMessage());
        }
    }
}
