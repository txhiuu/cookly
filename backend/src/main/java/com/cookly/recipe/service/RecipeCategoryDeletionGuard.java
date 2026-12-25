package com.cookly.recipe.service;

import com.cookly.category.service.CategoryDeletionGuard;
import com.cookly.common.exception.ConflictException;
import com.cookly.recipe.repository.RecipeRepository;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Prevents soft-deleting a {@code Category} while any non-deleted {@code Recipe} (across all workflow
 * statuses: {@code DRAFT}, {@code PENDING_REVIEW}, {@code PUBLISHED}, {@code REJECTED}) still references it.
 */
@Component
public class RecipeCategoryDeletionGuard implements CategoryDeletionGuard {

    private final RecipeRepository recipeRepository;

    public RecipeCategoryDeletionGuard(RecipeRepository recipeRepository) {
        this.recipeRepository = Objects.requireNonNull(recipeRepository, "recipeRepository must not be null");
    }

    @Override
    public void assertCanSoftDelete(UUID categoryId) {
        Objects.requireNonNull(categoryId, "categoryId must not be null");
        if (recipeRepository.existsByCategoryIdAndDeletedAtIsNull(categoryId)) {
            throw new ConflictException(
                    "CATEGORY_IN_USE",
                    "Category cannot be deleted while referenced by active recipes"
            );
        }
    }
}
