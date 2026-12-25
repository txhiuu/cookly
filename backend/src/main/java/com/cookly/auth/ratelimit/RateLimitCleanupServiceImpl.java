package com.cookly.auth.ratelimit;

import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.CleanupProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;

/**
 * Executes bounded batches of expired rate-limit bucket deletions under a PostgreSQL
 * transaction advisory lock so concurrent application instances never duplicate or contend on cleanup.
 */
@Service
public class RateLimitCleanupServiceImpl implements RateLimitCleanupService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitCleanupServiceImpl.class);

    private final RateLimitProperties properties;
    private final RateLimitStore rateLimitStore;
    private final MeterRegistry meterRegistry;

    public RateLimitCleanupServiceImpl(
            RateLimitProperties properties,
            RateLimitStore rateLimitStore,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.rateLimitStore = Objects.requireNonNull(rateLimitStore, "rateLimitStore must not be null");
        this.meterRegistry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
    }

    @Override
    public RateLimitCleanupResult cleanExpiredBuckets() {
        CleanupProperties cleanup = properties.getCleanup();
        if (!cleanup.isEnabled()) {
            return RateLimitCleanupResult.disabled();
        }

        int batchSize = cleanup.getBatchSize();
        int maxBatches = cleanup.getMaxBatchesPerRun();
        long lockKey = cleanup.getLockKey();
        long lockTimeoutMs = cleanup.getLockTimeoutMs();

        long totalDeleted = 0L;
        int batchesExecuted = 0;

        try {
            for (int i = 0; i < maxBatches; i++) {
                RateLimitCleanupBatchResult batch = rateLimitStore.cleanupExpiredBatch(batchSize, lockKey, lockTimeoutMs);
                if (!batch.lockAcquired()) {
                    log.debug("Skipped rate-limit expired bucket cleanup because advisory lock is held by another instance");
                    if (batchesExecuted == 0) {
                        recordCleanupMetrics(RateLimitCleanupOutcome.SKIPPED_LOCK_CONTENTION, 0L);
                        return RateLimitCleanupResult.skippedLockContention();
                    }
                    break;
                }

                batchesExecuted++;
                totalDeleted += batch.deletedRows();
                if (batch.deletedRows() < batchSize) {
                    break;
                }
            }

            RateLimitCleanupOutcome outcome = totalDeleted > 0L
                    ? RateLimitCleanupOutcome.CLEANED
                    : RateLimitCleanupOutcome.NO_EXPIRED_BUCKETS;
            recordCleanupMetrics(outcome, totalDeleted);

            if (totalDeleted > 0L) {
                log.debug(
                        "Cleaned up {} expired rate-limit bucket rows across {} batch(es)",
                        totalDeleted,
                        batchesExecuted
                );
            }

            return new RateLimitCleanupResult(outcome, totalDeleted, batchesExecuted, true);
        } catch (RateLimitStoreException ex) {
            recordCleanupErrorMetric();
            throw ex;
        }
    }

    private void recordCleanupMetrics(RateLimitCleanupOutcome outcome, long deletedCount) {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.auth.rate_limit.cleanup.runs",
                    "outcome", outcome.name().toLowerCase(Locale.ROOT)
            ).increment();
            if (deletedCount > 0L) {
                meterRegistry.counter("cookly.auth.rate_limit.cleanup.deleted").increment(deletedCount);
            }
        } catch (RuntimeException ex) {
            // Telemetry failures must never disrupt scheduled maintenance or fail transactions.
            log.debug("Failed to record rate-limit cleanup metrics: {}", ex.getMessage());
        }
    }

    private void recordCleanupErrorMetric() {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.auth.rate_limit.cleanup.runs",
                    "outcome", "error"
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record rate-limit cleanup error metric: {}", ex.getMessage());
        }
    }
}
