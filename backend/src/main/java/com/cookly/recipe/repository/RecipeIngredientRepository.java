package com.cookly.recipe.repository;

import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Persistence repository for {@link RecipeIngredient} line-item entities.
 */
public interface RecipeIngredientRepository extends JpaRepository<RecipeIngredient, UUID> {

    List<RecipeIngredient> findAllByRecipeIdOrderBySortOrderAsc(UUID recipeId);

    @Query("SELECT ri FROM RecipeIngredient ri LEFT JOIN FETCH ri.ingredient WHERE ri.recipe.id = :recipeId ORDER BY ri.sortOrder ASC, ri.createdAt ASC")
    List<RecipeIngredient> findAllWithIngredientByRecipeId(@Param("recipeId") UUID recipeId);

    @Query("SELECT ri FROM RecipeIngredient ri LEFT JOIN FETCH ri.ingredient WHERE ri.recipe.id IN :recipeIds")
    List<RecipeIngredient> findAllWithIngredientByRecipeIdIn(@Param("recipeIds") Collection<UUID> recipeIds);

    @Query("SELECT ri FROM RecipeIngredient ri LEFT JOIN FETCH ri.ingredient WHERE ri.recipe.id IN :recipeIds AND ri.optional = false ORDER BY ri.sortOrder ASC, ri.createdAt ASC, ri.id ASC")
    List<RecipeIngredient> findAllRequiredWithIngredientByRecipeIdIn(@Param("recipeIds") Collection<UUID> recipeIds);

    @Query("SELECT ri FROM RecipeIngredient ri JOIN ri.recipe r LEFT JOIN FETCH ri.ingredient WHERE r.status = :status AND r.deletedAt IS NULL ORDER BY r.id ASC, ri.sortOrder ASC, ri.createdAt ASC")
    List<RecipeIngredient> findAllWithIngredientByRecipeStatusAndDeletedAtIsNull(@Param("status") RecipeStatus status);

    boolean existsByIngredientIdAndRecipeDeletedAtIsNull(UUID ingredientId);
}
