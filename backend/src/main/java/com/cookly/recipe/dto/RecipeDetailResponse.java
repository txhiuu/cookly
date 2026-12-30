package com.cookly.recipe.dto;

import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full recipe detail DTO containing child ingredients, steps, images, nutrition, and tags.
 * Moderation fields ({@code reviewedBy}, {@code reviewedAt}, {@code rejectionReason}) are
 * suppressed for public reads.
 */
public record RecipeDetailResponse(
        UUID id,
        String recipeCode,
        String title,
        String slug,
        String summary,
        String description,
        CategorySummaryResponse category,
        UserSummaryResponse author,
        RecipeDifficulty difficulty,
        int prepTimeMinutes,
        int cookTimeMinutes,
        int totalTimeMinutes,
        int servings,
        RecipeStatus status,
        RecipeSourceType sourceType,
        UserSummaryResponse reviewedBy,
        Instant reviewedAt,
        String rejectionReason,
        Instant publishedAt,
        Instant archivedAt,
        Instant createdAt,
        Instant updatedAt,
        long version,
        List<RecipeIngredientResponse> ingredients,
        List<CookingStepResponse> cookingSteps,
        List<RecipeImageResponse> images,
        RecipeNutritionResponse nutrition,
        List<TagResponse> tags
) {
}
