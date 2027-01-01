package com.cookly.interaction.service;

import com.cookly.interaction.repository.FavoriteRepository;
import com.cookly.recipe.service.RecipeViewerFavoritePort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Adapter bridging {@link RecipeViewerFavoritePort} to {@link FavoriteRepository}.
 */
@Component
public class FavoriteViewerStatusAdapter implements RecipeViewerFavoritePort {

    private final FavoriteRepository favoriteRepository;

    public FavoriteViewerStatusAdapter(FavoriteRepository favoriteRepository) {
        this.favoriteRepository = favoriteRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findFavoritedRecipeIds(UUID userId, Collection<UUID> recipeIds) {
        if (userId == null || recipeIds == null || recipeIds.isEmpty()) {
            return Set.of();
        }
        return favoriteRepository.findFavoritedRecipeIdsByUserIdAndRecipeIdIn(userId, recipeIds);
    }
}
