package com.cookly.interaction.dto;

import com.cookly.interaction.entity.ReviewModerationStatus;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Administrative review inspection & restore response paired with HTTP strong {@code ETag}.
 */
public record AdminReviewDetailResponse(
        UUID id,
        UUID recipeId,
        String recipeTitle,
        RecipeStatus recipeStatus,
        UserSummaryResponse user,
        short rating,
        String comment,
        ReviewModerationStatus moderationStatus,
        String moderationReason,
        UserSummaryResponse moderatedBy,
        Instant moderatedAt,
        long version,
        Instant deletedAt,
        Instant createdAt,
        Instant updatedAt,
        RecipeReviewSummaryResponse recipeSummary
) {
}
