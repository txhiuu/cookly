package com.cookly.ingredient.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Input DTO for full replacement updates of a standardized master ingredient.
 */
public record UpdateIngredientRequest(
        @NotBlank(message = "Ingredient code must not be blank")
        @Size(max = 60, message = "Ingredient code must not exceed 60 characters")
        @Pattern(
                regexp = "^[A-Za-z0-9][A-Za-z0-9_-]*$",
                message = "Ingredient code may only contain letters, digits, underscores, and hyphens"
        )
        String code,

        @NotBlank(message = "Ingredient name must not be blank")
        @Size(max = 120, message = "Ingredient name must not exceed 120 characters")
        String name,

        @Size(max = 60, message = "Ingredient group must not exceed 60 characters")
        @Pattern(
                regexp = "^(|[A-Za-z0-9][A-Za-z0-9_-]*)$",
                message = "Ingredient group may only contain letters, digits, underscores, and hyphens"
        )
        String ingredientGroup,

        @NotBlank(message = "Default unit must not be blank")
        @Size(max = 30, message = "Default unit must not exceed 30 characters")
        String defaultUnit,

        @Size(max = 30, message = "Allowed units list must not exceed 30 entries")
        List<
                @NotBlank(message = "Allowed unit entry must not be blank")
                @Size(max = 30, message = "Allowed unit entry must not exceed 30 characters")
                String
        > allowedUnits,

        @Size(max = 2048, message = "Image URL must not exceed 2048 characters")
        String imageUrl,

        @Size(max = 255, message = "Image public ID must not exceed 255 characters")
        String imagePublicId,

        Boolean active,

        @Size(max = 30, message = "Aliases list must not exceed 30 entries")
        List<
                @NotBlank(message = "Alias entry must not be blank")
                @Size(min = 2, max = 120, message = "Alias must be between 2 and 120 characters")
                String
        > aliases
) {
    public UpdateIngredientRequest(
            String code,
            String name,
            String ingredientGroup,
            String defaultUnit,
            List<String> allowedUnits,
            String imageUrl,
            String imagePublicId,
            Boolean active
    ) {
        this(code, name, ingredientGroup, defaultUnit, allowedUnits, imageUrl, imagePublicId, active, null);
    }
}
