package com.cookly.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring scheduling strictly when notification retention cleanup is active.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        prefix = "app.notifications.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class NotificationCleanupSchedulingConfig {
}
