package com.cookly.recipe.repository;

import com.cookly.recipe.entity.RecipeNutrition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Base JPA persistence repository for unidirectional shared-PK {@link RecipeNutrition} entities (WP06-B).
 */
public interface RecipeNutritionRepository extends JpaRepository<RecipeNutrition, UUID> {

    Optional<RecipeNutrition> findByRecipeId(UUID recipeId);

    List<RecipeNutrition> findAllByRecipeIdIn(Collection<UUID> recipeIds);
}
