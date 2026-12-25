package com.cookly.ingredient.entity;

/**
 * Canonical standardized ingredient dictionary groups documented in DATABASE_SCHEMA.md.
 * PostgreSQL stores {@code ingredient_group} as VARCHAR(60) so administrators may also use
 * extended snake_case classifications without requiring schema migrations.
 */
public enum IngredientGroup {
    MEAT_SEAFOOD,
    VEGETABLE,
    FRUIT,
    SPICE,
    HERB,
    GRAIN,
    DAIRY,
    OIL_SAUCE,
    EGG_TOFU,
    NUT_SEED,
    BEVERAGE,
    OTHER
}
