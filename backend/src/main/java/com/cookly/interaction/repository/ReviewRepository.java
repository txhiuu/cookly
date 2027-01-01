package com.cookly.interaction.repository;

import com.cookly.interaction.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for {@link Review} (V13 {@code reviews}) supporting strict row-level locking
 * and SQL aggregate recomputation.
 */
public interface ReviewRepository extends JpaRepository<Review, UUID> {

    @EntityGraph(attributePaths = {"user"})
    Optional<Review> findByRecipe_IdAndUser_IdAndDeletedAtIsNull(UUID recipeId, UUID userId);

    // Explicit native FOR UPDATE enforces strict PostgreSQL row locking after locking recipe_engagement_stats.
    @Query(
            value = "SELECT * FROM reviews WHERE recipe_id = :recipeId AND user_id = :userId AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<Review> findByRecipeIdAndUserIdAndDeletedAtIsNullForUpdate(
            @Param("recipeId") UUID recipeId,
            @Param("userId") UUID userId
    );

    @Query("SELECT r.recipe.id FROM Review r WHERE r.id = :reviewId")
    Optional<UUID> findRecipeIdById(@Param("reviewId") UUID reviewId);

    @Query("SELECT r FROM Review r JOIN FETCH r.recipe JOIN FETCH r.user LEFT JOIN FETCH r.moderatedBy WHERE r.id = :reviewId")
    Optional<Review> findByIdWithDetails(@Param("reviewId") UUID reviewId);

    @Query(
            value = "SELECT * FROM reviews WHERE id = :reviewId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Review> findByIdForUpdate(@Param("reviewId") UUID reviewId);

    @Query(
            value = "SELECT * FROM reviews WHERE id = :reviewId AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<Review> findByIdAndDeletedAtIsNullForUpdate(@Param("reviewId") UUID reviewId);

    @Query(
            value = "SELECT r FROM Review r JOIN FETCH r.user "
                    + "WHERE r.recipe.id = :recipeId AND r.deletedAt IS NULL "
                    + "AND r.moderationStatus = com.cookly.interaction.entity.ReviewModerationStatus.VISIBLE",
            countQuery = "SELECT COUNT(r) FROM Review r "
                    + "WHERE r.recipe.id = :recipeId AND r.deletedAt IS NULL "
                    + "AND r.moderationStatus = com.cookly.interaction.entity.ReviewModerationStatus.VISIBLE"
    )
    Page<Review> findVisibleByRecipeId(@Param("recipeId") UUID recipeId, Pageable pageable);

    @Query(
            value = "SELECT r FROM Review r JOIN FETCH r.user "
                    + "WHERE r.recipe.id = :recipeId AND r.deletedAt IS NULL "
                    + "AND r.moderationStatus = com.cookly.interaction.entity.ReviewModerationStatus.VISIBLE "
                    + "AND r.rating = :rating",
            countQuery = "SELECT COUNT(r) FROM Review r "
                    + "WHERE r.recipe.id = :recipeId AND r.deletedAt IS NULL "
                    + "AND r.moderationStatus = com.cookly.interaction.entity.ReviewModerationStatus.VISIBLE "
                    + "AND r.rating = :rating"
    )
    Page<Review> findVisibleByRecipeIdAndRating(
            @Param("recipeId") UUID recipeId,
            @Param("rating") short rating,
            Pageable pageable
    );

    @Query(
            value = "SELECT COUNT(*) AS \"reviewCount\", COALESCE(SUM(rating), 0) AS \"ratingSum\" "
                    + "FROM reviews "
                    + "WHERE recipe_id = :recipeId AND deleted_at IS NULL AND moderation_status = 'VISIBLE'",
            nativeQuery = true
    )
    VisibleReviewMetricsProjection computeVisibleMetrics(@Param("recipeId") UUID recipeId);

    @Query(
            value = "SELECT rating AS \"rating\", COUNT(*) AS \"count\" "
                    + "FROM reviews "
                    + "WHERE recipe_id = :recipeId AND deleted_at IS NULL AND moderation_status = 'VISIBLE' "
                    + "GROUP BY rating",
            nativeQuery = true
    )
    List<RatingBucketProjection> countVisibleByRating(@Param("recipeId") UUID recipeId);

    interface VisibleReviewMetricsProjection {
        long getReviewCount();

        long getRatingSum();
    }

    interface RatingBucketProjection {
        short getRating();

        long getCount();
    }
}
