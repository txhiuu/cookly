package com.cookly.notification.service;

import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.notification.repository.NotificationRepository;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Implements Same-Transaction Notification Persistence ({@code OPD-09} / {@code ADR-043}):
 * listens synchronously inside the caller's PostgreSQL ACID transaction ({@link Propagation#MANDATORY})
 * so rollback removes any notifications atomically and commit guarantees durability.
 */
@Service
public class NotificationPersistenceServiceImpl implements NotificationPersistenceService {

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationPersistenceServiceImpl(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = Objects.requireNonNull(notificationRepository, "notificationRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onNotificationEvent(CooklyNotificationEvent event) {
        if (event == null || event.isSelfTriggered()) {
            return;
        }
        notificationRepository.insertIgnoreDuplicate(
                UUID.randomUUID(),
                event.recipientUserId(),
                event.actorUserId(),
                event.eventType().name(),
                event.title(),
                event.message(),
                event.referenceType().name(),
                event.referenceId(),
                event.actionUrl(),
                event.dedupKey(),
                clock.instant().truncatedTo(ChronoUnit.MICROS)
        );
    }
}
