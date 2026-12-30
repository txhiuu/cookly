package com.cookly.recipeimport.security;

import com.cookly.auth.ratelimit.RateLimitCheckTarget;
import com.cookly.auth.ratelimit.RateLimitDecision;
import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.ratelimit.RateLimitPolicy;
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
 * Reuses the distributed PostgreSQL Token Bucket rate limiter to throttle CPU-intensive
 * ZIP/Excel preview parsing and heavy external/transactional import confirm execution.
 */
@Component
public class RecipeImportRateLimitGuard {

    private static final Logger log = LoggerFactory.getLogger(RecipeImportRateLimitGuard.class);

    private final RateLimitService rateLimitService;
    private final RateLimitProperties properties;
    private final ClientIpResolver clientIpResolver;
    private final MeterRegistry meterRegistry;

    public RecipeImportRateLimitGuard(
            RateLimitService rateLimitService,
            RateLimitProperties properties,
            ClientIpResolver clientIpResolver
    ) {
        this(rateLimitService, properties, clientIpResolver, null);
    }

    @Autowired
    public RecipeImportRateLimitGuard(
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

    public void guardPreview(UUID adminId, HttpServletRequest request) {
        Policies policies = properties.getPolicies();
        enforceUserAndIp(
                RateLimitOperation.IMPORT_PREVIEW,
                adminId,
                request,
                policies.toImportPreviewUserPolicy(),
                policies.toImportPreviewIpPolicy()
        );
    }

    public void guardConfirm(UUID adminId, HttpServletRequest request) {
        Policies policies = properties.getPolicies();
        enforceUserAndIp(
                RateLimitOperation.IMPORT_CONFIRM,
                adminId,
                request,
                policies.toImportConfirmUserPolicy(),
                policies.toImportConfirmIpPolicy()
        );
    }

    private void enforceUserAndIp(
            RateLimitOperation operation,
            UUID adminId,
            HttpServletRequest request,
            RateLimitPolicy userPolicy,
            RateLimitPolicy ipPolicy
    ) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        Objects.requireNonNull(adminId, "adminId must not be null");
        String clientIp = NormalizationUtils.trimToNull(clientIpResolver.resolveClientIp(request));
        if (clientIp == null) {
            throw new IllegalStateException("Resolved client IP address must not be blank");
        }

        final RateLimitDecision decision;
        try {
            decision = rateLimitService.checkAndConsumeAll(
                    operation,
                    List.of(
                            new RateLimitCheckTarget(userPolicy, RateLimitScope.USER, adminId.toString()),
                            new RateLimitCheckTarget(ipPolicy, RateLimitScope.IP, clientIp)
                    )
            );
        } catch (ServiceUnavailableException ex) {
            recordMetric(operation, "error_fail_closed");
            throw ex;
        }

        String outcome = decision.degradedFailOpen()
                ? "degraded_fail_open"
                : (decision.allowed() ? "allowed" : "denied");
        recordMetric(operation, outcome);
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSecondsCeil());
        }
    }

    private void recordMetric(RateLimitOperation operation, String outcome) {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.recipe_import.rate_limit.decisions",
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", outcome
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record recipe import rate-limit metric: {}", ex.getMessage());
        }
    }
}
