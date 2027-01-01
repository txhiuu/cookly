package com.cookly.interaction.dto;

import java.util.UUID;

/**
 * Idempotent favorite/unfavorite outcome returning updated viewer state and atomic counter.
 */
public record FavoriteToggleResponse(
        UUID recipeId,
        boolean favorited,
        long favoriteCount
) {
}
