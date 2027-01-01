package com.cookly.interaction.repository;

import com.cookly.interaction.entity.Favorite;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence operations for {@link Favorite} bookmarks with race-safe idempotent writes.
 */
public interface FavoriteRepository extends JpaRepository<Favorite, UUID> {

    @Modifying
    @Query(
            value = "INSERT INTO favorites (id, user_id, recipe_id, created_at) "
                    + "VALUES (gen_random_uuid(), :userId, :recipeId, NOW()) "
                    + "ON CONFLICT (user_id, recipe_id) DO NOTHING",
            nativeQuery = true
    )
    int insertIgnoreDuplicate(@Param("userId") UUID userId, @Param("recipeId") UUID recipeId);

    @Modifying
    @Query("DELETE FROM Favorite f WHERE f.user.id = :userId AND f.recipe.id = :recipeId")
    int deleteByUserIdAndRecipeId(@Param("userId") UUID userId, @Param("recipeId") UUID recipeId);

    @Query("SELECT f.recipe.id FROM Favorite f WHERE f.user.id = :userId AND f.recipe.id IN :recipeIds")
    Set<UUID> findFavoritedRecipeIdsByUserIdAndRecipeIdIn(
            @Param("userId") UUID userId,
            @Param("recipeIds") Collection<UUID> recipeIds
    );

    long countByRecipe_Id(UUID recipeId);

    @Query(
            value = """
                    SELECT f
                    FROM Favorite f
                    JOIN FETCH f.recipe r
                    LEFT JOIN FETCH r.category
                    LEFT JOIN FETCH r.author
                    WHERE f.user.id = :userId
                      AND (
                          :includeUnavailable = true
                          OR (r.status = com.cookly.recipe.entity.RecipeStatus.PUBLISHED AND r.deletedAt IS NULL)
                      )
                    """,
            countQuery = """
                    SELECT COUNT(f)
                    FROM Favorite f
                    JOIN f.recipe r
                    WHERE f.user.id = :userId
                      AND (
                          :includeUnavailable = true
                          OR (r.status = com.cookly.recipe.entity.RecipeStatus.PUBLISHED AND r.deletedAt IS NULL)
                      )
                    """
    )
    Page<Favorite> findPageWithRecipeDetails(
            @Param("userId") UUID userId,
            @Param("includeUnavailable") boolean includeUnavailable,
            Pageable pageable
    );

    List<Favorite> findAllByUserId(UUID userId);
}
