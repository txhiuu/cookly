package com.cookly.notification.service;

import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.notification.dto.NotificationDtos;
import com.cookly.notification.entity.Notification;
import com.cookly.notification.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * User-scoped Notification Service enforcing strict owner isolation
 * ({@code WHERE user_id = :currentUserId}), idempotent read transitions, and bounded queries.
 */
@Service
public class NotificationServiceImpl implements NotificationService {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 50;

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id")
    );

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationServiceImpl(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = Objects.requireNonNull(notificationRepository, "notificationRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationDtos.UnreadNotificationCountResponse getUnreadCount(UUID currentUserId) {
        UUID userId = requireUserId(currentUserId);
        return new NotificationDtos.UnreadNotificationCountResponse(
                notificationRepository.countByUserIdAndReadFalse(userId)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationDtos.NotificationListResponse listNotifications(
            UUID currentUserId,
            boolean unreadOnly,
            int page,
            int size
    ) {
        UUID userId = requireUserId(currentUserId);
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "Page index must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }

        Pageable pageable = PageRequest.of(page, size, DEFAULT_SORT);
        Page<Notification> resultPage = unreadOnly
                ? notificationRepository.findAllByUserIdAndReadFalse(userId, pageable)
                : notificationRepository.findAllByUserId(userId, pageable);

        long unreadCount = notificationRepository.countByUserIdAndReadFalse(userId);
        List<NotificationDtos.NotificationResponse> items = resultPage.getContent().stream()
                .map(NotificationServiceImpl::toResponse)
                .toList();

        return new NotificationDtos.NotificationListResponse(
                unreadCount,
                items,
                PageMeta.from(resultPage)
        );
    }

    @Override
    @Transactional
    public NotificationDtos.NotificationResponse markAsRead(UUID currentUserId, UUID notificationId) {
        UUID userId = requireUserId(currentUserId);
        if (notificationId == null) {
            throw new BadRequestException("INVALID_NOTIFICATION_ID", "Notification ID must not be null");
        }

        Notification notification = notificationRepository.findByIdAndUserIdForUpdate(notificationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "NOTIFICATION_NOT_FOUND",
                        "Notification not found"
                ));

        if (notification.markRead(clock.instant().truncatedTo(ChronoUnit.MICROS))) {
            notification = notificationRepository.saveAndFlush(notification);
        }
        return toResponse(notification);
    }

    @Override
    @Transactional
    public NotificationDtos.MarkAllNotificationsReadResponse markAllAsRead(UUID currentUserId) {
        UUID userId = requireUserId(currentUserId);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int updated = notificationRepository.markAllAsReadByUserId(userId, now);
        long remainingUnread = notificationRepository.countByUserIdAndReadFalse(userId);
        return new NotificationDtos.MarkAllNotificationsReadResponse(updated, remainingUnread);
    }

    private static NotificationDtos.NotificationResponse toResponse(Notification notification) {
        return new NotificationDtos.NotificationResponse(
                notification.getId(),
                notification.getEventType(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getReferenceType(),
                notification.getReferenceId(),
                notification.getActionUrl(),
                notification.isRead(),
                notification.getReadAt(),
                notification.getCreatedAt()
        );
    }

    private static UUID requireUserId(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        return userId;
    }
}
