package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeStatus;

import java.util.List;
import java.util.UUID;

/**
 * Authoritative internal boundary command used by the Admin bulk recipe import engine
 * during Confirm execution to create or update recipes while enforcing all Recipe Core
 * invariants, optimistic locking, media asset claims/releases, moderation history, and
 * restricted {@code DRAFT}/{@code PENDING_REVIEW} status gating.
 */
public record ImportRecipeUpsertCommand(
        String recipeCode,
        String title,
        String slug,
        String summary,
        String description,
        UUID categoryId,
        RecipeDifficulty difficulty,
        Integer prepTimeMinutes,
        Integer cookTimeMinutes,
        Integer servings,
        List<RecipeIngredientRequest> ingredients,
        List<CookingStepRequest> cookingSteps,
        List<RecipeImageRequest> images,
        RecipeNutritionRequest nutrition,
        List<String> tags,
        RecipeStatus targetStatus
) {
}
