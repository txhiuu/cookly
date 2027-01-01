package com.cookly.recipe.dto;

import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
        List<TagResponse> tags,
        long favoriteCount,
        BigDecimal averageRating,
        int reviewCount,
        Boolean viewerFavorited
) {
    private static final BigDecimal ZERO_RATING = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public RecipeDetailResponse(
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
        this(
                id,
                recipeCode,
                title,
                slug,
                summary,
                description,
                category,
                author,
                difficulty,
                prepTimeMinutes,
                cookTimeMinutes,
                totalTimeMinutes,
                servings,
                status,
                sourceType,
                reviewedBy,
                reviewedAt,
                rejectionReason,
                publishedAt,
                archivedAt,
                createdAt,
                updatedAt,
                version,
                ingredients,
                cookingSteps,
                images,
                nutrition,
                tags,
                0L,
                ZERO_RATING,
                0,
                null
        );
    }
}
