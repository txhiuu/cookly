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
        String imageUrl,
        List<String> aliases
) {
    public IngredientSummaryResponse {
        allowedUnits = allowedUnits == null ? List.of() : List.copyOf(allowedUnits);
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }

    public IngredientSummaryResponse(
            UUID id,
            String code,
            String name,
            String ingredientGroup,
            String defaultUnit,
            List<String> allowedUnits,
            String imageUrl
    ) {
        this(id, code, name, ingredientGroup, defaultUnit, allowedUnits, imageUrl, List.of());
    }
}
