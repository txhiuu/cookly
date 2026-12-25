package com.cookly.recipe.dto;

import java.util.UUID;

/**
 * Read representation of an ordered cooking step belonging to a recipe.
 */
public record CookingStepResponse(
        UUID id,
        int stepNumber,
        String title,
        String instruction,
        Integer durationSeconds,
        String tip
) {
}
