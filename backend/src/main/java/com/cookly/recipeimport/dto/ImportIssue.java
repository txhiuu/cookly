package com.cookly.recipeimport.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Structured cell/sheet/archive validation error or warning surfaced on preview and detail endpoints.
 */
@Schema(description = "Validation error or warning entry bound to a sheet/row/column when applicable")
public record ImportIssue(
        @Schema(description = "Worksheet or component name (e.g., Recipes, Ingredients, CookingSteps, RecipeImages, Archive)", example = "RecipeImages")
        String sheet,
        @Schema(description = "1-based worksheet row number where the issue occurred, if applicable", example = "4")
        Integer rowNumber,
        @Schema(description = "Worksheet column header name where the issue occurred, if applicable", example = "image_file_name")
        String column,
        @Schema(description = "Machine-readable diagnostic code", example = "IMAGE_FILE_NOT_FOUND")
        String code,
        @Schema(description = "Human-readable diagnostic description", example = "Image 'pho-bo.jpg' was not found inside archive images/ directory")
        String message
) {
    public static ImportIssue of(String sheet, Integer rowNumber, String column, String code, String message) {
        return new ImportIssue(sheet, rowNumber, column, code, message);
    }
}
