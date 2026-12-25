package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeDifficulty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Input DTO for creating a recipe in {@code DRAFT} status. Server-managed fields
 * ({@code authorId}, {@code status}, {@code sourceType}, review/audit fields) are excluded.
 */
public record CreateRecipeRequest(
        @Size(max = 64, message = "Recipe code must not exceed 64 characters")
        @Pattern(
                regexp = "^(|[A-Za-z0-9][A-Za-z0-9_-]*)$",
                message = "Recipe code may only contain letters, digits, underscores, and hyphens"
        )
        String recipeCode,

        @NotBlank(message = "Recipe title must not be blank")
        @Size(max = 200, message = "Recipe title must not exceed 200 characters")
        String title,

        @Size(max = 220, message = "Recipe slug must not exceed 220 characters")
        @Pattern(
                regexp = "^(|[a-z0-9]+(-[a-z0-9]+)*)$",
                message = "Recipe slug must be lowercase kebab-case alphanumeric"
        )
        String slug,

        @Size(max = 500, message = "Recipe summary must not exceed 500 characters")
        String summary,

        @Size(max = 20000, message = "Recipe description must not exceed 20000 characters")
        String description,

        @NotNull(message = "Category ID is required")
        UUID categoryId,

        @NotNull(message = "Difficulty is required")
        RecipeDifficulty difficulty,

        @NotNull(message = "Prep time is required")
        @Min(value = 0, message = "Prep time must be greater than or equal to 0")
        Integer prepTimeMinutes,

        @NotNull(message = "Cook time is required")
        @Min(value = 0, message = "Cook time must be greater than or equal to 0")
        Integer cookTimeMinutes,

        @NotNull(message = "Servings is required")
        @Min(value = 1, message = "Servings must be at least 1")
        Integer servings,

        @Size(max = 100, message = "Recipe cannot contain more than 100 ingredients")
        List<@Valid RecipeIngredientRequest> ingredients,

        @Size(max = 100, message = "Recipe cannot contain more than 100 cooking steps")
        List<@Valid CookingStepRequest> cookingSteps,

        @Size(max = 50, message = "Recipe cannot contain more than 50 images")
        List<@Valid RecipeImageRequest> images,

        @Valid
        RecipeNutritionRequest nutrition,

        @Size(max = 20, message = "Recipe cannot contain more than 20 tags")
        List<@NotBlank(message = "Tag name must not be blank") @Size(max = 60, message = "Tag name must not exceed 60 characters") String> tags
) {
}
