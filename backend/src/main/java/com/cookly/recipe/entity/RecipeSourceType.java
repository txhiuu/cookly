package com.cookly.recipe.entity;

/**
 * Recipe origin classification mapped to PostgreSQL {@code recipes.source_type} (V3).
 */
public enum RecipeSourceType {
    MANUAL,
    IMPORT,
    USER_SUBMISSION
}
