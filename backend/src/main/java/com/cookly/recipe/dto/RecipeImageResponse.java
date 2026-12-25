package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeImageType;

import java.util.UUID;

/**
 * Read representation of a recipe image metadata record.
 */
public record RecipeImageResponse(
        UUID id,
        RecipeImageType imageType,
        UUID cookingStepId,
        Integer stepNumber,
        String cloudinaryPublicId,
        String imageUrl,
        String altText,
        boolean primary,
        int sortOrder
) {
}
