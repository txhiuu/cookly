package com.cookly.ingredient.service;

import java.util.UUID;

/**
 * Service Provider Interface owned by the {@code ingredient} module allowing downstream modules
 * (such as {@code recipe}) to veto ingredient soft deletion while references still exist,
 * without introducing a compile-time dependency from {@code ingredient} onto {@code recipe}.
 */
public interface IngredientDeletionGuard {

    void assertCanSoftDelete(UUID ingredientId);
}
