package com.cookly.interaction.dto;

import com.cookly.recipe.entity.ModerationAction;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable Admin review-restore audit log entry read from V14 {@code moderation_logs}.
 */
public record ReviewModerationLogResponse(
        UUID id,
        UUID reviewId,
        UUID recipeId,
        UserSummaryResponse actor,
        ModerationAction action,
        String fromStatus,
        String toStatus,
        String reason,
        Instant createdAt
) {
}
