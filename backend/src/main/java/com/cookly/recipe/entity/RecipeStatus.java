package com.cookly.recipe.entity;

/**
 * Editorial publication workflow status mapped strictly to PostgreSQL {@code recipes.status} (V3).
 * {@code ARCHIVED} is intentionally excluded per Batch 02 V3 schema constraints.
 */
public enum RecipeStatus {
    DRAFT,
    PENDING_REVIEW,
    PUBLISHED,
    REJECTED
}
