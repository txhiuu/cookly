package com.cookly.recipeimport.service;

import com.cookly.recipeimport.config.RecipeImportProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Multi-instance-safe background scheduler reclaiming expired preview archives and
 * recovering stale {@code CONFIRMING} import batches with cooldown-throttled error logs.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.import.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ImportStagingCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(ImportStagingCleanupScheduler.class);

    private final RecipeImportService recipeImportService;
    private final RecipeImportProperties properties;
    private final Clock clock;

    private final Object logStateMonitor = new Object();
    private long consecutiveFailures = 0L;
    private long suppressedFailureLogs = 0L;
    private Instant lastFailureLoggedAt;

    public ImportStagingCleanupScheduler(
            RecipeImportService recipeImportService,
            RecipeImportProperties properties,
            Clock clock
    ) {
        this.recipeImportService = Objects.requireNonNull(recipeImportService, "recipeImportService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(
            fixedDelayString = "${app.import.cleanup.fixed-delay-ms:300000}",
            initialDelayString = "${app.import.cleanup.initial-delay-ms:120000}"
    )
    public void executeScheduledCleanup() {
        try {
            recipeImportService.runCleanupCycle();
            recordSuccessAndLogRecoveryIfNeeded();
        } catch (RuntimeException ex) {
            recordFailureWithCooldown(ex);
        }
    }

    private void recordSuccessAndLogRecoveryIfNeeded() {
        long previousFailures;
        synchronized (logStateMonitor) {
            if (consecutiveFailures == 0L) {
                return;
            }
            previousFailures = consecutiveFailures;
            consecutiveFailures = 0L;
            suppressedFailureLogs = 0L;
            lastFailureLoggedAt = null;
        }
        log.info("Recipe import cleanup scheduler recovered after {} consecutive failure(s)", previousFailures);
    }

    private void recordFailureWithCooldown(RuntimeException ex) {
        Instant now = clock.instant();
        long cooldownSeconds = properties.getCleanup().getFailureLogCooldownSeconds();

        boolean shouldLog;
        long totalFailures;
        long suppressedSinceLastLog;

        synchronized (logStateMonitor) {
            consecutiveFailures++;
            totalFailures = consecutiveFailures;

            if (lastFailureLoggedAt == null
                    || cooldownSeconds == 0L
                    || !now.isBefore(lastFailureLoggedAt.plusSeconds(cooldownSeconds))) {
                shouldLog = true;
                suppressedSinceLastLog = suppressedFailureLogs;
                suppressedFailureLogs = 0L;
                lastFailureLoggedAt = now;
            } else {
                shouldLog = false;
                suppressedFailureLogs++;
                suppressedSinceLastLog = 0L;
            }
        }

        if (shouldLog) {
            if (suppressedSinceLastLog > 0L) {
                log.warn(
                        "Recipe import cleanup scheduler failed (consecutiveFailures={}, suppressedFailures={}): {}",
                        totalFailures,
                        suppressedSinceLastLog,
                        ex.getMessage()
                );
            } else {
                log.warn(
                        "Recipe import cleanup scheduler failed (consecutiveFailures={}): {}",
                        totalFailures,
                        ex.getMessage()
                );
            }
        } else {
            log.debug(
                    "Suppressed repeated recipe import cleanup scheduler failure log (consecutiveFailures={}): {}",
                    totalFailures,
                    ex.getMessage()
            );
        }
    }
}
