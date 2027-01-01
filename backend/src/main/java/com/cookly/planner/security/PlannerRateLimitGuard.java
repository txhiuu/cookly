package com.cookly.planner.security;

import com.cookly.auth.ratelimit.DualTargetRateLimitGuardSupport;
import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.security.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Distributed PostgreSQL Token Bucket rate-limit guard protecting Meal Planner & Shopping List writes.
 */
@Component
public class PlannerRateLimitGuard {

    private static final String METRIC_NAME = "cookly.planner.rate_limit";

    private final DualTargetRateLimitGuardSupport guardSupport;
    private final RateLimitProperties properties;

    public PlannerRateLimitGuard(
            DualTargetRateLimitGuardSupport guardSupport,
            RateLimitProperties properties
    ) {
        this.guardSupport = Objects.requireNonNull(guardSupport, "guardSupport must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public void guardPlannerWrite(UUID userId, HttpServletRequest request) {
        RateLimitProperties.Policies policies = properties.getPolicies();
        guardSupport.guardUserAndIp(
                RateLimitOperation.PLANNER_WRITE,
                policies.toPlannerWriteUserPolicy(),
                userId,
                policies.toPlannerWriteIpPolicy(),
                request,
                METRIC_NAME
        );
    }
}
