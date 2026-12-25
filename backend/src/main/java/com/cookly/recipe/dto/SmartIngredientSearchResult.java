package com.cookly.recipe.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Ranked Smart Ingredient Search match result pairing a recipe summary with
 * deterministic match coverage metrics and ingredient breakdowns.
 */
public record SmartIngredientSearchResult(
        RecipeSummaryResponse recipe,
        int matchedCount,
        int totalRequiredIngredients,
        int missingCount,
        BigDecimal matchRatio,
        List<String> matchedIngredients,
        List<String> missingIngredients
) {
}
