package com.cookly.recipe.repository;

import com.cookly.recipe.entity.CookingStep;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Base JPA persistence repository for {@link CookingStep} entities (WP06-B).
 */
public interface CookingStepRepository extends JpaRepository<CookingStep, UUID> {

    List<CookingStep> findAllByRecipeIdOrderByStepNumberAsc(UUID recipeId);

    Optional<CookingStep> findByRecipeIdAndStepNumber(UUID recipeId, int stepNumber);
}
