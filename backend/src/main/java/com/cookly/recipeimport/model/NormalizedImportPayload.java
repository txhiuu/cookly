package com.cookly.recipeimport.model;

import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Validated, normalized per-recipe import payload persisted as JSONB on {@code import_batch_items}
 * so Confirm executes strictly against verified previewed semantics and verified ZIP entries.
 */
public record NormalizedImportPayload(
        String recipeCode,
        String title,
        String explicitSlug,
        String summary,
        String description,
        UUID categoryId,
        String categoryCode,
        RecipeDifficulty difficulty,
        int prepTimeMinutes,
        int cookTimeMinutes,
        int servings,
        List<String> tags,
        RecipeStatus targetStatus,
        List<NormalizedIngredient> ingredients,
        List<NormalizedStep> cookingSteps,
        List<NormalizedImage> images,
        NormalizedNutrition nutrition
) {
    public NormalizedImportPayload {
        tags = tags == null ? List.of() : List.copyOf(tags);
        ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
        cookingSteps = cookingSteps == null ? List.of() : List.copyOf(cookingSteps);
        images = images == null ? List.of() : List.copyOf(images);
    }

    public record NormalizedIngredient(
            int sortOrder,
            String groupName,
            UUID ingredientId,
            String ingredientCode,
            String ingredientName,
            BigDecimal quantity,
            String unit,
            String preparationNote,
            boolean optional
    ) {
    }

    public record NormalizedStep(
            int stepNumber,
            String title,
            String instruction,
            Integer durationSeconds,
            String tip
    ) {
    }

    public record NormalizedImage(
            String normalizedZipPath,
            String originalCellValue,
            RecipeImageType imageType,
            Integer stepNumber,
            boolean primary,
            String altText,
            int sortOrder,
            int width,
            int height,
            String format,
            long byteSize
    ) {
    }

    public record NormalizedNutrition(
            Integer calories,
            BigDecimal proteinG,
            BigDecimal carbsG,
            BigDecimal fatG,
            BigDecimal fiberG
    ) {
    }
}
