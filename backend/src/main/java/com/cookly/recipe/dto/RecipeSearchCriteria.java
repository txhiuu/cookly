package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Structured filter criteria for public and administrative recipe queries.
 * Public search enforces {@link RecipeStatus#PUBLISHED} regardless of requested status.
 */
public record RecipeSearchCriteria(
        String q,
        String category,
        RecipeDifficulty difficulty,
        Integer maxCookTime,
        Integer maxCalories,
        BigDecimal minProteinG,
        BigDecimal maxCarbsG,
        BigDecimal maxFatG,
        Boolean hasNutrition,
        String tag,
        RecipeStatus status,
        UUID authorId,
        RecipeSourceType sourceType,
        Boolean includeDeleted
) {

    public RecipeSearchCriteria(
            String q,
            String category,
            RecipeDifficulty difficulty,
            Integer maxCookTime,
            Integer maxCalories,
            String tag,
            RecipeStatus status,
            UUID authorId,
            RecipeSourceType sourceType
    ) {
        this(
                q, category, difficulty, maxCookTime, maxCalories,
                null, null, null, null,
                tag, status, authorId, sourceType, false
        );
    }

    public RecipeSearchCriteria(
            String q,
            String category,
            RecipeDifficulty difficulty,
            Integer maxCookTime,
            Integer maxCalories,
            String tag,
            RecipeStatus status,
            UUID authorId,
            RecipeSourceType sourceType,
            Boolean includeDeleted
    ) {
        this(
                q, category, difficulty, maxCookTime, maxCalories,
                null, null, null, null,
                tag, status, authorId, sourceType, includeDeleted
        );
    }

    /**
     * Creates a public search criteria instance without privileged admin filter fields.
     */
    public static RecipeSearchCriteria forPublic(
            String q,
            String category,
            RecipeDifficulty difficulty,
            Integer maxCookTime,
            Integer maxCalories,
            String tag
    ) {
        return forPublic(q, category, difficulty, maxCookTime, maxCalories, null, null, null, null, tag);
    }

    /**
     * Creates a public search criteria instance including macro and nutrition presence filters.
     */
    public static RecipeSearchCriteria forPublic(
            String q,
            String category,
            RecipeDifficulty difficulty,
            Integer maxCookTime,
            Integer maxCalories,
            BigDecimal minProteinG,
            BigDecimal maxCarbsG,
            BigDecimal maxFatG,
            Boolean hasNutrition,
            String tag
    ) {
        return new RecipeSearchCriteria(
                q, category, difficulty, maxCookTime, maxCalories,
                minProteinG, maxCarbsG, maxFatG, hasNutrition,
                tag, null, null, null, false
        );
    }
}
