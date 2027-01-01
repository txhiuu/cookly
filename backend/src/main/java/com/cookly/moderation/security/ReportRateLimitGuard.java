package com.cookly.moderation.security;

import com.cookly.auth.ratelimit.DualTargetRateLimitGuardSupport;
import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.Policies;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Distributed PostgreSQL Token Bucket rate-limit guard for {@code POST /api/v1/reports}.
 */
@Component
public class ReportRateLimitGuard {

    private static final String METRIC_NAME = "cookly.report.rate_limit.decisions";

    private final DualTargetRateLimitGuardSupport support;
    private final RateLimitProperties properties;

    public ReportRateLimitGuard(DualTargetRateLimitGuardSupport support, RateLimitProperties properties) {
        this.support = Objects.requireNonNull(support, "support must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public void guardReportCreate(UUID userId, HttpServletRequest request) {
        Policies policies = properties.getPolicies();
        support.guardUserAndIp(
                RateLimitOperation.REPORT_CREATE,
                policies.toReportCreateUserPolicy(),
                userId,
                policies.toReportCreateIpPolicy(),
                request,
                METRIC_NAME
        );
    }
}
