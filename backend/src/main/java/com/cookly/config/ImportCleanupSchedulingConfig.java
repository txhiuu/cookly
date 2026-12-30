package com.cookly.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring scheduling for bulk import staging archive cleanup and stale confirm lease recovery
 * strictly when {@code app.import.cleanup.enabled=true}.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        prefix = "app.import.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ImportCleanupSchedulingConfig {
}
