package com.cookly.recipe.repository;

import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.entity.RecipeTagId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Persistence repository for composite-key {@link RecipeTag} associations (V3).
 */
public interface RecipeTagRepository extends JpaRepository<RecipeTag, RecipeTagId> {

    List<RecipeTag> findAllByIdRecipeId(UUID recipeId);

    @Query("SELECT rt FROM RecipeTag rt JOIN FETCH rt.tag WHERE rt.id.recipeId = :recipeId ORDER BY rt.createdAt ASC")
    List<RecipeTag> findAllWithTagByRecipeId(@Param("recipeId") UUID recipeId);

    @Query("SELECT rt FROM RecipeTag rt JOIN FETCH rt.tag t WHERE rt.id.recipeId IN :recipeIds ORDER BY LOWER(t.name) ASC")
    List<RecipeTag> findAllWithTagByRecipeIdIn(@Param("recipeIds") Collection<UUID> recipeIds);

    boolean existsByIdRecipeIdAndIdTagId(UUID recipeId, UUID tagId);

    boolean existsByIdTagId(UUID tagId);

    @Modifying
    @Query("DELETE FROM RecipeTag rt WHERE rt.id.recipeId = :recipeId")
    void deleteAllByRecipeId(@Param("recipeId") UUID recipeId);
}
