package com.cookly.auth.ratelimit;

import com.cookly.auth.security.RateLimitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Scheduled maintenance job pruning expired {@code rate_limit_buckets} outside auth request threads.
 * Suppresses repeated failure logs during PostgreSQL outages so incidents never flood logs or halt the app.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.security.rate-limit.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class RateLimitCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(RateLimitCleanupScheduler.class);

    private final RateLimitCleanupService cleanupService;
    private final RateLimitProperties properties;
    private final Clock clock;

    private final Object logStateMonitor = new Object();
    private long consecutiveFailures = 0L;
    private long suppressedFailureLogs = 0L;
    private Instant lastFailureLoggedAt;

    public RateLimitCleanupScheduler(
            RateLimitCleanupService cleanupService,
            RateLimitProperties properties,
            Clock clock
    ) {
        this.cleanupService = Objects.requireNonNull(cleanupService, "cleanupService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(
            fixedDelayString = "${app.security.rate-limit.cleanup.interval-ms:60000}",
            initialDelayString = "${app.security.rate-limit.cleanup.initial-delay-ms:60000}"
    )
    public void executeScheduledCleanup() {
        try {
            cleanupService.cleanExpiredBuckets();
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
                "Rate-limit cleanup scheduler recovered after {} consecutive failure(s)",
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
            log.warn(
                    "Rate-limit expired bucket cleanup tick failed cleanly (consecutiveFailures={}, suppressedLogs={}, reason={})",
                    totalFailures,
                    suppressedSinceLastLog,
                    ex.getClass().getSimpleName()
            );
        }
    }
}
