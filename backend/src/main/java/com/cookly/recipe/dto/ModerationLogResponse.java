package com.cookly.recipe.dto;

import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable moderation history entry DTO returned for Admin inspection.
 */
public record ModerationLogResponse(
        UUID id,
        UUID recipeId,
        UserSummaryResponse actor,
        ModerationAction action,
        RecipeStatus fromStatus,
        RecipeStatus toStatus,
        String reason,
        Instant createdAt
) {
}
