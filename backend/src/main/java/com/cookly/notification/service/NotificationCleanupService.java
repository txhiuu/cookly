package com.cookly.notification.service;

import com.cookly.notification.config.NotificationProperties;
import com.cookly.notification.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Deletes stale read notifications older than the configured retention window (default 90 days)
 * in bounded batches to keep {@code notifications} lean without long-held locks.
 */
@Service
public class NotificationCleanupService {

    private final NotificationRepository notificationRepository;
    private final NotificationProperties properties;
    private final Clock clock;

    public NotificationCleanupService(
            NotificationRepository notificationRepository,
            NotificationProperties properties,
            Clock clock
    ) {
        this.notificationRepository = Objects.requireNonNull(notificationRepository, "notificationRepository must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional
    public int cleanExpiredReadNotifications() {
        NotificationProperties.Cleanup cfg = properties.getCleanup();
        Instant cutoff = clock.instant().minus(cfg.getReadRetentionDays(), ChronoUnit.DAYS);
        int batchSize = cfg.getBatchSize();
        int maxBatches = cfg.getMaxBatchesPerRun();

        int totalDeleted = 0;
        for (int batch = 0; batch < maxBatches; batch++) {
            int deleted = notificationRepository.deleteReadBatchOlderThan(cutoff, batchSize);
            totalDeleted += deleted;
            if (deleted < batchSize) {
                break;
            }
        }
        return totalDeleted;
    }
}
