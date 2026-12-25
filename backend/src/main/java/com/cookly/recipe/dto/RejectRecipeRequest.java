package com.cookly.recipe.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Administrative moderation rejection payload requiring an explicit reason.
 */
public record RejectRecipeRequest(
        @NotBlank(message = "Rejection reason must not be blank")
        @Size(max = 2000, message = "Rejection reason must not exceed 2000 characters")
        String rejectionReason
) {
}
