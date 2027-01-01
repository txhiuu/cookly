package com.cookly.moderation.entity;

/**
 * Administrative moderation actions recorded on {@code moderation_reports} and immutable {@code report_moderation_logs}.
 */
public enum ReportModerationAction {
    START_REVIEW,
    HIDE_TARGET,
    ARCHIVE_RECIPE,
    DISMISS
}
