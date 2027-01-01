package com.cookly.ingredient.entity;

/**
 * Discriminator for unified master ingredient terms in {@code ingredient_terms} (V17).
 */
public enum IngredientTermType {
    CANONICAL,
    ALIAS
}
