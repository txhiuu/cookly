package com.cookly.notification.dto;

import com.cookly.common.dto.PageMeta;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Response DTOs for In-App Notification Center APIs ({@code OPD-09}).
 */
public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationResponse(
            UUID id,
            NotificationEventType eventType,
            String title,
            String message,
            NotificationReferenceType referenceType,
            UUID referenceId,
            String actionUrl,
            @JsonProperty("isRead")
            boolean isRead,
            Instant readAt,
            Instant createdAt
    ) {
    }

    public record NotificationListResponse(
            long unreadCount,
            List<NotificationResponse> items,
            PageMeta meta
    ) {
    }

    public record UnreadNotificationCountResponse(
            long unreadCount
    ) {
    }

    public record MarkAllNotificationsReadResponse(
            int updatedCount,
            long unreadCount
    ) {
    }
}
