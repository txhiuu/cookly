package com.cookly.interaction.dto;

import com.cookly.interaction.entity.CommentLifecycleStatus;

import java.util.UUID;

/**
 * Result payload returned by {@code DELETE /api/v1/comments/{commentId}}.
 */
public record CommentDeletionResponse(
        UUID commentId,
        UUID recipeId,
        CommentLifecycleStatus lifecycleStatus,
        CommentDeletionMode deletedMode,
        boolean placeholder
) {
}
