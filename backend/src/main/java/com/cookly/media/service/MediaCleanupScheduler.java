package com.cookly.media.service;

import com.cookly.media.config.MediaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Multi-instance-safe background worker executing bounded {@link MediaAssetLifecycleService#runCleanupCycle()}
 * passes with failure log cooldown suppression during upstream or database outages.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.media.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class MediaCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(MediaCleanupScheduler.class);

    private final MediaAssetLifecycleService lifecycleService;
    private final MediaProperties mediaProperties;
    private final Clock clock;

    private final Object logStateMonitor = new Object();
    private long consecutiveFailures = 0L;
    private long suppressedFailureLogs = 0L;
    private Instant lastFailureLoggedAt;

    public MediaCleanupScheduler(
            MediaAssetLifecycleService lifecycleService,
            MediaProperties mediaProperties,
            Clock clock
    ) {
        this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(
            fixedDelayString = "${app.media.cleanup.fixed-delay-ms:60000}",
            initialDelayString = "${app.media.cleanup.initial-delay-ms:60000}"
    )
    public void executeScheduledCleanup() {
        try {
            lifecycleService.runCleanupCycle();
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
        log.info("Media cleanup scheduler recovered after {} consecutive failure(s)", previousFailures);
    }

    private void recordFailureWithCooldown(RuntimeException ex) {
        Instant now = clock.instant();
        long cooldownSeconds = mediaProperties.getCleanup().getFailureLogCooldownSeconds();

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
                        "Media cleanup scheduler cycle failed (consecutiveFailures={}, suppressedFailures={}): {}",
                        totalFailures,
                        suppressedSinceLastLog,
                        ex.getMessage()
                );
            } else {
                log.warn(
                        "Media cleanup scheduler cycle failed (consecutiveFailures={}): {}",
                        totalFailures,
                        ex.getMessage()
                );
            }
        } else {
            log.debug(
                    "Suppressed repeated media cleanup scheduler failure log (consecutiveFailures={}): {}",
                    totalFailures,
                    ex.getMessage()
            );
        }
    }
}
