package com.cookly.recipe.service;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only port allowing {@code com.cookly.recipe} to resolve viewer favorite indicators
 * without introducing a compile-time dependency back into {@code com.cookly.interaction}.
 */
public interface RecipeViewerFavoritePort {

    Set<UUID> findFavoritedRecipeIds(UUID userId, Collection<UUID> recipeIds);
}
