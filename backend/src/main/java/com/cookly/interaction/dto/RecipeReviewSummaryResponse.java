package com.cookly.interaction.dto;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Recipe review rating breakdown derived solely from {@code VISIBLE}, non-deleted reviews.
 */
public record RecipeReviewSummaryResponse(
        UUID recipeId,
        BigDecimal averageRating,
        int reviewCount,
        Map<String, Long> distribution
) {
}
