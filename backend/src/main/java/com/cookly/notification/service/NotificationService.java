package com.cookly.notification.service;

import com.cookly.notification.dto.NotificationDtos;

import java.util.UUID;

/**
 * User-scoped read and mark-read notification application boundary.
 */
public interface NotificationService {

    NotificationDtos.UnreadNotificationCountResponse getUnreadCount(UUID currentUserId);

    NotificationDtos.NotificationListResponse listNotifications(
            UUID currentUserId,
            boolean unreadOnly,
            int page,
            int size
    );

    NotificationDtos.NotificationResponse markAsRead(UUID currentUserId, UUID notificationId);

    NotificationDtos.MarkAllNotificationsReadResponse markAllAsRead(UUID currentUserId);
}
