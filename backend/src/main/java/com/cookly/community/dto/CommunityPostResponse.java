package com.cookly.community.dto;

import com.cookly.community.entity.CommunityPostStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public and author response payload for a recipe-linked Community Showcase post.
 */
public record CommunityPostResponse(
        UUID id,
        UUID recipeId,
        String recipeSlug,
        String recipeTitle,
        boolean recipeAvailable,
        UserSummaryResponse author,
        String title,
        String content,
        CommunityPostStatus status,
        List<CommunityPostImageResponse> images,
        long commentCount,
        Instant editedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
