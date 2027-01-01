package com.cookly.notification.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.notification.config.NotificationProperties;
import com.cookly.notification.dto.NotificationDtos;
import com.cookly.notification.entity.Notification;
import com.cookly.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationUnitTest {

    @Mock
    private NotificationRepository notificationRepository;

    private final Instant fixedNow = Instant.parse("2026-12-31T08:00:00Z");
    private final Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);

    @Test
    void shouldSanitizeHtmlClampLengthsAndRejectUnsafeActionUrlsOnEventCreation() {
        UUID recipient = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID refId = UUID.randomUUID();

        String longTitle = "<b>A".repeat(70) + "<script>alert(1)</script>";
        String longMessage = "<p>" + "M".repeat(600) + "</p>";
        String longDedup = "   " + "k".repeat(200) + "   ";

        CooklyNotificationEvent unsafeExternalUrl = CooklyNotificationEvent.of(
                recipient, actor, NotificationEventType.REVIEW_CREATED,
                longTitle, longMessage,
                NotificationReferenceType.RECIPE, refId,
                "https://evil.example/phish", longDedup
        );
        assertThat(unsafeExternalUrl.title()).doesNotContain("<", ">").hasSizeLessThanOrEqualTo(180);
        assertThat(unsafeExternalUrl.message()).doesNotContain("<", ">").hasSizeLessThanOrEqualTo(500);
        assertThat(unsafeExternalUrl.actionUrl()).isNull();
        assertThat(unsafeExternalUrl.dedupKey()).hasSize(160);

        for (String dangerousUrl : List.of(
                "//evil.example/path",
                "/\\evil.example",
                "javascript:alert(1)",
                "/recipes/pho\nLocation: evil",
                "/" + "a".repeat(310)
        )) {
            CooklyNotificationEvent evt = CooklyNotificationEvent.of(
                    recipient, actor, NotificationEventType.COMMENT_CREATED,
                    "Title", "Message", NotificationReferenceType.RECIPE, refId, dangerousUrl, " "
            );
            assertThat(evt.actionUrl()).as("URL should be rejected: %s", dangerousUrl).isNull();
            assertThat(evt.dedupKey()).isNull();
        }

        CooklyNotificationEvent safeEvent = CooklyNotificationEvent.of(
                recipient, actor, NotificationEventType.COMMUNITY_POST_COMMENTED,
                "   ", "   <b></b> ", NotificationReferenceType.COMMUNITY_POST, refId,
                " /community/post-1 ", "dedup-1"
        );
        assertThat(safeEvent.title()).isEqualTo("Thông báo mới");
        assertThat(safeEvent.message()).isEqualTo("Bạn có một cập nhật mới trên Cookly.");
        assertThat(safeEvent.actionUrl()).isEqualTo("/community/post-1");
        assertThat(safeEvent.isSelfTriggered()).isFalse();

        CooklyNotificationEvent selfEvent = CooklyNotificationEvent.of(
                recipient, recipient, NotificationEventType.RECIPE_PUBLISHED,
                "T", "M", NotificationReferenceType.RECIPE, refId, "/recipes/pho", null
        );
        assertThat(selfEvent.isSelfTriggered()).isTrue();
    }

    @Test
    void shouldSkipSelfTriggeredEventsAndDelegateValidInsertInPersistenceListener() {
        NotificationPersistenceServiceImpl listener =
                new NotificationPersistenceServiceImpl(notificationRepository, fixedClock);

        UUID userA = UUID.randomUUID();
        UUID refId = UUID.randomUUID();

        listener.onNotificationEvent(null);
        listener.onNotificationEvent(CooklyNotificationEvent.of(
                userA, userA, NotificationEventType.COMMENT_CREATED,
                "T", "M", NotificationReferenceType.RECIPE, refId, "/recipes/slug", "key-self"
        ));
        verify(notificationRepository, never()).insertIgnoreDuplicate(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        );

        UUID userB = UUID.randomUUID();
        when(notificationRepository.insertIgnoreDuplicate(
                any(), eq(userA), eq(userB), eq("COMMENT_CREATED"), eq("Title"), eq("Body"),
                eq("RECIPE"), eq(refId), eq("/recipes/slug"), eq("key-1"), eq(fixedNow)
        )).thenReturn(1);

        listener.onNotificationEvent(CooklyNotificationEvent.of(
                userA, userB, NotificationEventType.COMMENT_CREATED,
                "Title", "Body", NotificationReferenceType.RECIPE, refId, "/recipes/slug", "key-1"
        ));
        verify(notificationRepository, times(1)).insertIgnoreDuplicate(
                any(), eq(userA), eq(userB), eq("COMMENT_CREATED"), eq("Title"), eq("Body"),
                eq("RECIPE"), eq(refId), eq("/recipes/slug"), eq("key-1"), eq(fixedNow)
        );
    }

    @Test
    void shouldValidatePaginationAndPerformIdempotentOwnerScopedMarkAsRead() {
        NotificationServiceImpl service = new NotificationServiceImpl(notificationRepository, fixedClock);
        UUID userId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();

        assertThatThrownBy(() -> service.listNotifications(userId, false, -1, 20))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listNotifications(userId, false, 0, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listNotifications(userId, false, 0, 51))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.markAsRead(userId, null))
                .isInstanceOf(BadRequestException.class);

        when(notificationRepository.findByIdAndUserIdForUpdate(notificationId, userId))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.markAsRead(userId, notificationId))
                .isInstanceOf(ResourceNotFoundException.class);

        Notification entity = buildNotification(notificationId, userId, false, null, fixedNow.minusSeconds(120));
        when(notificationRepository.findByIdAndUserIdForUpdate(notificationId, userId))
                .thenReturn(Optional.of(entity));
        when(notificationRepository.saveAndFlush(entity)).thenReturn(entity);

        NotificationDtos.NotificationResponse firstRead = service.markAsRead(userId, notificationId);
        assertThat(firstRead.isRead()).isTrue();
        assertThat(firstRead.readAt()).isEqualTo(fixedNow);
        verify(notificationRepository, times(1)).saveAndFlush(entity);

        // Second markAsRead keeps existing readAt timestamp and avoids redundant flush
        NotificationDtos.NotificationResponse secondRead = service.markAsRead(userId, notificationId);
        assertThat(secondRead.isRead()).isTrue();
        assertThat(secondRead.readAt()).isEqualTo(fixedNow);
        verify(notificationRepository, times(1)).saveAndFlush(entity);

        when(notificationRepository.findAllByUserIdAndReadFalse(eq(userId), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(entity), PageRequest.of(0, 20), 1));
        when(notificationRepository.countByUserIdAndReadFalse(userId)).thenReturn(1L);
        NotificationDtos.NotificationListResponse list = service.listNotifications(userId, true, 0, 20);
        assertThat(list.unreadCount()).isEqualTo(1L);
        assertThat(list.items()).hasSize(1);
    }

    @Test
    void shouldCleanReadNotificationsInBoundedBatchesAndRespectLogCooldownOnOutage() {
        NotificationProperties properties = new NotificationProperties();
        properties.getCleanup().setReadRetentionDays(90);
        properties.getCleanup().setBatchSize(100);
        properties.getCleanup().setMaxBatchesPerRun(3);
        properties.getCleanup().setFailureLogCooldownSeconds(300L);

        NotificationCleanupService cleanupService =
                new NotificationCleanupService(notificationRepository, properties, fixedClock);
        Instant expectedCutoff = fixedNow.minusSeconds(90L * 86_400L);

        when(notificationRepository.deleteReadBatchOlderThan(expectedCutoff, 100))
                .thenReturn(100)
                .thenReturn(35);
        assertThat(cleanupService.cleanExpiredReadNotifications()).isEqualTo(135);
        verify(notificationRepository, times(2)).deleteReadBatchOlderThan(any(), anyInt());

        AtomicReference<Instant> currentNow = new AtomicReference<>(fixedNow);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentNow.get();
            }
        };

        NotificationCleanupService failingCleanup = org.mockito.Mockito.mock(NotificationCleanupService.class);
        NotificationCleanupScheduler scheduler =
                new NotificationCleanupScheduler(failingCleanup, properties, mutableClock);

        Logger logger = (Logger) LoggerFactory.getLogger(NotificationCleanupScheduler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(failingCleanup.cleanExpiredReadNotifications()).thenThrow(new RuntimeException("DB unavailable"));
            scheduler.executeScheduledCleanup(); // logged (t=0)
            currentNow.set(fixedNow.plusSeconds(60));
            scheduler.executeScheduledCleanup(); // suppressed
            currentNow.set(fixedNow.plusSeconds(120));
            scheduler.executeScheduledCleanup(); // suppressed
            currentNow.set(fixedNow.plusSeconds(301));
            scheduler.executeScheduledCleanup(); // logged after cooldown with suppressedLogs=2

            org.mockito.Mockito.reset(failingCleanup);
            when(failingCleanup.cleanExpiredReadNotifications()).thenReturn(0);
            currentNow.set(fixedNow.plusSeconds(360));
            scheduler.executeScheduledCleanup(); // recovery log

            List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(messages).hasSize(3);
            assertThat(messages.get(0)).contains("consecutiveFailures=1");
            assertThat(messages.get(1)).contains("consecutiveFailures=4").contains("suppressedLogs=2");
            assertThat(messages.get(2)).contains("recovered after 4 consecutive failure(s)");
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static Notification buildNotification(
            UUID id,
            UUID userId,
            boolean read,
            Instant readAt,
            Instant createdAt
    ) {
        Notification notification = new Notification() {};
        ReflectionTestUtils.setField(notification, "id", id);
        ReflectionTestUtils.setField(notification, "userId", userId);
        ReflectionTestUtils.setField(notification, "actorId", UUID.randomUUID());
        ReflectionTestUtils.setField(notification, "eventType", NotificationEventType.REVIEW_CREATED);
        ReflectionTestUtils.setField(notification, "title", "Đánh giá mới");
        ReflectionTestUtils.setField(notification, "message", "Bạn nhận được đánh giá mới.");
        ReflectionTestUtils.setField(notification, "referenceType", NotificationReferenceType.RECIPE);
        ReflectionTestUtils.setField(notification, "referenceId", UUID.randomUUID());
        ReflectionTestUtils.setField(notification, "actionUrl", "/recipes/pho-bo");
        ReflectionTestUtils.setField(notification, "read", read);
        ReflectionTestUtils.setField(notification, "readAt", readAt);
        ReflectionTestUtils.setField(notification, "createdAt", createdAt);
        return notification;
    }
}
