package com.cookly.recipe.dto;

import java.util.List;
import java.util.UUID;

/**
 * Step-by-step cooking execution DTO for a published recipe, grouping ordered steps
 * with their associated step images, durations, tips, and ingredient checklist.
 */
public record CookingModeResponse(
        UUID recipeId,
        String recipeCode,
        String title,
        String slug,
        int prepTimeMinutes,
        int cookTimeMinutes,
        int totalTimeMinutes,
        int servings,
        String coverImageUrl,
        List<RecipeIngredientResponse> ingredients,
        List<Step> steps
) {

    /**
     * Individual cooking step projection inside cooking mode with step-linked images.
     */
    public record Step(
            UUID id,
            int stepNumber,
            String title,
            String instruction,
            Integer durationSeconds,
            String tip,
            List<RecipeImageResponse> images
    ) {
    }
}
