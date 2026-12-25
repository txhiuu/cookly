package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeImageType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request DTO representing an image attached to a recipe ({@code COVER}, {@code GALLERY}, or {@code STEP}).
 * Step images bind via {@code stepNumber} to a step of the same recipe.
 */
public record RecipeImageRequest(
        @NotNull(message = "Image type is required")
        RecipeImageType imageType,

        @Min(value = 1, message = "Step number must be at least 1 when provided")
        Integer stepNumber,

        @NotBlank(message = "Cloudinary public ID must not be blank")
        @Size(max = 255, message = "Cloudinary public ID must not exceed 255 characters")
        String cloudinaryPublicId,

        @NotBlank(message = "Image URL must not be blank")
        @Size(max = 2048, message = "Image URL must not exceed 2048 characters")
        String imageUrl,

        @Size(max = 255, message = "Alt text must not exceed 255 characters")
        String altText,

        Boolean primary,

        @Min(value = 0, message = "Sort order must be greater than or equal to 0")
        Integer sortOrder
) {
}
