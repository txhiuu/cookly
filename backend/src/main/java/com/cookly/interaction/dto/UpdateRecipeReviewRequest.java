package com.cookly.interaction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Optimistically locked request payload for updating the caller's visible review.
 */
public record UpdateRecipeReviewRequest(
        @NotNull(message = "Rating is required")
        @Min(value = 1, message = "Rating must be between 1 and 5")
        @Max(value = 5, message = "Rating must be between 1 and 5")
        Integer rating,

        @Size(max = 2000, message = "Comment must not exceed 2000 characters")
        String comment,

        @NotNull(message = "Review version is required")
        @Min(value = 0, message = "Review version must be greater than or equal to 0")
        Long version
) {
}
