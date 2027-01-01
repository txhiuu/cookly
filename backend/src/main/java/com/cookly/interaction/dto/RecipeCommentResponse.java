package com.cookly.interaction.dto;

import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Recipe comment response node (level 0 root with batch-loaded {@code replies}, or level 1 reply).
 * Placeholders ({@code DELETED_PLACEHOLDER}, {@code HIDDEN_BY_MODERATION}) permanently suppress
 * {@code content} and {@code author}.
 */
public record RecipeCommentResponse(
        UUID id,
        UUID recipeId,
        UUID parentId,
        UserSummaryResponse author,
        String content,
        CommentLifecycleStatus lifecycleStatus,
        boolean placeholder,
        Instant editedAt,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<RecipeCommentResponse> replies
) {
}
