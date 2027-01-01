package com.cookly.community.security;

import com.cookly.auth.ratelimit.DualTargetRateLimitGuardSupport;
import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.Policies;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Distributed PostgreSQL Token Bucket rate-limit guard for Community Showcase posts and comments.
 */
@Component
public class CommunityRateLimitGuard {

    private static final String METRIC_NAME = "cookly.community.rate_limit.decisions";

    private final DualTargetRateLimitGuardSupport support;
    private final RateLimitProperties properties;

    public CommunityRateLimitGuard(DualTargetRateLimitGuardSupport support, RateLimitProperties properties) {
        this.support = Objects.requireNonNull(support, "support must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public void guardCommunityWrite(UUID userId, HttpServletRequest request) {
        Policies policies = properties.getPolicies();
        support.guardUserAndIp(
                RateLimitOperation.COMMUNITY_WRITE,
                policies.toCommunityWriteUserPolicy(),
                userId,
                policies.toCommunityWriteIpPolicy(),
                request,
                METRIC_NAME
        );
    }
}
