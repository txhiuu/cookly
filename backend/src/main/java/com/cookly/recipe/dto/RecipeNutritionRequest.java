package com.cookly.recipe.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Request DTO representing nutrition values constrained to PostgreSQL {@code NUMERIC(8,2)} bounds.
 */
public record RecipeNutritionRequest(
        @Min(value = 0, message = "Calories must be greater than or equal to 0")
        Integer calories,

        @DecimalMin(value = "0.00", message = "Protein must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Protein must match NUMERIC(8,2)")
        BigDecimal proteinG,

        @DecimalMin(value = "0.00", message = "Carbs must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Carbs must match NUMERIC(8,2)")
        BigDecimal carbsG,

        @DecimalMin(value = "0.00", message = "Fat must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Fat must match NUMERIC(8,2)")
        BigDecimal fatG,

        @DecimalMin(value = "0.00", message = "Fiber must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Fiber must match NUMERIC(8,2)")
        BigDecimal fiberG,

        @DecimalMin(value = "0.00", message = "Sugar must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Sugar must match NUMERIC(8,2)")
        BigDecimal sugarG,

        @DecimalMin(value = "0.00", message = "Sodium must be greater than or equal to 0")
        @Digits(integer = 6, fraction = 2, message = "Sodium must match NUMERIC(8,2)")
        BigDecimal sodiumMg,

        @Size(max = 50, message = "Serving unit must not exceed 50 characters")
        String servingUnit
) {
}
