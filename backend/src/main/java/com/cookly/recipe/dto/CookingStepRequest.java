package com.cookly.recipe.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request DTO representing a single sequential cooking step ({@code stepNumber >= 1}).
 */
public record CookingStepRequest(
        @NotNull(message = "Step number is required")
        @Min(value = 1, message = "Step number must be at least 1")
        Integer stepNumber,

        @Size(max = 150, message = "Step title must not exceed 150 characters")
        String title,

        @NotBlank(message = "Step instruction must not be blank")
        @Size(max = 10000, message = "Step instruction must not exceed 10000 characters")
        String instruction,

        @Min(value = 0, message = "Step duration must be greater than or equal to 0")
        Integer durationSeconds,

        @Size(max = 2000, message = "Step tip must not exceed 2000 characters")
        String tip
) {
}
