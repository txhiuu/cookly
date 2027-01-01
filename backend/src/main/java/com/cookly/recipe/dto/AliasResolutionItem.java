package com.cookly.recipe.dto;

import java.util.UUID;

/**
 * Explains an alias resolution matched via the unified {@code ingredient_terms} registry
 * (for example, pantry input {@code "Thơm"} resolved to canonical catalog ingredient {@code "Dứa"}).
 */
public record AliasResolutionItem(
        String input,
        UUID ingredientId,
        String canonicalName,
        String matchedTerm
) {
}
