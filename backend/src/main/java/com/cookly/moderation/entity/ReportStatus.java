package com.cookly.moderation.entity;

/**
 * Lifecycle state machine for user content moderation reports (V15 {@code moderation_reports}).
 */
public enum ReportStatus {
    OPEN,
    IN_REVIEW,
    RESOLVED_HIDDEN,
    RESOLVED_DISMISSED
}
