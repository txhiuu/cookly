package com.cookly.interaction.service;

import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeReviewListResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.UpdateRecipeReviewRequest;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Application service contract for recipe reviews, star ratings, and SQL-recomputed engagement stats.
 */
public interface ReviewService {

    RecipeReviewListResponse getRecipeReviews(
            UUID recipeId,
            UUID viewerIdOrNull,
            Integer ratingFilter,
            Pageable pageable
    );

    RecipeReviewResponse createReview(UUID recipeId, UUID currentUserId, CreateRecipeReviewRequest request);

    RecipeReviewResponse updateMyReview(UUID recipeId, UUID currentUserId, UpdateRecipeReviewRequest request);

    RecipeReviewSummaryResponse deleteMyReview(UUID recipeId, UUID currentUserId);

    /**
     * Authoritative on-demand reconciliation recomputing favorites and visible review aggregates
     * under {@code recipe_engagement_stats FOR UPDATE} without modifying {@code recipes.version}.
     */
    RecipeReviewSummaryResponse reconcileRecipeStats(UUID recipeId);
}
