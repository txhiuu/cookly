package com.cookly.recipe.dto;

import java.util.UUID;

/**
 * Lightweight representation of a normalized recipe tag.
 */
public record TagResponse(
        UUID id,
        String name,
        String slug
) {
}
