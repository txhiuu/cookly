package com.cookly.recipeimport.dto;

import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchItemStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * Safe API projection for a single row inside a previewed/confirmed recipe import batch.
 */
@Schema(description = "Per-recipe inspection outcome inside an import batch")
public record ImportBatchItemResponse(
        UUID id,
        int rowNumber,
        String recipeCode,
        String title,
        ImportBatchAction action,
        ImportBatchItemStatus status,
        UUID targetRecipeId,
        Long targetRecipeVersion,
        RecipeStatus targetStatus,
        int ingredientCount,
        int cookingStepCount,
        int imageCount,
        List<ImportIssue> errors,
        List<ImportIssue> warnings
) {
    public ImportBatchItemResponse {
        errors = errors == null ? List.of() : List.copyOf(errors);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
