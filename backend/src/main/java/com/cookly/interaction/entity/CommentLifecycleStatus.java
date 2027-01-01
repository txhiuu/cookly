package com.cookly.interaction.entity;

/**
 * Lifecycle state for 2-level recipe comments (V13 {@code comments.lifecycle_status}).
 */
public enum CommentLifecycleStatus {
    ACTIVE,
    DELETED_PLACEHOLDER,
    HIDDEN_BY_MODERATION,
    DELETED
}
