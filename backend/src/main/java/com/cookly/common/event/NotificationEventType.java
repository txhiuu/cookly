package com.cookly.common.event;

/**
 * Supported in-app notification event types across Recipe moderation, Interactions,
 * Community showcase, and Moderation reports ({@code OPD-09} / {@code ADR-043}).
 */
public enum NotificationEventType {
    RECIPE_PUBLISHED,
    RECIPE_REJECTED,
    RECIPE_ARCHIVED,
    REVIEW_CREATED,
    COMMENT_CREATED,
    COMMENT_REPLIED,
    COMMUNITY_POST_COMMENTED,
    CONTENT_HIDDEN_BY_MODERATION,
    REPORT_RESOLVED,
    REPORT_DISMISSED
}
