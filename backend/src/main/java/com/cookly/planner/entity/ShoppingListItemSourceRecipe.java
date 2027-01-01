package com.cookly.planner.entity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Traceability entry stored inside PostgreSQL {@code shopping_list_items.source_recipes_json}.
 */
public record ShoppingListItemSourceRecipe(
        UUID mealPlanEntryId,
        UUID recipeId,
        String recipeTitle,
        BigDecimal scaledQuantity,
        String unit
) {
}
