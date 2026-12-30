package com.cookly.recipe.entity;

/**
 * Editorial publication workflow status mapped strictly to PostgreSQL {@code recipes.status} (V3/V7).
 */
public enum RecipeStatus {
    DRAFT,
    PENDING_REVIEW,
    PUBLISHED,
    REJECTED,
    ARCHIVED
}
