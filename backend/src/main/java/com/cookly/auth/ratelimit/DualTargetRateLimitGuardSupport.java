package com.cookly.auth.ratelimit;

import com.cookly.auth.security.ClientIpResolver;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.common.util.NormalizationUtils;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Reusable dual-bucket ({@code USER} + {@code IP}) PostgreSQL rate-limit enforcer and metric recorder
 * shared cleanly by module guards (Community, Content Reporting).
 */
@Component
public class DualTargetRateLimitGuardSupport {

    private static final Logger log = LoggerFactory.getLogger(DualTargetRateLimitGuardSupport.class);

    private final RateLimitService rateLimitService;
    private final ClientIpResolver clientIpResolver;
    private final MeterRegistry meterRegistry;

    public DualTargetRateLimitGuardSupport(
            RateLimitService rateLimitService,
            ClientIpResolver clientIpResolver,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.rateLimitService = Objects.requireNonNull(rateLimitService, "rateLimitService must not be null");
        this.clientIpResolver = Objects.requireNonNull(clientIpResolver, "clientIpResolver must not be null");
        this.meterRegistry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
    }

    public void guardUserAndIp(
            RateLimitOperation operation,
            RateLimitPolicy userPolicy,
            UUID userId,
            RateLimitPolicy ipPolicy,
            HttpServletRequest request,
            String metricName
    ) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        Objects.requireNonNull(operation, "operation must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
        String clientIp = NormalizationUtils.trimToNull(clientIpResolver.resolveClientIp(request));
        if (clientIp == null) {
            throw new IllegalStateException("Resolved client IP address must not be blank");
        }

        final RateLimitDecision decision;
        try {
            decision = rateLimitService.checkAndConsumeAll(
                    operation,
                    List.of(
                            new RateLimitCheckTarget(userPolicy, RateLimitScope.USER, userId.toString()),
                            new RateLimitCheckTarget(ipPolicy, RateLimitScope.IP, clientIp)
                    )
            );
        } catch (ServiceUnavailableException ex) {
            recordMetric(metricName, operation, "error_fail_closed");
            throw ex;
        }

        String outcome = decision.degradedFailOpen()
                ? "degraded_fail_open"
                : (decision.allowed() ? "allowed" : "denied");
        recordMetric(metricName, operation, outcome);

        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSecondsCeil());
        }
    }

    private void recordMetric(String metricName, RateLimitOperation operation, String outcome) {
        if (meterRegistry == null || metricName == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    metricName,
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", outcome
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record rate-limit metric {}: {}", metricName, ex.getMessage());
        }
    }
}
