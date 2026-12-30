package com.cookly.recipeimport.validation;

import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipeimport.dto.ImportIssue;
import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchItemStatus;
import com.cookly.recipeimport.model.NormalizedImportPayload;

import java.util.List;
import java.util.UUID;

/**
 * Immutable output produced by {@link RecipeImportPreviewValidator} for persisting an import batch preview.
 */
public record RecipeImportValidationOutcome(
        int totalRecipes,
        int validCount,
        int warningCount,
        int errorCount,
        boolean canConfirm,
        List<ImportIssue> globalErrors,
        List<ValidatedRecipeItem> items
) {
    public record ValidatedRecipeItem(
            int rowNumber,
            String recipeCode,
            String title,
            ImportBatchAction action,
            ImportBatchItemStatus status,
            UUID targetRecipeId,
            Long targetRecipeVersion,
            RecipeStatus targetStatus,
            NormalizedImportPayload normalizedPayload,
            List<ImportIssue> errors,
            List<ImportIssue> warnings
    ) {
    }
}
