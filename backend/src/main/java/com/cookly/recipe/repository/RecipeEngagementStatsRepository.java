package com.cookly.recipe.repository;

import com.cookly.recipe.entity.RecipeEngagementStats;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence gateway for 1:1 {@link RecipeEngagementStats} rows.
 * Mutating queries bypass the parent {@code recipes} table to leave {@code recipes.version} intact.
 */
public interface RecipeEngagementStatsRepository extends JpaRepository<RecipeEngagementStats, UUID> {

    List<RecipeEngagementStats> findAllByRecipeIdIn(Collection<UUID> recipeIds);

    // Explicit native FOR UPDATE enforces strict PostgreSQL row locking because Hibernate 7
    // emits FOR NO KEY UPDATE for LockModeType.PESSIMISTIC_WRITE.
    @Query(
            value = "SELECT * FROM recipe_engagement_stats WHERE recipe_id = :recipeId FOR UPDATE",
            nativeQuery = true
    )
    Optional<RecipeEngagementStats> findByRecipeIdForUpdate(@Param("recipeId") UUID recipeId);

    @Modifying
    @Query(
            value = "INSERT INTO recipe_engagement_stats (recipe_id) VALUES (:recipeId) ON CONFLICT (recipe_id) DO NOTHING",
            nativeQuery = true
    )
    int initializeIfAbsent(@Param("recipeId") UUID recipeId);

    @Query(
            value = "UPDATE recipe_engagement_stats "
                    + "SET favorite_count = GREATEST(0, favorite_count + :delta), updated_at = NOW() "
                    + "WHERE recipe_id = :recipeId "
                    + "RETURNING favorite_count",
            nativeQuery = true
    )
    Optional<Long> applyFavoriteDeltaAndReturnCount(
            @Param("recipeId") UUID recipeId,
            @Param("delta") long delta
    );

    @Modifying(flushAutomatically = true)
    @Query(
            value = "UPDATE recipe_engagement_stats "
                    + "SET review_count = :reviewCount, rating_sum = :ratingSum, "
                    + "    average_rating = :averageRating, updated_at = NOW() "
                    + "WHERE recipe_id = :recipeId",
            nativeQuery = true
    )
    int updateReviewMetrics(
            @Param("recipeId") UUID recipeId,
            @Param("reviewCount") int reviewCount,
            @Param("ratingSum") long ratingSum,
            @Param("averageRating") BigDecimal averageRating
    );

    @Modifying(flushAutomatically = true)
    @Query(
            value = "UPDATE recipe_engagement_stats "
                    + "SET favorite_count = :favoriteCount, review_count = :reviewCount, "
                    + "    rating_sum = :ratingSum, average_rating = :averageRating, updated_at = NOW() "
                    + "WHERE recipe_id = :recipeId",
            nativeQuery = true
    )
    int updateAllMetrics(
            @Param("recipeId") UUID recipeId,
            @Param("favoriteCount") long favoriteCount,
            @Param("reviewCount") int reviewCount,
            @Param("ratingSum") long ratingSum,
            @Param("averageRating") BigDecimal averageRating
    );

    @Query(
            value = "SELECT favorite_count FROM recipe_engagement_stats WHERE recipe_id = :recipeId",
            nativeQuery = true
    )
    Optional<Long> findFavoriteCountByRecipeId(@Param("recipeId") UUID recipeId);
}
