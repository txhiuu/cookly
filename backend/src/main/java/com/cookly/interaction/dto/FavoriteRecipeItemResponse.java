package com.cookly.interaction.dto;

import com.cookly.recipe.dto.RecipeSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Saved favorite entry including live recipe availability flag so archived or soft-deleted
 * saved recipes remain visible and removable by the owner without breaking pagination.
 */
public record FavoriteRecipeItemResponse(
        UUID favoriteId,
        Instant favoritedAt,
        boolean recipeAvailable,
        RecipeSummaryResponse recipe
) {
}
