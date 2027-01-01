package com.cookly.interaction.service;

import com.cookly.interaction.dto.FavoriteRecipeItemResponse;
import com.cookly.interaction.dto.FavoriteToggleResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Domain service boundary for authenticated user favorites with idempotent toggling
 * and recipe unavailability handling.
 */
public interface FavoriteService {

    Page<FavoriteRecipeItemResponse> listFavorites(UUID userId, boolean includeUnavailable, Pageable pageable);

    FavoriteToggleResponse addFavorite(UUID userId, UUID recipeId);

    FavoriteToggleResponse removeFavorite(UUID userId, UUID recipeId);
}
