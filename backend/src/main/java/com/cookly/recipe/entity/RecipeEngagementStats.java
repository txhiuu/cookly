package com.cookly.recipe.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * 1:1 engagement counters and rating aggregates decoupled from {@link Recipe#getVersion()}
 * so favorites, reviews, and ratings never invalidate recipe moderation ETags or editor locks.
 */
@Entity
@Table(name = "recipe_engagement_stats")
public class RecipeEngagementStats {

    @Id
    @Column(name = "recipe_id", nullable = false)
    private UUID recipeId;

    @Column(name = "favorite_count", nullable = false)
    private long favoriteCount = 0L;

    @Column(name = "review_count", nullable = false)
    private int reviewCount = 0;

    @Column(name = "rating_sum", nullable = false)
    private long ratingSum = 0L;

    @Column(name = "average_rating", nullable = false, precision = 3, scale = 2)
    private BigDecimal averageRating = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected RecipeEngagementStats() {
    }

    public RecipeEngagementStats(UUID recipeId) {
        this.recipeId = recipeId;
        this.favoriteCount = 0L;
        this.reviewCount = 0;
        this.ratingSum = 0L;
        this.averageRating = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        this.updatedAt = Instant.now();
    }

    public UUID getRecipeId() {
        return recipeId;
    }

    public long getFavoriteCount() {
        return favoriteCount;
    }

    public int getReviewCount() {
        return reviewCount;
    }

    public long getRatingSum() {
        return ratingSum;
    }

    public BigDecimal getAverageRating() {
        return averageRating;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
