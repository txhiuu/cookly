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
        List<String> missingIngredients,
        List<AliasResolutionItem> resolvedByAliases,
        List<String> unrecognizedInputs
) {
    public SmartIngredientSearchResult {
        matchedIngredients = matchedIngredients == null ? List.of() : List.copyOf(matchedIngredients);
        missingIngredients = missingIngredients == null ? List.of() : List.copyOf(missingIngredients);
        resolvedByAliases = resolvedByAliases == null ? List.of() : List.copyOf(resolvedByAliases);
        unrecognizedInputs = unrecognizedInputs == null ? List.of() : List.copyOf(unrecognizedInputs);
    }

    public SmartIngredientSearchResult(
            RecipeSummaryResponse recipe,
            int matchedCount,
            int totalRequiredIngredients,
            int missingCount,
            BigDecimal matchRatio,
            List<String> matchedIngredients,
            List<String> missingIngredients
    ) {
        this(
                recipe,
                matchedCount,
                totalRequiredIngredients,
                missingCount,
                matchRatio,
                matchedIngredients,
                missingIngredients,
                List.of(),
                List.of()
        );
    }
}
