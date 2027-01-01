package com.cookly.recipe.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Input DTO for Smart Ingredient Search matching available pantry ingredients against published recipes.
 */
public record SmartIngredientSearchRequest(
        @Size(max = 50, message = "Maximum 50 ingredient IDs are allowed")
        List<UUID> ingredientIds,

        @Size(max = 50, message = "Maximum 50 ingredient names are allowed")
        List<@NotBlank(message = "Ingredient name must not be blank") @Size(max = 150, message = "Ingredient name must not exceed 150 characters") String> ingredientNames,

        @Schema(
                deprecated = true,
                description = "Retained for backward payload compatibility; per OPD-04 optional ingredients are never included in the matchRatio denominator"
        )
        Boolean includeOptionalIngredients
) {

    /**
     * Ensures at least one ingredient ID or ingredient name is provided.
     */
    @AssertTrue(message = "At least one ingredient ID or ingredient name must be provided")
    public boolean isHasAtLeastOneIngredient() {
        boolean hasIds = ingredientIds != null && !ingredientIds.isEmpty();
        boolean hasNames = ingredientNames != null && !ingredientNames.isEmpty();
        return hasIds || hasNames;
    }
}
