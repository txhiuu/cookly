package com.cookly.interaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Optimistically locked request payload for editing an active recipe comment by its author.
 */
public record UpdateRecipeCommentRequest(
        @NotBlank(message = "Comment content is required")
        @Size(max = 1000, message = "Comment content must not exceed 1000 characters")
        String content,

        @NotNull(message = "Comment version is required")
        @Min(value = 0, message = "Comment version must be greater than or equal to 0")
        Long version
) {
}
