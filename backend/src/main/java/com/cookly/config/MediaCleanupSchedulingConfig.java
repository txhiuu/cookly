package com.cookly.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring scheduling for durable media cleanup strictly when {@code app.media.cleanup.enabled=true}.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        prefix = "app.media.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class MediaCleanupSchedulingConfig {
}
