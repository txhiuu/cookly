package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.security.RateLimitProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitCleanupUnitTest {

    @Mock
    private RateLimitStore rateLimitStore;

    @Test
    void shouldReturnDisabledWithoutCallingStoreWhenCleanupDisabled() {
        RateLimitProperties props = new RateLimitProperties();
        props.getCleanup().setEnabled(false);

        RateLimitCleanupServiceImpl service = new RateLimitCleanupServiceImpl(props, rateLimitStore, null);
        RateLimitCleanupResult result = service.cleanExpiredBuckets();

        assertThat(result.outcome()).isEqualTo(RateLimitCleanupOutcome.DISABLED);
        assertThat(result.deletedCount()).isZero();
        assertThat(result.batchesExecuted()).isZero();
        assertThat(result.lockAcquired()).isFalse();
        verify(rateLimitStore, never()).cleanupExpiredBatch(anyInt(), anyLong(), anyLong());
    }

    @Test
    void shouldSkipCleanlyWhenAdvisoryLockIsHeldByAnotherInstance() {
        RateLimitProperties props = new RateLimitProperties();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(meterRegistry);

        when(rateLimitStore.cleanupExpiredBatch(500, props.getCleanup().getLockKey(), 1_000L))
                .thenReturn(new RateLimitCleanupBatchResult(false, 0));

        RateLimitCleanupServiceImpl service = new RateLimitCleanupServiceImpl(props, rateLimitStore, provider);
        RateLimitCleanupResult result = service.cleanExpiredBuckets();

        assertThat(result.outcome()).isEqualTo(RateLimitCleanupOutcome.SKIPPED_LOCK_CONTENTION);
        assertThat(result.lockAcquired()).isFalse();
        assertThat(result.deletedCount()).isZero();
        assertThat(meterRegistry.counter("cookly.auth.rate_limit.cleanup.runs", "outcome", "skipped_lock_contention").count())
                .isEqualTo(1.0);
    }

    @Test
    void shouldRunBoundedBatchesStoppingEarlyWhenUnderFullBatch() {
        RateLimitProperties props = new RateLimitProperties();
        props.getCleanup().setBatchSize(100);
        props.getCleanup().setMaxBatchesPerRun(5);

        when(rateLimitStore.cleanupExpiredBatch(100, props.getCleanup().getLockKey(), 1_000L))
                .thenReturn(new RateLimitCleanupBatchResult(true, 100))
                .thenReturn(new RateLimitCleanupBatchResult(true, 42));

        RateLimitCleanupServiceImpl service = new RateLimitCleanupServiceImpl(props, rateLimitStore, null);
        RateLimitCleanupResult result = service.cleanExpiredBuckets();

        assertThat(result.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
        assertThat(result.deletedCount()).isEqualTo(142L);
        assertThat(result.batchesExecuted()).isEqualTo(2);
        assertThat(result.lockAcquired()).isTrue();
        verify(rateLimitStore, times(2)).cleanupExpiredBatch(100, props.getCleanup().getLockKey(), 1_000L);
    }

    @Test
    void shouldSuppressRepeatedOutageWarnLogsUntilCooldownElapsesAndLogRecovery() {
        RateLimitProperties props = new RateLimitProperties();
        props.getCleanup().setFailureLogCooldownSeconds(300L);

        AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-12-25T08:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override
            public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override
            public Instant instant() { return currentInstant.get(); }
        };

        RateLimitCleanupService cleanupService = mock(RateLimitCleanupService.class);
        when(cleanupService.cleanExpiredBuckets())
                .thenThrow(new RateLimitStoreException("PG unavailable", null))
                .thenThrow(new RateLimitStoreException("PG unavailable", null))
                .thenThrow(new RateLimitStoreException("PG unavailable", null))
                .thenThrow(new RateLimitStoreException("PG unavailable", null))
                .thenReturn(new RateLimitCleanupResult(RateLimitCleanupOutcome.NO_EXPIRED_BUCKETS, 0L, 1, true));

        RateLimitCleanupScheduler scheduler = new RateLimitCleanupScheduler(cleanupService, props, mutableClock);

        Logger schedulerLogger = (Logger) LoggerFactory.getLogger(RateLimitCleanupScheduler.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        schedulerLogger.addAppender(logs);

        try {
            // Tick 1 (t=0s): 1st outage logs WARN
            scheduler.executeScheduledCleanup();
            // Ticks 2 & 3 (t=60s, t=120s): inside 300s cooldown -> suppressed (no extra WARN flood)
            currentInstant.set(Instant.parse("2026-12-25T08:01:00Z"));
            scheduler.executeScheduledCleanup();
            currentInstant.set(Instant.parse("2026-12-25T08:02:00Z"));
            scheduler.executeScheduledCleanup();
            // Tick 4 (t=300s): cooldown elapsed -> logs 1 summary WARN noting suppressedLogs=2
            currentInstant.set(Instant.parse("2026-12-25T08:05:00Z"));
            scheduler.executeScheduledCleanup();
            // Tick 5 (t=360s): DB recovered -> logs INFO recovery after 4 failures
            currentInstant.set(Instant.parse("2026-12-25T08:06:00Z"));
            scheduler.executeScheduledCleanup();

            List<String> messages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(messages).hasSize(3);
            assertThat(messages.get(0)).contains("consecutiveFailures=1").contains("suppressedLogs=0");
            assertThat(messages.get(1)).contains("consecutiveFailures=4").contains("suppressedLogs=2");
            assertThat(messages.get(2)).contains("recovered after 4 consecutive failure(s)");
        } finally {
            schedulerLogger.detachAppender(logs);
        }
    }
}
