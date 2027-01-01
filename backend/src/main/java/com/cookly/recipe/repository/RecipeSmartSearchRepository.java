package com.cookly.recipe.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.UUID;

/**
 * Custom Spring Data repository fragment executing PostgreSQL SQL-pushdown scoring
 * and deterministic pagination for Smart Ingredient Search (WP05-5.2A).
 */
public interface RecipeSmartSearchRepository {

    Page<SmartRecipeScoreRow> findSmartIngredientMatches(
            Collection<UUID> matchedMasterIds,
            Collection<String> unlinkedFallbackNormalizedNames,
            Pageable pageable
    );

    record SmartRecipeScoreRow(
            UUID recipeId,
            int matchedCount,
            int totalRequiredIngredients,
            int missingCount,
            BigDecimal matchRatio
    ) {
    }
}
