package com.cookly.community.dto;

import com.cookly.interaction.dto.CommentDeletionMode;
import com.cookly.interaction.entity.CommentLifecycleStatus;

import java.util.UUID;

/**
 * Response returned after deleting a community post comment or converting a parent to placeholder.
 */
public record CommunityCommentDeletionResponse(
        UUID id,
        UUID postId,
        CommentLifecycleStatus lifecycleStatus,
        CommentDeletionMode deletedMode,
        boolean placeholder
) {
}
