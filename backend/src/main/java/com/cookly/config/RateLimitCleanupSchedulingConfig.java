package com.cookly.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables background Spring scheduling strictly when rate-limit cleanup is active.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        prefix = "app.security.rate-limit.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class RateLimitCleanupSchedulingConfig {
}
