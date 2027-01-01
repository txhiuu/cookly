package com.cookly.community.dto;

import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Two-level threaded comment representation on a community showcase post.
 * Moderated and deleted placeholders mask {@code author} and {@code content} as {@code null}.
 */
public record CommunityCommentResponse(
        UUID id,
        UUID postId,
        UUID parentId,
        UserSummaryResponse author,
        String content,
        CommentLifecycleStatus lifecycleStatus,
        boolean placeholder,
        Instant editedAt,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<CommunityCommentResponse> replies
) {
}
