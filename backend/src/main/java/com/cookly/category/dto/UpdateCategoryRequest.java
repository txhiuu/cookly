package com.cookly.category.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Input DTO for full replacement updates of an existing dish category.
 */
public record UpdateCategoryRequest(
        @NotBlank(message = "Category code must not be blank")
        @Size(max = 50, message = "Category code must not exceed 50 characters")
        @Pattern(
                regexp = "^[A-Za-z0-9][A-Za-z0-9_-]*$",
                message = "Category code may only contain letters, digits, underscores, and hyphens"
        )
        String code,

        @NotBlank(message = "Category name must not be blank")
        @Size(max = 100, message = "Category name must not exceed 100 characters")
        String name,

        @Size(max = 120, message = "Category slug must not exceed 120 characters")
        @Pattern(
                regexp = "^(|[a-z0-9]+(-[a-z0-9]+)*)$",
                message = "Category slug must be lowercase kebab-case alphanumeric"
        )
        String slug,

        @Size(max = 2000, message = "Category description must not exceed 2000 characters")
        String description,

        @Size(max = 2048, message = "Image URL must not exceed 2048 characters")
        String imageUrl,

        @Size(max = 255, message = "Image public ID must not exceed 255 characters")
        String imagePublicId,

        @Min(value = 0, message = "Sort order must be greater than or equal to 0")
        Integer sortOrder,

        Boolean active
) {
}
