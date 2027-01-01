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
 * Compact recipe summary DTO used in search, feeds, and admin moderation listings.
 */
public record RecipeSummaryResponse(
        UUID id,
        String recipeCode,
        String title,
        String slug,
        String summary,
        CategorySummaryResponse category,
        UserSummaryResponse author,
        RecipeDifficulty difficulty,
        int prepTimeMinutes,
        int cookTimeMinutes,
        int totalTimeMinutes,
        int servings,
        RecipeStatus status,
        RecipeSourceType sourceType,
        String coverImageUrl,
        Integer calories,
        List<TagResponse> tags,
        Instant publishedAt,
        Instant archivedAt,
        Instant createdAt,
        Instant updatedAt,
        long version,
        boolean deleted,
        long favoriteCount,
        BigDecimal averageRating,
        int reviewCount,
        Boolean viewerFavorited
) {
    private static final BigDecimal ZERO_RATING = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public RecipeSummaryResponse(
            UUID id,
            String recipeCode,
            String title,
            String slug,
            String summary,
            CategorySummaryResponse category,
            UserSummaryResponse author,
            RecipeDifficulty difficulty,
            int prepTimeMinutes,
            int cookTimeMinutes,
            int totalTimeMinutes,
            int servings,
            RecipeStatus status,
            RecipeSourceType sourceType,
            String coverImageUrl,
            Integer calories,
            List<TagResponse> tags,
            Instant publishedAt,
            Instant archivedAt,
            Instant createdAt,
            Instant updatedAt,
            long version,
            boolean deleted
    ) {
        this(
                id,
                recipeCode,
                title,
                slug,
                summary,
                category,
                author,
                difficulty,
                prepTimeMinutes,
                cookTimeMinutes,
                totalTimeMinutes,
                servings,
                status,
                sourceType,
                coverImageUrl,
                calories,
                tags,
                publishedAt,
                archivedAt,
                createdAt,
                updatedAt,
                version,
                deleted,
                0L,
                ZERO_RATING,
                0,
                null
        );
    }
}
