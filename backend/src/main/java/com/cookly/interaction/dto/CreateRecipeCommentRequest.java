package com.cookly.interaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Request payload for creating a root comment ({@code parentId == null}) or level-1 reply on a published recipe.
 */
public record CreateRecipeCommentRequest(
        @NotBlank(message = "Comment content is required")
        @Size(max = 1000, message = "Comment content must not exceed 1000 characters")
        String content,
        UUID parentId
) {
}
