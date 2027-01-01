package com.cookly.recipe.entity;

/**
 * Immutable moderation and lifecycle actions persisted to {@code moderation_logs} (V7, extended in V14).
 */
public enum ModerationAction {
    CREATE,
    SUBMIT_REVIEW,
    EDIT,
    PUBLISH,
    REJECT,
    ARCHIVE,
    UNARCHIVE,
    RESTORE,
    SOFT_DELETE,
    IMPORT_CREATE,
    IMPORT_UPDATE,
    RESTORE_REVIEW
}
