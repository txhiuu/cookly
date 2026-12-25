package com.cookly.recipe.service;

import com.cookly.common.exception.ConflictException;
import com.cookly.ingredient.service.IngredientDeletionGuard;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Prevents soft-deleting an {@code Ingredient} while any {@code RecipeIngredient} linked to a
 * non-deleted {@code Recipe} (across all workflow statuses) still references it.
 */
@Component
public class RecipeIngredientDeletionGuard implements IngredientDeletionGuard {

    private final RecipeIngredientRepository recipeIngredientRepository;

    public RecipeIngredientDeletionGuard(RecipeIngredientRepository recipeIngredientRepository) {
        this.recipeIngredientRepository = Objects.requireNonNull(
                recipeIngredientRepository,
                "recipeIngredientRepository must not be null"
        );
    }

    @Override
    public void assertCanSoftDelete(UUID ingredientId) {
        Objects.requireNonNull(ingredientId, "ingredientId must not be null");
        if (recipeIngredientRepository.existsByIngredientIdAndRecipeDeletedAtIsNull(ingredientId)) {
            throw new ConflictException(
                    "INGREDIENT_IN_USE",
                    "Ingredient cannot be deleted while referenced by active recipes"
            );
        }
    }
}
