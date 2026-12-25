package com.cookly.recipe.dto;

import java.math.BigDecimal;

/**
 * Read representation of the optional 1:1 nutrition profile of a recipe.
 */
public record RecipeNutritionResponse(
        Integer calories,
        BigDecimal proteinG,
        BigDecimal carbsG,
        BigDecimal fatG,
        BigDecimal fiberG,
        BigDecimal sugarG,
        BigDecimal sodiumMg,
        String servingUnit
) {
}
