package com.cookly.interaction.dto;

import com.cookly.interaction.entity.ReviewModerationStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Public/author view of a recipe review. {@code summary} is populated on create/update mutations
 * so clients immediately observe recalculated stats without a redundant round-trip.
 */
public record RecipeReviewResponse(
        UUID id,
        UUID recipeId,
        UserSummaryResponse user,
        int rating,
        String comment,
        ReviewModerationStatus moderationStatus,
        long version,
        Instant createdAt,
        Instant updatedAt,
        RecipeReviewSummaryResponse summary
) {
}
