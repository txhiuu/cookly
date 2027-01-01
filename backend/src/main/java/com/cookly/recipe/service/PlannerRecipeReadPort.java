package com.cookly.recipe.service;

import com.cookly.recipe.dto.RecipeSummaryResponse;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Clean read boundary allowing {@code com.cookly.planner} to resolve published recipes,
 * batch-hydrated historical availability metadata, and ingredient lines without directly
 * coupling into {@code com.cookly.recipe} internal repositories.
 */
public interface PlannerRecipeReadPort {

    /**
     * Resolves a strictly {@code PUBLISHED} and non-deleted recipe for adding/replacing into a meal plan.
     * Throws {@code 404 RECIPE_NOT_FOUND} when absent/deleted and {@code 422 RECIPE_NOT_PUBLIC} otherwise.
     */
    PlannerRecipeSnapshot requirePublishedRecipeForPlanning(UUID recipeId);

    /**
     * Batch-loads historical recipe summaries and availability flags ({@code recipeAvailable},
     * {@code unavailableReason}) including archived or soft-deleted entries.
     */
    Map<UUID, PlannerRecipeSnapshot> loadHistoricalRecipeSnapshots(Collection<UUID> recipeIds, UUID viewerUserId);

    /**
     * Batch-loads ordered recipe ingredient lines across the specified recipe IDs.
     */
    Map<UUID, List<PlannerRecipeIngredientLine>> loadIngredientLinesByRecipeId(Collection<UUID> recipeIds);

    record PlannerRecipeSnapshot(
            UUID id,
            String title,
            int servings,
            boolean available,
            String unavailableReason,
            RecipeSummaryResponse summary
    ) {
    }

    record PlannerRecipeIngredientLine(
            UUID masterIngredientId,
            String canonicalName,
            String normalizedName,
            String ingredientGroup,
            String fallbackIngredientName,
            BigDecimal quantity,
            String unit
    ) {
    }
}
