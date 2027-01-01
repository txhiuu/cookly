package com.cookly.interaction.dto;

import com.cookly.common.dto.PageMeta;

import java.util.List;

/**
 * Paginated recipe reviews response combining live rating distribution, the caller's visible review
 * (when authenticated), and visible review items.
 */
public record RecipeReviewListResponse(
        RecipeReviewSummaryResponse summary,
        RecipeReviewResponse myReview,
        List<RecipeReviewResponse> items,
        PageMeta meta
) {
}
