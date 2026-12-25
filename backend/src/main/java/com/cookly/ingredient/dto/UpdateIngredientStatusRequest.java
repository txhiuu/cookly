package com.cookly.ingredient.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Input DTO for toggling ingredient active visibility.
 */
public record UpdateIngredientStatusRequest(
        @NotNull(message = "Active flag must not be null")
        Boolean active
) {
}
