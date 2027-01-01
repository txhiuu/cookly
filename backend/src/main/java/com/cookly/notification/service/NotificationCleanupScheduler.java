package com.cookly.notification.service;

import com.cookly.notification.config.NotificationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Scheduled maintenance job pruning read notifications older than retention days (default 90d).
 * Mirrors Cookly's log-cooldown resilience so temporary DB outages never flood application logs.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.notifications.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class NotificationCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationCleanupScheduler.class);

    private final NotificationCleanupService cleanupService;
    private final NotificationProperties properties;
    private final Clock clock;

    private final Object logStateMonitor = new Object();
    private long consecutiveFailures = 0L;
    private long suppressedFailureLogs = 0L;
    private Instant lastFailureLoggedAt;

    public NotificationCleanupScheduler(
            NotificationCleanupService cleanupService,
            NotificationProperties properties,
            Clock clock
    ) {
        this.cleanupService = Objects.requireNonNull(cleanupService, "cleanupService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(
            fixedDelayString = "${app.notifications.cleanup.interval-ms:3600000}",
            initialDelayString = "${app.notifications.cleanup.initial-delay-ms:180000}"
    )
    public void executeScheduledCleanup() {
        try {
            cleanupService.cleanExpiredReadNotifications();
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
        log.info(
                "Notification cleanup scheduler recovered after {} consecutive failure(s)",
                previousFailures
        );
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
                    || !now.isBefore(lastFailureLoggedAt.plusSeconds(cooldownSeconds))) {
                shouldLog = true;
                suppressedSinceLastLog = suppressedFailureLogs;
                suppressedFailureLogs = 0L;
                lastFailureLoggedAt = now;
            } else {
                shouldLog = false;
                suppressedFailureLogs++;
                suppressedSinceLastLog = suppressedFailureLogs;
            }
        }

        if (shouldLog) {
            if (suppressedSinceLastLog > 0L) {
                log.warn(
                        "Notification cleanup skipped because storage was unavailable (consecutiveFailures={}, suppressedLogs={}): {}",
                        totalFailures,
                        suppressedSinceLastLog,
                        ex.getMessage()
                );
            } else {
                log.warn(
                        "Notification cleanup skipped because storage was unavailable (consecutiveFailures={}): {}",
                        totalFailures,
                        ex.getMessage()
                );
            }
        }
    }
}
