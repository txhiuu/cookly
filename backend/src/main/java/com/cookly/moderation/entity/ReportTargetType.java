package com.cookly.moderation.entity;

/**
 * Target domain classification supported by user content reporting (V15 {@code moderation_reports}).
 */
public enum ReportTargetType {
    RECIPE,
    REVIEW,
    COMMENT,
    COMMUNITY_COMMENT,
    COMMUNITY_POST
}
