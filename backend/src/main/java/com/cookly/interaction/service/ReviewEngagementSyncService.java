package com.cookly.interaction.service;

import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.repository.ReviewRepository;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Shared locking and SQL recomputation component for {@code recipe_engagement_stats} review metrics.
 * Ensures {@link ReviewServiceImpl} and {@link ReviewModerationServiceImpl} follow the identical
 * lock order ({@code recipe_engagement_stats FOR UPDATE} before {@code reviews}) and never touch {@code recipes.version}.
 */
@Component
public class ReviewEngagementSyncService {

    public static final BigDecimal ZERO_RATING = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final ReviewRepository reviewRepository;
    private final RecipeEngagementStatsRepository statsRepository;

    public ReviewEngagementSyncService(
            ReviewRepository reviewRepository,
            RecipeEngagementStatsRepository statsRepository
    ) {
        this.reviewRepository = Objects.requireNonNull(reviewRepository, "reviewRepository must not be null");
        this.statsRepository = Objects.requireNonNull(statsRepository, "statsRepository must not be null");
    }

    public void lockEngagementStatsRow(UUID recipeId) {
        if (statsRepository.findByRecipeIdForUpdate(recipeId).isEmpty()) {
            statsRepository.initializeIfAbsent(recipeId);
            statsRepository.findByRecipeIdForUpdate(recipeId)
                    .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
        }
    }

    public RecipeReviewSummaryResponse recomputeAndPersistReviewStats(UUID recipeId) {
        VisibleMetrics metrics = computeVisibleMetrics(recipeId);
        statsRepository.updateReviewMetrics(
                recipeId,
                metrics.reviewCount(),
                metrics.ratingSum(),
                metrics.averageRating()
        );
        return buildSummaryResponse(recipeId, metrics.averageRating(), metrics.reviewCount());
    }

    public VisibleMetrics computeVisibleMetrics(UUID recipeId) {
        ReviewRepository.VisibleReviewMetricsProjection projection = reviewRepository.computeVisibleMetrics(recipeId);
        long countLong = projection != null ? projection.getReviewCount() : 0L;
        long ratingSum = projection != null ? projection.getRatingSum() : 0L;
        int reviewCount = Math.toIntExact(countLong);
        BigDecimal averageRating = countLong == 0L
                ? ZERO_RATING
                : BigDecimal.valueOf(ratingSum).divide(BigDecimal.valueOf(countLong), 2, RoundingMode.HALF_UP);
        return new VisibleMetrics(reviewCount, ratingSum, averageRating);
    }

    public RecipeReviewSummaryResponse buildSummaryResponse(
            UUID recipeId,
            BigDecimal averageRating,
            int reviewCount
    ) {
        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int star = 5; star >= 1; star--) {
            distribution.put(String.valueOf(star), 0L);
        }
        for (ReviewRepository.RatingBucketProjection bucket : reviewRepository.countVisibleByRating(recipeId)) {
            distribution.put(String.valueOf(bucket.getRating()), bucket.getCount());
        }
        return new RecipeReviewSummaryResponse(
                recipeId,
                averageRating != null ? averageRating : ZERO_RATING,
                reviewCount,
                Map.copyOf(distribution)
        );
    }

    public record VisibleMetrics(int reviewCount, long ratingSum, BigDecimal averageRating) {
    }
}
