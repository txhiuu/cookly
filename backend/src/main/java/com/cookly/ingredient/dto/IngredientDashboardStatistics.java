package com.cookly.ingredient.dto;

/**
 * Aggregate ingredient metrics for Admin Dashboard analytics.
 */
public record IngredientDashboardStatistics(
        long totalIngredients,
        long activeIngredients,
        long inactiveIngredients
) {
}
