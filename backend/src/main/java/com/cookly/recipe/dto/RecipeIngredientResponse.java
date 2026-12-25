package com.cookly.recipe.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Read representation of an ingredient line item belonging to a recipe.
 */
public record RecipeIngredientResponse(
        UUID id,
        UUID ingredientId,
        String ingredientName,
        String groupName,
        BigDecimal quantity,
        String unit,
        String preparationNote,
        boolean optional,
        int sortOrder
) {
}
