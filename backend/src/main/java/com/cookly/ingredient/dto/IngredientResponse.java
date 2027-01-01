package com.cookly.ingredient.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detailed master ingredient representation for administrative views; excludes internal soft-delete timestamps.
 */
public record IngredientResponse(
        UUID id,
        String code,
        String name,
        String normalizedName,
        String ingredientGroup,
        String defaultUnit,
        List<String> allowedUnits,
        String imageUrl,
        String imagePublicId,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        List<String> aliases
) {
    public IngredientResponse {
        allowedUnits = allowedUnits == null ? List.of() : List.copyOf(allowedUnits);
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }

    public IngredientResponse(
            UUID id,
            String code,
            String name,
            String normalizedName,
            String ingredientGroup,
            String defaultUnit,
            List<String> allowedUnits,
            String imageUrl,
            String imagePublicId,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id, code, name, normalizedName, ingredientGroup, defaultUnit,
                allowedUnits, imageUrl, imagePublicId, active, createdAt, updatedAt, List.of()
        );
    }
}
