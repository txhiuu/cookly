package com.cookly.recipe.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Request DTO representing a single ingredient line item in a recipe.
 */
public record RecipeIngredientRequest(
        UUID ingredientId,

        @Size(max = 150, message = "Ingredient name must not exceed 150 characters")
        String ingredientName,

        @Size(max = 100, message = "Ingredient group name must not exceed 100 characters")
        String groupName,

        @DecimalMin(value = "0.001", message = "Quantity must be greater than zero when provided")
        @Digits(integer = 7, fraction = 3, message = "Quantity must match NUMERIC(10,3)")
        BigDecimal quantity,

        @Size(max = 40, message = "Unit must not exceed 40 characters")
        String unit,

        @Size(max = 200, message = "Preparation note must not exceed 200 characters")
        String preparationNote,

        Boolean optional,

        @Min(value = 0, message = "Sort order must be greater than or equal to 0")
        Integer sortOrder
) {
}
