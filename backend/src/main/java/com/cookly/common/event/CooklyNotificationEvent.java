package com.cookly.common.event;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Synchronous cross-module domain event published inside an active database transaction
 * so {@code notification} listeners persist notifications atomically via
 * {@code Propagation.MANDATORY} ({@code OPD-09} / {@code ADR-043}).
 */
public record CooklyNotificationEvent(
        UUID recipientUserId,
        UUID actorUserId,
        NotificationEventType eventType,
        String title,
        String message,
        NotificationReferenceType referenceType,
        UUID referenceId,
        String actionUrl,
        String dedupKey
) {

    public static final int MAX_TITLE_LENGTH = 180;
    public static final int MAX_MESSAGE_LENGTH = 500;
    public static final int MAX_ACTION_URL_LENGTH = 300;
    public static final int MAX_DEDUP_KEY_LENGTH = 160;

    private static final Pattern WHITESPACE_COLLAPSE = Pattern.compile("\\s+");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]*>");

    public CooklyNotificationEvent {
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(referenceType, "referenceType must not be null");
        Objects.requireNonNull(referenceId, "referenceId must not be null");
        title = sanitizeAndTruncate(title, MAX_TITLE_LENGTH, "Thông báo mới");
        message = sanitizeAndTruncate(message, MAX_MESSAGE_LENGTH, "Bạn có một cập nhật mới trên Cookly.");
        actionUrl = sanitizeSafeRelativeUrl(actionUrl);
        dedupKey = normalizeDedupKey(dedupKey);
    }

    public boolean isSelfTriggered() {
        return recipientUserId == null || Objects.equals(recipientUserId, actorUserId);
    }

    public static CooklyNotificationEvent of(
            UUID recipientUserId,
            UUID actorUserId,
            NotificationEventType eventType,
            String title,
            String message,
            NotificationReferenceType referenceType,
            UUID referenceId,
            String actionUrl,
            String dedupKey
    ) {
        return new CooklyNotificationEvent(
                recipientUserId,
                actorUserId,
                eventType,
                title,
                message,
                referenceType,
                referenceId,
                actionUrl,
                dedupKey
        );
    }

    public static String sanitizeSnippet(String rawText, int maxLength) {
        String cleaned = stripHtmlAndNormalize(rawText);
        if (cleaned == null) {
            return "";
        }
        return truncateWithEllipsis(cleaned, maxLength);
    }

    private static String sanitizeAndTruncate(String value, int maxLength, String fallback) {
        String cleaned = stripHtmlAndNormalize(value);
        if (cleaned == null || cleaned.isEmpty()) {
            return fallback;
        }
        return truncateWithEllipsis(cleaned, maxLength);
    }

    private static String stripHtmlAndNormalize(String value) {
        if (value == null) {
            return null;
        }
        String withoutTags = HTML_TAG_PATTERN.matcher(value).replaceAll(" ");
        String collapsed = WHITESPACE_COLLAPSE.matcher(withoutTags).replaceAll(" ").trim();
        return collapsed.isEmpty() ? null : collapsed;
    }

    private static String truncateWithEllipsis(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        if (maxLength <= 1) {
            return text.substring(0, maxLength);
        }
        return text.substring(0, maxLength - 1).trim() + "…";
    }

    private static String sanitizeSafeRelativeUrl(String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()
                || !trimmed.startsWith("/")
                || trimmed.startsWith("//")
                || trimmed.startsWith("/\\")
                || trimmed.contains("\r")
                || trimmed.contains("\n")
                || trimmed.length() > MAX_ACTION_URL_LENGTH) {
            return null;
        }
        return trimmed;
    }

    private static String normalizeDedupKey(String rawKey) {
        if (rawKey == null) {
            return null;
        }
        String trimmed = rawKey.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= MAX_DEDUP_KEY_LENGTH
                ? trimmed
                : trimmed.substring(0, MAX_DEDUP_KEY_LENGTH);
    }
}
