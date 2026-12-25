package com.cookly.ingredient.dto;

import java.util.List;
import java.util.UUID;

/**
 * Public autocomplete and recipe-ingredient master dictionary summary DTO.
 */
public record IngredientSummaryResponse(
        UUID id,
        String code,
        String name,
        String ingredientGroup,
        String defaultUnit,
        List<String> allowedUnits,
        String imageUrl
) {
    public IngredientSummaryResponse {
        allowedUnits = allowedUnits == null ? List.of() : List.copyOf(allowedUnits);
    }
}
